package dev.t1m3.qplayer.app

import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import okio.Path.Companion.toOkioPath

/** Bounds Coil 3's memory (15% heap) and disk (32 MB) caches on Android. */
fun configureCoilImageLoader(context: Context) {
    val appContext = context.applicationContext
    SingletonImageLoader.setSafe {
        ImageLoader.Builder(appContext)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(appContext, 0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(appContext.cacheDir.resolve("coil_cache").toOkioPath())
                    .maxSizeBytes(32L * 1024 * 1024)
                    .build()
            }
            .build()
    }
}

/** Releases decoded Coil bitmaps when Android signals memory pressure or UI hidden. */
fun trimCoilMemoryCache(context: Context) {
    SingletonImageLoader.get(context.applicationContext).memoryCache?.clear()
}
