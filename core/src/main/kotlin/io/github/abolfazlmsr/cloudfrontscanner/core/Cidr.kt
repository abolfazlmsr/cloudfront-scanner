package io.github.abolfazlmsr.cloudfrontscanner.core

import java.math.BigInteger
import kotlin.random.Random

/**
 * CIDR handling for IPv4 and IPv6 without ever expanding a whole range.
 * Addresses are BigInteger offsets inside the prefix, so a /36 IPv6 range
 * costs the same memory as a /24.
 */
class Cidr private constructor(
    val network: BigInteger,
    val prefixLength: Int,
    val ipv6: Boolean,
) {
    val bits: Int get() = if (ipv6) 128 else 32
    val size: BigInteger get() = BigInteger.ONE.shiftLeft(bits - prefixLength)
    val last: BigInteger get() = network + size - BigInteger.ONE

    fun contains(address: BigInteger): Boolean = address in network..last
    fun overlaps(other: Cidr): Boolean =
        ipv6 == other.ipv6 && network <= other.last && other.network <= last

    fun addressAt(offset: BigInteger): String {
        require(offset >= BigInteger.ZERO && offset < size) { "offset out of range" }
        return formatAddress(network + offset, ipv6)
    }

    override fun toString(): String = "${formatAddress(network, ipv6)}/$prefixLength"
    override fun equals(other: Any?): Boolean =
        other is Cidr && network == other.network && prefixLength == other.prefixLength && ipv6 == other.ipv6
    override fun hashCode(): Int = 31 * (31 * network.hashCode() + prefixLength) + ipv6.hashCode()

    companion object {
        fun parse(text: String): Cidr? {
            val trimmed = text.trim()
            val slash = trimmed.lastIndexOf('/')
            if (slash <= 0) {
                val addr = parseAddress(trimmed) ?: return null
                return Cidr(addr.first, if (addr.second) 128 else 32, addr.second)
            }
            val addrPart = trimmed.substring(0, slash)
            val prefixPart = trimmed.substring(slash + 1)
            val prefix = prefixPart.toIntOrNull() ?: return null
            val (value, ipv6) = parseAddress(addrPart) ?: return null
            val bits = if (ipv6) 128 else 32
            if (prefix < 0 || prefix > bits) return null
            val hostBits = bits - prefix
            val network = if (hostBits == 0) value
            else value.shiftRight(hostBits).shiftLeft(hostBits)
            return Cidr(network, prefix, ipv6)
        }

        /** Returns (value, isIpv6) or null. Rejects leading-zero IPv4 octets. */
        fun parseAddress(text: String): Pair<BigInteger, Boolean>? {
            val t = text.trim().removeSurrounding("[", "]")
            return if (t.contains(':')) parseIpv6(t)?.let { it to true }
            else parseIpv4(t)?.let { it to false }
        }

        fun parseIpv4(text: String): BigInteger? {
            val parts = text.split('.')
            if (parts.size != 4) return null
            var value = BigInteger.ZERO
            for (part in parts) {
                if (part.isEmpty() || part.length > 3) return null
                if (part.length > 1 && part[0] == '0') return null
                if (!part.all { it.isDigit() }) return null
                val octet = part.toInt()
                if (octet > 255) return null
                value = value.shiftLeft(8) + BigInteger.valueOf(octet.toLong())
            }
            return value
        }

        fun parseIpv6(text: String): BigInteger? {
            var t = text.lowercase()
            if (t.contains('%')) return null // zone ids are not scannable targets
            if (t.contains(":::")) return null
            if ((t.startsWith(":") && !t.startsWith("::")) ||
                (t.endsWith(":") && !t.endsWith("::"))) return null
            // Embedded IPv4 tail, e.g. ::ffff:1.2.3.4
            if (t.contains('.')) {
                val lastColon = t.lastIndexOf(':')
                if (lastColon < 0) return null
                val v4 = parseIpv4(t.substring(lastColon + 1)) ?: return null
                val hi = v4.shiftRight(16).toInt()
                val lo = v4.and(BigInteger.valueOf(0xffff)).toInt()
                t = t.substring(0, lastColon + 1) + hi.toString(16) + ":" + lo.toString(16)
            }
            val doubleColon = t.indexOf("::")
            val groups: List<String>
            if (doubleColon >= 0) {
                if (t.indexOf("::", doubleColon + 2) >= 0) return null
                val left = t.substring(0, doubleColon).split(':').filter { it.isNotEmpty() }
                val right = t.substring(doubleColon + 2).split(':').filter { it.isNotEmpty() }
                if (left.size + right.size > 7) return null
                groups = left + List(8 - left.size - right.size) { "0" } + right
            } else {
                groups = t.split(':')
                if (groups.size != 8) return null
            }
            var value = BigInteger.ZERO
            for (group in groups) {
                if (group.isEmpty() || group.length > 4) return null
                val parsed = group.toIntOrNull(16) ?: return null
                value = value.shiftLeft(16) + BigInteger.valueOf(parsed.toLong())
            }
            return value
        }

        fun formatAddress(value: BigInteger, ipv6: Boolean): String {
            if (!ipv6) {
                return (3 downTo 0).joinToString(".") { i ->
                    value.shiftRight(i * 8).and(BigInteger.valueOf(0xff)).toString()
                }
            }
            val groups = (7 downTo 0).map { i ->
                value.shiftRight(i * 16).and(BigInteger.valueOf(0xffff)).toInt()
            }
            // Longest run of zeros (>=2) becomes ::
            var bestStart = -1; var bestLen = 0; var curStart = -1; var curLen = 0
            for (i in groups.indices) {
                if (groups[i] == 0) {
                    if (curStart < 0) { curStart = i; curLen = 1 } else curLen++
                    if (curLen > bestLen) { bestLen = curLen; bestStart = curStart }
                } else { curStart = -1; curLen = 0 }
            }
            if (bestLen < 2) return groups.joinToString(":") { it.toString(16) }
            val left = groups.subList(0, bestStart).joinToString(":") { it.toString(16) }
            val right = groups.subList(bestStart + bestLen, 8).joinToString(":") { it.toString(16) }
            return "$left::$right"
        }
    }
}

