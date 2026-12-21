package com.fersaiyan.cyanbridge.shared.location

import com.fersaiyan.cyanbridge.shared.format.formatFixed
import kotlin.math.roundToInt

/** One location sample the AI context can use: coordinates, optional accuracy and reverse-geocoded place. */
data class LocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double? = null,
    val capturedAtMs: Long,
    val source: String,
    val locality: String? = null,
    val city: String? = null,
    val country: String? = null,
)

/** Platform hook that supplies a fresh fix and the last cached one. Failures must not throw into AI questions. */
interface LocationContextSource {
    suspend fun refresh(): LocationFix?
    fun cached(): LocationFix?
}

/** Picks a usable fix: a fresh sample, else a recent cache, else nothing. Never throws. */
object LocationContextResolver {
    const val MAX_CACHE_AGE_MS = 30 * 60_000L

    fun resolve(
        enabled: Boolean,
        fresh: LocationFix?,
        cached: LocationFix?,
        nowMs: Long,
        maxCacheAgeMs: Long = MAX_CACHE_AGE_MS,
    ): LocationFix? {
        if (!enabled) return null
        usable(fresh, nowMs, maxCacheAgeMs)?.let { return it }
        return usable(cached, nowMs, maxCacheAgeMs)?.let { sample ->
            if (sample.source == "cached" || sample.source == "saved") sample
            else sample.copy(source = "cached")
        }
    }

    private fun usable(fix: LocationFix?, nowMs: Long, maxCacheAgeMs: Long): LocationFix? {
        if (fix == null) return null
        val age = (nowMs - fix.capturedAtMs).coerceAtLeast(0L)
        return fix.takeIf { age <= maxCacheAgeMs }
    }
}

/** Compact, labelled location block that models can use for place questions and ignore otherwise. */
object LocationContextFormatter {
    const val HEADER =
        "User location context (use only when the question depends on place; ignore otherwise):"
    const val MAX_CHARS = 480
    private const val RECENT_MS = 10 * 60_000L

    fun format(fix: LocationFix, nowMs: Long): String {
        val ageMs = (nowMs - fix.capturedAtMs).coerceAtLeast(0L)
        val freshness = when {
            fix.source == "cached" || fix.source == "saved" -> "cached"
            ageMs <= RECENT_MS -> "recent"
            else -> "cached"
        }
        val lines = buildList {
            add(HEADER)
            add("- latitude: ${formatFixed(fix.latitude, 5)}")
            add("- longitude: ${formatFixed(fix.longitude, 5)}")
            fix.accuracyMeters?.takeIf { it >= 0.0 }?.let { add("- accuracy_m: ${it.roundToInt()}") }
            add("- age_s: ${ageMs / 1000}")
            add("- freshness: $freshness")
            fix.locality?.trim()?.takeIf { it.isNotEmpty() }?.let { add("- locality: $it") }
            fix.city?.trim()?.takeIf { it.isNotEmpty() }?.let { add("- city: $it") }
            fix.country?.trim()?.takeIf { it.isNotEmpty() }?.let { add("- country: $it") }
        }
        return lines.joinToString("\n").take(MAX_CHARS)
    }
}
