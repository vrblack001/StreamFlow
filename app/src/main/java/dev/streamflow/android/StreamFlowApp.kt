package dev.streamflow.android

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import dagger.hilt.android.HiltAndroidApp
import dev.streamflow.android.data.network.DownloaderImpl
import dev.streamflow.android.service.CacheCleanupWorker
import dev.streamflow.android.utils.RemoteModerationListManager
import org.schabi.newpipe.extractor.NewPipe
import javax.inject.Inject

/**
 * StreamFlow / MuslimTube Application class.
 * Initializes NewPipeExtractor once and schedules periodic cache cleanup.
 */
@HiltAndroidApp
class StreamFlowApp : Application(), ImageLoaderFactory {
    @Inject
    lateinit var remoteModerationListManager: RemoteModerationListManager

    override fun onCreate() {
        super.onCreate()
        NewPipe.init(DownloaderImpl.getInstance())
        CacheCleanupWorker.schedule(this)
        remoteModerationListManager.enqueueRefresh()
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(80L * 1024 * 1024)
                    .build()
            }
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .crossfade(true)
            .build()
    }
}
