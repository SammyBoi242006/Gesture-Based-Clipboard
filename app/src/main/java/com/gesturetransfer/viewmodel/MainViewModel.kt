package com.gesturetransfer.viewmodel

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gesturetransfer.model.*
import com.gesturetransfer.service.capture.GlobalScreenshotService
import com.gesturetransfer.service.gesture.CameraManager
import com.gesturetransfer.service.gesture.GestureDetectorService
import com.gesturetransfer.service.network.NearbyConnectionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import com.gesturetransfer.util.ScreenshotUtils
import java.util.UUID
import javax.inject.Inject

/**
 * Central ViewModel coordinating gesture detection → capture → transfer pipeline.
 */
@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val gestureDetectorService: GestureDetectorService,
    private val cameraManager: CameraManager,
    private val nearbyConnectionManager: NearbyConnectionManager,
) : ViewModel() {

    companion object {
        private const val TAG = "MainViewModel"
        private const val GESTURE_COOLDOWN_MS = 3_000L
    }

    data class UiState(
        val transferState: TransferState = TransferState.Idle,
        val peers: List<PeerDevice> = emptyList(),
        val connectionStatus: String = "Idle",
        val lastGesture: HandGesture = HandGesture.NONE,
        val gestureConfidence: Float = 0f,
        val receivedScreenshots: List<ReceivedScreenshot> = emptyList(),
        val permissionState: AppPermissionState = AppPermissionState(),
        val accessibilityServiceEnabled: Boolean = false,
        val isNearbySyncing: Boolean = false,
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    // No longer using bound service, but static instance or constructor-injected
    // GlobalScreenshotService is accessed via its singleton instance for simplicity here.

    private var gestureCooldownActive = false
    private var isCapturing = false
    private var gestureObservationJob: Job? = null
    private var pendingScreenshot: ScreenshotPayload? = null

    init {
        observeNearbyPeers()
        observeNearbyStatus()
        observeReceivedScreenshots()
        observeControlMessages()
    }

    fun startSession() {
        gestureDetectorService.initialize()
        
        // Start background monitoring
        val monitorIntent = Intent(context, com.gesturetransfer.service.GestureMonitorService::class.java)
        try {
            context.startForegroundService(monitorIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start GestureMonitorService", e)
        }

        // Start discovery/advertising automatically to find trusted peers
        startNearbySync()
        startGestureObservation()
    }

    fun startNearbySync() {
        if (_uiState.value.isNearbySyncing) return
        _uiState.update { it.copy(isNearbySyncing = true, connectionStatus = "Searching...") }
        nearbyConnectionManager.startConnectionSync()
    }

    fun stopNearbySync() {
        _uiState.update { it.copy(isNearbySyncing = false, connectionStatus = "Idle") }
        nearbyConnectionManager.stopNearbySync()
    }

    fun stopSession() {
        gestureObservationJob?.cancel()
    }

    fun getCameraManager(): CameraManager = cameraManager

    private fun startGestureObservation() {
        gestureObservationJob?.cancel()
        gestureObservationJob = viewModelScope.launch {
            gestureDetectorService.gestureFlow.collect { result ->
                _uiState.update {
                    it.copy(
                        lastGesture = result.gesture,
                        gestureConfidence = result.confidence
                    )
                }
                if (!gestureCooldownActive && result.gesture != HandGesture.NONE) {
                    handleGesture(result.gesture)
                }
            }
        }
    }

    private fun handleGesture(gesture: HandGesture) {
        Log.d(TAG, "Gesture detected: $gesture")
        when (gesture) {
            HandGesture.FIST      -> triggerCaptureAndSend()
            HandGesture.OPEN_PALM -> onOpenPalmDetected()
            else                  -> {}
        }
    }

    private fun triggerCaptureAndSend() {
        if (isCapturing) return
        isCapturing = true

        _uiState.update { it.copy(transferState = TransferState.CapturingScreen) }
        startCooldown()

        viewModelScope.launch(Dispatchers.IO) {
            delay(300) 
            val service = GlobalScreenshotService.instance
            val payload = service?.captureScreenshot()

            if (payload == null) {
                _uiState.update {
                    it.copy(transferState = TransferState.Error("Screen capture failed — Ensure Accessibility Service is enabled"))
                }
                return@launch
            }

            // Save locally and copy to clipboard
            val uri = ScreenshotUtils.saveToGallery(context, payload.bitmap, "Screenshot_${UUID.randomUUID()}.jpg")
            if (uri != null) {
                ScreenshotUtils.copyImageToClipboard(context, uri)
            }
            
            pendingScreenshot = payload
            _uiState.update { it.copy(transferState = TransferState.Idle) }
            GlobalScreenshotService.showFeedback()

            // If already connected, send immediately
            val connectedPeers = nearbyConnectionManager.getConnectedPeers()
            if (connectedPeers.isNotEmpty()) {
                sendPendingScreenshot(connectedPeers)
            }
            
            // Cooldown before allowing next capture
            delay(2000L)
            isCapturing = false
        }
    }

    private fun sendPendingScreenshot(peers: List<PeerDevice>) {
        val payload = pendingScreenshot ?: return
        viewModelScope.launch(Dispatchers.IO) {
            peers.forEach { peer ->
                _uiState.update { it.copy(transferState = TransferState.Sending(0, peer)) }
                nearbyConnectionManager.sendScreenshot(peer.endpointId, payload) { success ->
                    _uiState.update {
                        if (success) {
                            pendingScreenshot = null
                            it.copy(transferState = TransferState.SendSuccess(payload, peer))
                        } else {
                            it.copy(transferState = TransferState.Error("Send to ${peer.name} failed"))
                        }
                    }
                }
            }
        }
    }

    private fun onOpenPalmDetected() {
        startCooldown()
        startNearbySync()
        Log.d(TAG, "Open palm: Sending content request to trusted peers")
        viewModelScope.launch {
            delay(1000)
            val trustedPeers = nearbyConnectionManager.getConnectedPeers().filter { it.isTrusted }
            trustedPeers.forEach { peer ->
                nearbyConnectionManager.sendControlMessage(peer.endpointId, ControlMessage.REQUEST_CONTENT)
            }
        }
    }

    fun saveToGallery(screenshot: ReceivedScreenshot) {
        viewModelScope.launch(Dispatchers.IO) {
            val resolver = context.contentResolver
            val contentValues = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "Screenshot_${screenshot.id}.jpg")
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/GestureTransfer")
                    put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val imageUri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            if (imageUri != null) {
                try {
                    resolver.openOutputStream(imageUri).use { outputStream ->
                        if (outputStream != null) {
                            screenshot.bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 100, outputStream)
                        }
                    }
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        contentValues.clear()
                        contentValues.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                        resolver.update(imageUri, contentValues, null, null)
                    }
                    Log.d(TAG, "Screenshot saved to gallery: $imageUri")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to save screenshot", e)
                }
            }
        }
    }

    fun dismissReceivedScreenshot() {
        _uiState.update { it.copy(transferState = TransferState.Idle) }
    }

    fun connectToPeer(endpointId: String) {
        nearbyConnectionManager.requestConnection(endpointId)
    }

    fun trustDevice(endpointId: String) {
        nearbyConnectionManager.trustDevice(endpointId)
    }

    fun updatePermissions(state: AppPermissionState) {
        _uiState.update { it.copy(permissionState = state) }
    }

    fun updateAccessibilityStatus(enabled: Boolean) {
        _uiState.update { it.copy(accessibilityServiceEnabled = enabled) }
    }

    fun onMediaProjectionResult(resultCode: Int, data: Intent?) {
        // Obsolete, but keeping for compatibility if needed elsewhere
    }

    private fun observeNearbyPeers() {
        viewModelScope.launch {
            nearbyConnectionManager.peers.collect { peersMap ->
                val peerList = peersMap.values.toList()
                _uiState.update { it.copy(peers = peerList) }
                
                // If we just connected and have a pending screenshot, send it
                val newlyConnected = peerList.filter { it.connectionState == ConnectionState.CONNECTED }
                if (newlyConnected.isNotEmpty() && pendingScreenshot != null) {
                    sendPendingScreenshot(newlyConnected)
                }
            }
        }
    }

    private fun observeNearbyStatus() {
        viewModelScope.launch {
            nearbyConnectionManager.connectionStatus.collect { status ->
                _uiState.update { it.copy(connectionStatus = status) }
            }
        }
    }

    private fun observeReceivedScreenshots() {
        viewModelScope.launch {
            nearbyConnectionManager.receivedScreenshots.collect { screenshot ->
                _uiState.update { state ->
                    state.copy(
                        receivedScreenshots = state.receivedScreenshots + screenshot,
                        transferState = TransferState.ReceiveSuccess(screenshot)
                    )
                }
            }
        }
    }

    private fun startCooldown() {
        gestureCooldownActive = true
        viewModelScope.launch {
            delay(GESTURE_COOLDOWN_MS)
            gestureCooldownActive = false
        }
    }

    private fun observeControlMessages() {
        viewModelScope.launch {
            nearbyConnectionManager.controlMessages.collect { (endpointId, bytes) ->
                if (ControlMessage.isRequest(bytes)) {
                    Log.d(TAG, "MainViewModel: Received REQUEST_CONTENT from $endpointId")
                    if (pendingScreenshot != null) {
                        sendPendingScreenshot(listOf(PeerDevice(endpointId, "Requester", ConnectionState.CONNECTED)))
                    }
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        gestureDetectorService.release()
        nearbyConnectionManager.disconnectAll()
    }
}
