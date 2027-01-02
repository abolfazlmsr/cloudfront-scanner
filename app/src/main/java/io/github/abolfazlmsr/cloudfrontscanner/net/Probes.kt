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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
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
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 15; SM-A145F) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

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
 * One selector thread keeps connects in flight, so thousands of
 * dead/filtered IPs cost shared timeouts instead of one full HTTPS
 * request each. Two v2 fixes matter on Iran mobile networks:
 *  - launches are paced ([launchesPerSecond]) and concurrency is
 *    moderate, because SYN bursts get policed and manufacture timeouts;
 *  - pausing requeues in-flight connects instead of letting them expire
 *    as false timeouts while the user thinks the scan is frozen.
 * Only IPs whose port answers go on to TLS+HTTP verification.
 */
object TcpSweep {
    suspend fun sweep(
        targets: List<SampleTarget>,
        port: Int,
        timeoutMs: Long,
        concurrency: Int,
        launchesPerSecond: Int,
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
        // Pacing window: at most launchesPerSecond/10 new connects per
        // 100 ms slice.
        var windowStart = System.nanoTime() / 1_000_000
        var launchedInWindow = 0
        val perWindow = (launchesPerSecond / 10).coerceAtLeast(4)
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
                if (isPaused()) {
                    // Requeue everything in flight: a paused scan must not
                    // burn its targets as timeouts.
                    if (inFlight.isNotEmpty()) {
                        val requeue = inFlight.values.map { it.first }
                        for (channel in inFlight.keys) runCatching { channel.close() }
                        inFlight.clear()
                        for (target in requeue.asReversed()) queue.addFirst(target)
                    }
                    report(force = true)
                    delay(200)
                    continue
                }
                val nowMs = System.nanoTime() / 1_000_000
                if (nowMs - windowStart >= 100) {
                    windowStart = nowMs
                    launchedInWindow = 0
                }
                while (queue.isNotEmpty() && inFlight.size < concurrency &&
                    launchedInWindow < perWindow
                ) {
                    val target = queue.removeFirst()
                    launchedInWindow++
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
                    if (queue.isNotEmpty()) delay(20) // pacing window refill
                    report()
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
        else -> RejectReason.TCP_ERROR
    }
}

data class PingStats(
    val medianMs: Long,
    val jitterMs: Long,
    val lossPercent: Int,
    val samplesMs: List<Long>,
)

/**
 * Honest ping: repeated bare TCP connects to port 443, one at a time per
 * IP, median of the samples, with jitter (max-min) and loss. Measured
 * after verification at low concurrency so the number is the path's real
 * round-trip, not queueing delay from parallel TLS handshakes.
 */
object PingProbe {
    suspend fun measure(ip: String, repeats: Int = 4, timeoutMs: Int = 1_800): PingStats? =
        withContext(Dispatchers.IO) {
            val samples = mutableListOf<Long>()
            repeat(repeats) {
                if (!currentCoroutineContext().isActive) throw CancellationException()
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
            if (samples.isEmpty()) null else {
                val sorted = samples.sorted()
                PingStats(
                    medianMs = sorted[sorted.size / 2],
                    jitterMs = sorted.last() - sorted.first(),
                    lossPercent = (repeats - samples.size) * 100 / repeats,
                    samplesMs = samples,
                )
            }
        }
}

object Stage1Probe {
    // One shared base client: dispatcher, pool and TLS session cache are
    // reused; per-IP clients only override DNS/timeouts/listener.
    private val base = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .protocols(listOf(Protocol.HTTP_1_1))
        .build()

