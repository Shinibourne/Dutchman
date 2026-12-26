package com.shinibourne.dutchman

import android.app.Application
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
        CrashReports.install(this)
        TorrentStreamService.clearNotification(this)
        LiveSettings.start(this)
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
