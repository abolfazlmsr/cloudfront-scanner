package io.github.abolfazlmsr.cloudfrontscanner

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import io.github.abolfazlmsr.cloudfrontscanner.ui.ScannerApp
import org.junit.Rule
import org.junit.Test

class ScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6,
        theme = "android:Theme.Material.NoActionBar",
    )

    @Test
    fun homeFaDark() {
        paparazzi.snapshot(name = "home-fa-dark") {
            ScannerApp()
        }
    }
}
