package com.example.quickband.ui.screen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Where a photo's time came from (contract v8): the camera in the app, the gallery photo's EXIF, or the moment it was picked. */
internal enum class PhotoTimeSource(val stored: String) { CAMERA("camera"), EXIF("exif"), PICKED("picked") }

/** A photo ready to send: preview, JPEG bytes (max 200 KB, with the time burned into a corner) and when it was taken. */
internal data class PreparedPhoto(val bitmap: Bitmap, val bytes: ByteArray, val takenAt: Long, val source: PhotoTimeSource)

internal fun prepareEvidencePhoto(context: Context, uri: Uri?, camera: Bitmap?, onDecoded: () -> Unit = {}): PreparedPhoto {
    val pickedAt = System.currentTimeMillis()
    val fromCamera = camera != null || uri?.authority == "${context.packageName}.proofphotos"
    val exif = if (!fromCamera && uri != null) exifTakenAt(context, uri, pickedAt) else null
    val takenAt = exif ?: pickedAt
    val source = when { fromCamera -> PhotoTimeSource.CAMERA; exif != null -> PhotoTimeSource.EXIF; else -> PhotoTimeSource.PICKED }
    val decoded = camera ?: ImageDecoder.decodeBitmap(ImageDecoder.createSource(
        context.contentResolver, requireNotNull(uri))) { decoder, info, _ ->
        val ratio = minOf(1.0, 800.0 / maxOf(info.size.width, info.size.height))
        decoder.setTargetSize(maxOf(1, (info.size.width * ratio).toInt()), maxOf(1, (info.size.height * ratio).toInt()))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = true
    }
    onDecoded()
    val bitmap = stampPhoto(if (decoded.isMutable) decoded else decoded.copy(Bitmap.Config.ARGB_8888, true), takenAt, source)
    val output = ByteArrayOutputStream()
    for (quality in listOf(82, 65, 45, 25)) {
        output.reset()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output))
        if (output.size() <= 200000) break
    }
    check(output.size() <= 200000)
    return PreparedPhoto(bitmap, output.toByteArray(), takenAt, source)
}

/** The gallery photo's EXIF DateTimeOriginal (or DateTime) in epoch ms, or null when missing or not believable. */
private fun exifTakenAt(context: Context, uri: Uri, now: Long): Long? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { stream ->
        val exif = ExifInterface(stream)
        val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            ?: return@use null
        val offset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
        val format = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply {
            isLenient = false
            // EXIF time is the camera's local time; without an offset, assume the phone's time zone.
            timeZone = offset?.let { TimeZone.getTimeZone("GMT$it") } ?: TimeZone.getDefault()
        }
        format.parse(raw.trim())?.time
    }
}.getOrNull()?.takeIf { it in 946684800000L..(now + 5 * 60_000L) }   // 2000-01-01 .. now + 5 min

/** Burns the date and time into the bottom-right corner so it travels with the image (dashboard, other phones). */
private fun stampPhoto(bitmap: Bitmap, takenAt: Long, source: PhotoTimeSource): Bitmap {
    val label = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date(takenAt)) +
        if (source == PhotoTimeSource.PICKED) " (picked)" else ""
    val canvas = Canvas(bitmap)
    val size = (minOf(bitmap.width, bitmap.height) * 0.045f).coerceAtLeast(12f)
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = size; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val pad = size * 0.4f
    val width = text.measureText(label)
    val box = RectF(bitmap.width - width - pad * 3, bitmap.height - size - pad * 3,
        bitmap.width - pad, bitmap.height - pad)
    canvas.drawRoundRect(box, pad, pad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(170, 0, 0, 0) })
    canvas.drawText(label, box.left + pad, box.bottom - pad - text.descent() / 2, text)
    return bitmap
}

/** Short label for a photo time shown under a photo, e.g. "Taken 9 Dec 2026, 2:32 PM". */
internal fun photoTimeLabel(takenAt: Long, source: String?): String {
    val time = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        .format(java.util.Date(takenAt))
    return when (source) {
        PhotoTimeSource.PICKED.stored -> "Added $time (no camera time)"
        else -> "Taken $time"
    }
}
