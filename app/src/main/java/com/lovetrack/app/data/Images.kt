package com.lovetrack.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.max

private const val MAX_SIDE_PX = 1600

/** Shrinks a picked photo to at most 1600 px on its longest side and re-encodes it as JPEG. */
fun compressForUpload(ctx: Context, uri: Uri): ByteArray {
    val resolver = ctx.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    // decodeStream returns null when only the size is requested, so check the stream on its own.
    val sizeStream = resolver.openInputStream(uri) ?: throw IllegalArgumentException("Can't open that photo")
    sizeStream.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("That file isn't a photo")

    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE_PX) sample *= 2

    val bitmap = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: throw IllegalArgumentException("Can't read that photo")

    val out = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
    bitmap.recycle()
    return out.toByteArray()
}
