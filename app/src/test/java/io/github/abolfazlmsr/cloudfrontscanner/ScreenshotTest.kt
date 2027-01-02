package io.github.abolfazlmsr.cloudfrontscanner

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import io.github.abolfazlmsr.cloudfrontscanner.core.Grade
import io.github.abolfazlmsr.cloudfrontscanner.core.IpRange
import io.github.abolfazlmsr.cloudfrontscanner.core.ProbeResult
import io.github.abolfazlmsr.cloudfrontscanner.core.RangesSnapshot
import io.github.abolfazlmsr.cloudfrontscanner.core.RejectReason
import io.github.abolfazlmsr.cloudfrontscanner.core.Stage2Result
import io.github.abolfazlmsr.cloudfrontscanner.core.Stage2Stats
import io.github.abolfazlmsr.cloudfrontscanner.data.AppSettings
import io.github.abolfazlmsr.cloudfrontscanner.ui.ScanPhase
import io.github.abolfazlmsr.cloudfrontscanner.ui.ScannerPreview
import io.github.abolfazlmsr.cloudfrontscanner.ui.UiState
import org.junit.Rule
import org.junit.Test

class ScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6,
        theme = "android:Theme.Material.NoActionBar",
    )

    private fun fakeState(language: String = "fa"): UiState {
        val ranges = listOf(
            IpRange("23.228.249.0/24", "GLOBAL", "GLOBAL", false),
            IpRange("52.84.0.0/16", "GLOBAL", "GLOBAL", false),
            IpRange("54.230.0.0/16", "GLOBAL", "GLOBAL", false),
            IpRange("2600:9000:3000::/36", "GLOBAL", "GLOBAL", true),
            IpRange("13.32.0.0/15", "us-east-1", "us-east-1", false),
        )
        val results = listOf(
            ProbeResult(
                ip = "23.228.249.10", cidr = "23.228.249.0/24", region = "GLOBAL",
                ipv6 = false, tcpMs = 42, tlsMs = 68, ttfbMs = 90, totalMs = 180, pingMs = 48,
                httpStatus = 206, cfPop = "FRA56-P1", cfId = "abc==",
                via = "1.1 x.cloudfront.net (CloudFront)",
                grade = Grade.A, reason = RejectReason.NONE, score = 94, pingJitterMs = 14,
            ),
            ProbeResult(
                ip = "52.84.12.7", cidr = "52.84.0.0/16", region = "GLOBAL",
                ipv6 = false, tcpMs = 80, tlsMs = 120, ttfbMs = 150, totalMs = 340, pingMs = 96,
                httpStatus = 200, cfPop = "AMS58-P2", cfId = "def==",
                via = "1.1 y.cloudfront.net (CloudFront)",
                grade = Grade.A, reason = RejectReason.NONE, score = 82, pingJitterMs = 31, neighbor = true,
            ),
            ProbeResult(
                ip = "54.230.9.3", cidr = "54.230.0.0/16", region = "GLOBAL",
                ipv6 = false, tcpMs = 140, tlsMs = 210, ttfbMs = 260, totalMs = 610, pingMs = 168,
                httpStatus = 403, cfPop = "LHR62-P1", cfId = "ghi==",
                via = "1.1 z.cloudfront.net (CloudFront)",
                grade = Grade.C, reason = RejectReason.NONE, score = 52,
            ),
        )
        return UiState(
            settings = AppSettings(language = language, theme = "dark"),
            snapshot = RangesSnapshot("1798783025", "2027-01-01", ranges),
            selectedRanges = ranges.filter { !it.ipv6 }.map { it.cidr }.toSet(),
            phase = ScanPhase.DONE,
            total = 2000, sweepDone = 2000, sweepOpen = 148, resolvedDone = 2000,
            neighborDone = 212, neighborTotal = 212, elapsedSeconds = 74,
            verifyDone = 148, verifyTotal = 148,
            results = results,
            rejectedCounts = mapOf(
                RejectReason.TCP_TIMEOUT to 1700,
                RejectReason.TLS_HANDSHAKE to 92,
                RejectReason.NOT_CLOUDFRONT to 60,
            ),
            networkInfo = "Mobile",
            stage2Results = mapOf(
                "23.228.249.10" to Stage2Result(
                    ip = "23.228.249.10", wsUpgradeOk = true, tunnelOk = true,
                    stats = Stage2Stats(3, 3, 92, 9, 0),
                    downloadMbps = 24.6, uploadMbps = 9.8,
                    bytesIn = 1_572_864, bytesOut = 1_048_576,
                    samplesMs = listOf(86, 92, 104), connectMs = 164,
                )
            ),
            stage2Done = 1, stage2Total = 3,
        )
    }

    @Test fun homeFaDark() {
        paparazzi.snapshot(name = "home-fa-dark") {
            ScannerPreview(fakeState("fa"), dark = true, tab = 0)
        }
    }

    @Test fun rangesFaDark() {
        paparazzi.snapshot(name = "ranges-fa-dark") {
            ScannerPreview(fakeState("fa"), dark = true, tab = 2)
        }
    }

    @Test fun resultsFaDark() {
        paparazzi.snapshot(name = "results-fa-dark") {
            ScannerPreview(fakeState("fa"), dark = true, tab = 1)
        }
    }

    @Test fun settingsFaDark() {
        paparazzi.snapshot(name = "settings-fa-dark") {
            ScannerPreview(fakeState("fa"), dark = true, tab = 3)
        }
    }

    @Test fun homeEnLight() {
        paparazzi.snapshot(name = "home-en-light") {
            ScannerPreview(fakeState("en"), dark = false, tab = 0)
        }
    }

    @Test fun homeFaDarkScanning() {
        paparazzi.snapshot(name = "home-fa-dark-scanning") {
            ScannerPreview(
                fakeState("fa").copy(
                    scanning = true, phase = ScanPhase.VERIFY,
                    sweepDone = 1400, total = 2000, sweepOpen = 96, resolvedDone = 1250, elapsedSeconds = 31,
                    verifyDone = 71, verifyTotal = 96,
                    scanRatePerSec = 86, etaSeconds = 9, retrying = 0,
                ),
                dark = true, tab = 0,
            )
        }
    }

    @Test fun rangesEnLight() {
        paparazzi.snapshot(name = "ranges-en-light") {
            ScannerPreview(fakeState("en"), dark = false, tab = 2)
        }
    }

    @Test fun settingsEnLight() {
        paparazzi.snapshot(name = "settings-en-light") {
            ScannerPreview(fakeState("en"), dark = false, tab = 3)
        }
    }

    @Test fun resultsEnLight() {
        paparazzi.snapshot(name = "results-en-light") {
            ScannerPreview(fakeState("en"), dark = false, tab = 1)
        }
    }
}
