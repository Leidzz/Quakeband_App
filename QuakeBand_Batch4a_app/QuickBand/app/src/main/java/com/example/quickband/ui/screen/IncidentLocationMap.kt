package com.example.quickband.ui.screen

import android.content.Context
import android.location.Geocoder
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.example.quickband.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.PI
import kotlin.math.sin

@Suppress("DEPRECATION")
private suspend fun locateAddress(context: Context, address: String): LatLng? = withContext(Dispatchers.IO) {
    if (!Geocoder.isPresent()) return@withContext null
    try {
        Geocoder(context).getFromLocationName("$address, Philippines", 2)?.singleOrNull()
            ?.takeIf { it.hasLatitude() && it.hasLongitude() && it.countryCode.equals("PH", true) }
            ?.let { LatLng(it.latitude, it.longitude) }
    } catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }
}

@Composable
internal fun IncidentLocationMap(detail: ResponseDetail) {
    val context = LocalContext.current
    val address = detail.location.takeUnless { it.isBlank() || it in setOf("Unavailable", "Location unavailable") }
    val lat = detail.latitude
    val lng = detail.longitude
    val gps = if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0) LatLng(lat, lng) else null
    if (gps == null && address == null) {
        Text("No location supplied.", style = MaterialTheme.typography.bodySmall)
        return
    }
    // Offline: show the map as it looked the last time it loaded on this phone.
    val savedFile = remember(detail.incidentId) {
        java.io.File(context.filesDir, "maps/" + detail.incidentId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".jpg")
    }
    var saved by remember(savedFile) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(savedFile) {
        saved = withContext(Dispatchers.IO) { if (savedFile.exists()) android.graphics.BitmapFactory.decodeFile(savedFile.path) else null }
    }
    // Start the heavy Google map only after the screen has drawn, so opening an incident feels instant.
    var mapStarted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(400); mapStarted = true }
    key(detail.incidentId, gps, address) {
        var attempt by remember { mutableIntStateOf(0) }
        key(attempt) {
            var point by remember { mutableStateOf(gps) }
            var searching by remember { mutableStateOf(gps == null) }
            var loaded by remember { mutableStateOf(false) }
            var timedOut by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                if (gps == null && address != null) point = locateAddress(context, address)
                searching = false
            }
            LaunchedEffect(loaded) {
                if (!loaded) { delay(18000); timedOut = true }
            }
            // Clean rounded frame with a thin border (no blurred edges) so the dark map sits well in the card.
            Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFE8E4DC))
                .border(1.dp, Color(0xFF3A404B), RoundedCornerShape(12.dp))) {
                if (mapStarted) GoogleIncidentMap(point, gps != null, onLoaded = { loaded = true }, snapshotFile = savedFile.takeIf { point != null })
                // Like the dashboard: a small "Open in Google Maps" button in the corner of the map.
                Surface(onClick = { openInMaps(context, detail) }, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                    shape = RoundedCornerShape(8.dp), color = Color.White, contentColor = Color(0xFF111827), shadowElevation = 2.dp) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(androidx.compose.material.icons.Icons.Filled.LocationOn, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open in Google Maps", style = MaterialTheme.typography.labelLarge)
                    }
                }
                val offlineCopy = saved
                if (!loaded && offlineCopy != null) {
                    // Last saved copy, with the pin at the centre (the map was centred on the pin when saved).
                    androidx.compose.foundation.Image(offlineCopy.asImageBitmap(), "Saved map", Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    Box(Modifier.align(Alignment.Center).size(14.dp).background(Color(0xFFD32F35), androidx.compose.foundation.shape.CircleShape))
                    Surface(Modifier.align(Alignment.TopStart).padding(8.dp), shape = RoundedCornerShape(8.dp), color = Color(0xCC121418)) {
                        Text("Saved map \u00b7 last time online", Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            color = Color(0xFFECEEF2), style = MaterialTheme.typography.labelSmall)
                    }
                } else if (!loaded) Surface(Modifier.align(Alignment.Center), shape = RoundedCornerShape(12.dp)) {
                    Text(if (timedOut) "Map unavailable" else "Loading map\u2026", Modifier.padding(10.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(when {
                gps != null -> "Reported GPS pin · ${gps.latitude}, ${gps.longitude}"
                searching -> "Finding the reported address…"
                point != null -> "Approximate address match · Confirm against the landmark."
                else -> "Area overview · Couldn’t pinpoint this address."
            }, style = MaterialTheme.typography.bodySmall, color = Color(0xFFA3A9B5))
            if ((!loaded && timedOut) || (!searching && point == null)) TextButton(onClick = { attempt++ }) { Text("Retry map") }
        }
    }
}

@Composable
private fun GoogleIncidentMap(point: LatLng?, precise: Boolean, onLoaded: () -> Unit, snapshotFile: java.io.File? = null) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember(context, lifecycle) { MapView(context).apply { onCreate(null) } }
    var map by remember(view) { mutableStateOf<GoogleMap?>(null) }
    var anchor by remember(view, point) { mutableStateOf<Offset?>(null) }
    var tilesReady by remember(view) { mutableStateOf(false) }
    DisposableEffect(view, lifecycle) {
        var disposed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        view.getMapAsync { ready ->
            if (!disposed) {
                // Standard street map (same look as the dashboard map): street names and landmarks stay visible.
                // Keep the Google attribution inside the unfaded area.
                val inset = (6 * context.resources.displayMetrics.density).toInt()
                ready.setPadding(inset, inset, inset, inset)
                ready.uiSettings.isMapToolbarEnabled = false
                ready.uiSettings.isTiltGesturesEnabled = false
                ready.uiSettings.isZoomControlsEnabled = true
                ready.uiSettings.isZoomGesturesEnabled = true
                ready.isBuildingsEnabled = true
                ready.setOnMapLoadedCallback {
                    if (!disposed) {
                        tilesReady = true; onLoaded()
                        // Keep a copy of this view so the map can still be shown later without a signal.
                        snapshotFile?.let { file ->
                            ready.snapshot { bmp ->
                                if (bmp != null) Thread {
                                    try { file.parentFile?.mkdirs(); file.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) } }
                                    catch (_: java.io.IOException) {}
                                }.start()
                            }
                        }
                    }
                }
                map = ready
            }
        }
        onDispose {
            disposed = true
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }
    DisposableEffect(map, point) {
        val ready = map
        fun project() {
            anchor = point?.let { ready?.projection?.toScreenLocation(it) }?.let { Offset(it.x.toFloat(), it.y.toFloat()) }
        }
        if (ready != null) {
            ready.setOnCameraMoveListener { project() }
            ready.setOnCameraIdleListener { project() }
            ready.moveCamera(CameraUpdateFactory.newLatLngZoom(point ?: LatLng(12.88, 121.77),
                if (point == null) 5f else if (precise) 17f else 15f))
            project()
        }
        onDispose { ready?.setOnCameraMoveListener(null); ready?.setOnCameraIdleListener(null) }
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        val tip = anchor
        if (tilesReady && tip != null && point != null) key(point) { LandingPin(tip) }
    }
}

