package com.gesturetransfer.service.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.gesturetransfer.model.ScreenshotPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.gesturetransfer.util.VisualFeedbackManager
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * AccessibilityService that provides global screen capture capabilities
 * without requiring user-facing screen recording permissions once enabled.
 */
class GlobalScreenshotService : AccessibilityService() {

    companion object {
        private const val TAG = "GlobalScreenshotService"
        
        @Volatile
        var instance: GlobalScreenshotService? = null
            private set

        private var feedbackManager: VisualFeedbackManager? = null

        fun showFeedback() {
            feedbackManager?.showScreenshotCaptured()
        }

        private val _latestPayload = MutableStateFlow<ScreenshotPayload?>(null)
        val latestPayload = _latestPayload.asStateFlow()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "Accessibility Service Connected")
        instance = this
        feedbackManager = VisualFeedbackManager(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No-op: We only use this service for taking screenshots
    }

    override fun onInterrupt() {
        Log.w(TAG, "Accessibility Service Interrupted")
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    /**
     * Captures a screenshot of the default display.
     * Only works on Android 11+.
     */
    suspend fun captureScreenshot(quality: Int = 85): ScreenshotPayload? = suspendCoroutine { continuation ->
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Log.e(TAG, "captureScreenshot: Android version too low (Requires 11+)")
            continuation.resume(null)
            return@suspendCoroutine
        }

        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, Executors.newSingleThreadExecutor(), object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val bitmap = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                        ?: run {
                            Log.e(TAG, "Failed to wrap hardware buffer into bitmap")
                            continuation.resume(null)
                            return
                        }
                    
                    // Hardware bitmaps can't be compressed/saved directly, create a software copy
                    val softwareBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    screenshot.hardwareBuffer.close()

                    val compressed = compressBitmap(softwareBitmap, quality)
                    val payload = ScreenshotPayload(
                        id = UUID.randomUUID().toString(),
                        bitmap = softwareBitmap,
                        compressedBytes = compressed
                    )
                    
                    _latestPayload.value = payload
                    Log.d(TAG, "Screenshot capture SUCCESS (id: ${payload.id})")
                    continuation.resume(payload)
                }

                override fun onFailure(errorCode: Int) {
                    Log.e(TAG, "Screenshot capture FAILED with error code: $errorCode")
                    continuation.resume(null)
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "Exception during takeScreenshot", e)
            continuation.resume(null)
        }
    }

    private fun compressBitmap(bitmap: Bitmap, quality: Int): ByteArray {
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.toByteArray()
        }
    }
}
