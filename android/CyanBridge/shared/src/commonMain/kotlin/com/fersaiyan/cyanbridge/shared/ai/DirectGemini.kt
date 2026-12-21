package com.fersaiyan.cyanbridge.shared.ai

import com.fersaiyan.cyanbridge.shared.json.optJsonArray
import com.fersaiyan.cyanbridge.shared.json.optJsonObject
import com.fersaiyan.cyanbridge.shared.json.optString
import com.fersaiyan.cyanbridge.shared.json.parseJsonObject
import com.fersaiyan.cyanbridge.shared.live.LiveSessionConfig
import com.fersaiyan.cyanbridge.shared.live.LiveTokenRenewal
import com.fersaiyan.cyanbridge.shared.live.LiveTokenSource
import com.fersaiyan.cyanbridge.shared.location.AiQuestionContext
import com.fersaiyan.cyanbridge.shared.location.LocationContextFormatter
import com.fersaiyan.cyanbridge.shared.prefs.AssistantPrefs
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Saved Direct Gemini API settings. The key itself lives in the platform secret store. */
data class DirectGeminiConfig(
    val enabled: Boolean = false,
    val apiKey: String = "",
    val textModel: String = DirectGemini.DEFAULT_TEXT_MODEL,
    val liveModel: String = DirectGemini.DEFAULT_LIVE_MODEL,
    val googleSearch: Boolean = true,
) {
    val isActive: Boolean
        get() = enabled && apiKey.isNotBlank() && textModel.isNotBlank()
}

/** Platform secret store for the Direct Gemini API key (Android Keystore prefs, iOS Keychain). */
interface DirectGeminiSecretStore {
    fun get(): String
    fun set(value: String)
}

/**
 * Direct Google Gemini access with the user's own AI Studio key: REST generateContent and the
 * Live BidiGenerateContent WebSocket. No CyanBridge account or relay token is involved.
 */
object DirectGemini {
    const val DEFAULT_TEXT_MODEL = "gemini-2.5-flash"
    const val DEFAULT_LIVE_MODEL = "gemini-2.5-flash-native-audio-preview"
    const val REST_HOST = "https://generativelanguage.googleapis.com"
    const val LIVE_WS =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    fun restUrl(model: String, apiKey: String): String {
        val id = modelId(model)
        return "$REST_HOST/v1beta/models/$id:generateContent?key=${encodeQuery(apiKey.trim())}"
    }

    fun liveWebsocketUrl(apiKey: String): String =
        "$LIVE_WS?key=${encodeQuery(apiKey.trim())}"

    fun restHeaders(apiKey: String): Map<String, String> = mapOf(
        "Content-Type" to "application/json; charset=utf-8",
        "x-goog-api-key" to apiKey.trim(),
    )

    fun modelId(model: String): String = model.trim().removePrefix("models/")

    fun liveModelResource(model: String): String {
        val id = modelId(model).ifBlank { DEFAULT_LIVE_MODEL }
        return "models/$id"
    }

    /**
     * generateContent JSON. [googleSearch] adds `tools: [{ "google_search": {} }]`.
     * [imageJpeg] is sent as `inline_data` on the last user turn. [locationBlock] is appended
     * to that turn unless it is already present.
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun buildGenerateContentPayload(
        messages: List<ChatMessage>,
        googleSearch: Boolean,
        imageJpeg: ByteArray? = null,
        imageMimeType: String = "image/jpeg",
        locationBlock: String? = null,
    ): JsonObject {
        val withLocation = attachLocation(messages, locationBlock)
        val lastUser = withLocation.indexOfLast { it.role.equals("user", ignoreCase = true) }
        val system = withLocation.filter { it.role.equals("system", ignoreCase = true) }
            .joinToString("\n\n") { it.content.trim() }
            .trim()
        return buildJsonObject {
            if (system.isNotEmpty()) {
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") { addJsonObject { put("text", system) } }
                }
            }
            putJsonArray("contents") {
                withLocation.forEachIndexed { index, message ->
                    if (message.role.equals("system", ignoreCase = true)) return@forEachIndexed
                    val role = if (message.role.equals("assistant", ignoreCase = true) ||
                        message.role.equals("model", ignoreCase = true)
                    ) {
                        "model"
                    } else {
                        "user"
                    }
                    addJsonObject {
                        put("role", role)
                        putJsonArray("parts") {
                            if (message.content.isNotBlank()) {
                                addJsonObject { put("text", message.content) }
                            }
                            if (index == lastUser && imageJpeg != null && imageJpeg.isNotEmpty()) {
                                addJsonObject {
                                    putJsonObject("inline_data") {
                                        put("mime_type", imageMimeType.ifBlank { "image/jpeg" })
                                        put("data", Base64.encode(imageJpeg))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (googleSearch) {
                putJsonArray("tools") {
                    addJsonObject { putJsonObject("google_search") {} }
                }
            }
        }
    }

    fun parseGenerateContent(body: String): String {
        val root = parseJsonObject(body)
        root.optJsonObject("error")?.let { error ->
            val message = error.optString("message").ifBlank { body.take(300) }
            throw IllegalStateException("Gemini API error: $message")
        }
        val candidates = root.optJsonArray("candidates")
            ?: throw IllegalStateException("Gemini response has no candidates")
        if (candidates.isEmpty()) throw IllegalStateException("Gemini response has empty candidates")
        val first = candidates[0] as? JsonObject
            ?: throw IllegalStateException("Gemini response has an empty candidate")
        val parts = first.optJsonObject("content")?.optJsonArray("parts")
            ?: throw IllegalStateException("Gemini response has no content parts")
        val text = buildString {
            for (i in 0 until parts.size) {
                val part = parts[i] as? JsonObject ?: continue
                val piece = part.optString("text").trim()
                if (piece.isNotEmpty()) {
                    if (isNotEmpty()) append('\n')
                    append(piece)
                }
            }
        }.trim()
        if (text.isEmpty()) throw IllegalStateException("Gemini response has empty text")
        return text
    }

    fun liveSession(
        config: DirectGeminiConfig,
        nowMs: Long,
        lifetimeMs: Long = 15L * 60L * 1000L,
    ): LiveSessionConfig {
        require(config.apiKey.isNotBlank()) { "Direct Gemini API key is not configured" }
        return LiveSessionConfig(
            token = "",
            model = liveModelResource(config.liveModel),
            websocketUrl = liveWebsocketUrl(config.apiKey),
            expiresAtMs = nowMs + lifetimeMs,
            reservationId = LiveSessionConfig.DIRECT_RESERVATION,
            apiKey = config.apiKey.trim(),
            renewable = false,
        )
    }

    fun attachLocation(messages: List<ChatMessage>, locationBlock: String?): List<ChatMessage> {
        val block = locationBlock?.trim().orEmpty()
        if (block.isEmpty()) return messages
        if (messages.any { LocationContextFormatter.HEADER in it.content }) return messages
        return AiQuestionContext.attachToMessages(messages, block)
    }

    fun encodeQuery(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                in 'A'..'Z', in 'a'..'z', in '0'..'9', '-', '_', '.', '~' -> append(ch)
                else -> {
                    val bytes = ch.toString().encodeToByteArray()
                    for (b in bytes) {
                        append('%')
                        append(((b.toInt() shr 4) and 0xF).toString(16).uppercase())
                        append((b.toInt() and 0xF).toString(16).uppercase())
                    }
                }
            }
        }
    }
}

/** Reads and writes Direct Gemini settings. Tests replace [secrets]. */
object DirectGeminiSettings {
    var secrets: DirectGeminiSecretStore = PrefsDirectGeminiSecrets

