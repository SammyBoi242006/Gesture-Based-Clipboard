package com.gesturetransfer.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.OutputStream

object ScreenshotUtils {
    private const val TAG = "ScreenshotUtils"

    /**
     * Saves the bitmap to the public Pictures/GestureTransfer directory.
     * Returns the Content URI of the saved image.
     */
    fun saveToGallery(context: Context, bitmap: Bitmap, fileName: String): Uri? {
        val resolver = context.contentResolver
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/GestureTransfer")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val imageUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
        if (imageUri == null) {
            Log.e(TAG, "Failed to create new MediaStore record.")
            return null
        }

        try {
            resolver.openOutputStream(imageUri).use { outputStream ->
                if (outputStream == null) throw Exception("Failed to open output stream.")
                bitmap.compress(Bitmap.CompressFormat.JPEG, 100, outputStream)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(imageUri, contentValues, null, null)
            }
            Log.d(TAG, "Screenshot saved to: $imageUri")
            return imageUri
        } catch (e: Exception) {
            Log.e(TAG, "Error saving screenshot: ${e.message}")
            resolver.delete(imageUri, null, null)
            return null
        }
    }

    /**
     * Copies the image URI to the system clipboard.
     */
    fun copyImageToClipboard(context: Context, uri: Uri) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newUri(context.contentResolver, "Gesture Screenshot", uri)
        clipboard.setPrimaryClip(clip)
        Log.d(TAG, "Image URI copied to clipboard: $uri")
    }
}
