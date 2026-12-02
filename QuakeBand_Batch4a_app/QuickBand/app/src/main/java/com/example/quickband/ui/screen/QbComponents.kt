package com.example.quickband.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.ui.theme.*

/*
 * Batch 3: shared building blocks for the dark redesign. Each one matches a part of the
 * "QuakeBand app redesign" mockup (logo bar, back bar, buttons, cards, status pills,
 * SOS strip, bottom nav, progress bar, result screen).
 */

internal val QbLine2 = Color(0xFF3A404B)
internal val QbRedBg = Color(0xFF2A1214)
internal val QbRedLine = Color(0xFF5A1E22)
internal val QbOkBg = Color(0xFF0F2E1C)
internal val QbOkText = Color(0xFF86EFAC)

/** Max content width so the layout stays readable on tablets. */
internal val QbMaxWidth = 560.dp

// ---------------------------------------------------------------- brand

/** Q-shaped pin with a seismograph pulse and two signal arcs, after the QuakeBand logo. */
@Composable
internal fun QbLogoMark(size: Dp = 32.dp, color: Color = QbRedText) {
    Canvas(Modifier.size(size)) {
        scale(this.size.minDimension / 32f, pivot = Offset.Zero) {
            val stroke = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawCircle(color, 9f, Offset(14f, 17f), style = stroke)
            drawLine(color, Offset(20.5f, 23.5f), Offset(24.5f, 27.5f), 2.6f, StrokeCap.Round)
            val pulse = Path().apply {
                moveTo(7.5f, 17f); lineTo(10.5f, 17f); lineTo(12f, 14f); lineTo(14.5f, 20f); lineTo(16f, 17f); lineTo(19f, 17f)
            }
            drawPath(pulse, color, style = stroke)
            for (r in listOf(6f, 10f)) {
                drawArc(color, -75f, 60f, false, Offset(20f - r, 12f - r), Size(r * 2, r * 2), style = stroke)
            }
        }
    }
}

@Composable
internal fun QbWordmark(textSize: Int = 20) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QbLogoMark((textSize * 1.5f).dp)
        Text("QuakeBand", color = QbInk, fontSize = textSize.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp)
    }
}

// ---------------------------------------------------------------- bars

/** Top bar with the logo, used on tab screens (Home, My reports, Profile). */
@Composable
internal fun QbLogoBar(right: (@Composable () -> Unit)? = null) {
    Box(Modifier.fillMaxWidth().background(QbSurface), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = QbMaxWidth).fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            QbWordmark()
            right?.invoke()
        }
    }
    HorizontalDivider(color = QbLine)
}

/** Top bar with a back arrow, a title and an optional subtitle. */
@Composable
internal fun QbTopBar(title: String, onBack: (() -> Unit)?, sub: String = "", right: (@Composable () -> Unit)? = null) {
    Box(Modifier.fillMaxWidth().background(QbSurface), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = QbMaxWidth).fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onBack, Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = QbInk)
            } else Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, Modifier.semantics { heading() }, color = QbInk, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                if (sub.isNotBlank()) Text(sub, color = QbMuted, fontSize = 13.sp)
            }
            right?.invoke()
        }
    }
    HorizontalDivider(color = QbLine)
}

