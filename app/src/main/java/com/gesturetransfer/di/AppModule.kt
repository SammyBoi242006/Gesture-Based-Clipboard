package com.gesturetransfer.di

import android.content.Context
import com.gesturetransfer.service.gesture.CameraManager
import com.gesturetransfer.service.gesture.GestureDetectorService
import com.gesturetransfer.service.network.NearbyConnectionManager
import com.gesturetransfer.util.PreferenceManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideGestureDetectorService(
        @ApplicationContext context: Context
    ): GestureDetectorService = GestureDetectorService(context)

    @Provides
    @Singleton
    fun provideCameraManager(
        @ApplicationContext context: Context,
        gestureDetectorService: GestureDetectorService
    ): CameraManager = CameraManager(context, gestureDetectorService)

    @Provides
    @Singleton
    fun providePreferenceManager(
        @ApplicationContext context: Context
    ): PreferenceManager = PreferenceManager(context)

    @Provides
    @Singleton
    fun provideNearbyConnectionManager(
        @ApplicationContext context: Context,
        preferenceManager: PreferenceManager
    ): NearbyConnectionManager = NearbyConnectionManager(context, preferenceManager)
}
