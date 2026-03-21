package com.gesturetransfer.service.network

import android.content.Context
import android.util.Log
import com.gesturetransfer.model.ConnectionState
import com.gesturetransfer.model.PeerDevice
import com.gesturetransfer.model.ReceivedScreenshot
import com.gesturetransfer.model.ScreenshotPayload
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.ByteArrayInputStream
import javax.inject.Inject
import javax.inject.Singleton
import com.gesturetransfer.util.PreferenceManager
import com.gesturetransfer.model.ControlMessage

/**
 * Manages all Nearby Connections API interactions.
 */
@Singleton
class NearbyConnectionManager @Inject constructor(
    private val context: Context,
    private val preferenceManager: PreferenceManager
) {
    companion object {
        private const val TAG = "NearbyConnectionManager"
        private const val SERVICE_ID = "com.gesturetransfer.nearby"
        private val STRATEGY = Strategy.P2P_CLUSTER
        private val LOCAL_DEVICE_NAME = android.os.Build.MODEL
    }

    private val connectionsClient = Nearby.getConnectionsClient(context)

    private val _peers = MutableStateFlow<Map<String, PeerDevice>>(emptyMap())
    val peers: StateFlow<Map<String, PeerDevice>> = _peers.asStateFlow()

    private val _connectionStatus = MutableStateFlow("Idle")
    val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()

    private val _receivedScreenshots = Channel<ReceivedScreenshot>(Channel.BUFFERED)
    val receivedScreenshots = _receivedScreenshots.receiveAsFlow()

    private val _sendProgress = MutableStateFlow<Pair<Long, Int>?>(null)
    val sendProgress: StateFlow<Pair<Long, Int>?> = _sendProgress.asStateFlow()

    private val incomingPayloadChunks = mutableMapOf<Long, ByteArray>()
    private val payloadSenderMap = mutableMapOf<Long, String>()

    fun startAdvertising(onSuccess: () -> Unit = {}, onFailure: (Exception) -> Unit = {}) {
        val advertisingOptions = AdvertisingOptions.Builder()
            .setStrategy(STRATEGY)
            .build()

        connectionsClient.startAdvertising(
            LOCAL_DEVICE_NAME,
            SERVICE_ID,
            connectionLifecycleCallback,
            advertisingOptions
        )
            .addOnSuccessListener {
                _connectionStatus.value = "Advertising as $LOCAL_DEVICE_NAME"
                onSuccess()
            }
            .addOnFailureListener { e ->
                _connectionStatus.value = "Advertising failed: ${e.message}"
                onFailure(e)
            }
    }

    fun stopAdvertising() {
        connectionsClient.stopAdvertising()
        _connectionStatus.value = "Idle"
    }

    fun startDiscovery(onSuccess: () -> Unit = {}, onFailure: (Exception) -> Unit = {}) {
        val discoveryOptions = DiscoveryOptions.Builder()
            .setStrategy(STRATEGY)
            .build()

        connectionsClient.startDiscovery(
            SERVICE_ID,
            endpointDiscoveryCallback,
            discoveryOptions
        )
            .addOnSuccessListener {
                _connectionStatus.value = "Discovering..."
                onSuccess()
            }
            .addOnFailureListener { e ->
                _connectionStatus.value = "Discovery failed: ${e.message}"
                onFailure(e)
            }
    }

    fun stopDiscovery() {
        connectionsClient.stopDiscovery()
    }

    fun startConnectionSync() {
        startAdvertising()
        startDiscovery()
    }

    fun stopNearbySync() {
        stopAdvertising()
        stopDiscovery()
    }

    fun requestConnection(endpointId: String) {
        updatePeerState(endpointId, ConnectionState.CONNECTING)
        connectionsClient.requestConnection(
            LOCAL_DEVICE_NAME,
            endpointId,
            connectionLifecycleCallback
        )
            .addOnFailureListener {
                updatePeerState(endpointId, ConnectionState.DISCONNECTED)
            }
    }

    fun disconnectFromEndpoint(endpointId: String) {
        connectionsClient.disconnectFromEndpoint(endpointId)
        updatePeerState(endpointId, ConnectionState.DISCONNECTED)
    }

    fun disconnectAll() {
        connectionsClient.stopAllEndpoints()
        _peers.value = emptyMap()
        _connectionStatus.value = "Disconnected"
    }

    fun sendScreenshot(
        endpointId: String,
        payload: ScreenshotPayload,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val nearbyPayload = Payload.fromBytes(payload.compressedBytes)
        payloadSenderMap[nearbyPayload.id] = endpointId

        connectionsClient.sendPayload(endpointId, nearbyPayload)
            .addOnFailureListener {
                onComplete(false)
            }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            val isTrusted = preferenceManager.isDeviceTrusted(info.endpointName)
            updatePeer(
                PeerDevice(
                    endpointId = endpointId,
                    name = info.endpointName,
                    connectionState = ConnectionState.CONNECTING,
                    isTrusted = isTrusted
                )
            )
            // Automatically accept if trusted
            if (isTrusted) {
                connectionsClient.acceptConnection(endpointId, payloadCallback)
            } else {
                // For non-trusted, we might want to manually accept via UI
                // For now, let's still accept to allow the pairing process
                connectionsClient.acceptConnection(endpointId, payloadCallback)
            }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                updatePeerState(endpointId, ConnectionState.CONNECTED)
                _connectionStatus.value = "Connected to ${getPeerName(endpointId)}"
            } else {
                updatePeerState(endpointId, ConnectionState.DISCONNECTED)
            }
        }

        override fun onDisconnected(endpointId: String) {
            val peer = _peers.value[endpointId]
            updatePeerState(endpointId, ConnectionState.DISCONNECTED)
            _connectionStatus.value = "Disconnected from ${peer?.name ?: endpointId}"
            
            // Auto-reconnect if trusted
            if (peer?.isTrusted == true) {
                Log.d(TAG, "Trusted peer disconnected: ${peer.name}. Attempting rediscovery.")
                startDiscovery()
            }
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val isTrusted = preferenceManager.isDeviceTrusted(info.endpointName)
            updatePeer(
                PeerDevice(
                    endpointId = endpointId,
                    name = info.endpointName,
                    connectionState = ConnectionState.DISCOVERED,
                    isTrusted = isTrusted
                )
            )
            // Auto-connect if trusted
            if (isTrusted) {
                Log.d(TAG, "Found trusted peer: ${info.endpointName}. Connecting...")
                requestConnection(endpointId)
            }
        }

        override fun onEndpointLost(endpointId: String) {
            removePeer(endpointId)
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type == Payload.Type.BYTES) {
                payload.asBytes()?.let { bytes ->
                    incomingPayloadChunks[payload.id] = bytes
                    payloadSenderMap[payload.id] = endpointId
                }
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            val progress = if (update.totalBytes > 0) {
                ((update.bytesTransferred * 100) / update.totalBytes).toInt()
            } else 0

            _sendProgress.value = Pair(update.payloadId, progress)

            if (update.status == PayloadTransferUpdate.Status.SUCCESS) {
                finalizeReceivedPayload(update.payloadId)
            }
        }
    }

    private val _controlMessages = Channel<Pair<String, ByteArray>>(Channel.BUFFERED)
    val controlMessages = _controlMessages.receiveAsFlow()

    private fun finalizeReceivedPayload(payloadId: Long) {
        val bytes = incomingPayloadChunks.remove(payloadId) ?: return
        val senderEndpointId = payloadSenderMap.remove(payloadId) ?: "unknown"
        val senderName = getPeerName(senderEndpointId)

        // Check if it's a control message
        if (ControlMessage.isRequest(bytes)) {
            _controlMessages.trySend(senderEndpointId to bytes)
            return
        }

        val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: return

        val screenshot = ReceivedScreenshot(
            id = payloadId.toString(),
            bitmap = bitmap,
            senderEndpointId = senderEndpointId,
            senderName = senderName
        )

        _receivedScreenshots.trySend(screenshot)
    }

    fun sendControlMessage(endpointId: String, message: ByteArray) {
        connectionsClient.sendPayload(endpointId, Payload.fromBytes(message))
    }

    fun trustDevice(endpointId: String) {
        val peer = _peers.value[endpointId] ?: return
        preferenceManager.trustDevice(peer.name)
        updatePeer(peer.copy(isTrusted = true))
    }

    private fun updatePeer(peer: PeerDevice) {
        _peers.value = _peers.value.toMutableMap().also { it[peer.endpointId] = peer }
    }

    private fun updatePeerState(endpointId: String, state: ConnectionState) {
        val existing = _peers.value[endpointId] ?: return
        updatePeer(existing.copy(connectionState = state))
    }

    private fun removePeer(endpointId: String) {
        _peers.value = _peers.value.toMutableMap().also { it.remove(endpointId) }
    }

    private fun getPeerName(endpointId: String): String =
        _peers.value[endpointId]?.name ?: endpointId

    fun getConnectedPeers(): List<PeerDevice> =
        _peers.value.values.filter { it.connectionState == ConnectionState.CONNECTED }
}
