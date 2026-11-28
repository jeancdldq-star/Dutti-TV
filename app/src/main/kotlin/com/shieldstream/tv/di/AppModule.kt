package com.shieldstream.tv.di

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.shieldstream.tv.BuildConfig
import com.shieldstream.tv.domain.SelectedContentHolder
import com.shieldstream.tv.domain.TraktCredentials
import com.shieldstream.tv.domain.AppVersion
import com.shieldstream.tv.model.DeviceHardware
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
    fun provideSelectedContentHolder(): SelectedContentHolder = SelectedContentHolder()

    @Provides
    @Singleton
    fun provideAppVersion(): AppVersion =
        AppVersion(
            name = BuildConfig.VERSION_NAME,
            isDebug = BuildConfig.DEBUG || BuildConfig.APPLICATION_ID.endsWith(".debug"),
            updateRepo = "jeancdldq-star/Dutti-TV",
        )

    /** Read once: memory decides the lightweight UI, buffer and image-cache defaults (DeviceProfile). */
    @Provides
    @Singleton
    fun provideDeviceHardware(@ApplicationContext context: Context): DeviceHardware {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memory = ActivityManager.MemoryInfo().also { info -> activityManager?.getMemoryInfo(info) }
        return DeviceHardware(
            model = Build.MODEL.orEmpty(),
            totalRamBytes = memory.totalMem,
            lowRamDevice = activityManager?.isLowRamDevice == true,
        )
    }

    @Provides
    @Singleton
    fun provideTraktCredentials(): TraktCredentials =
        TraktCredentials(BuildConfig.TRAKT_CLIENT_ID, BuildConfig.TRAKT_CLIENT_SECRET, BuildConfig.TRAKT_REDIRECT_URI)
}
