package io.github.abolfazlmsr.cloudfrontscanner.core

/**
 * Parser/validator for https://ip-ranges.amazonaws.com/ip-ranges.json
 *
 * Only entries with service == "CLOUDFRONT" are kept. AMAZON,
 * CLOUDFRONT_ORIGIN_FACING, ROUTE53 etc. never enter a scan. A small
 * hand-written extractor is used so the core module stays dependency-free;
 * every extracted prefix is then validated as a real CIDR.
 */
object RangesParser {
    const val SOURCE_URL = "https://ip-ranges.amazonaws.com/ip-ranges.json"
    private const val MAX_JSON_CHARS = 8_000_000

    sealed interface Result {
        data class Ok(val snapshot: RangesSnapshot) : Result
        data class Invalid(val message: String) : Result
    }

    fun parse(json: String, etag: String? = null, fetchedAtMillis: Long = 0L): Result {
        if (json.length > MAX_JSON_CHARS) return Result.Invalid("response too large")
        val syncToken = extractString(json, "syncToken")
            ?: return Result.Invalid("missing syncToken")
        if (syncToken.isBlank() || !syncToken.all { it.isDigit() }) {
            return Result.Invalid("bad syncToken")
        }
        val createDate = extractString(json, "createDate") ?: ""

        val ranges = mutableListOf<IpRange>()
        val seen = HashSet<String>()
        for (obj in extractObjects(json)) {
            val service = extractString(obj, "service") ?: continue
            if (service != "CLOUDFRONT") continue
            val v4 = extractString(obj, "ip_prefix")
            val v6 = extractString(obj, "ipv6_prefix")
            val prefix = v4 ?: v6 ?: continue
            val region = extractString(obj, "region") ?: continue
            val border = extractString(obj, "network_border_group") ?: region
            val cidr = Cidr.parse(prefix) ?: return Result.Invalid("invalid CIDR: $prefix")
            if (v6 != null && !cidr.ipv6) return Result.Invalid("ipv6_prefix is not IPv6: $prefix")
            if (v4 != null && cidr.ipv6) return Result.Invalid("ip_prefix is not IPv4: $prefix")
            // Reject absurdly broad prefixes that AWS would never publish
            // for CloudFront; they would explode any sampling budget.
            if (!cidr.ipv6 && cidr.prefixLength < 12) return Result.Invalid("prefix too broad: $prefix")
            if (cidr.ipv6 && cidr.prefixLength < 28) return Result.Invalid("prefix too broad: $prefix")
            val normalized = cidr.toString()
            if (seen.add(normalized)) {
                ranges.add(IpRange(normalized, region, border, cidr.ipv6))
            }
        }
        if (ranges.size < 50) return Result.Invalid("too few CLOUDFRONT ranges: ${ranges.size}")
        if (ranges.size > 5_000) return Result.Invalid("too many CLOUDFRONT ranges: ${ranges.size}")
        if (ranges.none { !it.ipv6 }) return Result.Invalid("no IPv4 ranges")
        val sorted = ranges.sortedWith(compareBy({ it.ipv6 }, { it.region }, { it.cidr }))
        return Result.Ok(RangesSnapshot(syncToken, createDate, sorted, etag, fetchedAtMillis))
    }

    /** True when [candidate] may replace [current] (never silently downgrade). */
    fun shouldReplace(current: RangesSnapshot?, candidate: RangesSnapshot): Boolean {
        if (current == null) return true
        val cur = current.syncToken.toLongOrNull() ?: return true
        val cand = candidate.syncToken.toLongOrNull() ?: return false
        return cand >= cur
    }

    private fun extractString(json: String, key: String): String? {
        val pattern = Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"([^\"]*)\"")
        return pattern.find(json)?.groupValues?.get(1)
    }

    /** Yields flat {...} objects that contain a "service" field. */
    private fun extractObjects(json: String): Sequence<String> = sequence {
        var i = 0
        while (i < json.length) {
            val start = json.indexOf('{', i)
            if (start < 0) break
            var depth = 0
            var inString = false
            var escaped = false
            var j = start
            while (j < json.length) {
                val c = json[j]
                if (inString) {
                    if (escaped) escaped = false
                    else if (c == '\\') escaped = true
                    else if (c == '"') inString = false
                } else when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) break
                    }
                }
                j++
            }
            if (j >= json.length) break
            val obj = json.substring(start, j + 1)
            if (obj.contains("\"service\"") && depth == 0 && !obj.contains("\"prefixes\"")) {
                yield(obj)
                i = j + 1
            } else {
                i = start + 1
            }
        }
    }
}