/** Bottom area for the main actions of a screen. */
@Composable
internal fun QbFooter(content: @Composable ColumnScope.() -> Unit) {
    HorizontalDivider(color = QbLine)
    Box(Modifier.fillMaxWidth().background(QbSurface), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = QbMaxWidth).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

internal data class QbNavItem(val label: String, val icon: Painter, val onClick: () -> Unit)

@Composable
internal fun QbBottomNav(items: List<QbNavItem>, active: Int) {
    HorizontalDivider(color = QbLine)
    Row(Modifier.fillMaxWidth().background(QbSurface).selectableGroup().padding(horizontal = 4.dp, vertical = 6.dp)) {
        items.forEachIndexed { i, item ->
            val on = i == active
            val color = if (on) QbRedText else QbMuted
            Column(Modifier.weight(1f).heightIn(min = 52.dp)
                .selectable(on, onClick = item.onClick, role = Role.Tab),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(item.icon, null, Modifier.size(24.dp), tint = color)
                Spacer(Modifier.height(4.dp))
                Text(item.label, color = color, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

// ---------------------------------------------------------------- text

@Composable
internal fun QbHeading(text: String, center: Boolean = false, size: Int = 24) =
    Text(text, Modifier.fillMaxWidth().semantics { heading() }, color = QbInk, fontSize = size.sp, fontWeight = FontWeight.Bold,
        textAlign = if (center) TextAlign.Center else TextAlign.Start, lineHeight = (size * 1.25f).sp)

@Composable
internal fun QbPara(text: String, center: Boolean = false, color: Color = QbMuted) =
    Text(text, Modifier.fillMaxWidth(), color = color, fontSize = 15.sp, lineHeight = 22.sp,
        textAlign = if (center) TextAlign.Center else TextAlign.Start)

@Composable
internal fun QbSection(text: String) =
    Text(text.uppercase(), Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() },
        color = QbMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)

// ---------------------------------------------------------------- buttons

internal enum class QbButtonKind { Red, Ghost, Line }

@Composable
internal fun QbButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: QbButtonKind = QbButtonKind.Red,
    icon: Painter? = null, enabled: Boolean = true, loading: Boolean = false) {
    val (bg, fg, border) = when (kind) {
        QbButtonKind.Red -> Triple(QbRed, Color.White, QbRed)
        QbButtonKind.Ghost -> Triple(QbSurface, QbInk, QbLine2)
        QbButtonKind.Line -> Triple(QbBg, QbRedText, QbRedText)
    }
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = enabled && !loading,
        shape = RoundedCornerShape(12.dp), border = BorderStroke(1.5.dp, if (enabled) border else QbLine),
        colors = ButtonDefaults.buttonColors(containerColor = bg, contentColor = fg,
            disabledContainerColor = QbRaise, disabledContentColor = QbMuted),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        when {
            loading -> CircularProgressIndicator(Modifier.size(20.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
            icon != null -> Icon(icon, null, Modifier.size(20.dp))
        }
        if (loading || icon != null) Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/** Large red action card ("Report an incident"). */
@Composable
internal fun QbBigAction(title: String, sub: String, icon: Painter, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = QbRed, contentColor = Color.White) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(icon, null, Modifier.size(34.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(sub, fontSize = 14.sp, color = Color(0xFFFFD6D7))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(24.dp))
        }
    }
}

/** Choice row with an icon, used on Civilian access. */
@Composable
internal fun QbOption(title: String, sub: String, icon: Painter, primary: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    Surface(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp),
        shape = RoundedCornerShape(14.dp), color = if (primary) QbRed else QbSurface,
        contentColor = if (primary) Color.White else QbInk, border = BorderStroke(1.5.dp, if (primary) QbRed else QbLine2)) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(icon, null, Modifier.size(28.dp), tint = if (primary) Color.White else QbRedText)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(sub, fontSize = 14.sp, lineHeight = 20.sp, color = if (primary) Color(0xFFFFD6D7) else QbMuted)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = if (primary) Color.White else QbMuted)
        }
    }
}

// ---------------------------------------------------------------- cards and chips

@Composable
internal fun QbCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, border: Color = QbLine, borderWidth: Dp = 1.dp,
    background: Color = QbSurface, padding: Dp = 16.dp, gap: Dp = 10.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(gap), content = content)
    }
    if (onClick != null) Surface(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, color = background,
        contentColor = QbInk, border = BorderStroke(borderWidth, border)) { body() }
    else Surface(modifier.fillMaxWidth(), shape = shape, color = background, contentColor = QbInk,
        border = BorderStroke(borderWidth, border)) { body() }
}

