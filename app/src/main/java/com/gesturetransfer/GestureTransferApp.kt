package com.gesturetransfer

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Application entry point for Hilt dependency injection.
 * Initializes global singletons and app-level configuration.
 */
@HiltAndroidApp
class GestureTransferApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // Future: initialize crash reporting, analytics, etc.
    }
}
