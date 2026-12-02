package com.example.quickband.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.R
import com.example.quickband.ui.theme.*

/** Who is responding to an incident, as shown on the card. */
internal enum class ClaimState { Nobody, You, Other }

/** One row of Team incidents. [status] is the stored stage name (DETECTED…RESCUED). */
internal data class Assignment(val id: String, val beacon: Boolean, val title: String, val meta: String,
    val status: String, val claim: ClaimState, val urgent: Boolean = false, val responder: String = "",
    /** Offline change not confirmed by the server yet: the pill says "Saved offline". */
    val pending: Boolean = false)

/** Batch 4: Team incidents, the responder's landing tab (mockup "Team incidents"). */
@Composable
internal fun AssignedIncidentsScreen(
    state: AssignmentState, onFilter: (Int) -> Unit, onIncidents: () -> Unit, onBack: () -> Unit, onIncident: (String) -> Unit = {},
    onProximity: () -> Unit = {}, onHistory: () -> Unit = {}, onProfile: () -> Unit = {},
    onViewSync: (String) -> Unit = {}, onDismissSync: (String) -> Unit = {},
) {
    QbLazyPage(
        top = { QbLogoBar { if (state.cached) QbChip("Offline", QbRaise, QbMuted, QbMuted) else QbChip("Online", QbOkBg, QbOkText, Color(0xFF34D399)) } },
        bottomNav = { ResponderNav(0, {}, onProximity, onHistory, onProfile) },
        gap = 12.dp,
    ) {
        item(key = "header") {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text(state.squad, color = QbMuted, fontSize = 14.sp)
                Text("Team incidents", Modifier.semantics { heading() }, color = QbInk, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        items(state.notices, key = { "sync:" + it.id }) { n -> SyncNoticeCard(n, { onViewSync(n.id) }, { onDismissSync(n.id) }) }
        item(key = "filter") {
            QbSegmented(listOf("All (${state.counts[0]})", "Beacon (${state.counts[1]})", "Reports (${state.counts[2]})"), state.selected, onFilter)
        }
        if (state.message.isNotBlank()) item(key = "message") { QbCard { Text(state.message, color = QbMuted, fontSize = 15.sp) } }
        items(state.rows, key = { it.id }) { row -> IncidentCard(row) { onIncident(row.id) } }
    }
}

/** "Offline update sent": an offline status change reached the server (green), or was not saved (red). */
@Composable
private fun SyncNoticeCard(n: SyncNotice, onView: () -> Unit, onDismiss: () -> Unit) {
    val fg = if (n.sent) QbOkText else Color(0xFFFFC2C4)
    QbCard(background = if (n.sent) QbOkBg else QbRedBg, border = if (n.sent) QbOkBg else QbRedLine, padding = 14.dp, gap = 8.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (n.sent) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, Modifier.size(22.dp), tint = fg)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (n.sent) "Offline update sent" else "Offline update not saved", color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(if (n.sent) "${n.title} marked ${n.stage}" else "${n.title} is still ${n.current}. Open it and try again.",
                    color = QbInk, fontSize = 14.sp)
            }
            IconButton(onDismiss, Modifier.size(48.dp)) { Icon(Icons.Filled.Close, "Dismiss", tint = QbMuted) }
        }
        QbButton("View", onView, kind = QbButtonKind.Ghost)
    }
}

/** Incident card used by Team incidents and History. */
@Composable
internal fun IncidentCard(row: Assignment, onClick: () -> Unit) {
    val kindColor = if (row.beacon) QbRedText else QbMuted
    QbCard(onClick = onClick, border = if (row.urgent) QbRed else QbLine, borderWidth = if (row.urgent) 2.dp else 1.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (row.beacon) painterResource(R.drawable.ic_responder_radar) else rememberVectorPainter(Icons.AutoMirrored.Filled.List),
                null, Modifier.size(16.dp), tint = kindColor)
            Spacer(Modifier.width(6.dp))
            Text(if (row.beacon) "BEACON SOS" else "CIVILIAN REPORT", Modifier.weight(1f), color = kindColor,
                fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            QbStatusPill(when { row.pending -> "PENDING"; !row.beacon -> civilianStage(row.status); else -> row.status })
        }
        Text(row.title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(row.meta, color = QbMuted, fontSize = 14.sp)
        if (row.status != "RESCUED" && row.status != "FALSE_ALARM") when (row.claim) {
            ClaimState.Nobody -> QbChip("Nobody responding", QbRedBg, Color(0xFFFFC2C4))
            ClaimState.You -> QbChip("You are responding", Color(0xFF14254A), Color(0xFFA5C4FF))
            ClaimState.Other -> QbChip("${row.responder.ifBlank { "Another responder" }} is responding", QbRaise, QbMuted)
        }
    }
}

/** Responder bottom navigation: Incidents, Find beacon, History, Profile. */
@Composable
internal fun ResponderNav(active: Int, onIncidents: () -> Unit, onFind: () -> Unit, onHistory: () -> Unit, onProfile: () -> Unit) {
    QbBottomNav(listOf(
        QbNavItem("Incidents", rememberVectorPainter(Icons.AutoMirrored.Filled.List), onIncidents),
        QbNavItem("Find beacon", painterResource(R.drawable.ic_responder_radar), onFind),
        QbNavItem("History", painterResource(R.drawable.ic_responder_clipboard), onHistory),
        QbNavItem("Profile", rememberVectorPainter(Icons.Filled.Person), onProfile),
    ), active)
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun AssignedIncidentsPreview() {
    QuickBandTheme {
        AssignedIncidentsScreen(AssignmentState(listOf(
            Assignment("1", true, "Fall detected \u00b7 Juan Dela Cruz", "Pulse 72 bpm \u00b7 Signal \u221262 dBm \u00b7 4 min ago", "DETECTED", ClaimState.Nobody, true),
            Assignment("2", false, "Person trapped \u00b7 2 people", "Near San Isidro Gymnasium \u00b7 18 min ago", "LOCATED", ClaimState.You)),
            listOf(2, 1, 1), squad = "BFP Special Rescue Force", message = ""), {}, {}, {})
    }
}
