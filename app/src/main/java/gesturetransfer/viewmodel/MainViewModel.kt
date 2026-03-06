package gesturetransfer.viewmodel

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gesturetransfer.model.*
import com.gesturetransfer.service.capture.ScreenCaptureService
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
import javax.inject.Inject

/**
 * Central ViewModel coordinating gesture detection → capture → transfer pipeline.
 *
 * Role is NO LONGER chosen manually:
 *   - Every device advertises AND discovers simultaneously (peer-to-peer)
 *   - ✊ FIST   → capture screen and send to all connected peers
 *   - 🖐 OPEN_PALM → signal "ready to paste" (receiver side auto-handles incoming)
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
        val connectionStatus: String = "Looking for devices...",
        val lastGesture: HandGesture = HandGesture.NONE,
        val gestureConfidence: Float = 0f,
        val receivedScreenshots: List<ReceivedScreenshot> = emptyList(),
        val permissionState: AppPermissionState = AppPermissionState(),
        val projectionPermissionRequired: Boolean = false,
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    var screenCaptureService: ScreenCaptureService? = null

    private var gestureCooldownActive = false
    private var gestureObservationJob: Job? = null

    init {
        observeNearbyPeers()
        observeNearbyStatus()
        observeReceivedScreenshots()
    }

    // ── Startup ────────────────────────────────────────────────────────────

    /**
     * Called once from the main screen. Starts advertising + discovery so
     * both devices find each other automatically, then begins gesture detection.
     */
    fun startSession() {
        gestureDetectorService.initialize()
        // Advertise so the other device can find us
        nearbyConnectionManager.startAdvertising()
        // Discover so we can find the other device
        nearbyConnectionManager.startDiscovery()
        startGestureObservation()
    }

    fun stopSession() {
        gestureDetectorService.release()
        gestureObservationJob?.cancel()
        cameraManager.release()
        nearbyConnectionManager.disconnectAll()
    }

    fun getCameraManager(): CameraManager = cameraManager

    // ── Gesture Observation ────────────────────────────────────────────────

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

    // ── FIST → Capture & Send ──────────────────────────────────────────────

    private fun triggerCaptureAndSend() {
        val connectedPeers = nearbyConnectionManager.getConnectedPeers()
        if (connectedPeers.isEmpty()) {
            _uiState.update {
                it.copy(transferState = TransferState.Error("No connected devices nearby"))
            }
            return
        }

        _uiState.update { it.copy(transferState = TransferState.CapturingScreen) }
        startCooldown()

        viewModelScope.launch(Dispatchers.IO) {
            delay(300) // brief delay so the fist animation is visible
            val payload = screenCaptureService?.captureScreenshot()

            if (payload == null) {
                _uiState.update {
                    it.copy(transferState = TransferState.Error("Screen capture failed — grant Media Projection permission"))
                }
                return@launch
            }

            // Send to ALL connected peers
            connectedPeers.forEach { peer ->
                _uiState.update {
                    it.copy(transferState = TransferState.Sending(0, peer))
                }
                nearbyConnectionManager.sendScreenshot(peer.endpointId, payload) { success ->
                    _uiState.update {
                        if (success) it.copy(transferState = TransferState.SendSuccess(payload, peer))
                        else it.copy(transferState = TransferState.Error("Send to ${peer.name} failed"))
                    }
                }
            }
        }
    }

    // ── OPEN_PALM → Ready to paste (receiver side) ─────────────────────────

    private fun onOpenPalmDetected() {
        // The receiver side is always listening for incoming payloads via
        // NearbyConnectionManager. Open palm simply resets any error/success
        // state and shows "ready" so the sender knows to send now.
        startCooldown()
        _uiState.update { it.copy(transferState = TransferState.Idle) }
        Log.d(TAG, "Open palm: receiver ready / state reset")
    }

    // ── Public helpers ─────────────────────────────────────────────────────

    fun dismissReceivedScreenshot() {
        _uiState.update { it.copy(transferState = TransferState.Idle) }
    }

    fun connectToPeer(endpointId: String) {
        nearbyConnectionManager.requestConnection(endpointId)
    }

    fun updatePermissions(state: AppPermissionState) {
        _uiState.update { it.copy(permissionState = state) }
    }

    fun onMediaProjectionResult(resultCode: Int, data: Intent?) {
        _uiState.update { it.copy(projectionPermissionRequired = false) }
    }

    // ── Nearby Observers ──────────────────────────────────────────────────

    private fun observeNearbyPeers() {
        viewModelScope.launch {
            nearbyConnectionManager.peers.collect { peersMap ->
                _uiState.update { it.copy(peers = peersMap.values.toList()) }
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

    // ── Cooldown ───────────────────────────────────────────────────────────

    private fun startCooldown() {
        gestureCooldownActive = true
        viewModelScope.launch {
            delay(GESTURE_COOLDOWN_MS)
            gestureCooldownActive = false
        }
    }

    override fun onCleared() {
        super.onCleared()
        gestureDetectorService.release()
        nearbyConnectionManager.disconnectAll()
    }
}
