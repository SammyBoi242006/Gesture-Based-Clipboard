package com.gesturetransfer.util

import android.content.Context
import android.content.SharedPreferences
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PreferenceManager @Inject constructor(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("gesture_transfer_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_TRUSTED_DEVICES = "trusted_devices"
    }

    fun isDeviceTrusted(deviceName: String): Boolean {
        val trusted = getTrustedDevices()
        return trusted.contains(deviceName)
    }

    fun trustDevice(deviceName: String) {
        val trusted = getTrustedDevices().toMutableSet()
        trusted.add(deviceName)
        prefs.edit().putStringSet(KEY_TRUSTED_DEVICES, trusted).apply()
    }

    fun untrustDevice(deviceName: String) {
        val trusted = getTrustedDevices().toMutableSet()
        trusted.remove(deviceName)
        prefs.edit().putStringSet(KEY_TRUSTED_DEVICES, trusted).apply()
    }

    fun getTrustedDevices(): Set<String> {
        return prefs.getStringSet(KEY_TRUSTED_DEVICES, emptySet()) ?: emptySet()
    }
}
