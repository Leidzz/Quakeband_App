package com.example.quickband.ui.screen

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.quickband.R
import com.example.quickband.ui.theme.*

enum class IncidentChoice(val label: String, val detail: String) {
    Trapped("Trapped", "Under debris"),
    Collapse("Collapse", "Building damaged"),
    Injured("Injured", "Needs medical help"),
    Missing("Missing", "Person not found"),
}

/** [stored] is the peopleCount value in Firestore (DATA_CONTRACT: "1", "2", "3+"). */
enum class PeopleChoice(val label: String, val detail: String, val stored: String) {
    One("1", "Person", "1"), Two("2", "People", "2"), Multiple("3 or more", "Multiple", "3+"),
}

enum class PhotoStatus { Ready, Uploading, Failed }

data class ReportPhoto(
    val id: String,
    @DrawableRes val thumbnail: Int,
    val description: String,
    val status: PhotoStatus,
    val percent: Int = 0,
    val bitmap: Bitmap? = null,
    /** v8: "Taken ..." label once the photo is ready. */
    val takenLabel: String = "",
)

data class ReportingState(
    val submitting: Boolean = false,
    val loadingIdentity: Boolean = false,
    val lat: Double? = null,
    val lng: Double? = null,
    val watchId: String = "",
    val resident: String = "—",
    val registeredBarangay: String = "—",
    val contact: String = "—",
    val incident: IncidentChoice? = null,
    val people: PeopleChoice? = null,
    val landmark: String = "",
    val barangay: String = "",
    val barangays: List<String> = emptyList(),
    val barangayExpanded: Boolean = false,
    val coordinates: String = "",
    val currentLocationSelected: Boolean = false,
    val notes: String = "",
    val incidentError: String = "",
    val peopleError: String = "",
    val landmarkError: String = "",
    val barangayError: String = "",
    val photos: List<ReportPhoto> = emptyList(),
    /** True once the report is saved on this phone and only waits for a signal to reach the server. */
    val savedLocally: Boolean = false,
)

/** Outfit font, used by screens not redesigned yet. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal val ReportFont = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(R.font.report_outfit, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
    }
)

/**
 * Batch 3: Report an incident (mockup "Report an incident"). Barangay is typed, not picked (v5).
 * Callbacks are unchanged, so ReportingViewModel and ReportingRoute work as before.
 */
@Composable
fun ReportingScreen(
    state: ReportingState,
    onProfile: () -> Unit,
    onIncident: (IncidentChoice) -> Unit,
    onPeople: (PeopleChoice) -> Unit,
    onLandmark: (String) -> Unit,
    onBarangayExpanded: (Boolean) -> Unit,
    onBarangay: (String) -> Unit,
    onCurrentLocation: () -> Unit,
    onNotes: (String) -> Unit,
    onAddPhoto: () -> Unit,
    onRemovePhoto: (String) -> Unit,
    onRetryPhoto: (String) -> Unit,
    onSubmit: () -> Unit,
    onHome: () -> Unit,
    onReports: () -> Unit,
    onMyWatch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = !state.submitting
    QbPage(
        top = { QbTopBar("Report an incident", onHome) },
        footer = {
            QbFooter {
                if (state.submitting && state.savedLocally) {
                    // Saved on the phone, waiting for a signal: tell the user they do not have to wait here.
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = QbOkText, strokeWidth = 2.dp)
                        Text("Report saved on this phone", color = QbOkText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("Waiting for a signal to send it. You don't have to wait here. You can go home, or close the app: " +
                        "the report stays on this phone and sends by itself the next time the app is open with a signal.",
                        color = QbMuted, fontSize = 14.sp, lineHeight = 20.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QbButton("Go to home", onHome, Modifier.weight(1f))
                        QbButton("My reports", onReports, Modifier.weight(1f), QbButtonKind.Ghost)
                    }
                } else {
                    QbButton("Send report", onSubmit, loading = state.submitting, enabled = !state.loadingIdentity)
                    Text(if (state.submitting) "Sending\u2026" else "No signal? Your report is saved on this phone and sends by itself later.",
                        Modifier.fillMaxWidth(), color = QbMuted, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        },
        gap = 12.dp,
    ) {
        Question("What happened?")
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IncidentChoice.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { choice ->
                        ChoiceTile(choice.label, choice.detail, state.incident == choice, enabled, Modifier.weight(1f)) { onIncident(choice) }
                    }
                }
            }
        }
        FieldError(state.incidentError)

        Question("People who need help")
        QbSegmented(PeopleChoice.entries.map { it.label }, state.people?.ordinal, { onPeople(PeopleChoice.entries[it]) }, enabled)
        FieldError(state.peopleError)

        QbField("Nearest landmark or street", state.landmark, onLandmark,
            KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            enabled = enabled, error = state.landmarkError, placeholder = "e.g. Near San Isidro Gymnasium")
        QbField("Barangay (optional)", state.barangay, { onBarangay(it.take(200)) },
            KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            enabled = enabled, error = state.barangayError, placeholder = "e.g. Lag-on")
        LocationRow(state, enabled, onCurrentLocation)

        QbSection("Photos and notes (optional)")
        QbField("Notes", state.notes, onNotes, KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            enabled = enabled, singleLine = false, minLines = 3, placeholder = "What rescuers should know")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            state.photos.forEach { PhotoTile(it, enabled, onRemovePhoto, onRetryPhoto) }
            if (state.photos.size < 3) AddPhotoTile(enabled, onAddPhoto)
        }
        state.photos.forEachIndexed { i, p ->
            if (p.takenLabel.isNotBlank()) Text("Photo ${i + 1}: ${p.takenLabel}", color = QbMuted, fontSize = 13.sp)
        }
        Text("Up to 3 photos, only if it is safe.", color = QbMuted, fontSize = 13.sp)
    }
}