@Composable
internal fun QbChip(text: String, background: Color, color: Color, dot: Color? = null) {
    Row(Modifier.background(background, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (dot != null) Box(Modifier.size(8.dp).background(dot, CircleShape))
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Status pill. Accepts the stored stage (DETECTED…RESCUED) or a display label. */
@Composable
internal fun QbStatusPill(status: String) {
    val (label, bg, fg) = qbStatusStyle(status)
    QbChip(label, bg, fg)
}

internal fun qbStatusStyle(status: String): Triple<String, Color, Color> = when (status.trim().uppercase()) {
    "DETECTED", "REPORTED" -> Triple(if (status.equals("REPORTED", true)) "Reported" else "Detected", Color(0xFF3A1416), Color(0xFFFFA3A6))
    "LOCATED" -> Triple("Located", Color(0xFF3A2A0E), Color(0xFFFCD34D))
    "ATTENDED" -> Triple("Attended", Color(0xFF14254A), Color(0xFFA5C4FF))
    "RESCUED" -> Triple("Rescued", QbOkBg, QbOkText)
    "FALSE_ALARM", "FALSE ALARM" -> Triple("False alarm", QbRaise, QbMuted)
    "SAVED OFFLINE", "PENDING" -> Triple("Saved offline", Color(0xFF262A31), Color(0xFFD1D5DB))
    else -> Triple(status.ifBlank { "Unknown" }, QbRaise, QbMuted)
}

/** Stage colors for the 4-step progress bar (Detected, Located, Attended, Rescued). */
internal val QbStepColors = listOf(Color(0xFFE5484D), Color(0xFFF59E0B), Color(0xFF60A5FA), Color(0xFF34D399))

/** 4-step progress bar. [stage] is 0..3, or -1 for none. */
@Composable
internal fun QbProgress(stage: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        QbStepColors.forEachIndexed { i, c ->
            Box(Modifier.weight(1f).height(7.dp).background(if (i <= stage) c else QbLine2, RoundedCornerShape(4.dp)))
        }
    }
}

/** Civilian wording: their DETECTED report is shown as "Reported". */
internal fun civilianStage(stage: String): String = if (stage.equals("DETECTED", true)) "REPORTED" else stage

internal fun qbStageIndex(stage: String?): Int = when (stage?.uppercase()) {
    "DETECTED", "REPORTED" -> 0; "LOCATED" -> 1; "ATTENDED" -> 2; "RESCUED" -> 3; else -> -1
}

/** Label and value on one line, with a divider below unless it is the last row. */
@Composable
internal fun QbRow(label: String, value: String, icon: Painter? = null, last: Boolean = false) {
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = QbMuted)
            Text(label, Modifier.weight(1f), color = QbMuted, fontSize = 15.sp)
            Text(value, Modifier.weight(1.3f), color = QbInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
        }
        if (!last) HorizontalDivider(color = QbLine)
    }
}

/** Info note on a raised background. */
@Composable
internal fun QbNote(text: String) {
    Row(Modifier.fillMaxWidth().background(QbRaise, RoundedCornerShape(14.dp)).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Filled.Info, null, Modifier.size(20.dp), tint = QbMuted)
        Text(text, color = QbMuted, fontSize = 14.sp, lineHeight = 21.sp)
    }
}

/** "In immediate danger? / Call 911" strip. */
@Composable
internal fun QbSosStrip(text: String = "In immediate danger?", onCall: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(QbRedBg, RoundedCornerShape(14.dp)).border(1.dp, QbRedLine, RoundedCornerShape(14.dp))
        .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, Modifier.weight(1f), color = Color(0xFFFFC2C4), fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Button(onCall, Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = QbRed, contentColor = Color.White),
            contentPadding = PaddingValues(horizontal = 16.dp)) {
            Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Call 911", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

// ---------------------------------------------------------------- forms

/** Dark text field with a label above it. */
@Composable
internal fun QbField(label: String, value: String, onChange: (String) -> Unit, keyboard: KeyboardOptions = KeyboardOptions.Default,
    enabled: Boolean = true, error: String = "", placeholder: String = "", singleLine: Boolean = true, minLines: Int = 1,
    trailing: (@Composable () -> Unit)? = null, visual: androidx.compose.ui.text.input.VisualTransformation =
        androidx.compose.ui.text.input.VisualTransformation.None, prefix: String = "") {
    val lead: (@Composable () -> Unit)? = if (prefix.isEmpty()) null else { { Text(prefix, color = QbInk, fontWeight = FontWeight.Bold) } }
    val hint: (@Composable () -> Unit)? = if (placeholder.isEmpty()) null else { { Text(placeholder, color = QbMuted) } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Color(0xFFD1D5DB), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), enabled = enabled, singleLine = singleLine, minLines = minLines,
            isError = error.isNotEmpty(), keyboardOptions = keyboard, shape = RoundedCornerShape(10.dp),
            placeholder = hint,
            trailingIcon = trailing, visualTransformation = visual, prefix = lead,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = QbRaise, unfocusedContainerColor = QbRaise, disabledContainerColor = QbRaise,
                errorContainerColor = QbRaise, focusedBorderColor = QbRedText, unfocusedBorderColor = QbLine2,
                errorBorderColor = QbRedText, focusedTextColor = QbInk, unfocusedTextColor = QbInk,
                disabledTextColor = QbMuted, cursorColor = QbRedText))
        if (error.isNotEmpty()) Text(error, color = QbRedText, fontSize = 13.sp)
    }
}

