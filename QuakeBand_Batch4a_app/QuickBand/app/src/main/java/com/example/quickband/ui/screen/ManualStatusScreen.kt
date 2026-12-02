package com.example.quickband.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.data.model.IncidentStatus
import com.example.quickband.data.model.requiresEvidence
import com.example.quickband.ui.theme.*

/** Batch 4: Mark located / attended / rescued (mockup "Mark located" and "Mark attended"). */
@Composable
internal fun ManualStatusScreen(detail: ResponseDetail, target: IncidentStatus, canUpdate: Boolean,
    onUpdate: () -> Unit, onBack: () -> Unit, onProfile: () -> Unit, message: String? = null,
    submitting: Boolean = false, photo: android.graphics.Bitmap? = null, preparingPhoto: Boolean = false,
    onPhoto: (android.net.Uri) -> Unit = {}, onRemovePhoto: () -> Unit = {}) {
    val next = target.displayName(detail.civilianReport)
    val title = if (detail.civilianReport) reportTitle(detail.reportType) else triggerTitle(detail.trigger)
    val explanation = when (target) {
        IncidentStatus.LOCATED -> if (detail.respondingUid.isBlank())
            "Confirm once your team has reached the person. You become the responder for this incident."
            else "Confirm once your team has reached the person."
        IncidentStatus.ATTENDED -> "Confirm once your team is with the person and giving help."
        IncidentStatus.RESCUED -> "Confirm once the person is safe and the rescue is complete."
        IncidentStatus.DETECTED -> "Confirm the incident has been recorded."
        IncidentStatus.FALSE_ALARM -> "Close this SOS as a false alarm."
    }
    QbPage(
        top = { QbTopBar("Mark ${next.lowercase()}", onBack, listOf(title, detail.location.takeIf { it.isNotBlank() && it != "Unavailable" })
            .filterNotNull().joinToString(" \u00b7 ")) },
        footer = {
            QbFooter {
                QbButton(if (submitting) "Saving update\u2026" else "Confirm ${next.lowercase()}", onUpdate,
                    enabled = canUpdate, loading = submitting)
                QbButton("Keep current status", onBack, kind = QbButtonKind.Ghost, enabled = !submitting)
            }
        },
        gap = 12.dp,
    ) {
        QbCard {
            Text("Status change", color = QbMuted, fontSize = 14.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                detail.stage?.let { QbStatusPill(if (detail.civilianReport) civilianStage(it.name) else it.name) }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = QbMuted)
                QbStatusPill(target.name)
            }
            Text(explanation, fontSize = 15.sp, lineHeight = 22.sp)
        }
        if (target.requiresEvidence) {
            Text(androidx.compose.ui.text.buildAnnotatedString {
                append("Photo proof")
                pushStyle(androidx.compose.ui.text.SpanStyle(color = QbRedText)); append(" *"); pop()
            }, Modifier.padding(start = 4.dp, top = 4.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            StagePhoto(target, photo, preparingPhoto, !submitting, onPhoto, onRemovePhoto)
            QbPara("Attended and rescued need a photo. Located does not.")
        } else QbNote("The head responder and the reporter see the change right away. No photo is needed for Located.")
        if (!message.isNullOrBlank()) QbCard(background = QbRaise, border = QbRaise) {
            Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 15.sp)
        }
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable private fun ManualStatusPreview() {
    QuickBandTheme {
        ManualStatusScreen(ResponseDetail("id", "", "Near San Isidro Gymnasium", "SQ_2", "SQ_2 \u00b7 BFP-0003", "", "", "", "",
            IncidentStatus.LOCATED, "", civilianReport = true, reportType = "Trapped"), IncidentStatus.ATTENDED, false, {}, {}, {})
    }
}
