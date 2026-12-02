package com.example.quickband.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.quickband.data.model.IncidentStatus
import com.example.quickband.ui.theme.*

internal data class StatusReceipt(val incident: String, val location: String, val stage: IncidentStatus,
    val time: String, val unit: String, val squad: String, val confirmation: String,
    val timeNote: String, val ownerUid: String? = null) : java.io.Serializable

/** Confirmation text for an update that was saved offline and reached the server later. */
internal const val OFFLINE_SENT = "Saved offline, sent after reconnecting"

/** Batch 4: Status updated (mockup "Status updated"). */
@Composable
internal fun StatusSubmittedScreen(receipt: StatusReceipt, onReturn: () -> Unit, onAll: () -> Unit, onProfile: () -> Unit, onSyncDetails: () -> Unit = {}) {
    QbPage(scroll = false, gap = 0.dp, footer = {
        QbFooter {
            QbButton("Back to incidents", onAll)
            if (receipt.stage != IncidentStatus.RESCUED) QbButton("Back to this incident", onReturn, kind = QbButtonKind.Ghost)
            QbButton("Sync details", onSyncDetails, kind = QbButtonKind.Ghost)
        }
    }) {
        val late = receipt.confirmation == OFFLINE_SENT
        QbResult(if (late) "Offline update sent" else "Status updated",
            if (late) "The change you saved without a signal reached the server. The head responder and the reporter can now see it."
            else "The head responder and the reporter can now see this change.",
            rememberVectorPainter(Icons.Filled.Check), Color(0xFF14254A), Color(0xFFA5C4FF),
            listOf("Location" to receipt.location.ifBlank { "\u2014" }, "New status" to receipt.stage.displayName(),
                "Updated by" to listOf(receipt.unit, receipt.time).filter { it.isNotBlank() }.joinToString(", ")),
            extra = { if (!late) QbNote("No signal? The update stays on this phone and sends when you reconnect.") })
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable private fun StatusSubmittedPreview() {
    QuickBandTheme {
        StatusSubmittedScreen(StatusReceipt("id", "Near San Isidro Gymnasium", IncidentStatus.ATTENDED, "3:06 PM", "BFP-0003", "SQ_2",
            "Status update confirmed by server", "Server timestamp"), {}, {}, {})
    }
}
