package com.example.quickband.ui.screen

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun ReportingRoute(viewModel: ReportingViewModel, onHome: () -> Unit, onSubmitted: (SubmittedReport) -> Unit,
    onReports: () -> Unit = {}) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        viewModel.locate(result.values.any { it })
    }
    // Same "Take photo / Choose from gallery" sheet as the responder photo proof (QbPhotoPicker.kt).
    val picker = rememberQbPhotoPicker(onPhoto = { viewModel.photo(it, null) }, onError = { viewModel.message(it) })
    val submitted by rememberUpdatedState(onSubmitted)
    DisposableEffect(viewModel) {
        viewModel.enter()
        onDispose { viewModel.leave() }
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ReportingEvent.Message -> Toast.makeText(context, event.text, Toast.LENGTH_LONG).show()
                is ReportingEvent.Submitted -> submitted(event.report)
                ReportingEvent.LocationPermission -> {
                    val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
                    if (context.checkSelfPermission(coarse) == PackageManager.PERMISSION_GRANTED) viewModel.locate(true)
                    else permission.launch(arrayOf(coarse, Manifest.permission.ACCESS_FINE_LOCATION))
                }
                ReportingEvent.ChoosePhoto -> picker.open()
            }
        }
    }
    ReportingScreen(state, viewModel::profile, viewModel::incident, viewModel::people, viewModel::landmark,
        viewModel::expand, viewModel::barangay, viewModel::requestLocation, viewModel::notes, viewModel::choosePhoto,
        viewModel::removePhoto, viewModel::retryPhoto, viewModel::submit, onHome, onReports, viewModel::watch)
}
