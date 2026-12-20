package dev.streamflow.android.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Periodic cache & temporary dubbing/subtitle file hygiene worker.
 * Deletes stale temporary media/dubbing files older than 24 hours and enforces a 150 MB cap.
 */
class CacheCleanupWorker(
    ctx: Context,
    params: WorkerParameters
) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        val tempDirs = listOf(
            File(applicationContext.cacheDir, "dub_temp"),
            File(applicationContext.cacheDir, "subtitle_temp"),
            File(applicationContext.cacheDir, "exo_temp"),
            File(applicationContext.cacheDir, "app_updates")
        )

        tempDirs.forEach { dir ->
            if (!dir.exists()) return@forEach
            dir.walkTopDown().forEach { file ->
                if (file.isFile && (now - file.lastModified()) > MAX_TEMP_AGE_MS) {
                    file.delete()
                }
            }
        }

        enforceSizeCap(applicationContext.cacheDir, MAX_CACHE_BYTES)
        return Result.success()
    }

    private fun enforceSizeCap(root: File, maxBytes: Long) {
        val files = root.walkTopDown().filter { it.isFile }.toList()
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes) break
            val len = file.length()
            if (file.delete()) {
                total -= len
            }
        }
    }

    companion object {
        private const val WORK_NAME = "streamflow_cache_cleanup"
        private const val MAX_TEMP_AGE_MS = 24L * 60 * 60 * 1000
        private const val MAX_CACHE_BYTES = 150L * 1024 * 1024

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CacheCleanupWorker>(24, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
