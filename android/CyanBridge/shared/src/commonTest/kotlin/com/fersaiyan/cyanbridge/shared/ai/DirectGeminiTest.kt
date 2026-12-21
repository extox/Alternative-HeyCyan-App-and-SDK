package com.fersaiyan.cyanbridge.shared.ai

import com.fersaiyan.cyanbridge.shared.live.LiveSessionConfig
import com.fersaiyan.cyanbridge.shared.live.LiveTokenRenewal
import com.fersaiyan.cyanbridge.shared.live.LiveTokenSource
import com.fersaiyan.cyanbridge.shared.location.AiLocationContext
import com.fersaiyan.cyanbridge.shared.location.LocationContextFormatter
import com.fersaiyan.cyanbridge.shared.location.LocationFix
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class DirectGeminiTest {
    private val secrets = MemorySecrets()

    @AfterTest
    fun reset() {
        DirectGeminiSettings.resetForTests()
        AiLocationContext.resetForTests()
    }

    @Test
    fun generateContentIncludesGoogleSearchInlineImageAndLocation() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02)
        val location = LocationContextFormatter.format(
            LocationFix(37.5665, 126.9780, 12.0, 1_000L, "fresh", city = "Seoul", country = "KR"),
            nowMs = 2_000L,
        )
        val payload = DirectGemini.buildGenerateContentPayload(
            messages = listOf(ChatMessage("user", "cafes near me")),
            googleSearch = true,
            imageJpeg = jpeg,
            locationBlock = location,
        )
        val tools = payload.getValue("tools").jsonArray
        assertEquals(1, tools.size)
        assertTrue(tools[0].jsonObject.containsKey("google_search"), payload.toString())
        val parts = payload.getValue("contents").jsonArray[0].jsonObject.getValue("parts").jsonArray
        val text = parts[0].jsonObject.getValue("text").jsonPrimitive.content
        assertTrue("cafes near me" in text, text)
        assertTrue(LocationContextFormatter.HEADER in text, text)
        assertTrue("latitude: 37.56650" in text, text)
        val inline = parts[1].jsonObject.getValue("inline_data").jsonObject
        assertEquals("image/jpeg", inline.getValue("mime_type").jsonPrimitive.content)
        assertEquals(Base64.encode(jpeg), inline.getValue("data").jsonPrimitive.content)
    }

    @Test
    fun generateContentOmitsSearchWhenDisabled() {
        val payload = DirectGemini.buildGenerateContentPayload(
            messages = listOf(ChatMessage("user", "hello")),
            googleSearch = false,
        )
        assertFalse(payload.containsKey("tools"), payload.toString())
    }

    @Test
    fun restAndLiveUrlsUseTheUserKeyWithoutARelay() {
        val rest = DirectGemini.restUrl("gemini-2.5-flash", "test-key")
        assertTrue(rest.startsWith("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key="), rest)
        assertTrue(rest.endsWith("test-key"), rest)
        val live = DirectGemini.liveWebsocketUrl("test-key")
        assertEquals(
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=test-key",
            live,
        )
        assertEquals("x-goog-api-key", DirectGemini.restHeaders("abc").keys.first { it == "x-goog-api-key" })
    }

    @Test
    fun liveSessionBypassesRelayWhenKeyIsSet() = runTest {
        var relayCalls = 0
        val relay = LiveTokenSource { _, _, _, _ ->
            relayCalls++
            LiveSessionConfig("tok", "models/relay", "wss://relay.example/live", 1L, "res")
        }
        val source = DirectGeminiLiveTokenSource(
            relay = relay,
            config = {
                DirectGeminiConfig(enabled = true, apiKey = "user-key", liveModel = "gemini-2.5-flash-native-audio-preview")
            },
            clock = { 10_000L },
        )
        val session = source.requestSession("en", "Describe", listOf("end_session"), null)
        assertEquals(0, relayCalls)
        assertEquals(LiveSessionConfig.DIRECT_RESERVATION, session.reservationId)
        assertEquals("user-key", session.apiKey)
        assertTrue(session.websocketUrl.contains("BidiGenerateContent?key=user-key"), session.websocketUrl)
        assertEquals("models/gemini-2.5-flash-native-audio-preview", session.model)
        assertFalse(session.renewable)
        assertFalse(session.hasBilledReservation)
    }

    @Test
    fun liveSessionUsesRelayWhenNoDirectKey() = runTest {
        val relay = LiveTokenSource { _, _, _, _ ->
            LiveSessionConfig("tok", "models/relay", "wss://relay.example/live", 1L, "res")
        }
        val source = DirectGeminiLiveTokenSource(
            relay = relay,
            config = { DirectGeminiConfig(enabled = false, apiKey = "") },
        )
        val session = source.requestSession("en", "Describe", emptyList(), LiveTokenRenewal("res", "free"))
        assertEquals("wss://relay.example/live", session.websocketUrl)
    }

    @Test
    fun settingsPersistKeyModelsAndSearchToggle() {
        DirectGeminiSettings.secrets = secrets
        DirectGeminiSettings.save(
            DirectGeminiConfig(
                enabled = true,
                apiKey = "studio-key",
                textModel = "gemini-2.5-flash",
                liveModel = "gemini-2.5-flash-native-audio-preview",
                googleSearch = true,
            ),
        )
        val loaded = DirectGeminiSettings.snapshot()
        assertTrue(loaded.isActive)
        assertEquals("studio-key", loaded.apiKey)
        assertEquals("gemini-2.5-flash", loaded.textModel)
        assertEquals("gemini-2.5-flash-native-audio-preview", loaded.liveModel)
        assertTrue(loaded.googleSearch)
        DirectGeminiSettings.save(loaded.copy(enabled = false, googleSearch = false, apiKey = ""))
        val cleared = DirectGeminiSettings.snapshot()
        assertFalse(cleared.isActive)
        assertFalse(cleared.googleSearch)
        assertEquals("", cleared.apiKey)
    }

    @Test
    fun liveSetupAddsGoogleSearchWhenRequested() {
        val config = DirectGemini.liveSession(
            DirectGeminiConfig(enabled = true, apiKey = "k", googleSearch = true),
            nowMs = 1L,
        )
        val setup = com.fersaiyan.cyanbridge.shared.live.LiveProtocol.buildSetup(
            config = config,
            sessionResumptionHandle = null,
            language = "en",
            imagePrompt = "Describe",
            systemPrompt = LocationContextFormatter.HEADER,
            tools = listOf(com.fersaiyan.cyanbridge.shared.live.LiveTools.END_SESSION),
            googleSearch = true,
        )
        val tools = Json.parseToJsonElement(setup.json).jsonObject
            .getValue("setup").jsonObject.getValue("tools").jsonArray
        assertTrue(tools.any { it.jsonObject.containsKey("googleSearch") }, setup.json)
        assertTrue(tools.any { it.jsonObject.containsKey("functionDeclarations") }, setup.json)
        val instruction = Json.parseToJsonElement(setup.json).jsonObject
            .getValue("setup").jsonObject.getValue("systemInstruction").jsonObject
            .getValue("parts").jsonArray[0].jsonObject.getValue("text").jsonPrimitive.content
        assertTrue(LocationContextFormatter.HEADER in instruction, instruction)
    }

    @Test
    fun parseGenerateContentReadsCandidateText() {
        val body = """
            {"candidates":[{"content":{"parts":[{"text":"Hello"},{"text":"Seoul"}]}}]}
        """.trimIndent()
        assertEquals("Hello\nSeoul", DirectGemini.parseGenerateContent(body))
    }

    @Test
    fun attachLocationDoesNotDuplicateAnExistingBlock() {
        val block = LocationContextFormatter.HEADER + "\n- latitude: 1"
        val once = DirectGemini.attachLocation(listOf(ChatMessage("user", "near me")), block)
        val twice = DirectGemini.attachLocation(once, block)
        assertEquals(once, twice)
        assertEquals(1, twice.single().content.split(LocationContextFormatter.HEADER).size - 1)
    }

    private class MemorySecrets : DirectGeminiSecretStore {
        private var value = ""
        override fun get(): String = value
        override fun set(value: String) {
            this.value = value
        }
    }
}