/** Segmented control ("1 / 2 / 3 or more", "All / Active / Done"). */
@Composable
internal fun QbSegmented(labels: List<String>, selected: Int?, onSelect: (Int) -> Unit, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().border(1.dp, QbLine2, RoundedCornerShape(12.dp)).selectableGroup()
        .background(QbSurface, RoundedCornerShape(12.dp))) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(Modifier.weight(1f).heightIn(min = 48.dp)
                .background(if (on) QbRed else Color.Transparent,
                    when (i) { 0 -> RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)
                        labels.lastIndex -> RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp)
                        else -> RoundedCornerShape(0.dp) })
                .selectable(on, enabled = enabled, role = Role.RadioButton) { onSelect(i) },
                contentAlignment = Alignment.Center) {
                Text(label, color = if (on) Color.White else QbInk, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            if (i < labels.lastIndex) Box(Modifier.width(1.dp).heightIn(min = 48.dp).background(QbLine2))
        }
    }
}

// ---------------------------------------------------------------- result screen

/** Centered result layout ("Report sent", "Watch linked") with a detail card. */
@Composable
internal fun ColumnScope.QbResult(title: String, text: String, icon: Painter, iconBg: Color, iconColor: Color,
    rows: List<Pair<String, String>>, extra: (@Composable () -> Unit)? = null) {
    Spacer(Modifier.weight(1f))
    Box(Modifier.align(Alignment.CenterHorizontally).size(96.dp).background(iconBg, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(50.dp), tint = iconColor)
    }
    Spacer(Modifier.height(14.dp))
    QbHeading(title, center = true, size = 26)
    Spacer(Modifier.height(6.dp))
    QbPara(text, center = true)
    if (rows.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        QbCard(padding = 14.dp, gap = 0.dp) {
            rows.forEachIndexed { i, (a, b) -> QbRow(a, b, last = i == rows.lastIndex) }
        }
    }
    extra?.let { Spacer(Modifier.height(12.dp)); it() }
    Spacer(Modifier.weight(1f))
}

/** Standard dark page: background, safe area, optional top bar, scrolling body, optional footer and bottom nav. */
@Composable
internal fun QbPage(top: (@Composable () -> Unit)? = null, footer: (@Composable () -> Unit)? = null,
    bottomNav: (@Composable () -> Unit)? = null, scroll: Boolean = true, gap: Dp = 14.dp,
    body: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize(), color = QbBg, contentColor = QbInk) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            top?.invoke()
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                val base = Modifier.widthIn(max = QbMaxWidth).fillMaxWidth().fillMaxHeight()
                Column((if (scroll) base.verticalScroll(androidx.compose.foundation.rememberScrollState()) else base)
                    .padding(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(gap), content = body)
            }
            footer?.invoke()
            bottomNav?.invoke()
        }
    }
}

/**
 * Same look as [QbPage] (no footer), for tab screens whose list keeps growing (Team incidents, History,
 * My reports). Only the cards on screen are composed, so opening the tab stays fast with many incidents.
 */
@Composable
internal fun QbLazyPage(top: (@Composable () -> Unit)? = null, bottomNav: (@Composable () -> Unit)? = null, gap: Dp = 14.dp,
    body: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Surface(Modifier.fillMaxSize(), color = QbBg, contentColor = QbInk) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            top?.invoke()
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                androidx.compose.foundation.lazy.LazyColumn(Modifier.widthIn(max = QbMaxWidth).fillMaxWidth().fillMaxHeight(),
                    contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(gap), content = body)
            }
            bottomNav?.invoke()
        }
    }
}

/** Opens the phone dialer with 911 (the user still presses Call). */
internal fun qbDial911(context: android.content.Context) {
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:911")))
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No phone app is available.", android.widget.Toast.LENGTH_SHORT).show()
    }
}


/** Kept for screens not redesigned yet (responder login). */
@Composable internal fun QuakeBandMark() = QbLogoMark(72.dp, QbRedText)
