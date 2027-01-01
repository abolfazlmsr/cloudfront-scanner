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
) {
    /** A stage-2 candidate is not a "clean" IP; only stage 2 can prove that. */
    val isCandidate: Boolean get() = grade != Grade.REJECTED
}

enum class ScanMode(
    val totalBudget: Int,
    val concurrency: Int,
    val maxConcurrency: Int,
    val perRangeCap: Int,
    val tcpTimeoutMs: Long,
    val tlsTimeoutMs: Long,
    val httpTimeoutMs: Long,
    val overallTimeoutMs: Long,
    val retries: Int,
) {
    CALM(500, 16, 24, 4, 2_500, 3_500, 4_000, 9_000, 0),
    MEDIUM(2_000, 48, 64, 8, 2_000, 3_000, 3_500, 8_000, 0),
    FAST(6_000, 96, 128, 16, 1_500, 2_500, 3_000, 6_500, 0),
    DEEP(20_000, 128, 160, 64, 3_000, 4_000, 5_000, 12_000, 1),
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
) {
    /** Only a real tunnel round-trip counts as proven. */
    val proven: Boolean get() = tunnelOk && stats.successes > 0
}
