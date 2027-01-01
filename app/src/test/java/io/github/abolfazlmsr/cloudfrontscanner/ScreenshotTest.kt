package io.github.abolfazlmsr.cloudfrontscanner

import android.app.Application
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import io.github.abolfazlmsr.cloudfrontscanner.ui.ScannerApp
import io.github.abolfazlmsr.cloudfrontscanner.ui.ScannerViewModel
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
        val app = paparazzi.context.applicationContext as Application
        val vm = ScannerViewModel(app)
        paparazzi.snapshot(name = "home-fa-dark") {
            ScannerApp(viewModel = vm)
        }
    }
}
