package io.github.abolfazlmsr.cloudfrontscanner.net

import io.github.abolfazlmsr.cloudfrontscanner.core.ProbeResult
import io.github.abolfazlmsr.cloudfrontscanner.core.ProxyConfig
import io.github.abolfazlmsr.cloudfrontscanner.core.RejectReason
import io.github.abolfazlmsr.cloudfrontscanner.core.SampleTarget
import io.github.abolfazlmsr.cloudfrontscanner.core.ScanMode
import io.github.abolfazlmsr.cloudfrontscanner.core.Scoring
import io.github.abolfazlmsr.cloudfrontscanner.core.Stage2Result
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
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
    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: java.net.Proxy) {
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

data class SweepOutcome(
    val target: SampleTarget,
    val open: Boolean,
    val tcpMs: Long?,
    val reason: RejectReason,
)

/**
 * Phase 1 of stage 1: a non-blocking TCP connect sweep.
 *
 * One selector thread keeps hundreds of connects in flight, so thousands
 * of dead/filtered IPs cost a handful of shared timeouts instead of one
 * full HTTPS request each (the old design, and why "fast" felt slow).
 * Only IPs whose port actually answers go on to TLS+HTTP verification,
 * so speed never turns into false positives. Timeout retries in the
 * caller guard against false negatives from a single dropped SYN.
 */
object TcpSweep {
    suspend fun sweep(
        targets: List<SampleTarget>,
        port: Int,
        timeoutMs: Long,
        concurrency: Int,
        isPaused: () -> Boolean,
        onProgress: (done: Int, open: Int) -> Unit,
    ): List<SweepOutcome> = withContext(Dispatchers.IO) {
        val outcomes = ArrayList<SweepOutcome>(targets.size)
        if (targets.isEmpty()) return@withContext outcomes
        val selector = Selector.open()
        val queue = ArrayDeque(targets)
        val inFlight = HashMap<SocketChannel, Pair<SampleTarget, Long>>()
        var done = 0
        var open = 0
        var lastReport = 0L
        fun report(force: Boolean = false) {
            val now = System.nanoTime() / 1_000_000
            if (force || now - lastReport >= 120) {
                lastReport = now
                onProgress(done, open)
            }
        }
        try {
            while (done < targets.size) {
                if (!currentCoroutineContext().isActive) throw CancellationException()
                while (isPaused()) {
                    if (!currentCoroutineContext().isActive) throw CancellationException()
                    delay(200)
                }
                // Fill the in-flight window.
                while (queue.isNotEmpty() && inFlight.size < concurrency) {
                    val target = queue.removeFirst()
                    val channel = SocketChannel.open()
                    try {
                        channel.configureBlocking(false)
                        val address = InetSocketAddress(InetAddress.getByName(target.ip), port)
                        val started = System.nanoTime() / 1_000_000
                        if (channel.connect(address)) {
                            outcomes.add(SweepOutcome(target, true, 1, RejectReason.NONE))
                            done++; open++; channel.close()
                        } else {
                            channel.register(selector, SelectionKey.OP_CONNECT)
                            inFlight[channel] = target to started
                        }
                    } catch (e: Exception) {
                        runCatching { channel.close() }
                        outcomes.add(SweepOutcome(target, false, null, classifyConnect(e)))
                        done++
                    }
                }
                if (inFlight.isEmpty()) {
                    report(force = true)
                    continue
                }
                selector.select(50)
                val iterator = selector.selectedKeys().iterator()
                while (iterator.hasNext()) {
                    val key = iterator.next()
                    iterator.remove()
                    val channel = key.channel() as SocketChannel
                    val entry = inFlight.remove(channel) ?: continue
                    val (target, started) = entry
                    val now = System.nanoTime() / 1_000_000
                    try {
                        if (channel.finishConnect()) {
                            outcomes.add(
                                SweepOutcome(target, true, (now - started).coerceAtLeast(1), RejectReason.NONE)
                            )
                            open++
                        } else {
                            outcomes.add(SweepOutcome(target, false, null, RejectReason.TCP_ERROR))
                        }
                    } catch (e: Exception) {
                        outcomes.add(SweepOutcome(target, false, null, classifyConnect(e)))
                    } finally {
                        runCatching { channel.close() }
                    }
                    done++
                }
                // Expire overdue connects.
                val now = System.nanoTime() / 1_000_000
                val expired = inFlight.entries.filter { now - it.value.second >= timeoutMs }
                for ((channel, entry) in expired) {
                    inFlight.remove(channel)
                    runCatching { channel.close() }
                    outcomes.add(SweepOutcome(entry.first, false, null, RejectReason.TCP_TIMEOUT))
                    done++
                }
                report()
            }
        } finally {
            for (channel in inFlight.keys) runCatching { channel.close() }
            runCatching { selector.close() }
        }
        report(force = true)
        outcomes
    }

    private fun classifyConnect(e: Exception): RejectReason = when {
        e is ConnectException && e.message?.contains("refused", true) == true ->
            RejectReason.TCP_REFUSED
        e is ConnectException -> RejectReason.TCP_ERROR
        else -> RejectReason.TCP_ERROR
    }
}


/**
 * Honest ping: repeated bare TCP connects to port 443, one at a time
 * per IP, median of the samples. Measured after verification at low
 * concurrency so the number is the path's real round-trip, not queueing
 * delay from dozens of parallel TLS handshakes (the old totalMs).
 */
object PingProbe {
    suspend fun measure(ip: String, repeats: Int = 3, timeoutMs: Int = 1_500): Long? =
        withContext(Dispatchers.IO) {
            val samples = mutableListOf<Long>()
            repeat(repeats) {
                val started = System.nanoTime()
                val ok = runCatching {
                    java.net.Socket().use { socket ->
                        socket.connect(
                            InetSocketAddress(InetAddress.getByName(ip), 443), timeoutMs
                        )
                    }
                    true
                }.getOrDefault(false)
                if (ok) samples.add((System.nanoTime() - started) / 1_000_000)
            }
            if (samples.isEmpty()) null else samples.sorted()[samples.size / 2]
        }
}

object Stage1Probe {
    private val base = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .build()

    /**
     * Phase 2 of stage 1: full verification of one IP whose port answered.
     * Always port 443: TLS with full certificate/hostname validation +
     * a real HTTP request whose response must carry CloudFront evidence
     * headers. (The old 80/443 port option was removed at the user's
     * request; plain-HTTP results only confused the verdicts.)
     */
    suspend fun probe(
        target: SampleTarget,
        domain: String,
        path: String,
        mode: ScanMode,
        knownTcpMs: Long? = null,
    ): ProbeResult = withContext(Dispatchers.IO) {
        val timings = Timings()
        val client = base.newBuilder()
            .dns(forcedDns(target.ip))
            .eventListener(timings)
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
            .header("User-Agent", "CloudFrontScanner/1.2")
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
            tcpMs = knownTcpMs ?: delta(timings.connectStart, timings.secureStart)
                ?: delta(timings.connectStart, timings.requestEnd),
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

    /** Witness check over normal DNS: is the network / default domain alive?
     *  Uses GET+Range on purpose: the official AWS list endpoint answers
     *  HEAD with 403 (API Gateway origin), which used to look like failure. */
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
                .header("User-Agent", "CloudFrontScanner/1.2")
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

/**
 * One real tunnel session: WebSocket to the candidate IP with the user's
 * SNI/Host/path, then VLESS/Trojan framing to a target. Bytes in/out are
 * the real tunnel stream, so latency, download and upload measurements
 * all travel the exact path the config would use in a client.
 *
 * Why no embedded Xray core: for VLESS/Trojan over WebSocket (the only
 * transport CloudFront carries for these configs) this framing is the
 * whole protocol, and it is verified end-to-end here. Embedding Xray
 * (AndroidLibXrayLite) would add roughly 12–18 MB of native code, a
 * second runtime and LGPL/MPL obligations to test transports CloudFront
 * does not serve (REALITY, gRPC, XHTTP, raw TCP). Non-WS configs are
 * reported as unsupported instead of being faked.
 */
private class TunnelSession(
    private val config: ProxyConfig,
    private val ip: String,
    private val targetHost: String,
    private val targetPort: Int,
) {
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private val opened = CompletableDeferred<Boolean>()
    @Volatile var wsOpened = false
        private set
    @Volatile var failure: String? = null
        private set
    private var webSocket: WebSocket? = null
    private var client: OkHttpClient? = null
    @Volatile var bytesIn: Long = 0
        private set
    @Volatile var bytesOut: Long = 0
        private set
    private var headerStripped = config.protocol != "vless"
    private var pending = ByteArray(0)
    private val buffer = ByteArrayOutputStream()

    suspend fun open(timeoutMs: Long = 10_000): Boolean {
        if (!config.isWebSocket) { failure = "transport is not ws"; return false }
        if (config.security == "reality") {
            failure = "reality security is not testable here"; return false
        }
        val scheme = if (config.isTls) "https" else "http"
        val urlHost = if (config.isTls) config.effectiveSni else config.effectiveHost
        val cleanPath = stripEarlyData(config.path)
        val url = "$scheme://$urlHost:${config.port}$cleanPath".toHttpUrlOrNull()
            ?: run { failure = "bad url"; return false }
        val okClient = OkHttpClient.Builder()
            .dns(forcedDns(ip))
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
        client = okClient
        val requestBuilder = Request.Builder().url(url)
            .header("User-Agent", "CloudFrontScanner/1.2")
        if (config.effectiveHost != urlHost) {
            requestBuilder.header("Host", config.effectiveHost)
        }
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                wsOpened = true
                val header = runCatching { tunnelHeader(config, targetHost, targetPort) }
                    .getOrNull()
                if (header == null) {
                    failure = "bad credential"
                    opened.complete(false)
                    webSocket.close(1000, null)
                    return
                }
                bytesOut += header.size
                webSocket.send(header.toByteString())
                opened.complete(true)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                bytesIn += bytes.size
                incoming.trySend(bytes.toByteArray())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                bytesIn += text.length
                incoming.trySend(text.toByteArray(Charsets.ISO_8859_1))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                failure = response?.let { "HTTP ${it.code}" }
                    ?: (t.message ?: t.javaClass.simpleName)
                if (!opened.isCompleted) opened.complete(false)
                incoming.close()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!opened.isCompleted) opened.complete(false)
                incoming.close()
            }
        }
        webSocket = okClient.newWebSocket(requestBuilder.build(), listener)
        return withTimeoutOrNull(timeoutMs) { opened.await() } ?: run {
            failure = failure ?: "timeout"
            false
        }
    }

    fun send(data: ByteArray): Boolean {
        val sent = webSocket?.send(data.toByteString()) ?: false
        if (sent) bytesOut += data.size
        return sent
    }

    /**
     * Reads tunnel bytes until [stopWhen] accepts the accumulated buffer,
     * [maxBytes] body bytes arrived, the stream closes, or time runs out.
     * Returns everything received (VLESS response header stripped).
     */
    suspend fun readUntil(
        timeoutMs: Long,
        maxBytes: Int = Int.MAX_VALUE,
        stopWhen: (ByteArray) -> Boolean = { false },
    ): ByteArray {
        val deadline = System.nanoTime() / 1_000_000 + timeoutMs
        while (true) {
            val current = buffer.toByteArray()
            if (stopWhen(current) || current.size >= maxBytes) return current
            val remaining = deadline - System.nanoTime() / 1_000_000
            if (remaining <= 0) return current
            val chunk = withTimeoutOrNull(remaining) {
                runCatching { incoming.receive() }.getOrNull()
            } ?: return buffer.toByteArray()
            var data = pending + chunk
            if (!headerStripped) {
                if (data.size < 2) { pending = data; continue }
                val addonLength = data[1].toInt() and 0xff
                if (data.size < 2 + addonLength) { pending = data; continue }
                data = data.copyOfRange(2 + addonLength, data.size)
                headerStripped = true
            }
            pending = ByteArray(0)
            buffer.write(data)
        }
    }

    fun close() {
        runCatching { webSocket?.cancel() }
        runCatching { client?.dispatcher?.executorService?.shutdown() }
        runCatching { client?.connectionPool?.evictAll() }
        incoming.close()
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
}

private fun tunnelHeader(config: ProxyConfig, host: String, port: Int): ByteArray? {
    val hostBytes = host.toByteArray(Charsets.US_ASCII)
    return when (config.protocol) {
        "vless" -> {
            val uuid = try { UUID.fromString(config.credential) } catch (_: Exception) {
                return null
            }
            val out = ByteArrayOutputStream()
            out.write(0) // version
            val msb = uuid.mostSignificantBits
            val lsb = uuid.leastSignificantBits
            for (i in 7 downTo 0) out.write((msb shr (i * 8)).toInt())
            for (i in 7 downTo 0) out.write((lsb shr (i * 8)).toInt())
            out.write(0) // addon length
            out.write(1) // command: TCP
            out.write(port shr 8); out.write(port)
            out.write(2) // address type: domain
            out.write(hostBytes.size)
            out.write(hostBytes)
            out.toByteArray()
        }
        "trojan" -> {
            val hash = MessageDigest.getInstance("SHA-224")
                .digest(config.credential.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            val out = ByteArrayOutputStream()
            out.write(hash.toByteArray(Charsets.US_ASCII))
            out.write("\r\n".toByteArray())
            out.write(1) // CONNECT
            out.write(3) // domain
            out.write(hostBytes.size)
            out.write(hostBytes)
            out.write(port shr 8); out.write(port)
            out.write("\r\n".toByteArray())
            out.toByteArray()
        }
        else -> null
    }
}

object Stage2Probe {
    const val TARGET_HOST = "connectivitycheck.gstatic.com"
    const val TARGET_PATH = "/generate_204"
    private const val TARGET_PORT = 80
    // Cloudflare's public speed endpoints: exact byte counts both ways,
    // verified reachable over plain HTTP through a tunnel target.
    const val SPEED_HOST = "speed.cloudflare.com"

    /** Real tunnel round-trips (minimum 3) with median/jitter/loss. */
    suspend fun probe(config: ProxyConfig, ip: String, repeats: Int): Stage2Result {
        val attempts = repeats.coerceAtLeast(3)
        val latencies = mutableListOf<Long>()
        var wsOk = false
        var lastError: String? = null
        var bytesIn = 0L
        var bytesOut = 0L
        repeat(attempts) {
            val outcome = attemptOnce(config, ip)
            if (outcome.wsOk) wsOk = true
            if (outcome.latencyMs != null) latencies.add(outcome.latencyMs)
            if (outcome.error != null) lastError = outcome.error
            bytesIn += outcome.bytesIn
            bytesOut += outcome.bytesOut
        }
        return Stage2Result(
            ip = ip,
            wsUpgradeOk = wsOk,
            tunnelOk = latencies.isNotEmpty(),
            stats = Scoring.stats(latencies, attempts),
            lastError = lastError,
            checkedAtMillis = System.currentTimeMillis(),
            bytesIn = bytesIn,
            bytesOut = bytesOut,
            samplesMs = latencies.toList(),
        )
    }

    private data class Outcome(
        val wsOk: Boolean, val latencyMs: Long?, val error: String?,
        val bytesIn: Long = 0, val bytesOut: Long = 0,
    )

    private suspend fun attemptOnce(config: ProxyConfig, ip: String): Outcome {
        val session = TunnelSession(config, ip, TARGET_HOST, TARGET_PORT)
        val startedAt = System.nanoTime() / 1_000_000
        try {
            if (!session.open()) return Outcome(
                session.wsOpened, null, session.failure, session.bytesIn, session.bytesOut
            )
            session.send(
                ("GET $TARGET_PATH HTTP/1.1\r\nHost: $TARGET_HOST\r\n" +
                    "User-Agent: CloudFrontScanner/1.2\r\nConnection: close\r\n\r\n")
                    .toByteArray(Charsets.US_ASCII)
            )
            val data = session.readUntil(12_000) { bytes ->
                parseHttpStatus(String(bytes, Charsets.ISO_8859_1)) != null
            }
            val status = parseHttpStatus(String(data, Charsets.ISO_8859_1))
            val latency = System.nanoTime() / 1_000_000 - startedAt
            return when {
                status == 204 || status == 200 ->
                    Outcome(true, latency, null, session.bytesIn, session.bytesOut)
                status != null ->
                    Outcome(true, null, "tunnel HTTP $status", session.bytesIn, session.bytesOut)
                else -> Outcome(
                    true, null, session.failure ?: "no tunnel response",
                    session.bytesIn, session.bytesOut,
                )
            }
        } finally {
            session.close()
        }
    }

    data class SpeedOutcome(
        val downloadMbps: Double?,
        val uploadMbps: Double?,
        val error: String?,
    )

    /**
     * Real transfer through the tunnel: download up to [sizeKb] from a
     * public test file and upload [sizeKb] to a public echo endpoint.
     * Sizes are capped and shown to the user before running; the numbers
     * are measured bytes over measured time, never derived from latency.
     */
    suspend fun speedTest(config: ProxyConfig, ip: String, sizeKb: Int): SpeedOutcome {
        val bytes = sizeKb.coerceIn(64, 10_240) * 1024
        var download: Double? = null
        var upload: Double? = null
        var error: String? = null

        // --- download ---
        run {
            val session = TunnelSession(config, ip, SPEED_HOST, 80)
            try {
                if (!session.open()) {
                    error = session.failure ?: "download connect failed"
                } else {
                    session.send(
                        ("GET /__down?bytes=$bytes HTTP/1.1\r\nHost: $SPEED_HOST\r\n" +
                            "User-Agent: CloudFrontScanner/1.2\r\nConnection: close\r\n\r\n")
                            .toByteArray(Charsets.US_ASCII)
                    )
                    val started = System.nanoTime()
                    val data = session.readUntil(30_000, maxBytes = bytes + 65_536) { buf ->
                        bodyBytes(buf) >= bytes
                    }
                    val elapsedSec = (System.nanoTime() - started) / 1e9
                    val body = bodyBytes(data).coerceAtMost(bytes)
                    if (body >= 16_384 && elapsedSec > 0) {
                        download = body * 8.0 / elapsedSec / 1_000_000.0
                    } else {
                        error = session.failure ?: "download too small ($body B)"
                    }
                }
            } finally {
                session.close()
            }
        }

        // --- upload ---
        run {
            val session = TunnelSession(config, ip, SPEED_HOST, 80)
            try {
                if (!session.open()) {
                    error = error ?: session.failure ?: "upload connect failed"
                } else {
                    val head = ("POST /__up HTTP/1.1\r\nHost: $SPEED_HOST\r\n" +
                        "User-Agent: CloudFrontScanner/1.2\r\n" +
                        "Content-Type: application/octet-stream\r\n" +
                        "Content-Length: $bytes\r\nConnection: close\r\n\r\n")
                        .toByteArray(Charsets.US_ASCII)
                    val payload = ByteArray(16_384) { (it * 31 % 251).toByte() }
                    val started = System.nanoTime()
                    session.send(head)
                    var sent = 0
                    var sendFailed = false
                    while (sent < bytes) {
                        val n = minOf(payload.size, bytes - sent)
                        if (!session.send(if (n == payload.size) payload else payload.copyOf(n))) {
                            sendFailed = true; break
                        }
                        sent += n
                    }
                    val data = session.readUntil(30_000) { buf ->
                        parseHttpStatus(String(buf, Charsets.ISO_8859_1)) != null
                    }
                    val elapsedSec = (System.nanoTime() - started) / 1e9
                    val status = parseHttpStatus(String(data, Charsets.ISO_8859_1))
                    if (!sendFailed && status != null && status in 200..499 && elapsedSec > 0) {
                        upload = sent * 8.0 / elapsedSec / 1_000_000.0
                    } else {
                        error = error ?: session.failure
                            ?: "upload failed (status=$status sent=$sent)"
                    }
                }
            } finally {
                session.close()
            }
        }
        return SpeedOutcome(download, upload, error)
    }

    private fun bodyBytes(data: ByteArray): Int {
        val text = String(data, Charsets.ISO_8859_1)
        val split = text.indexOf("\r\n\r\n")
        return if (split < 0) 0 else data.size - (split + 4)
    }

    private fun parseHttpStatus(text: String): Int? {
        val match = Regex("""HTTP/1\.[01] (\d{3})""").find(text) ?: return null
        return match.groupValues[1].toIntOrNull()
    }
}
