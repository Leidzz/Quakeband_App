package com.example.quickband.ui.screen

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.R
import com.example.quickband.ui.theme.*
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal data class Beacon(val incident: String, val id: String, val tier: String, val signal: String,
    val strength: String, val detected: String, val packet: String, val responder: String, val unit: String, val level: Int = 2, val owner: String = "",
    /** Trigger, pulse and battery from the watch's own broadcast. Blank when the watch sent none. */
    val alert: String = "",
    /** The team marked this SOS rescued: green dot, no pulse. */
    val rescued: Boolean = false,
    /** v6: the team closed this SOS as a false alarm: grey dot, no pulse. */
    val falseAlarm: Boolean = false) {
    /** Signal in dBm (the screen draws distance from it). */
    val rssi: Int get() = signal.substringBefore(" ").replace('−', '-').toIntOrNull() ?: -100
    val sos: Boolean get() = level == 0
}

/** "Very close / Near / Far" from signal strength. Same bands as ProximityLabel. */
private fun distanceLabel(rssi: Int) = when { rssi >= -50 -> "Very close"; rssi >= -75 -> "Near"; else -> "Far" }
private fun watchShort(id: String) = if (id.length > 9) "QB-…" + id.takeLast(6) else id
/** "Unregistered watch" only when the server says nobody owns it; offline or still loading says so instead. */
private fun ownerName(b: Beacon) = when {
    b.owner.isBlank() || b.owner.startsWith("Checking") || b.owner.startsWith("Identity") -> "Checking owner\u2026"
    b.owner == "Unassigned watch" -> "Unregistered watch"
    else -> b.owner
}
private val RescuedGreen = Color(0xFF34D399)

/**
 * Batch 4b: Find beacon (mockup "Find beacon radar") and Guide me (mockup "Guide me").
 *
 * The radar shows every watch the phone hears. Distance from the centre comes from signal strength;
 * the position around the circle is NOT a direction (BLE gives no direction). Tap a dot to see who it is.
 * Guide me follows one watch: signal meter, "getting closer / farther", and vibration that speeds up
 * as the signal gets stronger.
 */
