package io.github.abolfazlmsr.cloudfrontscanner.net

import io.github.abolfazlmsr.cloudfrontscanner.core.Grade
import io.github.abolfazlmsr.cloudfrontscanner.core.ProbeResult
import io.github.abolfazlmsr.cloudfrontscanner.core.ProxyConfig
import io.github.abolfazlmsr.cloudfrontscanner.core.RejectReason
import io.github.abolfazlmsr.cloudfrontscanner.core.SampleTarget
import io.github.abolfazlmsr.cloudfrontscanner.core.ScanMode
import io.github.abolfazlmsr.cloudfrontscanner.core.Scoring
import io.github.abolfazlmsr.cloudfrontscanner.core.Stage2Result
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** Forces resolution of [hostname] to one candidate IP. SNI and certificate
 *  hostname verification still use the real hostname, with the platform
 *  trust manager — TLS is never made insecure. */
private fun forcedDns(ip: String): Dns = object : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        listOf(InetAddress.getByName(ip))
}

private class Timings : EventListener() {
    var callStart = 0L
    var connectStart = 0L
    var secureStart = 0L
    var secureEnd = 0L
    var requestEnd = 0L
    var responseStart = 0L
    var handshake: Handshake? = null
    var protocol: Protocol? = null

    private fun now() = System.nanoTime() / 1_000_000
    override fun callStart(call: Call) { callStart = now() }
    override fun connectStart(call: Call, inetSocketAddress: java.net.InetSocketAddress, proxy: java.net.Proxy) {
        connectStart = now()
    }
    override fun secureConnectStart(call: Call) { secureStart = now() }
    override fun secureConnectEnd(call: Call, handshake: Handshake?) {
        secureEnd = now(); this.handshake = handshake
    }
    override fun requestHeadersEnd(call: Call, request: Request) { requestEnd = now() }
    override fun responseHeadersStart(call: Call) { responseStart = now() }
    override fun connectionAcquired(call: Call, connection: okhttp3.Connection) {
        protocol = connection.protocol()
        if (handshake == null) handshake = connection.handshake()
    }
}

object Stage1Probe {
    private val base = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .build()

    suspend fun probe(
        target: SampleTarget,
        domain: String,
        path: String,
        mode: ScanMode,
    ): ProbeResult = withContext(Dispatchers.IO) {
        val timings = Timings()
        val client = base.newBuilder()
            .dns(forcedDns(target.ip))
            .eventListener(timings)
            // OkHttp's connect timeout covers TCP+TLS together; the split
            // is measured by the event listener and enforced overall by
            // callTimeout, so a slow phase cannot multiply the budget.
            .connectTimeout(mode.tcpTimeoutMs + mode.tlsTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(mode.httpTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(mode.httpTimeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(mode.overallTimeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val url = "https://$domain${if (path.startsWith("/")) path else "/$path"}"
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-1023")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", "CloudFrontScanner/1.0")
            .header("Connection", "close")
            .get()
            .build()
        var result = ProbeResult(
            ip = target.ip, cidr = target.cidr, region = target.region,
            ipv6 = target.ipv6, checkedAtMillis = System.currentTimeMillis(),
        )
        try {
            client.newCall(request).execute().use { response ->
                result = result.copy(
                    httpStatus = response.code,
                    cfPop = response.header("X-Amz-Cf-Pop"),
                    cfId = response.header("X-Amz-Cf-Id"),
                    via = response.header("Via"),
                    server = response.header("Server"),
                    xCache = response.header("X-Cache"),
                    reason = RejectReason.NONE,
                )
                // Read a bounded slice; never download a whole object.
                // A body error after headers must not erase the evidence.
                runCatching {
                    response.body?.byteStream()?.use { stream ->
                        val buffer = ByteArray(8192)
                        var read = 0
                        while (read < buffer.size) {
                            val n = stream.read(buffer, read, buffer.size - read)
                            if (n < 0) break
                            read += n
                        }
                    }
                }
            }
        } catch (e: Exception) {
            result = result.copy(reason = classify(e, timings))
        }
        result = result.copy(
            tcpMs = delta(timings.connectStart, timings.secureStart),
            tlsMs = delta(timings.secureStart, timings.secureEnd),
            ttfbMs = if (timings.responseStart > 0 && timings.requestEnd > 0)
                timings.responseStart - timings.requestEnd else null,
            totalMs = if (timings.responseStart > 0 && timings.callStart > 0)
                timings.responseStart - timings.callStart else null,
            alpn = timings.protocol?.toString(),
            tlsVersion = timings.handshake?.tlsVersion?.javaName,
        )
        Scoring.grade(result)
    }

    private fun delta(from: Long, to: Long): Long? =
        if (from > 0 && to >= from) to - from else null

    private fun classify(e: Exception, t: Timings): RejectReason {
        val chain = generateSequence<Throwable>(e) { it.cause }.toList()
        return when {
            chain.any { it is SSLPeerUnverifiedException } -> RejectReason.TLS_HOSTNAME
            chain.any { it is java.security.cert.CertificateException } ->
                RejectReason.TLS_CERTIFICATE
            chain.any { it is SSLHandshakeException } -> RejectReason.TLS_HANDSHAKE
            chain.any { it is SocketTimeoutException } -> when {
                t.secureStart > 0 && t.secureEnd == 0L -> RejectReason.TLS_HANDSHAKE
                t.requestEnd > 0 -> RejectReason.HTTP_TIMEOUT
                else -> RejectReason.TCP_TIMEOUT
            }
            chain.any { it is ConnectException } -> RejectReason.TCP_REFUSED
            chain.any { it is UnknownHostException } -> RejectReason.TCP_ERROR
            e is IOException && e.message?.contains("timeout", true) == true ->
                RejectReason.HTTP_TIMEOUT
            else -> RejectReason.UNKNOWN
        }
    }

    /** Witness check over normal DNS: is the network itself alive? */
    suspend fun witness(domain: String, path: String): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            val client = base.newBuilder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .callTimeout(12, TimeUnit.SECONDS)
                .build()
            val request = Request.Builder()
                .url("https://$domain${if (path.startsWith("/")) path else "/$path"}")
                .header("Range", "bytes=0-255")
                .header("User-Agent", "CloudFrontScanner/1.0")
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    (response.code in 200..499) to "HTTP ${response.code}"
                }
            } catch (e: Exception) {
                false to (e.message ?: e.javaClass.simpleName)
            }
        }
}

