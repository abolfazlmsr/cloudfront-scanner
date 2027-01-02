package io.github.abolfazlmsr.cloudfrontscanner.core

import org.junit.Assert.*
import org.junit.Test

class CidrTest {
    @Test fun ipv4ParseAndFormat() {
        val c = Cidr.parse("23.228.249.10/24")!!
        assertEquals("23.228.249.0/24", c.toString())
        assertEquals("23.228.249.255", c.addressAt(c.size - java.math.BigInteger.ONE))
        assertTrue(c.contains(Cidr.parseAddress("23.228.249.9")!!.first))
        assertFalse(c.contains(Cidr.parseAddress("23.228.250.9")!!.first))
    }

    @Test fun ipv4RejectsBad() {
        assertNull(Cidr.parse("999.1.1.1/24"))
        assertNull(Cidr.parse("01.2.3.4/24"))
        assertNull(Cidr.parse("1.2.3/24"))
        assertNull(Cidr.parse("1.2.3.4/33"))
        assertNull(Cidr.parse("1.2.3.4/-1"))
        assertNull(Cidr.parse("hello"))
    }

    @Test fun ipv6ParseCompressAndOverlap() {
        val c = Cidr.parse("2600:9000:3000::/36")!!
        assertTrue(c.ipv6)
        assertEquals("2600:9000:3000::/36", c.toString())
        assertTrue(c.overlaps(Cidr.parse("2600:9000:3000::1/128")!!))
        assertFalse(c.overlaps(Cidr.parse("2600:9000:4000::/36")!!))
        assertEquals("::1", Cidr.formatAddress(java.math.BigInteger.ONE, true))
        assertNull(Cidr.parse("2600:::9000/36"))
        assertNull(Cidr.parse("fe80::1%eth0"))
    }

    @Test fun samplingIsSeededCappedAndDeduped() {
        val ranges = listOf(
            IpRange("23.228.249.0/24", "GLOBAL", "GLOBAL", false),
            IpRange("23.228.249.128/25", "GLOBAL", "GLOBAL", false), // overlaps
            IpRange("2600:9000:3000::/36", "GLOBAL", "GLOBAL", true),
        )
        val a = Sampler.sample(ranges, totalBudget = 30, perRangeCap = 10, seed = 7)
        val b = Sampler.sample(ranges, totalBudget = 30, perRangeCap = 10, seed = 7)
        assertEquals(a.map { it.ip }, b.map { it.ip })
        assertEquals(a.size, a.map { it.ip }.toSet().size)
        assertTrue(a.size <= 30)
        assertTrue(a.none { it.ip == "23.228.249.0" || it.ip == "23.228.249.255" })
        assertTrue(a.any { it.ipv6 })
    }

    @Test fun samplingNeverExplodesHugeRange() {
        val ranges = listOf(IpRange("2600:9000::/24", "GLOBAL", "GLOBAL", true))
        val out = Sampler.sample(ranges, totalBudget = 50, perRangeCap = 50, seed = 1)
        assertEquals(50, out.size)
    }

    @Test fun manualParseCapsAndReportsErrors() {
        val text = "1.2.3.4\n10.0.0.0/8\nnot-an-ip\n# comment\n2001:db8::1\n"
        val result = Sampler.parseManual(text, maxTargets = 100, perRangeCap = 10, seed = 3)
        assertEquals(3, result.rangeCount)
        assertEquals(1, result.errors.size)
        assertTrue(result.targets.size <= 30)
        assertTrue(result.targets.any { it.ip == "1.2.3.4" })
    }
}

class RangesParserTest {
    private fun awsJson(service: String = "CLOUDFRONT", count: Int = 60): String {
        val prefixes = (0 until count).joinToString(",") { i ->
            """{"ip_prefix":"23.228.${i}.0/24","region":"GLOBAL","service":"$service","network_border_group":"GLOBAL"}"""
        }
        return """{"syncToken":"1798783025","createDate":"2027-01-01-05-57-05","prefixes":[$prefixes],"ipv6_prefixes":[{"ipv6_prefix":"2600:9000:3000::/36","region":"GLOBAL","service":"CLOUDFRONT","network_border_group":"GLOBAL"}]}"""
    }