@Composable
internal fun ProximityScreen(state: ProximityState, toggle: () -> Unit, filter: (Boolean) -> Unit, onActions: () -> Unit,
    onIncidents: () -> Unit, onIncident: (String) -> Unit = {}, onHistory: () -> Unit = {}, onProfile: () -> Unit = {},
    focused: Boolean = false, focusedDevice: String? = null) {
    // Opened from an incident's "Guide me": go straight to guiding that watch.
    var guiding by rememberSaveable_(focusedDevice)
    val guided = guiding
    if (guided != null) {
        GuideMe(state, guided, onBack = { if (focused) onActions() else guiding = null }, onDetails = { onIncident(guided) })
        return
    }
    var picked by remember { mutableStateOf<String?>(null) }
    val selected = state.cards.firstOrNull { it.id == picked }
    QbPage(
        top = {
            QbTopBar("Find beacon", if (focused) onActions else null, if (state.paused) "Paused" else "Scanning nearby watches", right = {
                QbChip(if (state.paused) "Paused" else "Scanning", if (state.paused) QbRaise else QbOkBg,
                    if (state.paused) QbMuted else QbOkText, if (state.paused) QbMuted else Color(0xFF34D399))
                Spacer(Modifier.width(12.dp))
            })
        },
        bottomNav = { if (!focused) ResponderNav(1, onIncidents, {}, onHistory, onProfile) },
        gap = 12.dp,
    ) {
        Radar(state.cards, picked, state.paused) { id -> picked = if (picked == id) null else id }
        Text("Distance comes from signal strength. Position around the circle is not a direction.",
            Modifier.fillMaxWidth(), color = QbMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        if (selected != null) BeaconCard(selected, onDetails = { onIncident(selected.id) }, onGuide = { guiding = selected.id })
        else if (state.cards.isNotEmpty()) QbNote(if (state.cards.any { it.sos }) "Tap a red dot to see who is calling for help."
            else "Tap a dot to see the watch. Grey dots are watches that are not calling for help.")
        if (state.empty.isNotBlank() || state.cards.isEmpty()) QbCard {
            Text(if (state.paused) "Scanning is paused" else state.empty.ifBlank { "Listening for QuakeBand watches…" },
                fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(state.detail, color = QbMuted, fontSize = 14.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QbButton(if (state.paused) "Resume scanning" else "Pause", toggle, Modifier.weight(1f),
                if (state.paused) QbButtonKind.Red else QbButtonKind.Ghost)
            QbButton(if (state.criticalOnly) "Show all" else "SOS only", { filter(!state.criticalOnly) }, Modifier.weight(1f), QbButtonKind.Ghost)
        }
        if (state.cards.size > 1) {
            QbSection("Watches heard (${state.count})")
            state.cards.forEach { b ->
                QbCard(onClick = { picked = b.id }, border = if (b.id == picked) QbRedText else QbLine, padding = 14.dp, gap = 4.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(when { b.rescued -> RescuedGreen; b.sos -> Color(0xFFE5484D); else -> QbMuted }, CircleShape))
                        Spacer(Modifier.width(10.dp))
                        Text(ownerName(b), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(distanceLabel(b.rssi), color = QbMuted, fontSize = 13.sp)
                    }
                    Text(listOf(when { b.rescued -> "Rescued"; b.falseAlarm -> "False alarm"; else -> b.alert.ifBlank { "Not calling for help" } },
                        watchShort(b.id), "${b.rssi} dBm").joinToString(" · "),
                        color = QbMuted, fontSize = 13.sp)
                }
            }
        }
    }
}

/** rememberSaveable keyed on the device we were asked to guide to. */
@Composable
private fun rememberSaveable_(initial: String?) = androidx.compose.runtime.saveable.rememberSaveable(initial) { mutableStateOf(initial) }

@Composable
private fun Radar(beacons: List<Beacon>, picked: String?, paused: Boolean, onPick: (String) -> Unit) {
    val sweep = rememberInfiniteTransition(label = "radar")
    // Read only inside the Canvas draw block: each animation frame redraws the radar without recomposing the screen.
    val angle = sweep.animateFloat(0f, 360f, infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "sweep")
    val pulse = sweep.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing)), label = "pulse")
    val red = Color(0xFFE5484D)
    // Same beacon keeps the same spot on the circle (not a direction, just so dots don't jump around).
    fun spot(b: Beacon, radius: Float, center: Offset): Offset {
        val r = radius * when {
            b.rssi >= -50 -> 0.16f + 0.20f * ((b.rssi + 50).coerceIn(-0, 10) / 10f).let { 1f - it }
            b.rssi >= -75 -> 0.40f + 0.26f * ((-50 - b.rssi) / 25f)
            else -> 0.70f + 0.24f * ((-75 - b.rssi).coerceAtMost(25) / 25f)
        }
        val a = Math.toRadians(((b.id.hashCode() and 0x7fffffff) % 360).toDouble())
        return Offset(center.x + (r * cos(a)).toFloat(), center.y + (r * sin(a)).toFloat())
    }
    Box(Modifier.fillMaxWidth().aspectRatio(1f).background(QbSurface, RoundedCornerShape(20.dp)).padding(12.dp)) {
        Canvas(Modifier.fillMaxSize()
            .semantics { contentDescription = "Radar with ${beacons.size} watches. ${beacons.count { it.sos }} calling for help." }
            .pointerInput(beacons) {
                detectTapGestures { tap ->
                    val c = Offset(size.width / 2f, size.height / 2f); val radius = minOf(size.width, size.height) / 2f
                    beacons.minByOrNull { val p = spot(it, radius, c); hypot(p.x - tap.x, p.y - tap.y) }
                        ?.takeIf { val p = spot(it, radius, c); hypot(p.x - tap.x, p.y - tap.y) < 36.dp.toPx() }
                        ?.let { onPick(it.id) }
                }
            }) {
            val c = center; val radius = size.minDimension / 2f
            // rings: very close, near, far
            listOf(0.38f, 0.68f, 0.98f).forEach { f -> drawCircle(QbLine2, radius * f, c, style = Stroke(1.5.dp.toPx())) }
            drawLine(QbLine, Offset(c.x - radius, c.y), Offset(c.x + radius, c.y), 1.dp.toPx())
            drawLine(QbLine, Offset(c.x, c.y - radius), Offset(c.x, c.y + radius), 1.dp.toPx())
            if (!paused) {
                val a = Math.toRadians(angle.value.toDouble())
                drawLine(Color(0xFF34D399).copy(alpha = .55f), c,
                    Offset(c.x + (radius * cos(a)).toFloat(), c.y + (radius * sin(a)).toFloat()), 2.dp.toPx())
            }
            // you
            drawCircle(QbRedText.copy(alpha = .25f), 18.dp.toPx(), c)
            drawCircle(QbRedText, 7.dp.toPx(), c)
            val pulseNow = pulse.value
            beacons.forEach { b ->
                val p = spot(b, radius, c)
                val color = when { b.rescued -> RescuedGreen; b.sos -> red; else -> QbMuted }
                if (b.sos) drawCircle(red.copy(alpha = (1f - pulseNow) * .5f), (9f + 20f * pulseNow).dp.toPx(), p)
                if (b.id == picked) drawCircle(Color.White, 13.dp.toPx(), p, style = Stroke(2.5.dp.toPx()))
                drawCircle(color, 9.dp.toPx(), p)
            }
        }
        Text("YOU", Modifier.align(Alignment.Center).padding(top = 52.dp), color = QbMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
    // Ring legend: inner = very close, middle = near, outer = far.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf("Inner ring: very close", "Middle: near", "Outer: far").forEach { Text(it, color = QbMuted, fontSize = 12.sp) }
    }
}