object Stage2Probe {
    const val TARGET_HOST = "connectivitycheck.gstatic.com"
    const val TARGET_PATH = "/generate_204"
    private const val TARGET_PORT = 80

    /**
     * Real WebSocket upgrade + a real VLESS/Trojan tunnel round-trip to a
     * plain-HTTP 204 endpoint, implemented directly (no Xray core is
     * embedded). A bare 101 without tunnel traffic is reported as such and
     * never counted as proven.
     */
    suspend fun probe(
        config: ProxyConfig,
        ip: String,
        repeats: Int,
    ): Stage2Result {
        val attempts = repeats.coerceAtLeast(3)
        val latencies = mutableListOf<Long>()
        var wsOk = false
        var lastError: String? = null
        repeat(attempts) {
            val outcome = attemptOnce(config, ip)
            if (outcome.wsOk) wsOk = true
            if (outcome.latencyMs != null) latencies.add(outcome.latencyMs)
            if (outcome.error != null) lastError = outcome.error
        }
        return Stage2Result(
            ip = ip,
            wsUpgradeOk = wsOk,
            tunnelOk = latencies.isNotEmpty(),
            stats = Scoring.stats(latencies, attempts),
            lastError = lastError,
            checkedAtMillis = System.currentTimeMillis(),
        )
    }

    private data class Outcome(val wsOk: Boolean, val latencyMs: Long?, val error: String?)

