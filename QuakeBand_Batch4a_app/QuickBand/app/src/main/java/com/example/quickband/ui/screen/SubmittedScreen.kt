package com.example.quickband.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.quickband.ui.theme.*

data class SubmittedReport(
    val referenceNumber: String,
    val sentAt: String,
    val timestamp: String,
    val incident: String,
    val location: String,
)

/** Batch 3: Report sent (mockup "Report sent"). */
@Composable
fun SubmittedScreen(
    report: SubmittedReport,
    onProfile: () -> Unit,
    onTrackReport: () -> Unit,
    onHome: () -> Unit,
    onReports: () -> Unit,
    onMyWatch: () -> Unit,
    hasWatch: Boolean = false,
    modifier: Modifier = Modifier,
) {
    QbPage(scroll = false, gap = 0.dp, footer = {
        QbFooter {
            QbButton("Track my report", onTrackReport)
            QbButton("Back to home", onHome, kind = QbButtonKind.Ghost)
        }
    }) {
        QbResult("Report sent", "Responders can now see your report. Follow its progress in My reports.",
            rememberVectorPainter(Icons.Filled.Check), QbOkBg, QbOkText,
            listOf("Type" to report.incident, "Location" to report.location,
                "Sent" to listOf(report.timestamp, report.sentAt).filter { it.isNotBlank() }.joinToString(", "),
                "Reference" to report.referenceNumber.take(8).uppercase()))
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun SubmittedPreview() {
    QuickBandTheme {
        SubmittedScreen(SubmittedReport("5f2c9a1e-0000", "2:38 PM", "Today", "Trapped \u00b7 2", "Near San Isidro Gymnasium"),
            {}, {}, {}, {}, {})
    }
}