    @Test fun keepsOnlyCloudFront() {
        val mixed = awsJson().replace(
            "\"ipv6_prefixes\"",
            "\"extra\":[{\"ip_prefix\":\"1.2.3.0/24\",\"region\":\"GLOBAL\",\"service\":\"AMAZON\",\"network_border_group\":\"GLOBAL\"},{\"ip_prefix\":\"5.6.7.0/24\",\"region\":\"GLOBAL\",\"service\":\"CLOUDFRONT_ORIGIN_FACING\",\"network_border_group\":\"GLOBAL\"},{\"ip_prefix\":\"9.9.9.0/24\",\"region\":\"GLOBAL\",\"service\":\"ROUTE53\",\"network_border_group\":\"GLOBAL\"}],\"ipv6_prefixes\""
        )
        val result = RangesParser.parse(mixed)
        assertTrue(result is RangesParser.Result.Ok)
        val snapshot = (result as RangesParser.Result.Ok).snapshot
        assertEquals(61, snapshot.ranges.size)
        assertTrue(snapshot.ranges.none { it.cidr.startsWith("1.2.3") })
        assertTrue(snapshot.ranges.none { it.cidr.startsWith("5.6.7") })
        assertEquals("1798783025", snapshot.syncToken)
    }

    @Test fun rejectsGarbageAndDowngrade() {
        assertTrue(RangesParser.parse("{}") is RangesParser.Result.Invalid)
        assertTrue(RangesParser.parse(awsJson(count = 3)) is RangesParser.Result.Invalid)
        val current = (RangesParser.parse(awsJson()) as RangesParser.Result.Ok).snapshot
        val older = current.copy(syncToken = "100")
        assertFalse(RangesParser.shouldReplace(current, older))
        assertTrue(RangesParser.shouldReplace(current, current.copy(syncToken = "9999999999")))
    }
}

class ScoringTest {
    private fun base(status: Int?, cf: Boolean = true) = ProbeResult(
        ip = "1.2.3.4", cidr = "1.2.3.0/24", region = "GLOBAL", ipv6 = false,
        tcpMs = 50, tlsMs = 80, ttfbMs = 120, totalMs = 200,
        httpStatus = status,
        cfPop = if (cf) "FRA56-P1" else null,
        cfId = if (cf) "abc==" else null,
        via = if (cf) "1.1 x.cloudfront.net (CloudFront)" else null,
        reason = RejectReason.NONE,
    )

    @Test fun grades() {
        assertEquals(Grade.A, Scoring.grade(base(200)).grade)
        assertEquals(Grade.A, Scoring.grade(base(206)).grade)
        assertEquals(Grade.B, Scoring.grade(base(302)).grade)
        // 403 with CloudFront headers: candidate only, never "clean".
        assertEquals(Grade.C, Scoring.grade(base(403)).grade)
        assertEquals(Grade.REJECTED, Scoring.grade(base(500)).grade)
    }

    @Test fun falsePositivesRejected() {
        // Any-HTTP-is-success bug: 200 without CloudFront evidence.
        val noCf = Scoring.grade(base(200, cf = false))
        assertEquals(Grade.REJECTED, noCf.grade)
        assertEquals(RejectReason.NOT_CLOUDFRONT, noCf.reason)
        // TCP-open-only bug.
        val tcpOnly = Scoring.grade(base(null).copy(reason = RejectReason.TLS_HANDSHAKE))
        assertEquals(Grade.REJECTED, tcpOnly.grade)
        // Single stray header is not enough evidence.
        val stray = Scoring.grade(base(200, cf = false).copy(cfPop = "FRA56-P1"))
        assertEquals(Grade.REJECTED, stray.grade)
    }

    @Test fun statsMedianJitterLoss() {
        val s = Scoring.stats(listOf(100, 120, 110), attempts = 4)
        assertEquals(110L, s.medianMs)
        assertEquals(15L, s.jitterMs)
        assertEquals(25, s.lossPercent)
        assertEquals(75, s.successRatePercent)
    }

    @Test fun adaptiveConcurrencyBacksOff() {
        val c = AdaptiveConcurrency(initial = 64, min = 4, max = 128)
        repeat(40) { c.record(success = false, timeout = true) }
        assertEquals(32, c.current)
        repeat(40) { c.record(success = true, timeout = false) }
        assertTrue(c.current > 32)
    }
}

class ProxyConfigTest {
    private val vless =
        "vless://11111111-2222-3333-4444-555555555555@old.example.com:443" +
            "?encryption=none&security=tls&type=ws&host=cdn.example.com" +
            "&sni=cdn.example.com&path=%2Fws%3Fed%3D2048#My%20Config"

    @Test fun parseAndReplaceOnlyIp() {
        val config = (ProxyConfig.parse(vless) as ProxyConfig.Result.Ok).config
        assertTrue(config.isWebSocket)
        assertTrue(config.isTls)
        assertEquals("/ws?ed=2048", config.path)
        val replaced = config.withIp("23.228.249.10").toShareLink()
        assertTrue(replaced.contains("@23.228.249.10:443"))
        assertTrue(replaced.contains("sni=cdn.example.com"))
        assertTrue(replaced.contains("host=cdn.example.com"))
        assertTrue(replaced.contains("path=%2Fws%3Fed%3D2048"))
        val reparsed = (ProxyConfig.parse(replaced) as ProxyConfig.Result.Ok).config
        assertEquals(config.credential, reparsed.credential)
        assertEquals(config.params, reparsed.params)
    }

