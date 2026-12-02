package com.example.quickband.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.ui.theme.*

internal enum class UpdatePhase { Complete, Current, Pending }
internal data class CivilianUpdate(val title: String, val detail: String, val time: String, val phase: UpdatePhase)
internal data class CivilianStatus(val callsign: String, val team: String, val crew: String, val updates: List<CivilianUpdate>)

/** Batch 3: Report status (mockup "Report status"): headline card and a 5-step timeline. */
@Composable
internal fun CivilianStatusScreen(state: CivilianStatusUiState, onBack: () -> Unit, onCall: () -> Unit) {
    val index = qbStageIndex(state.stage)
    val headline = when (index) {
        0 -> if (state.assigned) "A rescue team is assigned" else "Responders received your report"
        1 -> "Rescuers found the location"
        2 -> "Help is being given"
        3 -> "Everyone is safe"
        else -> state.message ?: "Loading\u2026"
    }
    QbPage(top = { QbTopBar("Report status", onBack) }) {
        QbCard(padding = 18.dp) {
            if (index >= 0) QbStatusPill(civilianStage(state.stage.orEmpty())) else QbStatusPill(if (state.message == "Waiting to sync.") "Saved offline" else "Unknown")
            Text(headline, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
            if (state.summary.isNotBlank()) Text(state.summary, color = QbMuted, fontSize = 15.sp, lineHeight = 22.sp)
            if (state.cached) Text("Last known status. Connect to refresh.", color = QbMuted, fontSize = 13.sp)
        }
        if (index >= 0) QbCard(padding = 18.dp, gap = 0.dp) {
            QbSection("Progress")
            Spacer(Modifier.height(10.dp))
            // Reported is always done once the report exists; the team step is done when the head assigns a team.
            val steps = listOf(
                Triple("Reported", listOf(state.submitted, "Received by responders").filter { it.isNotBlank() }.joinToString(" \u00b7 "), true),
                Triple("Rescue team assigned", "BFP Special Rescue Force", state.assigned || index >= 1),
                Triple("Located", "Rescuers are on site", index >= 1),
                Triple("Attended", "Help is being given", index >= 2),
                Triple("Rescued", "Everyone is safe", index >= 3),
            )
            val current = steps.indexOfLast { it.third }
            steps.forEachIndexed { i, (title, detail, done) ->
                val now = i == current && index < 3
                Step(title, if (now && state.updated.isNotBlank() && i > 0) "${state.updated} \u00b7 $detail" else detail,
                    when { now -> StepState.Now; done -> StepState.Done; else -> StepState.Todo }, last = i == steps.lastIndex)
            }
        }
        Spacer(Modifier.height(4.dp))
        QbSosStrip("Situation getting worse?", onCall)
    }
}

private enum class StepState { Done, Now, Todo }

@Composable
private fun Step(title: String, sub: String, state: StepState, last: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.width(26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (state) {
                StepState.Done -> Box(Modifier.size(26.dp).background(Color(0xFFE8EAEE), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Check, null, Modifier.size(15.dp), tint = Color(0xFF111827))
                }
                StepState.Now -> Box(Modifier.size(26.dp).background(Color(0xFF3A2A0E), CircleShape).padding(5.dp)
                    .background(Color(0xFFF59E0B), CircleShape))
                StepState.Todo -> Box(Modifier.size(26.dp).border(2.dp, QbLine2, CircleShape))
            }
            if (!last) Box(Modifier.width(2.dp).height(30.dp).background(if (state == StepState.Done) Color(0xFFE8EAEE) else QbLine2))
        }
        Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                color = when (state) { StepState.Done -> QbInk; StepState.Now -> Color(0xFFFCD34D); StepState.Todo -> QbMuted })
            Text(sub, color = QbMuted, fontSize = 14.sp)
        }
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun StatusPreview() {
    QuickBandTheme {
        CivilianStatusScreen(CivilianStatusUiState(stage = "LOCATED", summary = "Trapped \u00b7 2 people \u00b7 Near San Isidro Gymnasium",
            assigned = true, submitted = "2:38 PM", updated = "2:58 PM"), {}, {})
    }
}
