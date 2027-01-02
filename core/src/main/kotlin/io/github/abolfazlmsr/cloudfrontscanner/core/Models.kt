package io.github.abolfazlmsr.cloudfrontscanner.core

/** One CloudFront prefix exactly as published by AWS (service=CLOUDFRONT only). */
data class IpRange(
    val cidr: String,
    val region: String,
    val networkBorderGroup: String,
    val ipv6: Boolean,
) {
    val isGlobal: Boolean get() = region == "GLOBAL"
    val id: String get() = cidr
}

data class RangesSnapshot(
    val syncToken: String,
    val createDate: String,
    val ranges: List<IpRange>,
    val etag: String? = null,
    val fetchedAtMillis: Long = 0L,
) {
    val ipv4Count: Int get() = ranges.count { !it.ipv6 }
    val ipv6Count: Int get() = ranges.count { it.ipv6 }
}

enum class Grade { A, B, C, REJECTED }
enum class RejectReason {
    NONE, TCP_TIMEOUT, TCP_REFUSED, TCP_ERROR, TLS_HANDSHAKE, TLS_CERTIFICATE,
    TLS_HOSTNAME, HTTP_TIMEOUT, HTTP_ERROR, NOT_CLOUDFRONT, HTTP_STATUS,
    REDIRECT, CANCELLED, UNKNOWN
}

/**
 * Result of one stage-1 probe. Latency fields are milliseconds and are kept
 * separate from any throughput notion on purpose.
 */
data class ProbeResult(
    val ip: String,
    val cidr: String,
    val region: String,
    val ipv6: Boolean,
    val tcpMs: Long? = null,
    val tlsMs: Long? = null,
    val ttfbMs: Long? = null,
    val totalMs: Long? = null,
    val httpStatus: Int? = null,
    val cfPop: String? = null,
    val cfId: String? = null,
    val via: String? = null,
    val server: String? = null,
    val xCache: String? = null,
    val alpn: String? = null,
    val tlsVersion: String? = null,
    val grade: Grade = Grade.REJECTED,
    val reason: RejectReason = RejectReason.UNKNOWN,
    val score: Int = 0,
    val attempts: Int = 1,
    val checkedAtMillis: Long = 0L,
    val port: Int = 443,
    /** Honest ping: median of repeated bare TCP connects at low
     *  concurrency, measured after verification. This is the number
     *  shown to the user; totalMs (TCP+TLS+TTFB under load) is not. */
    val pingMs: Long? = null,
    /** Spread of the ping samples (max-min), and failed-sample percent. */
    val pingJitterMs: Long? = null,
    val pingLossPercent: Int = 0,
    /** True when found by neighbour expansion around a verified hit. */
    val neighbor: Boolean = false,
) {
    /** A stage-2 candidate is not a "clean" IP; only stage 2 can prove that. */
    val isCandidate: Boolean get() = grade != Grade.REJECTED
}

/**
 * Stage-1 profiles. The scan is two-phase: a very fast non-blocking TCP
 * sweep (hundreds of sockets in flight from one selector thread) and then
 * a full TLS+HTTP verification only for the IPs whose port answered.
 * That is why "fast" is actually fast: dead/filtered IPs cost one short
 * TCP timeout shared by hundreds of parallel probes, not a full HTTPS
 * request each. Timeout retries protect against false negatives.
 */
enum class ScanMode(
    val totalBudget: Int,
    /** Parallel TCP connects in the sweep phase. Kept moderate on
     *  purpose: Iran mobile networks police SYN bursts, and hundreds of
     *  simultaneous connects manufacture timeouts that look like dead
     *  IPs (the v1.x "doesn't scan properly" failure). */
    val tcpConcurrency: Int,
    /** New connects launched per second (pacing). Spreading launches
     *  keeps the carrier NAT / DPI from dropping SYNs in bursts. */
    val launchesPerSecond: Int,
    /** Parallel full TLS+HTTP verifications. Low on purpose: dozens of
     *  parallel TLS handshakes on a phone radio inflate every measured
     *  latency and make all results look equally bad. */
    val verifyConcurrency: Int,
    val perRangeCap: Int,
    val tcpTimeoutMs: Long,
    val tlsTimeoutMs: Long,
    val httpTimeoutMs: Long,
    val overallTimeoutMs: Long,
    /** Extra sweep passes over TCP timeouts (false-negative guard). */
    val tcpRetries: Int,
    /** One low-concurrency retry for TLS/HTTP failures before an open
     *  IP is rejected: a DPI reset is not proof the IP is dead. */
    val verifyRetries: Int,
    /** Targets processed per chunk: sweep -> verify -> ping, then the
     *  next chunk. Progress is one monotonic resolved counter over the
     *  fixed total; results stream in from the first chunk. */
    val chunkSize: Int,
) {
    CALM(500, 32, 90, 4, 6, 2_600, 3_500, 4_000, 9_500, 1, 1, 125),
    MEDIUM(2_000, 64, 220, 6, 10, 1_700, 3_000, 3_500, 8_500, 1, 1, 250),
    FAST(6_000, 128, 520, 10, 20, 1_100, 2_500, 3_000, 7_000, 0, 0, 500),
    DEEP(20_000, 96, 320, 8, 80, 2_200, 4_000, 5_000, 12_000, 2, 1, 500),
}

data class Stage2Stats(
    val attempts: Int,
    val successes: Int,
    val medianMs: Long?,
    val jitterMs: Long?,
    val lossPercent: Int,
) {
    val successRatePercent: Int
        get() = if (attempts == 0) 0 else (successes * 100 / attempts)
}

data class Stage2Result(
    val ip: String,
    val wsUpgradeOk: Boolean,
    val tunnelOk: Boolean,
    val stats: Stage2Stats,
    val lastError: String? = null,
    val checkedAtMillis: Long = 0L,
    /** Real download throughput through the tunnel, Mbit/s. */
    val downloadMbps: Double? = null,
    /** Real upload throughput through the tunnel, Mbit/s. */
    val uploadMbps: Double? = null,
    val speedError: String? = null,
    /** Real bytes that travelled through the tunnel during the test. */
    val bytesIn: Long = 0,
    val bytesOut: Long = 0,
    /** Every successful in-tunnel round-trip (request -> response on one
     *  session), so the user sees real samples. The TLS/WebSocket
     *  handshake is NOT folded into these; see [connectMs]. */
    val samplesMs: List<Long> = emptyList(),
    /** Time to open the TLS+WebSocket session to this IP, separate from
     *  the tunnel round-trips above. */
    val connectMs: Long? = null,
) {
    /** Only a real tunnel round-trip counts as proven. */
    val proven: Boolean get() = tunnelOk && stats.successes > 0
}

/** Human quality bucket shown instead of a bare A/B/C letter. */
enum class Quality { EXCELLENT, GOOD, USABLE, WEAK, REJECTED }

fun ProbeResult.quality(): Quality = when {
    grade == Grade.REJECTED -> Quality.REJECTED
    // A 403/404 answer (grade C) is only ever a candidate for the real
    // config test; it must never read as "good" on ping alone.
    grade == Grade.C -> if (score >= 45) Quality.USABLE else Quality.WEAK
    grade == Grade.B -> if (score >= 65) Quality.GOOD else Quality.USABLE
    score >= 88 -> Quality.EXCELLENT
    score >= 72 -> Quality.GOOD
    score >= 50 -> Quality.USABLE
    else -> Quality.WEAK
}