    @Test fun trojanAndIpv6() {
        val link = "trojan://p%40ss@[2600:9000::1]:8443?security=tls&type=ws&sni=a.example.com&path=/t#x"
        val config = (ProxyConfig.parse(link) as ProxyConfig.Result.Ok).config
        assertEquals("p@ss", config.credential)
        assertEquals(8443, config.port)
        assertTrue(config.withIp("1.2.3.4").toShareLink().contains("@1.2.3.4:8443"))
    }

    @Test fun rejectsBadAndRedacts() {
        assertTrue(ProxyConfig.parse("vmess://abc") is ProxyConfig.Result.Invalid)
        assertTrue(ProxyConfig.parse("vless://not-a-uuid@a.example.com:443?type=ws") is ProxyConfig.Result.Invalid)
        assertTrue(ProxyConfig.parse("vless://11111111-2222-3333-4444-555555555555@a.example.com:99999") is ProxyConfig.Result.Invalid)
        val config = (ProxyConfig.parse(vless) as ProxyConfig.Result.Ok).config
        assertFalse(config.redacted().contains("11111111"))
        assertFalse(config.toString().contains("11111111"))
        assertFalse(ProxyConfig.isValidHostname("cloudfront.net"))
        assertTrue(ProxyConfig.isValidHostname("d7uri8nf7uskq.cloudfront.net"))
    }
}

class ExportTest {
    @Test fun csvJsonTxtEscape() {
        val r = ProbeResult(
            ip = "1.2.3.4", cidr = "1.2.3.0/24", region = "GLOBAL", ipv6 = false,
            grade = Grade.A, score = 90, httpStatus = 206,
            via = "1.1 \"x\", cloudfront", reason = RejectReason.NONE,
        )
        assertTrue(Export.csv(listOf(r)).contains("\"1.1 \"\"x\"\", cloudfront\""))
        assertTrue(Export.json(listOf(r)).contains("\\\"x\\\""))
        assertEquals("1.2.3.4\n", Export.txt(listOf(r)))
    }
}

class QualityAndModeTest {
    @Test fun qualityBuckets() {
        fun r(grade: Grade, score: Int) = ProbeResult(
            ip = "1.2.3.4", cidr = "1.2.3.0/24", region = "GLOBAL",
            ipv6 = false, grade = grade, score = score,
        )
        assertEquals(Quality.EXCELLENT, r(Grade.A, 92).quality())
        assertEquals(Quality.GOOD, r(Grade.A, 75).quality())
        assertEquals(Quality.USABLE, r(Grade.B, 55).quality())
        assertEquals(Quality.WEAK, r(Grade.C, 35).quality())
        assertEquals(Quality.REJECTED, r(Grade.REJECTED, 0).quality())
    }

    @Test fun fastModeIsActuallyFast() {
        // The sweep must be far more parallel than verification, and the
        // fast profile must not wait longer per dead IP than medium.
        assertTrue(ScanMode.FAST.tcpConcurrency > ScanMode.MEDIUM.tcpConcurrency)
        assertTrue(ScanMode.FAST.tcpTimeoutMs < ScanMode.MEDIUM.tcpTimeoutMs)
        assertTrue(ScanMode.DEEP.tcpRetries >= 1)
        assertTrue(ScanMode.MEDIUM.tcpRetries >= 1)
        for (mode in ScanMode.entries) {
            assertTrue(mode.tcpConcurrency > mode.verifyConcurrency)
            assertTrue(mode.totalBudget > 0)
        }
    }
}

class PingScoringTest {
    private fun candidate(grade: Grade, ping: Long?) = ProbeResult(
        ip = "1.2.3.4", cidr = "1.2.3.0/24", region = "GLOBAL", ipv6 = false,
        grade = grade, pingMs = ping, tcpMs = 900, totalMs = 900,
    )

    @Test fun scoreUsesHonestPingNotLoadedTotal() {
        // Screenshot regression: everything was "usable" because the
        // inflated TCP+TLS+TTFB total (521-937ms) fed the score.
        val fast = Scoring.rescore(candidate(Grade.C, ping = 140))
        val slow = Scoring.rescore(candidate(Grade.C, ping = 700))
        assertTrue(fast.score > slow.score)
        assertEquals(Quality.USABLE, fast.quality())
        assertEquals(Quality.WEAK, slow.quality())
        val excellent = Scoring.rescore(candidate(Grade.A, ping = 70))
        assertEquals(Quality.EXCELLENT, excellent.quality())
        val good = Scoring.rescore(candidate(Grade.A, ping = 200))
        assertEquals(Quality.GOOD, good.quality())
    }

    @Test fun chunkedModesAreSane() {
        for (mode in ScanMode.entries) {
            assertTrue(mode.chunkSize in 50..1000)
            assertTrue(mode.verifyConcurrency <= 12)
        }
    }
}

