package com.kaagaz.app.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException

private const val MAX_IMAGE_SIDE = 2048

internal fun decodeDocumentBitmap(file: File): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null

    val longestSide = maxOf(options.outWidth, options.outHeight)
    options.inSampleSize = 1
    while (longestSide / options.inSampleSize > MAX_IMAGE_SIDE) {
        options.inSampleSize *= 2
    }
    options.inJustDecodeBounds = false

    val exif = try {
        ExifInterface(file)
    } catch (_: IOException) {
        return null
    }
    val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return null
    if (exif.rotationDegrees == 0 && !exif.isFlipped) return bitmap

    val transform = Matrix().apply {
        if (exif.isFlipped) setScale(-1f, 1f)
        postRotate(exif.rotationDegrees.toFloat())
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
        .also { if (it !== bitmap) bitmap.recycle() }
}
