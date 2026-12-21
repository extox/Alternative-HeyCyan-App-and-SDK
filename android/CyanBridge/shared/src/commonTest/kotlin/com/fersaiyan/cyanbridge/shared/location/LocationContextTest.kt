package com.fersaiyan.cyanbridge.shared.location

import com.fersaiyan.cyanbridge.shared.ai.ChatMessage
import com.fersaiyan.cyanbridge.shared.ai.OpenAiCompatible
import com.fersaiyan.cyanbridge.shared.live.LiveProtocol
import com.fersaiyan.cyanbridge.shared.live.LiveSessionConfig
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class LocationContextTest {

    @AfterTest
    fun resetHooks() {
        AiLocationContext.resetForTests()
    }

    private val seoul = LocationFix(
        latitude = 37.5665,
        longitude = 126.9780,
        accuracyMeters = 42.0,
        capturedAtMs = 1_000_000L,
        source = "fresh",
        locality = "Jung-gu",
        city = "Seoul",
        country = "KR",
    )

    @Test
    fun formatsCoordinatesAccuracyFreshnessAndPlace() {
        val text = LocationContextFormatter.format(seoul, nowMs = 1_012_000L)
        assertTrue(text.startsWith(LocationContextFormatter.HEADER), text)
        assertTrue("latitude: 37.56650" in text, text)
        assertTrue("longitude: 126.97800" in text, text)
        assertTrue("accuracy_m: 42" in text, text)
        assertTrue("age_s: 12" in text, text)
        assertTrue("freshness: recent" in text, text)
        assertTrue("locality: Jung-gu" in text, text)
        assertTrue("city: Seoul" in text, text)
        assertTrue("country: KR" in text, text)
        assertTrue("ignore" in text.lowercase(), text)
        assertTrue(text.length <= LocationContextFormatter.MAX_CHARS, "formatted context is ${text.length} chars")
    }

    @Test
    fun omitsUnknownAccuracyAndPlaceWithoutFailing() {
        val text = LocationContextFormatter.format(
            seoul.copy(accuracyMeters = null, locality = null, city = null, country = null, source = "cached"),
            nowMs = 1_000_000L + 20 * 60_000L,
        )
        assertFalse("accuracy_m:" in text, text)
        assertFalse("locality:" in text, text)
        assertFalse("city:" in text, text)
        assertFalse("country:" in text, text)
        assertTrue("freshness: cached" in text, text)
        assertTrue("age_s: 1200" in text, text)
    }

    @Test
    fun usesFreshFixWhenAvailable() {
        val resolved = LocationContextResolver.resolve(
            enabled = true,
            fresh = seoul,
            cached = seoul.copy(source = "cached", capturedAtMs = 1L),
            nowMs = 1_012_000L,
        )
        assertEquals(seoul, resolved)
    }

    @Test
    fun fallsBackToRecentCacheWhenFreshFixIsMissing() {
        val cached = seoul.copy(source = "cached", capturedAtMs = 1_000_000L)
        val resolved = LocationContextResolver.resolve(
            enabled = true,
            fresh = null,
            cached = cached,
            nowMs = 1_000_000L + 5 * 60_000L,
        )
        assertNotNull(resolved)
        assertEquals("cached", resolved.source)
        assertEquals(cached.latitude, resolved.latitude)
    }

    @Test
    fun omitsStaleCacheAndDisabledOrMissingLocation() {
        val stale = seoul.copy(capturedAtMs = 1_000_000L)
        assertNull(
            LocationContextResolver.resolve(
                enabled = true,
                fresh = null,
                cached = stale,
                nowMs = 1_000_000L + LocationContextResolver.MAX_CACHE_AGE_MS + 1,
            ),
        )
        assertNull(
            LocationContextResolver.resolve(
                enabled = false,
                fresh = seoul,
                cached = seoul,
                nowMs = 1_012_000L,
            ),
        )
        assertNull(
            LocationContextResolver.resolve(
                enabled = true,
                fresh = null,
                cached = null,
                nowMs = 1_012_000L,
            ),
        )
    }

    @Test
    fun attachLeavesTheQuestionUnchangedWhenContextIsMissing() {
        assertEquals("What's nearby?", AiQuestionContext.attachToUserText("What's nearby?", null))
        assertEquals("What's nearby?", AiQuestionContext.attachToUserText("What's nearby?", "  "))
        val attached = AiQuestionContext.attachToUserText("What's nearby?", LocationContextFormatter.format(seoul, 1_012_000L))
        assertTrue(attached.startsWith("What's nearby?"), attached)
        assertTrue(LocationContextFormatter.HEADER in attached, attached)
    }

    @Test
    fun injectsIntoOpenAiCompatiblePayloads() {
        val block = LocationContextFormatter.format(seoul, 1_012_000L)
        val messages = AiQuestionContext.attachToMessages(
            listOf(ChatMessage("user", "Where am I?")),
            block,
        )
        val payload = OpenAiCompatible.buildChatCompletionPayload(
            model = "local-model",
            messages = messages.map { mapOf("role" to it.role, "content" to it.content) },
            maxTokens = 64,
            temperature = 0.2,
        )
        val user = payload["messages"]!!.jsonArray.last().jsonObject["content"]!!.jsonPrimitive.content
        assertTrue("Where am I?" in user, user)
        assertTrue("latitude: 37.56650" in user, user)
        assertTrue("city: Seoul" in user, user)
    }

    @Test
    fun injectsIntoGeminiLiveSystemInstruction() {
        val block = LocationContextFormatter.format(seoul, 1_012_000L)
        val setup = LiveProtocol.buildSetup(
            config = LiveSessionConfig(
                token = "",
                model = LiveProtocol.PROXY_MODEL,
                websocketUrl = "wss://relay.example/live",
                expiresAtMs = 1L,
                reservationId = LiveSessionConfig.FREE_PROXY_RESERVATION,
            ),
            sessionResumptionHandle = null,
            language = "en",
            imagePrompt = "Describe the scene",
            systemPrompt = AiQuestionContext.attachToSystemInstruction("Be brief.", block),
        )
        val instruction = Json.parseToJsonElement(setup.json)
            .jsonObject.getValue("setup").jsonObject
            .getValue("systemInstruction").jsonObject
            .getValue("parts").jsonArray[0].jsonObject
            .getValue("text").jsonPrimitive.content
        assertTrue(instruction.startsWith("Be brief."), instruction)
        assertTrue("latitude: 37.56650" in instruction, instruction)
        assertTrue("city: Seoul" in instruction, instruction)
    }

    @Test
    fun spokenTurnNoteStaysWithinRelayLimit() {
        val clock = "Current local time: Monday 2026-12-21 12:55 (UTC), device region KR."
        val block = LocationContextFormatter.format(seoul, 1_012_000L)
        val note = AiQuestionContext.spokenTurnNote(clock, block)
        assertTrue(clock in note, note)
        assertTrue("latitude: 37.56650" in note, note)
        assertTrue(note.length <= 600, "turn note is ${note.length} chars")
        assertEquals(clock, AiQuestionContext.spokenTurnNote(clock, null))
    }

    @Test
    fun providerOmitsContextWhenDisabledUnavailableOrTimedOut() = runTest {
        AiLocationContext.enabled = { false }
        AiLocationContext.source = FakeSource(fresh = seoul, cached = seoul)
        assertNull(AiLocationContext.blockForQuestion(nowMs = 1_012_000L))

        AiLocationContext.enabled = { true }
        AiLocationContext.source = FakeSource(fresh = null, cached = null, fail = true)
        assertNull(AiLocationContext.blockForQuestion(nowMs = 1_012_000L))

        AiLocationContext.source = FakeSource(
            fresh = null,
            cached = seoul.copy(source = "cached", capturedAtMs = 1_000_000L),
        )
        val cached = AiLocationContext.blockForQuestion(nowMs = 1_000_000L + 60_000L)
        assertNotNull(cached)
        assertTrue("freshness: cached" in cached, cached)
    }

    private class FakeSource(
        private val fresh: LocationFix?,
        private val cached: LocationFix?,
        private val fail: Boolean = false,
    ) : LocationContextSource {
        override suspend fun refresh(): LocationFix? {
            if (fail) error("location timed out")
            return fresh
        }

        override fun cached(): LocationFix? = cached
    }
}