class ProxyConfigRoundTripTest {
    private fun ok(link: String) =
        (ProxyConfig.parse(link) as ProxyConfig.Result.Ok).config

    @Test fun derivedSniHostAreExported() {
        val uuid = "11111111-2222-3333-4444-555555555555"
        val exported = ok("vless://$uuid@old.example.com:443?security=tls&type=ws&path=/ws")
            .withIp("23.228.249.10").toShareLink()
        assertTrue(exported.contains("sni=old.example.com"))
        assertTrue(exported.contains("host=old.example.com"))
        assertTrue(exported.contains("@23.228.249.10:443"))
    }

    @Test fun plusInPasswordSurvives() {
        val config = ok("trojan://p+ss@a.example.com:443?security=tls&type=ws&path=/ws+ed")
        assertEquals("p+ss", config.credential)
        assertEquals("/ws+ed", config.path)
    }

    @Test fun hostWithPortWithoutSniParses() {
        val config = ok("trojan://pw@a.example.com:443?security=tls&type=ws&host=cdn.example.com:8443")
        assertEquals("cdn.example.com", config.sni)
    }

    @Test fun badAddressRejectedAndIpv6BracketNormalized() {
        assertTrue(
            ProxyConfig.parse("trojan://pw@999.999.999.999:443?security=tls&type=ws")
                is ProxyConfig.Result.Invalid
        )
        val config = ok("trojan://pw@a.example.com:443?security=tls&type=ws")
        assertTrue(config.withIp("[2600:9000::1]").toShareLink().contains("@[2600:9000::1]:443"))
    }
}

class V2SamplingTest {
    @Test fun bothFamiliesSplitBudget() {
        // v1.x bug: IPv6 size weights swallowed a "both" scan whole.
        val ranges = (0 until 20).map {
            IpRange("23.228.$it.0/24", "GLOBAL", "GLOBAL", false)
        } + (0 until 20).map {
            IpRange("2600:9000:${it.toString(16)}::/48", "GLOBAL", "GLOBAL", true)
        }
        val out = Sampler.sample(ranges, totalBudget = 1000, perRangeCap = 200, seed = 5)
        val v6 = out.count { it.ipv6 }
        assertEquals(1000, out.size)
        assertTrue("v6=$v6", v6 in 200..400)
        assertTrue(out.count { !it.ipv6 } in 600..800)
    }

    @Test fun topUpReachesRequestedCount() {
        // Overlapping ranges dedupe; the scan must still reach the count.
        val ranges = listOf(
            IpRange("23.228.249.0/24", "GLOBAL", "GLOBAL", false),
            IpRange("23.228.249.0/25", "GLOBAL", "GLOBAL", false),
            IpRange("23.228.249.128/25", "GLOBAL", "GLOBAL", false),
        )
        val out = Sampler.sample(ranges, totalBudget = 120, perRangeCap = 120, seed = 9)
        assertEquals(120, out.size)
        assertEquals(120, out.map { it.ip }.toSet().size)
    }

    @Test fun neighborsStayInBlockAndExcludeScanned() {
        val hit = ProbeResult(
            ip = "23.228.249.10", cidr = "23.228.249.0/24", region = "GLOBAL",
            ipv6 = false, grade = Grade.A, score = 90,
        )
        val out = Sampler.neighbors(
            listOf(hit), alreadyScanned = setOf("23.228.249.10", "23.228.249.11"),
            cap = 10,
        )
        assertEquals(10, out.size)
        assertTrue(out.none { it.ip == "23.228.249.10" || it.ip == "23.228.249.11" })
        assertTrue(out.all { it.ip.startsWith("23.228.249.") })
        assertTrue(out.any { it.ip == "23.228.249.9" })
    }

    @Test fun gradeCNeverReadsGood() {
        val r = ProbeResult(
            ip = "1.2.3.4", cidr = "1.2.3.0/24", region = "GLOBAL", ipv6 = false,
            grade = Grade.C, score = 60, pingMs = 40,
        )
        assertEquals(Quality.USABLE, r.quality())
        val unstable = Scoring.rescore(
            r.copy(grade = Grade.A, pingJitterMs = 200, pingLossPercent = 25)
        )
        val stable = Scoring.rescore(r.copy(grade = Grade.A))
        assertTrue(unstable.score < stable.score)
    }

    @Test fun modesArePacedForMobileNetworks() {
        for (mode in ScanMode.entries) {
            assertTrue(mode.launchesPerSecond in 50..600)
            assertTrue(mode.tcpConcurrency <= 128)
        }
        assertTrue(ScanMode.CALM.launchesPerSecond < ScanMode.FAST.launchesPerSecond)
        assertTrue(ScanMode.MEDIUM.verifyRetries >= 1)
    }
}
