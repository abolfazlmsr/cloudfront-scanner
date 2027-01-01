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
    /** Parallel TCP connects in the sweep phase. */
    val tcpConcurrency: Int,
    /** Parallel full TLS+HTTP verifications. Kept low on purpose:
     *  dozens of parallel TLS handshakes on a phone radio inflate every
     *  measured latency and make all results look equally bad. */
    val verifyConcurrency: Int,
    val perRangeCap: Int,
    val tcpTimeoutMs: Long,
    val tlsTimeoutMs: Long,
    val httpTimeoutMs: Long,
    val overallTimeoutMs: Long,
    /** Extra sweep passes over TCP timeouts (false-negative guard). */
    val tcpRetries: Int,
    /** Targets processed per chunk: sweep -> verify -> ping, then the
     *  next chunk. Progress is one monotonic counter over the fixed
     *  total; results stream in from the first chunk. */
    val chunkSize: Int,
) {
    CALM(500, 64, 6, 4, 2_500, 3_500, 4_000, 9_000, 1, 125),
    MEDIUM(2_000, 128, 8, 8, 1_400, 3_000, 3_500, 8_000, 1, 250),
    FAST(6_000, 256, 12, 16, 900, 2_500, 3_000, 6_500, 0, 500),
    DEEP(20_000, 192, 10, 64, 2_000, 4_000, 5_000, 12_000, 2, 500),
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
    /** Every successful round-trip, so the user sees real samples. */
    val samplesMs: List<Long> = emptyList(),
) {
    /** Only a real tunnel round-trip counts as proven. */
    val proven: Boolean get() = tunnelOk && stats.successes > 0
}

/** Human quality bucket shown instead of a bare A/B/C letter. */
enum class Quality { EXCELLENT, GOOD, USABLE, WEAK, REJECTED }

fun ProbeResult.quality(): Quality = when {
    grade == Grade.REJECTED -> Quality.REJECTED
    grade == Grade.A && score >= 88 -> Quality.EXCELLENT
    score >= 72 -> Quality.GOOD
    score >= 50 -> Quality.USABLE
    else -> Quality.WEAK
}