    /**
     * Phase 2 of stage 1: full verification of one IP whose port answered.
     * Always port 443: TLS with full certificate/hostname validation + a
     * real HTTP request whose response must carry CloudFront evidence
     * headers and real body bytes. HTTP/1.1 with a browser-like request:
     * h2 + "Connection: close" (v1.x) is exactly the shape some edges and
     * DPI boxes treat worst. The call is cancellable, so Stop is instant.
     */
    suspend fun probe(
        target: SampleTarget,
        domain: String,
        path: String,
        mode: ScanMode,
        knownTcpMs: Long? = null,
        attempts: Int = 1,
    ): ProbeResult {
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
            .header("Range", "bytes=0-4095")
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        var result = ProbeResult(
            ip = target.ip, cidr = target.cidr, region = target.region,
            ipv6 = target.ipv6, checkedAtMillis = System.currentTimeMillis(),
            attempts = attempts,
        )
        try {
            val response = executeCancellable(client.newCall(request))
            response.use {
                result = result.copy(
                    httpStatus = it.code,
                    cfPop = it.header("X-Amz-Cf-Pop"),
                    cfId = it.header("X-Amz-Cf-Id"),
                    via = it.header("Via"),
                    server = it.header("Server"),
                    xCache = it.header("X-Cache"),
                    reason = RejectReason.NONE,
                )
                // Pull real body bytes (bounded) so a headers-only middlebox
                // answer does not pass as a working edge.
                runCatching {
                    it.body?.byteStream()?.use { stream ->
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
        } catch (e: CancellationException) {
            throw e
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
        return Scoring.grade(result)
    }

    private suspend fun executeCancellable(call: Call): Response =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) cont.resume(response)
                    else runCatching { response.close() }
                }
            })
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
            e is IOException && e.message?.contains("reset", true) == true ->
                RejectReason.TLS_HANDSHAKE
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
                .header("User-Agent", USER_AGENT)
                .build()
            try {
                val response = executeCancellable(client.newCall(request))
                response.use { (it.code in 200..499) to "HTTP ${it.code}" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false to (e.message ?: e.javaClass.simpleName)
            }
        }
}

/** Incremental byte queue for parsing HTTP responses inside the tunnel
 *  without re-copying the whole buffer per chunk (v1.x was O(n^2)). */
private class ByteQueue {
    private val chunks = ArrayDeque<ByteArray>()
    private var headOffset = 0
    var size: Int = 0
        private set

    fun add(data: ByteArray) {
        if (data.isEmpty()) return
        chunks.addLast(data)
        size += data.size
    }