data class SampleTarget(val ip: String, val cidr: String, val region: String, val ipv6: Boolean)

/**
 * Stratified sampling: every selected range gets a share of the budget
 * (proportional to sqrt(size), capped per range), offsets are drawn with a
 * seeded RNG, duplicates and overlaps between ranges are removed.
 * The full range is never materialised.
 */
object Sampler {
    fun sample(
        ranges: List<IpRange>,
        totalBudget: Int,
        perRangeCap: Int,
        seed: Long,
    ): List<SampleTarget> {
        if (ranges.isEmpty() || totalBudget <= 0 || perRangeCap <= 0) return emptyList()
        val parsed = ranges.mapNotNull { range -> Cidr.parse(range.cidr)?.let { range to it } }
            .distinctBy { it.second.toString() }
        if (parsed.isEmpty()) return emptyList()

        // Family split: IPv6 prefixes are astronomically larger, so any
        // size-based weight lets them swallow a "both" scan whole (v1.x
        // bug). With both families selected, IPv4 gets 70% of the budget
        // and IPv6 30%; a single-family selection gets everything.
        val v4 = parsed.filter { !it.second.ipv6 }
        val v6 = parsed.filter { it.second.ipv6 }
        val budgets = when {
            v4.isEmpty() -> listOf(v6 to totalBudget)
            v6.isEmpty() -> listOf(v4 to totalBudget)
            else -> {
                val v6Budget = (totalBudget * 3 / 10).coerceAtLeast(1)
                listOf(v4 to (totalBudget - v6Budget), v6 to v6Budget)
            }
        }
        val rng = Random(seed)
        val seen = HashSet<String>()
        val out = ArrayList<SampleTarget>(totalBudget)
        for ((family, budget) in budgets) {
            sampleFamily(family, budget, perRangeCap, rng, seen, out)
        }
        // Top-up: dedupe/overlap removal must not shrink the scan below
        // the count the user asked for. Keep drawing (respecting caps)
        // until the budget is met or the ranges are exhausted.
        var guard = 0
        while (out.size < totalBudget && guard < 6) {
            guard++
            val before = out.size
            val counts = out.groupingBy { it.cidr }.eachCount()
            val room = parsed.filter { (range, cidr) ->
                (counts[range.cidr] ?: 0) < capOf(cidr, perRangeCap)
            }
            if (room.isEmpty()) break
            sampleFamily(room, totalBudget - out.size, perRangeCap, rng, seen, out)
            if (out.size == before) break
        }
        return out.shuffled(Random(seed xor 0x5DEECE66DL))
    }

