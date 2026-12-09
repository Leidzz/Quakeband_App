package com.example.quickband.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.R
import com.example.quickband.data.model.IncidentStatus
import com.example.quickband.ui.theme.*

internal data class ResponseDetail(
    val incidentId: String, val beacon: String, val location: String, val squad: String,
    val identity: String, val zone: String, val priority: String, val signal: String,
    val strength: String, val stage: IncidentStatus?, val activity: String,
    val person: String = "Identity unavailable", val band: String = "Unavailable",
    val blood: String = "Unavailable", val allergy: String = "Unavailable",
    val radio: String = "BLE", val signalNote: String = "Last beacon reading",
    val stageNote: String? = null,
    val civilianReport: Boolean = false, val reportType: String = "", val notes: String = "", val hasDevice: Boolean = false,
    val latitude: Double? = null, val longitude: Double? = null,
    /** Trigger, pulse and battery saved on a beacon incident, and when it was last detected. */
    val vitals: String = "", val vitalsNote: String = "",
    // Batch 4
    val respondingUid: String = "", val respondingMe: Boolean = false, val people: String = "",
    val reporterName: String = "", val reporterContact: String = "",
    val trigger: String = "", val pulse: Int? = null, val battery: Int? = null, val rssi: Int? = null, val lastDetected: Long? = null,
    val landmark: String = "", val barangay: String = "", val respondingName: String = "",
    /** v6: reason given when it was closed as a false alarm. */
    val falseAlarmReason: String = "",
) : java.io.Serializable {
    val nextStage get() = stage?.takeUnless { it.closed }?.let { IncidentStatus.stages.getOrNull(it.ordinal + 1) }
    val signalFraction get() = signal.substringBefore(" ").replace('\u2212', '-').toIntOrNull()
        ?.let { ((it + 100) / 60f).coerceIn(0f, 1f) }
}

internal fun IncidentStatus.displayName(civilianReport: Boolean = false) = when {
    civilianReport && this == IncidentStatus.DETECTED -> "Reported"
    this == IncidentStatus.FALSE_ALARM -> "False alarm"
    else -> name.lowercase().replaceFirstChar { it.uppercase() }
}

internal fun triggerTitle(trigger: String) = when (trigger) {
    "FALL" -> "Fall detected"; "QUAKE" -> "Strong quake, no motion"; "MANUAL" -> "Manual SOS"; else -> "Beacon SOS"
}

internal fun reportTitle(type: String) = when (type) {
    "Trapped" -> "Person trapped"; "Collapse" -> "Structural collapse"; "Missing" -> "Missing person"; "" -> "Civilian report"; else -> type
}

/**
 * Batch 4: incident detail (mockup "Beacon SOS" and "Civilian report"). "I'm responding" claims the
 * incident; after that the main button moves it to the next stage.
 */