@Composable
private fun LandingPin(anchor: Offset) {
    val context = LocalContext.current
    val reducedMotion = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val clock = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reducedMotion) clock.animateTo(1f, tween(1450, easing = LinearEasing)) }
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Reported location marker" }) {
        val t = clock.value * 1450f
        fun arc(start: Float, end: Float, height: Float): Float {
            val u = ((t - start) / (end - start)).coerceIn(0f, 1f)
            return 4f * u * (1f - u) * height
        }
        val h = when {
            t < 360f -> 68f * (1f - (t / 360f) * (t / 360f))
            t < 440f -> 0f
            t < 750f -> arc(440f, 750f, 21f)
            t < 820f -> 0f
            else -> arc(820f, 1040f, 8f)
        }
        val red = Color(0xFFD32F35)
        var squash = 0f
        for ((start, duration) in listOf(360f to 80f, 750f to 70f, 1040f to 65f)) {
            val u = (t - start) / duration
            if (u in 0f..1f) squash = sin(u * PI).toFloat() * if (start == 360f) 0.25f else 0.15f
            val wave = (t - start) / 400f
            if (wave in 0f..1f) drawCircle(red.copy(alpha = (1f - wave) * .48f),
                (5f + wave * 29f).dp.toPx(), anchor, style = Stroke(1.8.dp.toPx()))
        }
        drawCircle(Color.Black.copy(alpha = .14f), 5.dp.toPx(), anchor)
        val pixelsPerDp = density
        withTransform({
            translate(anchor.x, anchor.y - h * pixelsPerDp)
            scale((1f + squash) * pixelsPerDp, (1f - squash) * pixelsPerDp, Offset.Zero)
        }) {
            val pin = Path().apply {
                moveTo(0f, 0f); cubicTo(-3f, -5f, -14f, -15f, -14f, -24f)
                cubicTo(-14f, -43f, 14f, -43f, 14f, -24f)
                cubicTo(14f, -15f, 3f, -5f, 0f, 0f); close()
            }
            drawPath(pin, Color.White, style = Stroke(3f))
            drawPath(pin, red)
            drawCircle(Color.White, 5f, Offset(0f, -24f))
        }
    }
}