    /** Per-range cap without overflowing on huge IPv6 prefixes. */
    private fun capOf(cidr: Cidr, perRangeCap: Int): Int =
        if (cidr.size > BigInteger.valueOf(perRangeCap.toLong())) perRangeCap
        else cidr.size.toInt()

    private fun sampleFamily(
        parsed: List<Pair<IpRange, Cidr>>,
        totalBudget: Int,
        perRangeCap: Int,
        rng: Random,
        seen: HashSet<String>,
        out: MutableList<SampleTarget>,
    ) {
        if (parsed.isEmpty() || totalBudget <= 0) return
        // Weight by host-bit count, not raw size: a /15 deserves more
        // probes than a /24, but not 500x more, and a /36 IPv6 range
        // must not outweigh every IPv4 range combined.
        val weights = parsed.map { (_, cidr) ->
            val hostBits = cidr.bits - cidr.prefixLength
            1.0 + hostBits.coerceAtMost(40) / 4.0
        }
        val weightSum = weights.sum()
        val quotas = IntArray(parsed.size)
        var assigned = 0
        for (i in parsed.indices) {
            val cap = capOf(parsed[i].second, perRangeCap)
            val fair = (totalBudget * weights[i] / weightSum).toInt()
            quotas[i] = fair.coerceIn(0, cap)
            assigned += quotas[i]
        }
        val order = parsed.indices.shuffled(rng)
        if (totalBudget >= parsed.size) {
            for (i in order) {
                if (quotas[i] == 0 && assigned < totalBudget) { quotas[i] = 1; assigned++ }
            }
        }
        var guard = 0
        while (assigned < totalBudget && guard < totalBudget * 2 + parsed.size) {
            var progressed = false
            for (i in order) {
                if (assigned >= totalBudget) break
                val cap = capOf(parsed[i].second, perRangeCap)
                if (quotas[i] < cap) { quotas[i]++; assigned++; progressed = true }
            }
            if (!progressed) break
            guard++
        }

        for (i in parsed.indices) {
            val (range, cidr) = parsed[i]
            val want = quotas[i]
            if (want <= 0) continue
            val offsets = HashSet<BigInteger>()
            val sizeLong = if (cidr.size <= BigInteger.valueOf(4096)) cidr.size.toLong() else -1L
            var tries = 0
            while (offsets.size < want && tries < want * 30 + 30) {
                tries++
                val offset = when {
                    sizeLong in 1..4096 -> BigInteger.valueOf(rng.nextLong(sizeLong))
                    cidr.size.bitLength() <= 62 -> BigInteger.valueOf(
                        rng.nextLong(1L shl cidr.size.bitLength().coerceAtMost(62))
                    ).mod(cidr.size)
                    else -> {
                        val bytes = ByteArray((cidr.size.bitLength() + 7) / 8)
                        rng.nextBytes(bytes)
                        BigInteger(1, bytes).mod(cidr.size)
                    }
                }
                if (!cidr.ipv6 && cidr.prefixLength < 31 &&
                    (offset == BigInteger.ZERO || offset == cidr.size - BigInteger.ONE)
                ) continue
                offsets.add(offset)
            }
            for (offset in offsets.sorted()) {
                val ip = cidr.addressAt(offset)
                if (seen.add(ip)) {
                    out.add(SampleTarget(ip, range.cidr, range.region, range.ipv6))
                }
            }
        }
    }

