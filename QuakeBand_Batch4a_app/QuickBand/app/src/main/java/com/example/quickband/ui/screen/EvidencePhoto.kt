package com.example.quickband.ui.screen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.ByteArrayOutputStream

internal fun prepareEvidencePhoto(context: Context, uri: Uri?, camera: Bitmap?, onDecoded: () -> Unit = {}): Pair<Bitmap, ByteArray> {
    val bitmap = camera ?: ImageDecoder.decodeBitmap(ImageDecoder.createSource(
        context.contentResolver, requireNotNull(uri))) { decoder, info, _ ->
        val ratio = minOf(1.0, 800.0 / maxOf(info.size.width, info.size.height))
        decoder.setTargetSize(maxOf(1, (info.size.width * ratio).toInt()), maxOf(1, (info.size.height * ratio).toInt()))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    onDecoded()
    val output = ByteArrayOutputStream()
    for (quality in listOf(82, 65, 45, 25)) {
        output.reset()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output))
        if (output.size() <= 200000) break
    }
    check(output.size() <= 200000)
    return bitmap to output.toByteArray()
}
