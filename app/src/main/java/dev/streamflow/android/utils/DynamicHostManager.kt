package dev.streamflow.android.utils

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds runtime-validated HTTPS base URLs for Piped and Dubbing APIs,
 * plus an in-memory Circuit Breaker cooldown for unhealthy Piped instances.
 */
@Singleton
class DynamicHostManager @Inject constructor() {

    @Volatile
    private var pipedBaseUrl: HttpUrl = PreferencesManager.DEFAULT_PIPED_URL.toHttpUrlOrNull()!!

    @Volatile
    private var dubbingBaseUrl: HttpUrl? = null

    private val failureCooldownUntil = ConcurrentHashMap<String, Long>()

    fun setPipedBaseUrl(rawUrl: String): Boolean {
        val safe = UrlSecurityValidator.normalizeSafeBaseUrl(rawUrl)?.toHttpUrlOrNull() ?: return false
        pipedBaseUrl = safe
        return true
    }

    fun getPipedBaseUrl(): String = pipedBaseUrl.toString()

    fun setDubbingBaseUrl(rawUrl: String): Boolean {
        val safe = UrlSecurityValidator.normalizeSafeBaseUrl(rawUrl)?.toHttpUrlOrNull() ?: return false
        dubbingBaseUrl = safe
        return true
    }

    fun getDubbingBaseUrl(): HttpUrl? = dubbingBaseUrl

    fun markInstanceFailed(baseUrl: String) {
        failureCooldownUntil[baseUrl] = System.currentTimeMillis() + COOLDOWN_MS
    }

    fun markInstanceHealthy(baseUrl: String) {
        failureCooldownUntil.remove(baseUrl)
    }

    fun isInCooldown(baseUrl: String): Boolean {
        val until = failureCooldownUntil[baseUrl] ?: return false
        if (System.currentTimeMillis() >= until) {
            failureCooldownUntil.remove(baseUrl)
            return false
        }
        return true
    }

    fun rewritePipedInterceptor(): Interceptor = Interceptor { chain ->
        val original = chain.request()
        val target = pipedBaseUrl
        val originalPath = original.url.encodedPath.removePrefix("/")
        val targetBasePath = target.encodedPath.trimEnd('/')
        val combinedPath = if (targetBasePath.isEmpty()) "/$originalPath" else "$targetBasePath/$originalPath"

        val rewrittenUrl = original.url.newBuilder()
            .scheme(target.scheme)
            .host(target.host)
            .port(target.port)
            .encodedPath(combinedPath)
            .build()

        chain.proceed(original.newBuilder().url(rewrittenUrl).build())
    }

    fun rewriteDubbingInterceptor(): Interceptor = Interceptor { chain ->
        val original = chain.request()
        val target = dubbingBaseUrl
            ?: throw IOException("Dubbing server URL is not configured")
        val originalPath = original.url.encodedPath.removePrefix("/")
        val targetBasePath = target.encodedPath.trimEnd('/')
        val combinedPath = if (targetBasePath.isEmpty()) "/$originalPath" else "$targetBasePath/$originalPath"

        val rewrittenUrl = original.url.newBuilder()
            .scheme(target.scheme)
            .host(target.host)
            .port(target.port)
            .encodedPath(combinedPath)
            .build()

        chain.proceed(original.newBuilder().url(rewrittenUrl).build())
    }

    companion object {
        private const val COOLDOWN_MS = 3 * 60 * 1000L
    }
}