    /**
     * Neighbour targets around verified hits. Edge IPs cluster in blocks,
     * so addresses next to a proven hit are far likelier to answer than
     * another random draw — this is the single biggest yield lever the
     * reference scanners have. Already-scanned addresses are excluded and
     * the total is capped.
     */
    fun neighbors(
        hits: List<ProbeResult>,
        alreadyScanned: Set<String>,
        cap: Int,
        radius: Int = 24,
    ): List<SampleTarget> {
        if (hits.isEmpty() || cap <= 0) return emptyList()
        val out = LinkedHashMap<String, SampleTarget>()
        val ordered = hits.sortedByDescending { it.score }
        // Widen gradually: +-1..4 for every hit first, then farther rings,
        // so the cap is spent near the best hits, not on one block.
        for (ring in 1..radius) {
            for (hit in ordered) {
                if (out.size >= cap) return out.values.toList()
                for (delta in intArrayOf(-ring, ring)) {
                    val ip = shiftAddress(hit.ip, delta) ?: continue
                    if (ip in alreadyScanned || ip in out) continue
                    out[ip] = SampleTarget(ip, hit.cidr, hit.region, hit.ipv6)
                    if (out.size >= cap) return out.values.toList()
                }
            }
        }
        return out.values.toList()
    }

    private fun shiftAddress(ip: String, delta: Int): String? {
        val (value, ipv6) = Cidr.parseAddress(ip) ?: return null
        val shifted = value + BigInteger.valueOf(delta.toLong())
        if (shifted < BigInteger.ZERO) return null
        if (!ipv6) {
            // Stay inside the same /24: neighbours across a block edge
            // belong to a different allocation.
            if (shifted.shiftRight(8) != value.shiftRight(8)) return null
            val last = shifted.and(BigInteger.valueOf(0xff)).toInt()
            if (last == 0 || last == 255) return null
        }
        return Cidr.formatAddress(shifted, ipv6)
    }

    /**
     * Parses manual input (one IP or CIDR per line, '#' comments allowed).
     * Expansion is capped: a CIDR contributes at most [perRangeCap] sampled
     * addresses, and the whole list at most [maxTargets].
     */
    fun parseManual(
        text: String,
        maxTargets: Int = 20_000,
        perRangeCap: Int = 256,
        seed: Long = 42L,
        maxInputChars: Int = 2_000_000,
    ): ManualParseResult {
        require(text.length <= maxInputChars) { "input too large" }
        val errors = mutableListOf<String>()
        val ranges = mutableListOf<IpRange>()
        var lineNo = 0
        for (raw in text.lineSequence()) {
            lineNo++
            val line = raw.substringBefore('#').trim().trim(',')
            if (line.isEmpty()) continue
            val cidr = Cidr.parse(line)
            if (cidr == null) {
                if (errors.size < 50) errors.add("line $lineNo: $line")
                continue
            }
            ranges.add(IpRange(cidr.toString(), "MANUAL", "MANUAL", cidr.ipv6))
            if (ranges.size > 100_000) break
        }
        val deduped = ranges.distinctBy { it.cidr }
        val targets = sample(deduped, maxTargets, perRangeCap, seed)
        return ManualParseResult(targets, deduped.size, errors)
    }
}

data class ManualParseResult(
    val targets: List<SampleTarget>,
    val rangeCount: Int,
    val errors: List<String>,
)
