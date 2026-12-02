package com.example.quickband.ui.screen

import com.example.quickband.ui.theme.*

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import com.example.quickband.R
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.quickband.data.model.IncidentStatus
import java.io.File

internal fun IncidentStatus.stageColor() = when (this) {
    IncidentStatus.DETECTED -> Color(0xFF8E1E22)
    IncidentStatus.LOCATED -> Color(0xFF23406B)
    IncidentStatus.ATTENDED -> Color(0xFF7A5210)
    IncidentStatus.RESCUED -> Color(0xFF1F7A4D)
    IncidentStatus.FALSE_ALARM -> Color(0xFF3A404B)
}

@Composable
internal fun ResponseStageIndicator(stage: IncidentStatus, civilian: Boolean) {
    val progress = remember { Animatable(stage.ordinal.toFloat()) }
    LaunchedEffect(stage) { progress.animateTo(stage.ordinal + 1f, tween(450)) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Step ${stage.ordinal + 1} of 4 · ${stage.displayName(civilian)}",
            color = Color.White, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            IncidentStatus.entries.forEach { step ->
                Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFFA3A9B5))) {
                    val fraction = (progress.value - step.ordinal).coerceIn(0f, 1f)
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(
                        if (step == stage) Color(0xFFF2C26B) else Color(0xFF95DFC1)))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StagePhoto(stage: IncidentStatus, photo: android.graphics.Bitmap?, preparing: Boolean,
    enabled: Boolean, onPhoto: (Uri) -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    // Same photo-source sheet as the civilian report (QbPhotoPicker.kt).
    val picker = rememberQbPhotoPicker(onPhoto = { error = null; onPhoto(it) }, onError = { error = it }, title = "Photo proof")
    val tile = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (photo == null) {
            // Same look as "Add photo" on the civilian report, just larger.
            Surface(onClick = picker.open, enabled = enabled && !preparing, modifier = Modifier.fillMaxWidth(), shape = tile,
                border = BorderStroke(1.5.dp, QbLine2), color = QbSurface, contentColor = QbInk) {
                Column(Modifier.fillMaxWidth().heightIn(min = 150.dp).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(52.dp).background(QbRedBg, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                        if (preparing) CircularProgressIndicator(Modifier.size(24.dp), color = QbRedText, strokeWidth = 2.dp)
                        else Icon(painterResource(R.drawable.ic_reporting_camera), null, Modifier.size(28.dp), tint = QbRedText)
                    }
                    Text(if (preparing) "Preparing photo\u2026" else "Add photo proof", fontWeight = FontWeight.Bold, color = QbInk)
                    Text("Take a photo or choose from your gallery", color = QbMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(tile)) {
                Image(photo.asImageBitmap(), "Photo for ${stage.displayName()}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.align(Alignment.TopEnd)) {
                    Box(Modifier.size(30.dp).background(QbBg.copy(alpha = .85f), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Close, "Remove photo", Modifier.size(16.dp), tint = Color.White)
                    }
                }
                Text("Ready", Modifier.align(Alignment.BottomStart).padding(8.dp).background(QbOkBg, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp), color = QbOkText, style = MaterialTheme.typography.labelMedium)
            }
            QbButton("Replace photo", picker.open, kind = QbButtonKind.Ghost, enabled = enabled && !preparing,
                icon = painterResource(R.drawable.ic_reporting_camera))
        }
        error?.let { Text(it, color = QbRedText, style = MaterialTheme.typography.bodySmall) }
    }
}