    private suspend fun attemptOnce(config: ProxyConfig, ip: String): Outcome {
        if (!config.isWebSocket) return Outcome(false, null, "transport is not ws")
        if (config.security == "reality") {
            return Outcome(false, null, "reality security is not testable here")
        }
        val scheme = if (config.isTls) "https" else "http"
        val urlHost = if (config.isTls) config.effectiveSni else config.effectiveHost
        val cleanPath = stripEarlyData(config.path)
        val url = "$scheme://$urlHost:${config.port}$cleanPath".toHttpUrlOrNull()
            ?: return Outcome(false, null, "bad url")
        val client = OkHttpClient.Builder()
            .dns(forcedDns(ip))
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
        val requestBuilder = Request.Builder().url(url)
            .header("User-Agent", "CloudFrontScanner/1.0")
        if (config.effectiveHost != urlHost) {
            requestBuilder.header("Host", config.effectiveHost)
        }
        val done = CompletableDeferred<Outcome>()
        val startedAt = System.nanoTime() / 1_000_000
        var wsOpened = false
        val received = StringBuilder()
        var vlessHeaderStripped = config.protocol != "vless"
        var pending = ByteArray(0)

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                wsOpened = true
                val payload = runCatching { tunnelPayload(config) }.getOrNull()
                if (payload == null) {
                    done.complete(Outcome(true, null, "bad credential"))
                    webSocket.close(1000, null)
                    return
                }
                webSocket.send(payload.toByteString())
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                var data = pending + bytes.toByteArray()
                if (!vlessHeaderStripped) {
                    if (data.size < 2) { pending = data; return }
                    val addonLength = data[1].toInt() and 0xff
                    if (data.size < 2 + addonLength) { pending = data; return }
                    data = data.copyOfRange(2 + addonLength, data.size)
                    vlessHeaderStripped = true
                }
                pending = ByteArray(0)
                received.append(String(data, Charsets.ISO_8859_1))
                val status = parseHttpStatus(received.toString())
                if (status != null) {
                    val latency = System.nanoTime() / 1_000_000 - startedAt
                    if (status == 204 || status == 200) {
                        done.complete(Outcome(true, latency, null))
                    } else {
                        done.complete(Outcome(true, null, "tunnel HTTP $status"))
                    }
                    webSocket.close(1000, null)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                received.append(text)
                val status = parseHttpStatus(received.toString())
                if (status != null && (status == 204 || status == 200)) {
                    val latency = System.nanoTime() / 1_000_000 - startedAt
                    done.complete(Outcome(true, latency, null))
                    webSocket.close(1000, null)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val detail = response?.let { "HTTP ${it.code}" }
                    ?: (t.message ?: t.javaClass.simpleName)
                done.complete(Outcome(wsOpened, null, detail))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!done.isCompleted) {
                    done.complete(Outcome(wsOpened, null, "closed $code"))
                }
            }
        }
        val webSocket = client.newWebSocket(requestBuilder.build(), listener)
        val outcome = withTimeoutOrNull(12_000) { done.await() }
            ?: Outcome(wsOpened, null, "timeout")
        webSocket.cancel()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        return outcome
    }

    private fun stripEarlyData(path: String): String {
        val normalized = if (path.startsWith("/")) path else "/$path"
        val q = normalized.indexOf('?')
        if (q < 0) return normalized
        val base = normalized.substring(0, q)
        val kept = normalized.substring(q + 1).split('&')
            .filter { it.isNotEmpty() && !it.startsWith("ed=") }
        return if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
    }

    private fun parseHttpStatus(text: String): Int? {
        val match = Regex("""HTTP/1\.[01] (\d{3})""").find(text) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    private fun httpRequest(): ByteArray =
        ("GET $TARGET_PATH HTTP/1.1\r\nHost: $TARGET_HOST\r\n" +
            "User-Agent: CloudFrontScanner/1.0\r\nConnection: close\r\n\r\n")
            .toByteArray(Charsets.US_ASCII)

    private fun tunnelPayload(config: ProxyConfig): ByteArray? {
        val hostBytes = TARGET_HOST.toByteArray(Charsets.US_ASCII)
        return when (config.protocol) {
            "vless" -> {
                val uuid = try { UUID.fromString(config.credential) } catch (_: Exception) {
                    return null
                }
                val out = mutableListOf<Byte>()
                out.add(0) // version
                val msb = uuid.mostSignificantBits
                val lsb = uuid.leastSignificantBits
                for (i in 7 downTo 0) out.add((msb shr (i * 8)).toByte())
                for (i in 7 downTo 0) out.add((lsb shr (i * 8)).toByte())
                out.add(0) // addon length
                out.add(1) // command: TCP
                out.add((TARGET_PORT shr 8).toByte())
                out.add(TARGET_PORT.toByte())
                out.add(2) // address type: domain
                out.add(hostBytes.size.toByte())
                hostBytes.forEach { out.add(it) }
                out.toByteArray() + httpRequest()
            }
            "trojan" -> {
                val hash = MessageDigest.getInstance("SHA-224")
                    .digest(config.credential.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                val head = hash.toByteArray(Charsets.US_ASCII) + "\r\n".toByteArray()
                val addr = byteArrayOf(1, 3, hostBytes.size.toByte()) + hostBytes +
                    byteArrayOf((TARGET_PORT shr 8).toByte(), TARGET_PORT.toByte())
                head + addr + "\r\n".toByteArray() + httpRequest()
            }
            else -> null
        }
    }
}
