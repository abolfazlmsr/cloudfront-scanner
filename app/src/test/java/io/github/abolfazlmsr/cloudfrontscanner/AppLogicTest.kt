package io.github.abolfazlmsr.cloudfrontscanner

import io.github.abolfazlmsr.cloudfrontscanner.core.Grade
import io.github.abolfazlmsr.cloudfrontscanner.core.ProbeResult
import io.github.abolfazlmsr.cloudfrontscanner.core.ProxyConfig
import io.github.abolfazlmsr.cloudfrontscanner.core.RejectReason
import io.github.abolfazlmsr.cloudfrontscanner.core.Scoring
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class AppLogicTest {
    @Test
    fun sha224AvailableForTrojan() {
        val hash = MessageDigest.getInstance("SHA-224")
            .digest("password".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(56, hash.length)
    }

    @Test
    fun fakeCloudFrontAnswerIsRejected() {
        // A middlebox answering 200 without CloudFront evidence must not
        // become a candidate.
        val result = Scoring.grade(
            ProbeResult(
                ip = "1.2.3.4", cidr = "1.2.3.0/24", region = "GLOBAL",
                ipv6 = false, httpStatus = 200, server = "nginx",
                reason = RejectReason.NONE, totalMs = 100,
            )
        )
        assertEquals(Grade.REJECTED, result.grade)
        assertFalse(result.isCandidate)
    }

    @Test
    fun configSecretNeverInRedactedForm() {
        val config = (ProxyConfig.parse(
            "trojan://super-secret@a.example.com:443?security=tls&type=ws&sni=a.example.com&path=/ws"
        ) as ProxyConfig.Result.Ok).config
        assertFalse(config.redacted().contains("super-secret"))
        assertTrue(config.withIp("23.228.249.10").toShareLink().contains("23.228.249.10"))
    }
}
