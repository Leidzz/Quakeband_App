package com.example.quickband.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.R
import com.example.quickband.ui.theme.*

/** Batch 3: My reports. Every report this civilian sent, newest first, with All / Active / Done. */
@Composable
fun ReportHistoryScreen(
    state: CivilianHomeState,
    onOpenReport: (String) -> Unit,
    onHome: () -> Unit,
    onProfile: () -> Unit,
) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val rows = remember(state.reports, filter) {
        state.reports.filter { when (filter) { 1 -> it.status != "RESCUED"; 2 -> it.status == "RESCUED"; else -> true } }
    }
    QbLazyPage(top = { QbLogoBar() }, bottomNav = { CivilianNav(1, onHome, {}, onProfile) }) {
        item(key = "heading") { QbHeading("My reports") }
        item(key = "filter") { QbSegmented(listOf("All", "Active", "Done"), filter, { filter = it }) }
        if (rows.isEmpty()) item(key = "empty") {
            QbCard {
                Text(if (state.reports.isEmpty()) "No reports yet" else "Nothing here", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(if (state.reports.isEmpty()) "Reports you send appear here with their status." else "Try another filter.",
                    color = QbMuted, fontSize = 14.sp)
            }
        }
        items(rows, key = { it.id }) { row -> ReportCard(row, showProgress = false) { onOpenReport(row.id) } }
    }
}

/** Batch 3: civilian Profile with Log out. Watch owners' details are managed by the responder office. */
@Composable
fun CivilianProfileScreen(
    state: CivilianHomeState,
    onLogout: () -> Unit,
    onHome: () -> Unit,
    onReports: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    val name = state.name.ifBlank { "Anonymous reporter" }
    QbPage(top = { QbLogoBar() }, bottomNav = { CivilianNav(2, onHome, onReports, {}) }) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(60.dp).background(QbRedBg, CircleShape), contentAlignment = Alignment.Center) {
                Text(name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }.ifBlank { "?" },
                    color = QbRedText, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            }
            Column {
                Text(name, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(if (state.hasWatch) "Watch owner" else "Civilian, no watch", color = QbMuted, fontSize = 14.sp)
            }
        }
        QbCard(padding = 14.dp, gap = 0.dp) {
            QbRow("Contact number", state.contact.ifBlank { "Not given" }, rememberVectorPainter(Icons.Filled.Phone))
            QbRow("Reports sent", state.reports.size.toString(), rememberVectorPainter(Icons.Filled.Person), last = !state.hasWatch)
            if (state.hasWatch) QbRow("Watch", state.watchId, painterResource(R.drawable.ic_home_watch), last = true)
        }
        QbPara(if (state.hasWatch) "Your responder office updates these details."
            else "Without a watch, only your name and number are kept. Logging out hides your reports on this phone.")
        Spacer(Modifier.height(8.dp))
        if (!confirm) QbButton("Log out", { confirm = true }, kind = QbButtonKind.Line,
            icon = rememberVectorPainter(Icons.AutoMirrored.Filled.ExitToApp))
        else {
            QbNote(if (state.hasWatch) "Log out of this phone? You can sign in again with your email and password."
                else "Log out? You will not see your past reports on this phone again.")
            QbButton("Yes, log out", onLogout)
            QbButton("Cancel", { confirm = false }, kind = QbButtonKind.Ghost)
        }
    }
}

@Preview(widthDp = 393, heightDp = 852)
@Composable
private fun ProfilePreview() {
    QuickBandTheme { CivilianProfileScreen(CivilianHomeState(name = "Juan Dela Cruz", contact = "0912 345 6789"), {}, {}, {}) }
}
