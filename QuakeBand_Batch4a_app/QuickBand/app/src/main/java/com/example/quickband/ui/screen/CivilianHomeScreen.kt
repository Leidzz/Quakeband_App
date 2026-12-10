package com.example.quickband.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

data class HomeNotice(val title: String, val detail: String)

/** One report in Home and My reports. [status] is the stored stage, or PENDING when not synced yet. */
data class CivilianReportRow(val id: String, val title: String, val place: String, val time: String, val status: String)

data class CivilianHomeState(
    val hasWatch: Boolean = true,
    val greeting: String = "Good afternoon, Juan!",
    val monitoringStatus: String = "Your watch is monitoring for impact.",
    val showNoSignal: Boolean = false,
    val watchId: String = "QB-4821",
    val connection: String = "Connected",
    val lastUpdate: String = "Just now",
    val batteryPercent: Int? = 88,
    /** "live", "as of 5 minutes ago", or blank. */
    val batteryNote: String = "live",
    /** v9: live blood oxygen % from the watch beacon, or null (no reading, or not live). */
    val spo2Percent: Int? = null,
    /** Live heart rate (bpm) from the watch beacon, or null (no reading, or not live). */
    val heartRate: Int? = null,
    /** Shown under the battery when it is not live, e.g. "Tap to see live battery". */
    val liveHint: String? = null,
    val watchStatus: String = "Watch is working",
    val reportNotice: HomeNotice? = null,
    val safetyNotice: HomeNotice? = HomeNotice(
        "During shaking: drop, cover, hold on", "Get under sturdy furniture and protect your head and neck.",
    ),
    val name: String = "",
    val contact: String = "",
    val latest: CivilianReportRow? = null,
    val reports: List<CivilianReportRow> = emptyList(),
)

/** Batch 3: civilian Home, with or without a watch (mockup "Home with a watch" / "Home without a watch"). */
@Composable
fun CivilianHomeScreen(
    modifier: Modifier = Modifier,
    state: CivilianHomeState = CivilianHomeState(),
    onProfile: () -> Unit = {},
    onReportIncident: () -> Unit = {},
    onDismissReport: () -> Unit = {},
    onDismissSafetyTip: () -> Unit = {},
    onCall911: () -> Unit = {},
    onHome: () -> Unit = {},
    onReports: () -> Unit = {},
    onMyWatch: () -> Unit = {},
    onOpenReport: (String) -> Unit = {},
) {
    val badge: (@Composable () -> Unit)? = if (state.hasWatch) null else { { QbChip("No watch", QbRaise, QbMuted) } }
    QbPage(
        top = { QbLogoBar(badge) },
        bottomNav = { CivilianNav(0, onHome, onReports, onProfile) },
    ) {
        Column(Modifier.padding(start = 4.dp, top = 4.dp)) {
            Text(state.greeting.substringBefore(',').substringBefore('!').ifBlank { "Welcome" }, color = QbMuted, fontSize = 14.sp)
            Text(state.name.ifBlank { if (state.hasWatch) "Watch owner" else "Civilian" }, Modifier.semantics { heading() },
                color = QbInk, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        if (state.showNoSignal) QbCard(background = Color352A12, border = Color352A12) {
            Text("You are offline. Reports you send now are saved and sent when you reconnect.", color = AmberText, fontSize = 14.sp)
        }
        if (state.hasWatch) WatchCard(state, onMyWatch)
        QbBigAction("Report an incident", "Trapped, collapse, injured or missing", rememberVectorPainter(Icons.Filled.Warning), onReportIncident)
        QbSection(if (state.hasWatch) "Latest report" else "Your reports")
        val latest = state.latest
        if (latest == null) QbCard {
            Text("No reports yet", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text("Reports you send appear here with their status.", color = QbMuted, fontSize = 14.sp)
        } else ReportCard(latest, showProgress = true) { onOpenReport(latest.id) }
        state.safetyNotice?.let { tip ->
            QbCard {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Filled.Info, null, tint = QbRedText)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tip.title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(tip.detail, color = QbMuted, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
            }
        }
        QbSosStrip(onCall = onCall911)
    }
}

private val Color352A12 = androidx.compose.ui.graphics.Color(0xFF352A12)
private val AmberText = androidx.compose.ui.graphics.Color(0xFFF2C26B)

@Composable
private fun WatchCard(state: CivilianHomeState, onClick: () -> Unit) {
    QbCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(46.dp).background(QbRedBg, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_home_watch), null, tint = QbRedText)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("My watch · ${state.watchId}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                val battery = state.batteryPercent?.let { pct -> listOf("Battery $pct%", state.heartRate?.let { "Pulse $it bpm" }.orEmpty(), state.spo2Percent?.let { "SpO2 $it%" }.orEmpty(), state.batteryNote).filter { it.isNotBlank() }.joinToString(" · ") }
                    ?: "Battery unknown"
                Text(battery, color = if (state.batteryPercent != null && state.batteryNote == "live") QbOkText else QbMuted, fontSize = 14.sp)
                Text("Tap its screen 3 times to send an SOS", color = QbMuted, fontSize = 14.sp)
                state.liveHint?.let { Text(it, color = QbRedText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
            val ok = state.watchStatus == "Watch is working"
            QbChip(if (ok) "Linked" else "Check", if (ok) QbOkBg else QbRaise, if (ok) QbOkText else QbMuted)
        }
    }
}

/** Report card used by Home and My reports. */
@Composable
internal fun ReportCard(row: CivilianReportRow, showProgress: Boolean, onClick: () -> Unit) {
    QbCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(row.title, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            QbStatusPill(if (row.status == "PENDING") "Saved offline" else civilianStage(row.status))
        }
        Text("${row.place} · ${row.time}", color = QbMuted, fontSize = 14.sp)
        if (showProgress && row.status != "PENDING") QbProgress(qbStageIndex(row.status))
        if (showProgress) Text("View status", color = QbRedText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** Civilian bottom navigation: Home, My reports, Profile. */
@Composable
internal fun CivilianNav(active: Int, onHome: () -> Unit, onReports: () -> Unit, onProfile: () -> Unit) {
    QbBottomNav(listOf(
        QbNavItem("Home", rememberVectorPainter(Icons.Filled.Home), onHome),
        QbNavItem("My reports", rememberVectorPainter(Icons.AutoMirrored.Filled.List), onReports),
        QbNavItem("Profile", rememberVectorPainter(Icons.Filled.Person), onProfile),
    ), active)
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun CivilianHomePreview() {
    QuickBandTheme {
        CivilianHomeScreen(state = CivilianHomeState(name = "Juan Dela Cruz",
            latest = CivilianReportRow("1", "Person trapped · 2 people", "Near San Isidro Gymnasium", "14 min ago", "LOCATED")))
    }
}
