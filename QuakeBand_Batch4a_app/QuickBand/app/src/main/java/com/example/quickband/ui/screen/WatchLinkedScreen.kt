package com.example.quickband.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.quickband.ui.theme.*

data class WatchLinkedScreenState(
    val deviceId: String = "QB-4821",
    val countdownSeconds: Int = 2,
    val progressFraction: Float = 0.72f,
    val batteryPercent: Int = 98,
    val isWatchWorking: Boolean = true,
)

/** Batch 3: watch linked (step 3 of 3). Moves on to Home by itself after a short countdown. */
@Composable
fun WatchLinkedScreen(
    state: WatchLinkedScreenState,
    modifier: Modifier = Modifier,
) {
    QbPage(scroll = false, gap = 0.dp) {
        QbResult("Watch linked",
            "Your watch calls for help when a fall or strong shaking is followed by no movement.",
            rememberVectorPainter(Icons.Filled.Check), QbOkBg, QbOkText,
            listOf("Watch" to state.deviceId,
                "Battery" to if (state.batteryPercent in 0..100) "${state.batteryPercent}%" else "Unknown",
                "Manual SOS" to "Tap the screen 3 times"),
            extra = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(progress = { state.progressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(), color = QbRedText, trackColor = QbLine2)
                    QbPara("Opening home in ${state.countdownSeconds} s…", center = true)
                }
            })
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun WatchLinkedScreenPreview() {
    QuickBandTheme { WatchLinkedScreen(WatchLinkedScreenState()) }
}
