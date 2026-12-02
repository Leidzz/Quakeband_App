package com.example.quickband.ui.screen

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.quickband.R
import com.example.quickband.ui.theme.*
import java.io.File

/**
 * One photo-source sheet for the whole app (civilian report photos and responder photo proof):
 * "Take photo" opens the camera, "Choose from gallery" opens the photo picker. Same look everywhere.
 *
 * Call [open] to show it; the chosen photo arrives in [onPhoto] as a content Uri.
 */
@Stable
internal class QbPhotoPickerState(val open: () -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberQbPhotoPicker(onPhoto: (Uri) -> Unit, onError: (String) -> Unit, title: String = "Add a photo"): QbPhotoPickerState {
    val context = LocalContext.current
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var showing by rememberSaveable { mutableStateOf(false) }
    fun uri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.proofphotos", file)
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        cameraPath?.let { path -> val file = File(path); if (ok) onPhoto(uri(file)) else file.delete() }
        cameraPath = null
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(onPhoto) }

    if (showing) ModalBottomSheet(onDismissRequest = { showing = false }, containerColor = QbSurface, contentColor = QbInk,
        dragHandle = { BottomSheetDefaults.DragHandle(color = QbLine2) }) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, Modifier.semantics { heading() }, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("Only take photos when it is safe to do so.", color = QbMuted, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            SourceRow(painterResource(R.drawable.ic_reporting_camera), "Take photo", "Open the camera") {
                showing = false
                try {
                    val dir = File(context.cacheDir, "stage-photos").apply { mkdirs() }
                    val file = File.createTempFile("capture-", ".jpg", dir)
                    cameraPath = file.absolutePath
                    camera.launch(uri(file))
                } catch (_: ActivityNotFoundException) { onError("Camera unavailable. Choose from the gallery instead.") }
                catch (_: java.io.IOException) { onError("Could not start the camera. Try the gallery.") }
            }
            SourceRow(rememberVectorPainter(Icons.Filled.AccountBox), "Choose from gallery", "Pick a photo you already took") {
                showing = false
                try { gallery.launch("image/*") } catch (_: ActivityNotFoundException) { onError("No photo picker available.") }
            }
            QbButton("Cancel", { showing = false }, kind = QbButtonKind.Ghost)
        }
    }
    return remember { QbPhotoPickerState { showing = true } }
}

@Composable
private fun SourceRow(icon: Painter, title: String, sub: String, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp), shape = RoundedCornerShape(14.dp),
        color = QbRaise, contentColor = QbInk, border = BorderStroke(1.dp, QbLine2)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).background(QbRedBg, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(24.dp), tint = QbRedText)
            }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(sub, color = QbMuted, fontSize = 13.sp)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = QbMuted)
        }
    }
}