/** Tapped dot: "SOS · Someone needs help" (or Rescued / Standby), who, how close, Guide me and Update status. */
@Composable
private fun BeaconCard(b: Beacon, onDetails: () -> Unit, onGuide: () -> Unit) {
    QbCard(border = when { b.rescued -> RescuedGreen; b.sos -> QbRed; else -> QbLine }, borderWidth = if (b.sos || b.rescued) 2.dp else 1.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(when { b.rescued -> "Rescued"; b.falseAlarm -> "False alarm"; b.sos -> "SOS \u00b7 Someone needs help"; else -> ownerName(b) },
                Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            when {
                b.rescued -> QbChip("Rescued", QbOkBg, QbOkText)
                b.falseAlarm -> QbChip("False alarm", QbRaise, QbMuted)
                b.sos -> QbChip("SOS", QbRedBg, Color(0xFFFFA3A6))
                else -> QbChip("Standby", QbRaise, QbMuted)
            }
        }
        Text(when {
                b.rescued -> "The team marked this person rescued. The watch may still be sending SOS."
                b.falseAlarm -> "The team closed this SOS as a false alarm. The watch may still be sending SOS."
                b.sos -> listOf(b.alert, ownerName(b)).filter { it.isNotBlank() }.joinToString(" \u00b7 ")
                else -> "This watch is not calling for help."
            }, fontSize = 15.sp,
            color = when { b.rescued -> QbOkText; b.sos -> Color(0xFFFFC2C4); else -> QbMuted }, fontWeight = FontWeight.SemiBold)
        Text(listOfNotNull(ownerName(b).takeIf { b.rescued || b.falseAlarm }, watchShort(b.id),
                "${distanceLabel(b.rssi)} (${b.rssi} dBm)", "seen ${b.detected.lowercase()}").joinToString(" \u00b7 "),
            color = QbMuted, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QbButton("Guide me", onGuide, Modifier.weight(1f), icon = painterResource(R.drawable.ic_responder_radar))
            QbButton("Update status", onDetails, Modifier.weight(1f), QbButtonKind.Ghost, enabled = b.sos || b.rescued || b.falseAlarm)
        }
    }
}

