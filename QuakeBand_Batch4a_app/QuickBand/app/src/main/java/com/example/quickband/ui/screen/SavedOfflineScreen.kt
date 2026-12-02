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

/** Batch 4: the update is saved on this phone and waits for a signal. */
@Composable
internal fun SavedOfflineScreen(receipt: StatusReceipt, onReturn: () -> Unit, onAssignments: () -> Unit, onProfile: () -> Unit) {
    QbPage(scroll = false, gap = 0.dp, footer = {
        QbFooter {
            QbButton("Back to incidents", onAssignments)
            QbButton("Back to this incident", onReturn, kind = QbButtonKind.Ghost)
        }
    }) {
        QbResult("Saved on your phone", "No signal right now. The update sends by itself when the phone reconnects.",
            rememberVectorPainter(Icons.Filled.Refresh), QbRaise, Color(0xFFD1D5DB),
            listOf("Location" to receipt.location.ifBlank { "\u2014" }, "New status" to receipt.stage.displayName(),
                "Status" to "Waiting for signal", "Saved" to receipt.time))
    }
}
