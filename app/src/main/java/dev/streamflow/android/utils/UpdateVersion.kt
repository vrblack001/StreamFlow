package dev.streamflow.android.utils

/**
 * Small, side-effect-free semantic-version parser for in-app update checks.
 * Android package versions may have a "-debug" suffix, which is intentionally ignored.
 */
object UpdateVersion {
    fun normalize(raw: String): String =
        raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("-")
            .trim()

    fun compare(remote: String, current: String): Int {
        val remoteParts = parse(normalize(remote))
        val currentParts = parse(normalize(current))
        val length = maxOf(remoteParts.size, currentParts.size)

        for (index in 0 until length) {
            val remotePart = remoteParts.getOrElse(index) { 0 }
            val currentPart = currentParts.getOrElse(index) { 0 }
            if (remotePart != currentPart) {
                return remotePart.compareTo(currentPart)
            }
        }
        return 0
    }

    private fun parse(version: String): List<Int> =
        version.split(".").take(4).map { it.toIntOrNull()?.coerceAtLeast(0) ?: 0 }
}
