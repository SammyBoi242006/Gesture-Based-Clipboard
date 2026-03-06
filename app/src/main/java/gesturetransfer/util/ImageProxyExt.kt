package com.gesturetransfer.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import androidx.camera.core.ImageProxy
import java.io.ByteArrayOutputStream

/**
 * Converts a CameraX [ImageProxy] to a [Bitmap].
 *
 * Handles both RGBA_8888 and YUV_420_888 output formats.
 * The caller is responsible for closing the [ImageProxy] after this call.
 */
fun ImageProxy.toBitmap(): Bitmap {
    return when (format) {
        // CameraX ImageAnalysis with OUTPUT_IMAGE_FORMAT_RGBA_8888
        android.graphics.PixelFormat.RGBA_8888 -> rgbaToBitmap()
        // YUV fallback
        ImageFormat.YUV_420_888 -> yuvToBitmap()
        else -> throw IllegalArgumentException("Unsupported ImageProxy format: $format")
    }
}

private fun ImageProxy.rgbaToBitmap(): Bitmap {
    val plane = planes[0]
    val buffer = plane.buffer
    val pixelStride = plane.pixelStride
    val rowStride = plane.rowStride
    val rowPadding = rowStride - pixelStride * width

    val bitmap = Bitmap.createBitmap(
        width + rowPadding / pixelStride,
        height,
        Bitmap.Config.ARGB_8888
    )
    bitmap.copyPixelsFromBuffer(buffer)

    return if (rowPadding > 0) {
        Bitmap.createBitmap(bitmap, 0, 0, width, height)
    } else {
        bitmap
    }
}

private fun ImageProxy.yuvToBitmap(): Bitmap {
    val yBuffer = planes[0].buffer
    val uBuffer = planes[1].buffer
    val vBuffer = planes[2].buffer

    val ySize = yBuffer.remaining()
    val uSize = uBuffer.remaining()
    val vSize = vBuffer.remaining()

    val nv21 = ByteArray(ySize + uSize + vSize)
    yBuffer.get(nv21, 0, ySize)
    vBuffer.get(nv21, ySize, vSize)
    uBuffer.get(nv21, ySize + vSize, uSize)

    val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
    val out = ByteArrayOutputStream()
    yuvImage.compressToJpeg(Rect(0, 0, width, height), 90, out)
    val imageBytes = out.toByteArray()
    return BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
}