    val enabled: Boolean get() = AssistantPrefs.DirectGemini.enabled.get()
    val textModel: String
        get() = AssistantPrefs.DirectGemini.textModel.get().trim().ifBlank { DirectGemini.DEFAULT_TEXT_MODEL }
    val liveModel: String
        get() = AssistantPrefs.DirectGemini.liveModel.get().trim().ifBlank { DirectGemini.DEFAULT_LIVE_MODEL }
    val googleSearch: Boolean get() = AssistantPrefs.DirectGemini.googleSearch.get()
    val apiKey: String get() = secrets.get().trim()

    val isActive: Boolean get() = snapshot().isActive

    fun snapshot(): DirectGeminiConfig = DirectGeminiConfig(
        enabled = enabled,
        apiKey = apiKey,
        textModel = textModel,
        liveModel = liveModel,
        googleSearch = googleSearch,
    )

    fun save(config: DirectGeminiConfig) {
        AssistantPrefs.DirectGemini.enabled.set(config.enabled)
        AssistantPrefs.DirectGemini.textModel.set(config.textModel.trim().ifBlank { DirectGemini.DEFAULT_TEXT_MODEL })
        AssistantPrefs.DirectGemini.liveModel.set(config.liveModel.trim().ifBlank { DirectGemini.DEFAULT_LIVE_MODEL })
        AssistantPrefs.DirectGemini.googleSearch.set(config.googleSearch)
        secrets.set(config.apiKey.trim())
    }

    internal fun resetForTests() {
        secrets = PrefsDirectGeminiSecrets
        AssistantPrefs.DirectGemini.enabled.set(false)
        AssistantPrefs.DirectGemini.textModel.set(DirectGemini.DEFAULT_TEXT_MODEL)
        AssistantPrefs.DirectGemini.liveModel.set(DirectGemini.DEFAULT_LIVE_MODEL)
        AssistantPrefs.DirectGemini.googleSearch.set(true)
        secrets.set("")
    }
}

internal object PrefsDirectGeminiSecrets : DirectGeminiSecretStore {
    override fun get(): String = AssistantPrefs.DirectGeminiSecrets.apiKey.get()
    override fun set(value: String) {
        AssistantPrefs.DirectGeminiSecrets.apiKey.set(value)
    }
}

/**
 * Live tokens: a configured Direct Gemini key opens Google's WebSocket; otherwise [relay] is used.
 */
class DirectGeminiLiveTokenSource(
    private val relay: LiveTokenSource,
    private val config: () -> DirectGeminiConfig = { DirectGeminiSettings.snapshot() },
    private val clock: () -> Long = { com.fersaiyan.cyanbridge.shared.platform.platformCurrentTimeMillis() },
) : LiveTokenSource {
    override suspend fun requestSession(
        language: String,
        imagePrompt: String,
        tools: List<String>,
        renewal: LiveTokenRenewal?,
    ): LiveSessionConfig {
        val current = config()
        if (current.isActive) return DirectGemini.liveSession(current, clock())
        return relay.requestSession(language, imagePrompt, tools, renewal)
    }
}
