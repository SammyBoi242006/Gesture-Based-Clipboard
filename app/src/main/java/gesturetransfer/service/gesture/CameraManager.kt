package com.gesturetransfer.service.gesture

import android.content.Context
import android.util.Log
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.gesturetransfer.util.toBitmap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages CameraX lifecycle: sets up [Preview] and [ImageAnalysis] use cases.
 *
 * The [ImageAnalysis] use case feeds frames to [GestureDetectorService]
 * on a dedicated single-thread executor to avoid blocking the main thread.
 */
@Singleton
class CameraManager @Inject constructor(
    private val context: Context,
    private val gestureDetectorService: GestureDetectorService
) {
    companion object {
        private const val TAG = "CameraManager"
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    /**
     * Binds CameraX use cases to the given [lifecycleOwner].
     * Call from a Fragment or composable that has a valid lifecycle.
     *
     * @param lifecycleOwner  The composable/fragment lifecycle owner
     * @param previewView     Surface to render the live preview
     * @param lensFacing      [CameraSelector.LENS_FACING_FRONT] or BACK
     */
    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        lensFacing: Int = CameraSelector.LENS_FACING_FRONT
    ) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            cameraProvider = cameraProviderFuture.get()
            bindUseCases(lifecycleOwner, previewView, lensFacing)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindUseCases(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        lensFacing: Int
    ) {
        val provider = cameraProvider ?: return

        val cameraSelector = CameraSelector.Builder()
            .requireLensFacing(lensFacing)
            .build()

        // ── Preview use case ──────────────────────────────────────────────
        val preview = Preview.Builder()
            .setTargetAspectRatio(AspectRatio.RATIO_4_3)
            .build()
            .also { it.setSurfaceProvider(previewView.surfaceProvider) }

        // ── Analysis use case ─────────────────────────────────────────────
        val imageAnalysis = ImageAnalysis.Builder()
            .setTargetAspectRatio(AspectRatio.RATIO_4_3)
            // Only keep the latest frame; drop stale ones to avoid backpressure
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()

        imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
            processImageProxy(imageProxy)
        }

        try {
            provider.unbindAll()
            provider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageAnalysis)
            Log.d(TAG, "CameraX use cases bound successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Use case binding failed", e)
        }
    }

    private fun processImageProxy(imageProxy: ImageProxy) {
        val bitmap = imageProxy.toBitmap()
        gestureDetectorService.processFrame(bitmap, imageProxy.imageInfo.timestamp / 1_000_000)
        imageProxy.close()
    }

    fun stopCamera() {
        cameraProvider?.unbindAll()
        Log.d(TAG, "Camera stopped")
    }

    fun release() {
        stopCamera()
        analysisExecutor.shutdown()
    }
}
