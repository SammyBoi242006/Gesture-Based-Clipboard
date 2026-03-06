package com.gesturetransfer.service.gesture

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.gesturetransfer.model.GestureDetectionResult
import com.gesturetransfer.model.HandGesture
import com.gesturetransfer.model.NormalizedLandmark
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Wraps MediaPipe GestureRecognizer to emit [GestureDetectionResult].
 *
 * Model file "gesture_recognizer.task" must be in app/src/main/assets/
 */
@Singleton
class GestureDetectorService @Inject constructor(
    private val context: Context
) {
    companion object {
        private const val TAG = "GestureDetectorService"
        private const val MODEL_ASSET = "gesture_recognizer.task"
        private const val DEBOUNCE_FRAMES = 8
        private const val MIN_CONFIDENCE = 0.72f
    }

    private var gestureRecognizer: GestureRecognizer? = null

    private val _gestureFlow = MutableStateFlow(GestureDetectionResult(HandGesture.NONE, 0f))
    val gestureFlow: StateFlow<GestureDetectionResult> = _gestureFlow.asStateFlow()

    private var consecutiveFrameCount = 0
    private var lastRawGesture = HandGesture.NONE

    fun initialize() {
        if (gestureRecognizer != null) return
        try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET)
                .build()

            val options = GestureRecognizer.GestureRecognizerOptions.builder()
                .setBaseOptions(baseOptions)
                .setNumHands(1)
                .setMinHandDetectionConfidence(MIN_CONFIDENCE)
                .setMinHandPresenceConfidence(MIN_CONFIDENCE)
                .setMinTrackingConfidence(MIN_CONFIDENCE)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setResultListener { result, _ -> handleResult(result) }
                .setErrorListener { error ->
                    Log.e(TAG, "MediaPipe error: ${error.message}", error)
                }
                .build()

            gestureRecognizer = GestureRecognizer.createFromOptions(context, options)
            Log.d(TAG, "GestureRecognizer initialized")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize GestureRecognizer", e)
        }
    }

    fun release() {
        gestureRecognizer?.close()
        gestureRecognizer = null
        Log.d(TAG, "GestureRecognizer released")
    }

    fun processFrame(bitmap: Bitmap, timestampMs: Long) {
        val recognizer = gestureRecognizer ?: return
        try {
            val mpImage = BitmapImageBuilder(bitmap).build()
            recognizer.recognizeAsync(mpImage, timestampMs)
        } catch (e: Exception) {
            Log.e(TAG, "Error processing frame", e)
        }
    }

    private fun handleResult(result: GestureRecognizerResult) {
        if (result.gestures().isEmpty() || result.gestures()[0].isEmpty()) {
            resetDebounce()
            return
        }

        val top = result.gestures()[0][0]
        val rawGesture = mapCategory(top.categoryName())
        val confidence = top.score()

        if (confidence < MIN_CONFIDENCE) {
            resetDebounce()
            return
        }

        if (rawGesture == lastRawGesture) {
            consecutiveFrameCount++
        } else {
            lastRawGesture = rawGesture
            consecutiveFrameCount = 1
        }

        if (consecutiveFrameCount >= DEBOUNCE_FRAMES) {
            _gestureFlow.value = GestureDetectionResult(
                gesture = rawGesture,
                confidence = confidence,
                handLandmarks = extractLandmarks(result)
            )
            consecutiveFrameCount = 0
        }
    }

    private fun resetDebounce() {
        if (_gestureFlow.value.gesture != HandGesture.NONE) {
            _gestureFlow.value = GestureDetectionResult(HandGesture.NONE, 0f)
        }
        consecutiveFrameCount = 0
        lastRawGesture = HandGesture.NONE
    }

    private fun mapCategory(category: String): HandGesture = when (category) {
        "Closed_Fist" -> HandGesture.FIST
        "Open_Palm"   -> HandGesture.OPEN_PALM
        else          -> HandGesture.NONE
    }

    private fun extractLandmarks(result: GestureRecognizerResult): List<NormalizedLandmark> {
        if (result.landmarks().isEmpty()) return emptyList()
        return result.landmarks()[0].map { lm -> NormalizedLandmark(lm.x(), lm.y(), lm.z()) }
    }
}
