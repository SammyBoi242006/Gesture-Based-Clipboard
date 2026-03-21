package com.gesturetransfer.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.gesturetransfer.MainActivity
import com.gesturetransfer.R
import com.gesturetransfer.model.*
import androidx.lifecycle.LifecycleService
import com.gesturetransfer.service.capture.GlobalScreenshotService
import com.gesturetransfer.service.gesture.CameraManager
import com.gesturetransfer.service.gesture.GestureDetectorService
import com.gesturetransfer.service.network.NearbyConnectionManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import com.gesturetransfer.util.ScreenshotUtils
import java.util.UUID
import javax.inject.Inject
import android.provider.Settings

/**
 * Background service that monitors for gestures while the app is not in the foreground.
 */
@AndroidEntryPoint
class GestureMonitorService : LifecycleService() {

    @Inject lateinit var cameraManager: CameraManager
    @Inject lateinit var gestureDetectorService: GestureDetectorService
    @Inject lateinit var nearbyConnectionManager: NearbyConnectionManager

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var isAppInForeground = false

    companion object {
        private const val TAG = "GestureMonitorService"
        private const val NOTIFICATION_ID = 2001
        private const val CHANNEL_ID = "gesture_monitor_channel"
        private const val EVENT_CHANNEL_ID = "gesture_event_channel"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        startForeground(NOTIFICATION_ID, createPersistentNotification(), 
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0)

        setupLifecycleObserver()
        startMonitoring()
        observeControlMessages()
        
        // Ensure connectivity is active in background
        nearbyConnectionManager.startConnectionSync()
    }

    private fun observeControlMessages() {
        serviceScope.launch {
            nearbyConnectionManager.controlMessages.collect { (endpointId, bytes) ->
                if (ControlMessage.isRequest(bytes)) {
                    Log.d(TAG, "Received REQUEST_CONTENT from $endpointId")
                    if (pendingScreenshot != null) {
                        sendPendingScreenshot(listOf(PeerDevice(endpointId, "Requester", ConnectionState.CONNECTED)))
                    }
                }
            }
        }
    }

    private fun setupLifecycleObserver() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    Log.d(TAG, "App in foreground, yielding camera to Activity")
                    isAppInForeground = true
                    // Yield camera use cases so the foreground activity can take over
                    cameraManager.stopCamera()
                }
                Lifecycle.Event.ON_STOP -> {
                    Log.d(TAG, "App in background, starting background monitor")
                    isAppInForeground = false
                    // Start camera for background analysis using Service's own lifecycle
                    cameraManager.startBackgroundAnalysis(this)
                }
                else -> {}
            }
        })
    }

    private fun startMonitoring() {
        gestureDetectorService.initialize()
        serviceScope.launch {
            gestureDetectorService.gestureFlow.collect { result ->
                if (!isAppInForeground) {
                    when (result.gesture) {
                        HandGesture.FIST -> handleBackgroundFist()
                        HandGesture.OPEN_PALM -> handleBackgroundPalm()
                        else -> {}
                    }
                }
            }
        }
    }

    private var pendingScreenshot: ScreenshotPayload? = null
    private var isCapturing = false

    private fun handleBackgroundFist() {
        if (isCapturing) return
        isCapturing = true

        Log.d(TAG, "FIST gesture detected in background! Capturing locally...")
        
        val service = GlobalScreenshotService.instance
        if (service == null) {
            Log.e(TAG, "handleBackgroundFist: GlobalScreenshotService instance is NULL.")
            isCapturing = false
            return
        }

        serviceScope.launch(Dispatchers.IO) {
            val payload = service.captureScreenshot()
            if (payload != null) {
                Log.d(TAG, "handleBackgroundFist: Capture SUCCESS. Saving locally...")
                val uri = ScreenshotUtils.saveToGallery(this@GestureMonitorService, payload.bitmap, "Screenshot_${UUID.randomUUID()}.jpg")
                if (uri != null) {
                    ScreenshotUtils.copyImageToClipboard(this@GestureMonitorService, uri)
                }
                pendingScreenshot = payload
                GlobalScreenshotService.showFeedback()
                
                // If already connected, send
                val connectedPeers = nearbyConnectionManager.getConnectedPeers()
                if (connectedPeers.isNotEmpty()) {
                    sendPendingScreenshot(connectedPeers)
                }

                // Cooldown before allowing next capture
                delay(2000L)
                isCapturing = false
            } else {
                isCapturing = false
            }
        }
    }

    private fun handleBackgroundPalm() {
        Log.d(TAG, "OPEN_PALM gesture detected in background! Requesting content from trusted peers...")
        nearbyConnectionManager.startAdvertising()
        nearbyConnectionManager.startDiscovery()
        showEventNotification("Requesting content from nearby devices...")
        
        serviceScope.launch {
            // Give some time for discovery if not connected
            delay(2000)
            val trustedPeers = nearbyConnectionManager.getConnectedPeers().filter { it.isTrusted }
            if (trustedPeers.isNotEmpty()) {
                trustedPeers.forEach { peer ->
                    nearbyConnectionManager.sendControlMessage(peer.endpointId, ControlMessage.REQUEST_CONTENT)
                }
            } else {
                Log.d(TAG, "No trusted peers connected to request from.")
            }
        }
    }

    private fun sendPendingScreenshot(peers: List<PeerDevice>) {
        val payload = pendingScreenshot ?: return
        serviceScope.launch(Dispatchers.IO) {
            peers.forEach { peer ->
                nearbyConnectionManager.sendScreenshot(peer.endpointId, payload) { success ->
                    if (success) {
                        pendingScreenshot = null
                        showEventNotification("Transferred to ${peer.name}")
                    }
                }
            }
        }
    }

    private fun createPersistentNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Gesture Clipboard Active")
            .setContentText("Monitoring for gestures in the background")
            .setSmallIcon(R.drawable.ic_screen_share)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun showEventNotification(message: String) {
        val notification = NotificationCompat.Builder(this, EVENT_CHANNEL_ID)
            .setContentTitle("Gesture Transfer")
            .setContentText(message)
            .setSmallIcon(R.drawable.ic_screen_share)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(5000)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(2002, notification)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val monitorChannel = NotificationChannel(
                CHANNEL_ID, "Gesture Monitor",
                NotificationManager.IMPORTANCE_LOW
            )
            val eventChannel = NotificationChannel(
                EVENT_CHANNEL_ID, "Gesture Events",
                NotificationManager.IMPORTANCE_HIGH
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(monitorChannel)
            manager.createNotificationChannel(eventChannel)
        }
    }

    override fun onDestroy() {
        cameraManager.stopCamera()
        serviceScope.cancel()
        super.onDestroy()
    }
}
