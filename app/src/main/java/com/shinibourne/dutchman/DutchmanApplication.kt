package com.shinibourne.dutchman

import com.shinibourne.dutchman.data.asia.PrefsKeywordCache
import com.shinibourne.dutchman.data.logs.LogExport
import com.shinibourne.dutchman.data.logs.LogFile
import com.shinibourne.dutchman.data.device.DeviceCodecSupport
import com.shinibourne.dutchman.data.debrid.DebridKeyCipher
import com.shinibourne.dutchman.data.AppStores
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import android.os.Build
import android.app.Application
import android.util.Log
import com.shinibourne.dutchman.data.logs.AppLog
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.crossfade
import okio.Path.Companion.toOkioPath
import kotlin.concurrent.thread
import com.shinibourne.dutchman.data.logs.CrashReports
import com.shinibourne.dutchman.data.network.MobileData
import com.shinibourne.dutchman.service.TorrentStreamService
import com.shinibourne.dutchman.data.settings.LiveSettings
import com.shinibourne.dutchman.ui.image.ImageCacheConfig

/** Owns the app-wide Coil loader: posters are immutable on TMDB/AniList, so they are cached hard. */
class DutchmanApplication : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        AppConfig.tmdbApiKey = BuildConfig.TMDB_API_KEY
        AppConfig.debug = BuildConfig.DEBUG
        AppConfig.version = BuildConfig.VERSION_NAME
        AppConfig.abis = Build.SUPPORTED_ABIS.toList()
        AppConfig.keyCipher = DebridKeyCipher
        AppConfig.cacheDir = cacheDir
        AppConfig.filesDir = filesDir
        AppConfig.versionCode = BuildConfig.VERSION_CODE
        AppConfig.buildType = BuildConfig.BUILD_TYPE
        // The name the owner sees in Android's settings; "device_name" is Settings.Global.DEVICE_NAME, from Android 7.1.
        AppConfig.deviceName = runCatching { android.provider.Settings.Global.getString(contentResolver, "device_name") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
        AppConfig.commit = BuildConfig.GIT_SHA
        AppConfig.openAsset = { assets.open(it) }
        AppConfig.askBeforeStreaming = { MobileData.shouldAsk(this) }
        LogFile.write = { LogExport.write(this, it) }
        AppStores.keywords = PrefsKeywordCache(this)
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
        // Up to 250 MB of posters in the format of Coil 2, which nothing reads any more.
        thread(name = "old-posters") { ImageCacheConfig.oldDirectory(cacheDir).deleteRecursively() }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .crossfade(ImageCacheConfig.CROSSFADE_MS)
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, ImageCacheConfig.MEMORY_PERCENT).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(ImageCacheConfig.directory(cacheDir).toOkioPath())
                .maxSizeBytes(ImageCacheConfig.DISK_BYTES)
                .build()
        }
        .build()
}