@Composable
internal fun IncidentResponseScreen(detail: ResponseDetail, onBack: () -> Unit, onProfile: () -> Unit,
    onAdvance: (() -> Unit)? = null, onFind: (() -> Unit)? = null, onClaim: (() -> Unit)? = null, claiming: Boolean = false,
    photos: List<android.graphics.Bitmap> = emptyList(), photoTimes: List<String> = emptyList(), onFalseAlarm: ((String) -> Unit)? = null, closing: Boolean = false) {
    val beacon = !detail.civilianReport
    val stage = detail.stage
    val next = detail.nextStage
    val nobody = detail.respondingUid.isBlank()
    val context = LocalContext.current
    var zoom by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    zoom?.let { bmp ->
        // Tap a photo to see it full screen; tap again or press back to close.
        // Full-screen viewer: fills the whole screen (not the small default dialog). Pinch to zoom, drag to pan.
        androidx.compose.ui.window.Dialog(onDismissRequest = { zoom = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                androidx.compose.foundation.Image(bmp.asImageBitmap(), "Reporter photo",
                    Modifier.fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoomBy, _ ->
                                scale = (scale * zoomBy).coerceIn(1f, 5f)
                                offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero else offset + pan
                            }
                        }
                        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                IconButton({ zoom = null }, Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp)) {
                    Box(Modifier.size(40.dp).background(Color.Black.copy(alpha = .55f), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                        Icon(androidx.compose.material.icons.Icons.Filled.Close, "Close photo", tint = Color.White)
                    }
                }
                Text("Pinch to zoom", Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp),
                    color = Color.White.copy(alpha = .7f), fontSize = 13.sp)
            }
        }
    }
    QbPage(
        top = { QbTopBar(if (beacon) "Beacon SOS" else "Civilian report", onBack, detail.incidentId) },
        footer = {
            if (stage != null && !stage.closed) QbFooter {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (beacon && onFind != null && stage == IncidentStatus.DETECTED)
                        QbButton("Guide me", onFind, Modifier.weight(1f), QbButtonKind.Line, painterResource(R.drawable.ic_responder_radar))
                    when {
                        nobody && onClaim != null -> QbButton("I'm responding", onClaim, Modifier.weight(1f), loading = claiming)
                        next != null -> QbButton("Mark ${next.displayName(detail.civilianReport).lowercase()}", { onAdvance?.invoke() },
                            Modifier.weight(1f), enabled = onAdvance != null)
                    }
                }
            }
        },
        gap = 12.dp,
    ) {
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (beacon) triggerTitle(detail.trigger) else reportTitle(detail.reportType), Modifier.weight(1f),
                    fontSize = 24.sp, fontWeight = FontWeight.Bold)
                if (stage != null) QbStatusPill(if (beacon) stage.name else civilianStage(stage.name))
            }
            Text(if (beacon) listOf(detail.person.takeUnless { it.startsWith("Identity") || it.startsWith("Checking") },
                    detail.beacon.takeIf { it.isNotBlank() && it != "Unavailable" }?.let { "Watch $it" }).filterNotNull().joinToString(" \u00b7 ")
                else listOfNotNull(detail.people.takeIf { it.isNotBlank() }?.let { if (it == "1") "1 person" else "$it people" },
                    "reported ${detail.activity}").joinToString(" \u00b7 "),
                color = QbMuted, fontSize = 15.sp)
            detail.stageNote?.let { Text(it, color = Color(0xFFFCD34D), fontSize = 14.sp) }
        }
        QbCard(gap = 8.dp) {
            QbProgress(stage?.takeUnless { it == IncidentStatus.FALSE_ALARM }?.ordinal ?: -1)
            Row {
                IncidentStatus.stages.forEach { s ->
                    Text(s.displayName(detail.civilianReport), Modifier.weight(1f), fontSize = 12.sp,
                        color = if (s == stage) QbStepColors[s.ordinal] else QbMuted,
                        fontWeight = if (s == stage) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Start)
                }
            }
        }
        if (beacon) {
            QbCard {
                QbSection("Latest beacon reading")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("Pulse", detail.pulse?.toString() ?: "\u2014", "bpm", Modifier.weight(1f))
                    Stat("Signal", detail.rssi?.toString()?.replace('-', '\u2212') ?: "\u2014", "dBm", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("Watch battery", detail.battery?.let { "$it%" } ?: "\u2014", "", Modifier.weight(1f))
                    Stat("Last detected", detail.lastDetected?.let {
                        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it)) } ?: "\u2014", "", Modifier.weight(1f))
                }
                Text("Pulse is supplementary, not a medical reading.", color = QbMuted, fontSize = 13.sp)
            }
        } else {
            // What the civilian typed comes first: it is what rescuers read on the way.
            QbCard(padding = 14.dp, gap = 0.dp) {
                QbSection("Where")
                Spacer(Modifier.height(4.dp))
                QbRow("Landmark or street", detail.landmark.ifBlank { "Not given" })
                QbRow("Barangay", detail.barangay.ifBlank { "Not given" })
                QbRow("Phone GPS", if (detail.latitude != null && detail.longitude != null)
                    "%.5f, %.5f".format(detail.latitude, detail.longitude) else "Not shared", last = true)
            }
            QbCard {
                QbSection("Map")
                IncidentLocationMap(detail)
            }
            QbCard {
                QbSection("From the reporter")
                Text(detail.notes.ifBlank { "No notes." }, fontSize = 15.sp, lineHeight = 22.sp, color = if (detail.notes.isBlank()) QbMuted else QbInk)
                if (photos.isEmpty()) Text("No photos.", color = QbMuted, fontSize = 14.sp)
                else {
                    // Full-width photos so rescuers can actually see the scene. Tap to open full screen.
                    photos.forEachIndexed { i, bmp ->
                        androidx.compose.foundation.Image(bmp.asImageBitmap(), "Reporter photo ${i + 1}",
                            Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(12.dp)).qbOpen { zoom = bmp },
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        photoTimes.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { Text(it, color = QbMuted, fontSize = 13.sp) }
                    }
                    Text("Tap a photo to see it full screen.", color = QbMuted, fontSize = 13.sp)
                }
                val number = detail.reporterContact
                HorizontalDividerQb()
                Text("Reporter", color = QbMuted, fontSize = 13.sp)
                Text(detail.reporterName.ifBlank { "Anonymous reporter" }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(number.ifBlank { "No number given" }, color = QbMuted, fontSize = 15.sp)
                if (number.isNotBlank()) QbButton("Call back $number", { dialNumber(context, number) },
                    kind = QbButtonKind.Ghost, icon = rememberVectorPainter(Icons.Filled.Call))
            }
        }
        QbCard(padding = 14.dp, gap = 0.dp) {
            QbRow("Responding", when { nobody -> "Nobody yet"; detail.respondingMe -> "You"
                else -> detail.respondingName.ifBlank { "Another responder" } },
                painterResource(R.drawable.ic_responder_shield), last = !beacon)
            if (beacon) QbRow("Watch owner", detail.person, rememberVectorPainter(Icons.Filled.Person), last = true)
        }
        if (nobody && stage != null && !stage.closed)
            QbNote("Press I'm responding to take this incident. The head responder and your team see it right away.")
        if (stage == IncidentStatus.FALSE_ALARM)
            QbNote("Closed as a false alarm." + detail.falseAlarmReason.takeIf { it.isNotBlank() }?.let { " Reason: $it" }.orEmpty() +
                " Only the head responder can reopen it.")
        // v6: close a beacon SOS as a false alarm (after a confirmation). Kept out of the footer so it is not tapped by mistake.
        if (beacon && onFalseAlarm != null && stage != null && !stage.closed) {
            var asking by remember { mutableStateOf(false) }
            QbButton("False alarm", { asking = true }, kind = QbButtonKind.Ghost, loading = closing)
            if (asking) FalseAlarmDialog(onConfirm = { reason -> asking = false; onFalseAlarm(reason) }, onDismiss = { asking = false })
        }
    }
}

