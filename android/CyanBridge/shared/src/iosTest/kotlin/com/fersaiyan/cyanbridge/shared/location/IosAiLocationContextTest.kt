package com.fersaiyan.cyanbridge.shared.location

import com.fersaiyan.cyanbridge.shared.platform.IosSpokenPrompts
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** iOS spoken prompts pick up the shared location block; CoreLocation itself is not required here. */
class IosAiLocationContextTest {

    @AfterTest
    fun reset() {
        AiLocationContext.resetForTests()
    }

    @Test
    fun spokenClockOmitsLocationWhenTheToggleIsOff() {
        AiLocationContext.enabled = { false }
        AiLocationContext.source = object : LocationContextSource {
            override suspend fun refresh() = FIX
            override fun cached() = FIX
        }
        val prompts = IosSpokenPrompts({ "en" }, { "English" }, { CLOCK })
        assertEquals(CLOCK, prompts.clock())
        assertFalse("latitude:" in prompts.relayAnswer(null))
    }

    @Test
    fun spokenClockAndLiveStyleSystemLineIncludeCachedLocation() = runTest {
        AiLocationContext.enabled = { true }
        AiLocationContext.source = object : LocationContextSource {
            override suspend fun refresh() = FIX
            override fun cached() = FIX
        }
        AiLocationContext.blockForQuestion(nowMs = FIX.capturedAtMs + 5_000L)
        val prompts = IosSpokenPrompts({ "en" }, { "English" }, { CLOCK })
        val clock = prompts.clock()
        assertTrue(clock.startsWith(CLOCK), clock)
        assertTrue("latitude: 37.56650" in clock, clock)
        assertTrue("city: Seoul" in clock, clock)
        assertTrue(clock.length <= 600, clock)
        val answer = prompts.relayAnswer(null)
        assertTrue("latitude: 37.56650" in answer, answer)
    }

    private companion object {
        const val CLOCK = "Current local time: Monday 2026-12-21 12:55 (UTC), device region KR."
        val FIX = LocationFix(
            latitude = 37.5665,
            longitude = 126.9780,
            accuracyMeters = 42.0,
            capturedAtMs = 1_000_000L,
            source = "fresh",
            city = "Seoul",
            country = "KR",
        )
    }
}