/** Guide me: follow one watch by signal strength. Vibrates faster as you get closer. */
@Composable
private fun GuideMe(state: ProximityState, device: String, onBack: () -> Unit, onDetails: () -> Unit) {
    val context = LocalContext.current
    val b = state.cards.firstOrNull { it.id == device }
    var vibrate by remember { mutableStateOf(true) }
    // Recent readings to tell "getting closer" from "getting farther" (signal jumps around, so compare averages).
    val history = remember { mutableStateListOf<Int>() }
    LaunchedEffect(b?.packet, b?.signal) { b?.let { history.add(it.rssi); if (history.size > 8) history.removeAt(0) } }
    val trend = if (history.size < 6) 0 else {
        val recent = history.takeLast(3).average(); val before = history.dropLast(3).takeLast(3).average()
        when { recent - before >= 3 -> 1; before - recent >= 3 -> -1; else -> 0 }
    }
    val rssi = b?.rssi
    val strength = rssi?.let { ((it + 100) / 60f).coerceIn(0f, 1f) } ?: 0f
    val lost = b == null || state.paused
    LaunchedEffect(vibrate, lost) {
        if (!vibrate || lost) return@LaunchedEffect
        val vibrator = vibrator(context) ?: return@LaunchedEffect
        while (true) {
            val s = strength
            vibrator.vibrate(VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE))
            delay((1600 - 1350 * s).toLong().coerceIn(250, 1600))   // weak: slow pulses, strong: fast pulses
        }
    }
    QbPage(
        top = { QbTopBar("Guide me", onBack, listOf(b?.let(::ownerName), watchShort(device)).filterNotNull().joinToString(" · "), right = {
            QbChip(if (lost) "Lost" else "Live", if (lost) QbRedBg else QbOkBg, if (lost) Color(0xFFFFC2C4) else QbOkText,
                if (lost) Color(0xFFE5484D) else Color(0xFF34D399))
            Spacer(Modifier.width(12.dp))
        }) },
        footer = { QbFooter {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QbButton("Back to radar", onBack, Modifier.weight(1f), QbButtonKind.Ghost)
                QbButton("Update status", onDetails, Modifier.weight(1f), enabled = b?.sos == true || b?.rescued == true || b?.falseAlarm == true)
            }
        } },
    ) {
        QbCard(padding = 22.dp, gap = 8.dp) {
            Text("Signal", color = QbMuted, fontSize = 14.sp)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(rssi?.toString()?.replace('-', '−') ?: "—", fontSize = 56.sp, fontWeight = FontWeight.ExtraBold)
                Text(" dBm", fontSize = 18.sp, color = QbMuted, modifier = Modifier.padding(bottom = 12.dp))
            }
            Text(when { lost -> if (state.paused) "Scanning is paused" else "Signal lost. Go back to where it was stronger."
                    trend > 0 -> "Getting closer"; trend < 0 -> "Getting farther. Turn around."
                    else -> rssi?.let { distanceLabel(it) } ?: "Listening…" },
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                color = when { lost -> Color(0xFFFFC2C4); trend > 0 -> QbOkText; trend < 0 -> Color(0xFFFCD34D); else -> QbInk })
            // meter
            Box(Modifier.fillMaxWidth().height(14.dp).background(QbLine2, RoundedCornerShape(7.dp))) {
                Box(Modifier.fillMaxWidth(strength).fillMaxHeight().background(
                    when { strength > .66f -> Color(0xFF34D399); strength > .4f -> Color(0xFFF59E0B); else -> Color(0xFFE5484D) },
                    RoundedCornerShape(7.dp)))
            }
            Row { Text("Weak", Modifier.weight(1f), color = QbMuted, fontSize = 12.sp); Text("Strong", color = QbMuted, fontSize = 12.sp) }
        }
        QbCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Vibrates faster as you get closer", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Keep the phone in your hand", color = QbMuted, fontSize = 13.sp)
                }
                Switch(vibrate, { vibrate = it }, colors = SwitchDefaults.colors(checkedTrackColor = QbRed))
            }
        }
        if (b != null) Text(listOf(b.alert, "Last heard ${b.detected.lowercase()}").filter { it.isNotBlank() }.joinToString(" · "),
            color = QbMuted, fontSize = 14.sp)
        QbNote("Walk slowly in one direction. If the signal gets weaker, turn around. Walls and debris weaken the signal.")
    }
}

@Suppress("DEPRECATION")
private fun vibrator(context: Context): Vibrator? {
    val v = try {
        if (Build.VERSION.SDK_INT >= 31) (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    } catch (_: Exception) { null }
    return v?.takeIf { it.hasVibrator() }
}

@Preview(widthDp = 393, heightDp = 900)
@Composable
private fun ProximityPreview() {
    QuickBandTheme {
        ProximityScreen(ProximityState(paused = false, count = 3, cards = listOf(
            Beacon("BCN-1", "QB-7A000000000008AB", "Fall detected", "-62 dBm", "Moderate", "Just now", "", "", "", 0, "Juan Dela Cruz", "Fall detected · Pulse 72 bpm"),
            Beacon("", "QB-7A000000004C21F0", "", "-86 dBm", "Faint", "3s ago", "", "", "", 2, ""),
        )), {}, {}, {}, {})
    }
}
