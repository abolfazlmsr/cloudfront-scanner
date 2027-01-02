package io.github.abolfazlmsr.cloudfrontscanner.core

/**
 * Transparent grading. An open TCP port alone is never "healthy", and any
 * HTTP answer is not success either: the answer must carry CloudFront
 * evidence headers, and only a real 2xx/206 from the probe path earns A.
 * A 403 with CloudFront headers is a stage-2 candidate (grade C), never a
 * final "clean" verdict.
 */
object Scoring {
    fun hasCloudFrontEvidence(r: ProbeResult): Boolean {
        val via = r.via?.contains("cloudfront", ignoreCase = true) == true
        val pop = !r.cfPop.isNullOrBlank()
        val id = !r.cfId.isNullOrBlank()
        val cache = r.xCache?.contains("cloudfront", ignoreCase = true) == true
        val server = r.server?.contains("cloudfront", ignoreCase = true) == true
        val signals = listOf(pop, id, via, cache, server).count { it }
        // Any two independent CloudFront signals; a single spoofable
        // header is not evidence.
        return signals >= 2 && (pop || id)
    }

    fun grade(r: ProbeResult): ProbeResult {
        if (r.reason != RejectReason.NONE && r.httpStatus == null) {
            return r.copy(grade = Grade.REJECTED, score = 0)
        }
        val status = r.httpStatus ?: return r.copy(
            grade = Grade.REJECTED, reason = RejectReason.HTTP_ERROR, score = 0
        )
        if (!hasCloudFrontEvidence(r)) {
            return r.copy(grade = Grade.REJECTED, reason = RejectReason.NOT_CLOUDFRONT, score = 0)
        }
        val grade = when {
            status in 200..299 -> Grade.A
            status == 301 || status == 302 || status == 307 || status == 308 -> Grade.B
            status == 403 || status == 404 || status == 405 -> Grade.C
            status in 400..499 -> Grade.C
            else -> Grade.REJECTED
        }
        if (grade == Grade.REJECTED) {
            return r.copy(grade = grade, reason = RejectReason.HTTP_STATUS, score = 0)
        }
        return r.copy(grade = grade, reason = RejectReason.NONE, score = score(r, grade))
    }

    /**
     * 0..100, fully explainable: grade base + honest-ping bands.
     * Ping bands are calibrated for a phone on a filtered mobile
     * network, where 120-250 ms to a European edge is genuinely good;
     * the old bands scored the inflated TCP+TLS+TTFB total and made
     * every result land in the same "usable" bucket.
     */
    fun score(r: ProbeResult, grade: Grade): Int {
        var s = when (grade) {
            Grade.A -> 55
            Grade.B -> 40
            Grade.C -> 15
            Grade.REJECTED -> 0
        }
        val ping = r.pingMs ?: r.tcpMs ?: return s
        s += when {
            ping <= 80 -> 45
            ping <= 120 -> 40
            ping <= 180 -> 34
            ping <= 250 -> 27
            ping <= 350 -> 20
            ping <= 500 -> 12
            ping <= 800 -> 6
            else -> 0
        }
        // Instability costs a little: same median, worse jitter/loss
        // should rank below a steady IP.
        val jitter = r.pingJitterMs ?: 0
        if (jitter > 120) s -= 6 else if (jitter > 60) s -= 3
        if (r.pingLossPercent >= 34) s -= 8 else if (r.pingLossPercent > 0) s -= 4
        return s.coerceIn(0, 100)
    }

    /** Re-score after the ping measurement lands. */
    fun rescore(r: ProbeResult): ProbeResult =
        if (r.grade == Grade.REJECTED) r else r.copy(score = score(r, r.grade))

    fun stats(latenciesMs: List<Long>, attempts: Int): Stage2Stats {
        val successes = latenciesMs.size
        val median = if (latenciesMs.isEmpty()) null else {
            val sorted = latenciesMs.sorted()
            if (sorted.size % 2 == 1) sorted[sorted.size / 2]
            else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        }
        val jitter = if (latenciesMs.size < 2) null else {
            val diffs = latenciesMs.zipWithNext { a, b -> kotlin.math.abs(b - a) }
            diffs.sum() / diffs.size
        }
        val loss = if (attempts == 0) 0 else ((attempts - successes) * 100 / attempts)
        return Stage2Stats(attempts, successes, median, jitter, loss)
    }
}

/**
 * Adaptive concurrency controller: grows slowly while probes succeed,
 * backs off fast when timeouts dominate. Pure logic, unit-tested.
 */
class AdaptiveConcurrency(
    initial: Int,
    private val min: Int = 4,
    private val max: Int,
) {
    var current: Int = initial.coerceIn(min, max)
        private set
    private var windowSuccess = 0
    private var windowTimeout = 0
    private var windowTotal = 0

    @Synchronized
    fun record(success: Boolean, timeout: Boolean): Int {
        windowTotal++
        if (success) windowSuccess++
        if (timeout) windowTimeout++
        if (windowTotal >= 40) {
            val timeoutRate = windowTimeout.toDouble() / windowTotal
            val successRate = windowSuccess.toDouble() / windowTotal
            current = when {
                timeoutRate > 0.5 -> (current / 2).coerceAtLeast(min)
                timeoutRate > 0.3 -> (current * 3 / 4).coerceAtLeast(min)
                successRate > 0.5 && timeoutRate < 0.1 ->
                    (current + maxOf(2, current / 8)).coerceAtMost(max)
                else -> current
            }
            windowSuccess = 0; windowTimeout = 0; windowTotal = 0
        }
        return current
    }
}