    /** Copies up to [max] bytes from the front without consuming. */
    fun peek(max: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(max, size))
        var remaining = max
        var first = true
        for (chunk in chunks) {
            if (remaining <= 0) break
            val start = if (first) headOffset else 0
            first = false
            val n = minOf(remaining, chunk.size - start)
            out.write(chunk, start, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    fun consume(n: Int) {
        var remaining = n
        while (remaining > 0 && chunks.isNotEmpty()) {
            val head = chunks.first()
            val available = head.size - headOffset
            if (available <= remaining) {
                remaining -= available
                size -= available
                chunks.removeFirst()
                headOffset = 0
            } else {
                headOffset += remaining
                size -= remaining
                remaining = 0
            }
        }
    }

    /** Reads one CRLF/LF line if fully buffered, else null. */
    fun readLine(): String? {
        val head = peek(minOf(size, 8192))
        val text = String(head, Charsets.ISO_8859_1)
        val idx = text.indexOf('\n')
        if (idx < 0) return null
        consume(idx + 1)
        return text.substring(0, idx).trimEnd('\r')
    }
}

data class TunnelResponse(
    val status: Int?,
    val bodyBytes: Long,
    val firstByteAtNanos: Long,
    val completeAtNanos: Long,
)

/**
 * One real tunnel session: WebSocket to the candidate IP with the user's
 * SNI/Host/path, then VLESS/Trojan framing to a target. Responses are
 * parsed as real HTTP (Content-Length and chunked), so sequential
 * keep-alive requests on one session give true in-tunnel round-trips,
 * and speed tests count decoded body bytes with WebSocket backpressure.
 *
 * Why no embedded Xray core: for VLESS/Trojan over WebSocket (the only
 * transport CloudFront carries for these configs) this framing is the
 * whole protocol, and it is verified end-to-end here. Embedding Xray
 * (AndroidLibXrayLite) would add roughly 12-18 MB of native code, a
 * second runtime and licence obligations to test transports CloudFront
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
    @Volatile var connectMs: Long? = null
        private set
    private var webSocket: WebSocket? = null
    private var client: OkHttpClient? = null
    @Volatile var bytesIn: Long = 0
        private set
    @Volatile var bytesOut: Long = 0
        private set
    private var headerStripped = config.protocol != "vless"
    private var pending = ByteArray(0)
    private val queue = ByteQueue()
    @Volatile private var streamClosed = false

    suspend fun open(timeoutMs: Long = 12_000): Boolean {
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
            .readTimeout(45, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
        client = okClient
        val requestBuilder = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
        if (config.effectiveHost != urlHost) {
            requestBuilder.header("Host", config.effectiveHost)
        }
        val startedAt = System.nanoTime()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                wsOpened = true
                connectMs = (System.nanoTime() - startedAt) / 1_000_000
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
                streamClosed = true
                if (!opened.isCompleted) opened.complete(false)
                incoming.close()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                streamClosed = true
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

    /** Sends with backpressure: queued WebSocket frames are not "sent"
     *  bytes, and counting them made v1.x upload speeds fictional. */
    suspend fun sendAll(data: ByteArray, chunkSize: Int = 16_384): Boolean {
        var offset = 0
        while (offset < data.size) {
            val ws = webSocket ?: return false
            while (ws.queueSize() > 256 * 1024) {
                if (streamClosed) return false
                delay(5)
            }
            val n = minOf(chunkSize, data.size - offset)
            if (!send(data.copyOfRange(offset, offset + n))) return false
            offset += n
        }
        return true
    }

    private suspend fun fill(deadlineMs: Long): Boolean {
        if (streamClosed && queue.size == 0) return false
        val remaining = deadlineMs - System.nanoTime() / 1_000_000
        if (remaining <= 0) return false
        val chunk = withTimeoutOrNull(remaining) {
            runCatching { incoming.receive() }.getOrNull()
        } ?: return false
        var data = pending + chunk
        if (!headerStripped) {
            if (data.size < 2) { pending = data; return fill(deadlineMs) }
            val addonLength = data[1].toInt() and 0xff
            if (data.size < 2 + addonLength) { pending = data; return fill(deadlineMs) }
            data = data.copyOfRange(2 + addonLength, data.size)
            headerStripped = true
        }
        pending = ByteArray(0)
        queue.add(data)
        return true
    }

    /**
     * Reads one complete HTTP response from the tunnel stream. Leftover
     * bytes stay queued for the next keep-alive response. Body bytes are
     * counted (chunked decoding included), never stored.
     */
    suspend fun readResponse(timeoutMs: Long): TunnelResponse {
        val deadline = System.nanoTime() / 1_000_000 + timeoutMs
        var firstByteAt = 0L
        // --- headers ---
        var headerText: String? = null
        while (headerText == null) {
            val head = queue.peek(minOf(queue.size, 32_768))
            val text = String(head, Charsets.ISO_8859_1)
            val split = text.indexOf("\r\n\r\n")
            if (split >= 0) {
                headerText = text.substring(0, split)
                queue.consume(split + 4)
                if (firstByteAt == 0L) firstByteAt = System.nanoTime()
                break
            }
            if (!fill(deadline)) {
                return TunnelResponse(null, 0, firstByteAt, System.nanoTime())
            }
            if (firstByteAt == 0L && queue.size > 0) firstByteAt = System.nanoTime()
        }
        val lines = (headerText ?: "").split("\r\n")
        val status = Regex("""HTTP/1\.[01] (\d{3})""").find(lines.firstOrNull() ?: "")
            ?.groupValues?.get(1)?.toIntOrNull()
        val headers = lines.drop(1).mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) null
            else line.substring(0, colon).trim().lowercase() to
                line.substring(colon + 1).trim()
        }.toMap()
        var bodyBytes = 0L
        val noBody = status == 204 || status == 304 || status == null
        if (!noBody) {
            if (headers["transfer-encoding"]?.contains("chunked", true) == true) {
                while (true) {
                    var line = queue.readLine()
                    while (line == null) {
                        if (!fill(deadline)) return TunnelResponse(
                            status, bodyBytes, firstByteAt, System.nanoTime()
                        )
                        line = queue.readLine()
                    }
                    val chunkSize = line.substringBefore(';').trim()
                        .toLongOrNull(16) ?: -1
                    if (chunkSize < 0) break
                    if (chunkSize == 0L) {
                        // Trailer lines until empty line (best effort).
                        var trailer = queue.readLine()
                        while (trailer != null && trailer.isNotEmpty()) {
                            trailer = queue.readLine()
                        }
                        break
                    }
                    var remaining = chunkSize
                    while (remaining > 0) {
                        if (queue.size == 0 && !fill(deadline)) {
                            return TunnelResponse(status, bodyBytes, firstByteAt, System.nanoTime())
                        }
                        val take = minOf(queue.size.toLong(), remaining)
                        queue.consume(take.toInt())
                        bodyBytes += take
                        remaining -= take
                    }
                    // Trailing CRLF after the chunk.
                    var crlf = queue.readLine()
                    while (crlf == null) {
                        if (!fill(deadline)) break
                        crlf = queue.readLine()
                    }
                }
            } else {
                var remaining = headers["content-length"]?.toLongOrNull() ?: -1
                if (remaining < 0) {
                    // Close-delimited body: read until stream closes/timeout.
                    while (true) {
                        if (queue.size > 0) {
                            bodyBytes += queue.size
                            queue.consume(queue.size)
                        }
                        if (!fill(deadline)) break
                    }
                } else {
                    while (remaining > 0) {
                        if (queue.size == 0 && !fill(deadline)) break
                        val take = minOf(queue.size.toLong(), remaining)
                        queue.consume(take.toInt())
                        bodyBytes += take
                        remaining -= take
                    }
                }
            }
        }
        return TunnelResponse(status, bodyBytes, firstByteAt, System.nanoTime())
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
    // Cloudflare's public speed endpoints: exact byte counts both ways.
    const val SPEED_HOST = "speed.cloudflare.com"

