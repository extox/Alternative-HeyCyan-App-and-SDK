package com.fersaiyan.cyanbridge.shared.platform

import com.fersaiyan.cyanbridge.shared.ai.ChatMessage
import com.fersaiyan.cyanbridge.shared.ai.DirectGemini
import com.fersaiyan.cyanbridge.shared.ai.DirectGeminiConfig
import com.fersaiyan.cyanbridge.shared.ai.DirectGeminiSecretStore
import com.fersaiyan.cyanbridge.shared.ai.DirectGeminiSettings
import com.fersaiyan.cyanbridge.shared.location.AiLocationContext

/** iOS Keychain storage for the Direct Gemini API key. */
internal object IosDirectGeminiSecrets : DirectGeminiSecretStore {
    private const val KEYCHAIN_API_KEY = "direct_gemini_api_key"

    override fun get(): String =
        IosSecurityRegistry.bridge?.keychainGet(KEYCHAIN_API_KEY)?.toKotlinBytes()?.decodeToString().orEmpty()

    override fun set(value: String) {
        val bridge = IosSecurityRegistry.bridge ?: return
        if (value.isBlank()) bridge.keychainDelete(KEYCHAIN_API_KEY)
        else bridge.keychainSet(KEYCHAIN_API_KEY, value.encodeToByteArray().toNSData())
    }
}

internal object IosDirectGemini {
    fun install() {
        DirectGeminiSettings.secrets = IosDirectGeminiSecrets
    }

    val isActive: Boolean get() = DirectGeminiSettings.isActive

    fun save(config: DirectGeminiConfig) = DirectGeminiSettings.save(config)

    suspend fun chat(messages: List<ChatMessage>): String =
        generate(messages, image = null)

    suspend fun analyzeImage(image: ByteArray, prompt: String, mimeType: String): String =
        generate(listOf(ChatMessage("user", prompt)), image, mimeType)

    private suspend fun generate(
        messages: List<ChatMessage>,
        image: ByteArray?,
        mimeType: String = "image/jpeg",
    ): String {
        val config = DirectGeminiSettings.snapshot()
        check(config.isActive) { "Direct Gemini API key is not configured" }
        val location = AiLocationContext.blockForQuestion()
        val payload = DirectGemini.buildGenerateContentPayload(
            messages = messages,
            googleSearch = config.googleSearch,
            imageJpeg = image,
            imageMimeType = mimeType,
            locationBlock = location,
        )
        val url = DirectGemini.restUrl(config.textModel, config.apiKey)
        PlatformLogger.i(TAG, "generateContent model=${config.textModel} search=${config.googleSearch} image=${image != null}")
        val response = PlatformHttpClient().post(url, payload.toString(), DirectGemini.restHeaders(config.apiKey))
        check(response.isSuccessful) { "Gemini HTTP ${response.statusCode}: ${response.body.take(400)}" }
        return DirectGemini.parseGenerateContent(response.body)
    }

    private const val TAG = "DirectGemini"
}