/** "Mark as false alarm?" with an optional reason. */
@Composable
private fun FalseAlarmDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var reason by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(onDismissRequest = onDismiss, containerColor = QbSurface,
        titleContentColor = QbInk, textContentColor = QbMuted,
        title = { Text("Mark as false alarm?", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("This closes the incident. It stays in History and on the dashboard. Only the head responder can reopen it.",
                    fontSize = 15.sp, lineHeight = 21.sp)
                QbField("Reason (optional)", reason, { reason = it.take(300) }, placeholder = "e.g. pressed by a child", singleLine = false)
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton({ onConfirm(reason) }, Modifier.heightIn(min = 48.dp)) {
                Text("Yes, false alarm", color = QbRedText, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text("Cancel", color = QbInk) }
        })
}

@Composable
private fun Stat(label: String, value: String, unit: String, modifier: Modifier) {
    Column(modifier.background(QbRaise, RoundedCornerShape(10.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = QbMuted, fontSize = 13.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            if (unit.isNotBlank()) Text(" $unit", fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun HorizontalDividerQb() = androidx.compose.material3.HorizontalDivider(color = QbLine)

/** Opens the location in Google Maps (or any maps app). Works even when the in-app map cannot load. */
internal fun openInMaps(context: android.content.Context, detail: ResponseDetail) {
    val lat = detail.latitude; val lng = detail.longitude
    val label = android.net.Uri.encode(listOf(detail.landmark, detail.barangay).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "Incident" })
    val uri = if (lat != null && lng != null) "geo:$lat,$lng?q=$lat,$lng($label)"
        else "geo:0,0?q=" + android.net.Uri.encode(listOf(detail.landmark, detail.barangay, "Daet, Camarines Norte").filter { it.isNotBlank() }.joinToString(", "))
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri)))
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No maps app is installed.", android.widget.Toast.LENGTH_SHORT).show()
    }
}

private fun Modifier.qbOpen(onClick: () -> Unit) = this.clickable(onClick = onClick)

/** Opens the dialer with the reporter's number (the responder still presses Call). */
internal fun dialNumber(context: android.content.Context, number: String) {
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + number.filter { it.isDigit() || it == '+' })))
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No phone app is available.", android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Preview(widthDp = 393, heightDp = 900)
@Composable private fun IncidentResponsePreview() {
    QuickBandTheme {
        IncidentResponseScreen(ResponseDetail("BCN-7A000000000008AB-20261114", "QB-7A000000000008AB", "", "SQ_2",
            "SQ_2 \u00b7 BFP-0003", "", "", "", "", IncidentStatus.DETECTED, "2:52 PM", person = "Juan Dela Cruz",
            trigger = "FALL", pulse = 72, battery = 80, rssi = -62), onBack = {}, onProfile = {}, onAdvance = {}, onFind = {}, onClaim = {})
    }
}
