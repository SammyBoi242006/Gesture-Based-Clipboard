package com.gesturetransfer.model

import android.graphics.Bitmap

// ─────────────────────────────────────────────
// Gesture Domain
// ─────────────────────────────────────────────

/**
 * Supported hand gestures detected by MediaPipe.
 *
 * FIST      → capture screen and send to connected peers
 * OPEN_PALM → signal "ready to receive" / reset state
 * NONE      → no recognizable gesture
 */
enum class HandGesture {
    /** All fingers curled into fist → triggers CAPTURE & SEND */
    FIST,

    /** Open palm facing camera → ready to receive / reset */
    OPEN_PALM,

    /** No recognizable gesture */
    NONE
}

/**
 * Result emitted by the gesture detector on each frame.
 */
data class GestureDetectionResult(
    val gesture: HandGesture,
    /** Confidence score 0.0–1.0 */
    val confidence: Float,
    /** Normalized landmark coordinates for UI overlay */
    val handLandmarks: List<NormalizedLandmark> = emptyList()
)

data class NormalizedLandmark(val x: Float, val y: Float, val z: Float)

// ─────────────────────────────────────────────
// Transfer Domain
// ─────────────────────────────────────────────

data class ScreenshotPayload(
    val id: String,
    val bitmap: Bitmap,
    val compressedBytes: ByteArray,
    val timestampMs: Long = System.currentTimeMillis(),
    val sizeBytes: Int = compressedBytes.size
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ScreenshotPayload) return false
        return id == other.id
    }
    override fun hashCode(): Int = id.hashCode()
}

data class ReceivedScreenshot(
    val id: String,
    val bitmap: Bitmap,
    val senderEndpointId: String,
    val senderName: String,
    val timestampMs: Long = System.currentTimeMillis()
)

// ─────────────────────────────────────────────
// Nearby / Networking Domain
// ─────────────────────────────────────────────

data class PeerDevice(
    val endpointId: String,
    val name: String,
    val connectionState: ConnectionState = ConnectionState.DISCOVERED,
    val isTrusted: Boolean = false
)

enum class ConnectionState {
    DISCOVERED,
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
    REJECTED
}

sealed class TransferState {
    object Idle : TransferState()
    object CapturingScreen : TransferState()
    data class Sending(val progressPercent: Int, val targetDevice: PeerDevice) : TransferState()
    data class Receiving(val progressPercent: Int, val senderName: String) : TransferState()
    data class SendSuccess(val payload: ScreenshotPayload, val target: PeerDevice) : TransferState()
    data class ReceiveSuccess(val screenshot: ReceivedScreenshot) : TransferState()
    data class Error(val message: String, val cause: Throwable? = null) : TransferState()
}

// ─────────────────────────────────────────────
// UI / Permissions
// ─────────────────────────────────────────────

data class AppPermissionState(
    val cameraGranted: Boolean = false,
    val locationGranted: Boolean = false,
    val bluetoothGranted: Boolean = false,
    val nearbyWifiGranted: Boolean = false,
    val storageGranted: Boolean = false
) {
    val allGranted: Boolean
        get() = cameraGranted && locationGranted && bluetoothGranted

    val nearbyReady: Boolean
        get() = locationGranted && bluetoothGranted
}

// ─────────────────────────────────────────────
// Control Protocol
// ─────────────────────────────────────────────

object ControlMessage {
    /** Request the pending screenshot from the peer */
    val REQUEST_CONTENT = byteArrayOf(0x01)
    
    fun isRequest(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.size != 1) return false
        return bytes[0] == REQUEST_CONTENT[0]
    }
}