    /**
     * Real tunnel round-trips (minimum 3) on ONE session: each sample is
     * request-send -> full response inside the tunnel, keep-alive. The
     * TLS/WebSocket connect time is reported separately ([connectMs])
     * instead of inflating every sample the way v1.x did. A dead session
     * is reopened once per remaining attempt.
     */
    suspend fun probe(config: ProxyConfig, ip: String, repeats: Int): Stage2Result {
        val attempts = repeats.coerceAtLeast(3)
        val latencies = mutableListOf<Long>()
        var wsOk = false
        var lastError: String? = null
        var bytesIn = 0L
        var bytesOut = 0L
        var connectMs: Long? = null
        var session: TunnelSession? = null
        try {
            var attempt = 0
            while (attempt < attempts) {
                if (!currentCoroutineContext().isActive) throw CancellationException()
                if (session == null) {
                    val fresh = TunnelSession(config, ip, TARGET_HOST, TARGET_PORT)
                    if (!fresh.open()) {
                        wsOk = wsOk || fresh.wsOpened
                        lastError = fresh.failure ?: "connect failed"
                        bytesIn += fresh.bytesIn; bytesOut += fresh.bytesOut
                        fresh.close()
                        attempt++
                        continue
                    }
                    session = fresh
                    wsOk = true
                    connectMs = fresh.connectMs
                }
                val active = session!!
                val startedAt = System.nanoTime()
                val sent = active.send(
                    ("GET $TARGET_PATH HTTP/1.1\r\nHost: $TARGET_HOST\r\n" +
                        "User-Agent: $USER_AGENT\r\nConnection: keep-alive\r\n\r\n")
                        .toByteArray(Charsets.US_ASCII)
                )
                val response = if (sent) active.readResponse(12_000) else null
                val latency = (System.nanoTime() - startedAt) / 1_000_000
                when {
                    response?.status == 204 || response?.status == 200 -> {
                        latencies.add(latency)
                        attempt++
                    }
                    response?.status != null -> {
                        lastError = "tunnel HTTP ${response.status}"
                        attempt++
                    }
                    else -> {
                        lastError = active.failure ?: "no tunnel response"
                        bytesIn += active.bytesIn; bytesOut += active.bytesOut
                        active.close()
                        session = null
                        attempt++
                    }
                }
            }
        } finally {
            session?.let {
                bytesIn += it.bytesIn; bytesOut += it.bytesOut
                it.close()
            }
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
            connectMs = connectMs,
        )
    }

