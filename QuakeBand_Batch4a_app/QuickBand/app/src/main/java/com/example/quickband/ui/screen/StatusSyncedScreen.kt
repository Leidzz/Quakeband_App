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

/** Batch 4: sync details of a status update (who, when, how it was confirmed). */
@Composable
internal fun StatusSyncedScreen(receipt: StatusReceipt, onReturn: () -> Unit, onAll: () -> Unit,
    onProfile: () -> Unit, meshAcknowledgement: String? = null, responderSubtitle: String = receipt.squad) {
    QbPage(top = { QbTopBar("Sync details", onReturn) }, footer = { QbFooter { QbButton("Back to incidents", onAll) } }) {
        QbCard(padding = 14.dp, gap = 0.dp) {
            QbRow("Incident", receipt.incident.take(28))
            QbRow("Location", receipt.location.ifBlank { "\u2014" })
            QbRow("New status", receipt.stage.displayName())
            QbRow("Responder", receipt.unit.ifBlank { "\u2014" })
            QbRow("Team", responderSubtitle.ifBlank { "\u2014" })
            QbRow("Time", receipt.time)
            QbRow("Time source", receipt.timeNote)
            QbRow("Confirmation", meshAcknowledgement ?: receipt.confirmation, last = true)
        }
        QbPara("Every change is also saved in the incident's status history, which the dashboard shows in the activity feed.")
    }
}
