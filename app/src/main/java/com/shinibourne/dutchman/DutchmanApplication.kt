package com.shinibourne.dutchman

import com.shinibourne.dutchman.data.device.DeviceCodecSupport
import com.shinibourne.dutchman.data.debrid.DebridKeyCipher
import com.shinibourne.dutchman.data.AppStores
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import android.os.Build
import android.app.Application
import android.util.Log
import com.shinibourne.dutchman.data.logs.AppLog
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.shinibourne.dutchman.data.logs.CrashReports
import com.shinibourne.dutchman.data.network.MobileData
import com.shinibourne.dutchman.service.TorrentStreamService
import com.shinibourne.dutchman.data.settings.LiveSettings
import com.shinibourne.dutchman.ui.image.ImageCacheConfig

/** Owns the app-wide Coil loader: posters are immutable on TMDB/AniList, so they are cached hard. */
class DutchmanApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        AppConfig.tmdbApiKey = BuildConfig.TMDB_API_KEY
        AppConfig.debug = BuildConfig.DEBUG
        AppConfig.version = BuildConfig.VERSION_NAME
        AppConfig.abis = Build.SUPPORTED_ABIS.toList()
        AppConfig.keyCipher = DebridKeyCipher
        AppConfig.cacheDir = cacheDir
        AppConfig.codecCaps = { DeviceCodecSupport.caps }
        AppStores.open = { name -> PreferenceDataStoreFactory.create { preferencesDataStoreFile(name) } }
        AppLog.sink = { level, tag, message, error ->
            when (level) {
                AppLog.Level.DEBUG -> Log.d(tag, message)
                AppLog.Level.INFO -> Log.i(tag, message)
                AppLog.Level.WARN -> Log.w(tag, message, error)
                AppLog.Level.ERROR -> Log.e(tag, message, error)
            }
        }
        CrashReports.install(this)
        TorrentStreamService.clearNotification(this)
        LiveSettings.start()
        MobileData.watch(this)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .crossfade(ImageCacheConfig.CROSSFADE_MS)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(ImageCacheConfig.MEMORY_PERCENT).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(ImageCacheConfig.directory(cacheDir))
                .maxSizeBytes(ImageCacheConfig.DISK_BYTES)
                .build()
        }
        .respectCacheHeaders(false)
        .build()
}