@Composable
private fun Question(text: String) = Text(buildQuestion(text), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = QbInk)

private fun buildQuestion(text: String) = androidx.compose.ui.text.buildAnnotatedString {
    append(text)
    pushStyle(androidx.compose.ui.text.SpanStyle(color = QbRedText)); append(" *"); pop()
}

@Composable
private fun FieldError(text: String) { if (text.isNotEmpty()) Text(text, color = QbRedText, fontSize = 13.sp) }

@Composable
private fun ChoiceTile(title: String, detail: String, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp))
        .background(if (selected) QbRedBg else QbSurface)
        .border(if (selected) 2.dp else 1.dp, if (selected) QbRedText else QbLine2, RoundedCornerShape(12.dp))
        .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = QbInk, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(detail, color = QbMuted, fontSize = 13.sp)
    }
}

@Composable
private fun LocationRow(state: ReportingState, enabled: Boolean, onCurrentLocation: () -> Unit) {
    val added = state.currentLocationSelected && state.lat != null
    val busy = state.coordinates == "Getting location…"
    Surface(onClick = onCurrentLocation, enabled = enabled && !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(12.dp), color = if (added) QbOkBg else QbSurface, border = BorderStroke(1.dp, if (added) QbOkBg else QbLine2)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = QbMuted, strokeWidth = 2.dp)
            else Icon(Icons.Filled.LocationOn, null, Modifier.size(20.dp), tint = if (added) QbOkText else QbRedText)
            Column(Modifier.weight(1f)) {
                Text(when { added -> "Phone location added"; busy -> "Getting location…"; else -> "Add my phone location" },
                    color = if (added) QbOkText else QbInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(if (added) state.coordinates else "Helps rescuers find you. A landmark works too.", color = QbMuted, fontSize = 13.sp)
            }
            if (added) Text("Update", color = QbOkText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AddPhotoTile(enabled: Boolean, onAdd: () -> Unit) {
    Surface(onClick = onAdd, enabled = enabled, modifier = Modifier.size(84.dp), shape = RoundedCornerShape(12.dp),
        color = QbSurface, border = BorderStroke(1.5.dp, QbLine2)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(painterResource(R.drawable.ic_reporting_camera), null, Modifier.size(26.dp), tint = QbRedText)
            Text("Add photo", color = QbInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PhotoTile(photo: ReportPhoto, enabled: Boolean, onRemove: (String) -> Unit, onRetry: (String) -> Unit) {
    Box(Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).background(QbRaise)) {
        // A new photo has no preview yet (thumbnail = 0 is not a real resource), so only draw what exists.
        val bitmap = photo.bitmap
        if (bitmap != null) Image(bitmap.asImageBitmap(), photo.description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (photo.thumbnail != 0) Image(painterResource(photo.thumbnail), photo.description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(painterResource(R.drawable.ic_reporting_camera), null, Modifier.align(Alignment.Center).size(26.dp), tint = QbMuted)
        when (photo.status) {
            PhotoStatus.Uploading -> Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)), contentAlignment = Alignment.Center) {
                Text("${photo.percent}%", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            PhotoStatus.Failed -> Surface(onClick = { onRetry(photo.id) }, enabled = enabled, modifier = Modifier.fillMaxSize(),
                color = Color.Black.copy(alpha = .6f)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Icons.Filled.Refresh, null, tint = Color.White)
                    Text("Retry", color = Color.White, fontSize = 12.sp)
                }
            }
            PhotoStatus.Ready -> {}
        }
        IconButton({ onRemove(photo.id) }, Modifier.align(Alignment.TopEnd).size(32.dp), enabled = enabled) {
            Box(Modifier.size(22.dp).background(QbBg.copy(alpha = .85f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Close, "Remove ${photo.description}", Modifier.size(14.dp), tint = Color.White)
            }
        }
    }
}

@Preview(widthDp = 393, heightDp = 1000)
@Composable
private fun ReportingPreview() {
    QuickBandTheme {
        ReportingScreen(ReportingState(incident = IncidentChoice.Trapped, people = PeopleChoice.Two, landmark = "Near San Isidro Gymnasium"),
            {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    }
}