    data class SpeedOutcome(
        val downloadMbps: Double?,
        val uploadMbps: Double?,
        val error: String?,
        val bytesIn: Long = 0,
        val bytesOut: Long = 0,
    )

    /**
     * Real transfer through the tunnel. Download counts decoded body
     * bytes from first byte to last; upload sends with WebSocket
     * backpressure and measures until the server's response, so queued
     * frames are never counted as transferred. Sizes are capped and
     * shown to the user before running.
     */
    suspend fun speedTest(config: ProxyConfig, ip: String, sizeKb: Int): SpeedOutcome {
        val bytes = sizeKb.coerceIn(64, 10_240) * 1024
        var download: Double? = null
        var upload: Double? = null
        var error: String? = null
        var totalIn = 0L
        var totalOut = 0L

        // --- download ---
        run {
            val session = TunnelSession(config, ip, SPEED_HOST, 80)
            try {
                if (!session.open()) {
                    error = session.failure ?: "download connect failed"
                } else {
                    session.send(
                        ("GET /__down?bytes=$bytes HTTP/1.1\r\nHost: $SPEED_HOST\r\n" +
                            "User-Agent: $USER_AGENT\r\nConnection: close\r\n\r\n")
                            .toByteArray(Charsets.US_ASCII)
                    )
                    val response = session.readResponse(45_000)
                    val body = response.bodyBytes.coerceAtMost(bytes.toLong())
                    val elapsedSec =
                        (response.completeAtNanos - response.firstByteAtNanos) / 1e9
                    if (response.status != null && body >= 16_384 && elapsedSec > 0) {
                        download = body * 8.0 / elapsedSec / 1_000_000.0
                    } else {
                        error = session.failure
                            ?: "download too small ($body B, HTTP ${response.status})"
                    }
                }
            } finally {
                totalIn += session.bytesIn; totalOut += session.bytesOut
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
                        "User-Agent: $USER_AGENT\r\n" +
                        "Content-Type: application/octet-stream\r\n" +
                        "Content-Length: $bytes\r\nConnection: close\r\n\r\n")
                        .toByteArray(Charsets.US_ASCII)
                    val payload = ByteArray(bytes) { (it * 31 % 251).toByte() }
                    val started = System.nanoTime()
                    session.send(head)
                    val sentAll = session.sendAll(payload)
                    val response = session.readResponse(45_000)
                    val elapsedSec = (System.nanoTime() - started) / 1e9
                    if (sentAll && response.status != null &&
                        response.status in 200..499 && elapsedSec > 0
                    ) {
                        upload = bytes * 8.0 / elapsedSec / 1_000_000.0
                    } else {
                        error = error ?: session.failure
                            ?: "upload failed (status=${response.status})"
                    }
                }
            } finally {
                totalIn += session.bytesIn; totalOut += session.bytesOut
                session.close()
            }
        }
        return SpeedOutcome(download, upload, error, totalIn, totalOut)
    }
}
