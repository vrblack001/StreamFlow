package dev.streamflow.android.utils

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory circuit breaker cooldown for unhealthy Piped instances.
 *
 * Actual host routing is request-scoped (Retrofit @Url built from validated
 * instance URLs), so this class no longer holds any mutable global host that
 * could race between concurrent requests.
 */
@Singleton
class DynamicHostManager @Inject constructor() {

    private val failureCooldownUntil = ConcurrentHashMap<String, Long>()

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

    companion object {
        private const val COOLDOWN_MS = 3 * 60 * 1000L
    }
}
