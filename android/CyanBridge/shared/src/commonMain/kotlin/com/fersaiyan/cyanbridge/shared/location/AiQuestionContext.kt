package com.fersaiyan.cyanbridge.shared.location

import com.fersaiyan.cyanbridge.shared.ai.ChatMessage
import com.fersaiyan.cyanbridge.shared.platform.platformCurrentTimeMillis
import com.fersaiyan.cyanbridge.shared.prefs.AssistantPrefs
import kotlin.coroutines.cancellation.CancellationException

/**
 * Shared prompt/context builder for glasses AI questions. Future providers (Gemini Pro, Grok API, …)
 * call [attachToUserText], [attachToMessages] or [attachToSystemInstruction] with [AiLocationContext.blockForQuestion]
 * so location injection stays in one place.
 */
object AiQuestionContext {
    fun attachToUserText(text: String, locationBlock: String?): String {
        val block = locationBlock?.trim().orEmpty()
        if (block.isEmpty()) return text
        val trimmed = text.trimEnd()
        return if (trimmed.isEmpty()) block else "$trimmed\n\n$block"
    }

    fun attachToSystemInstruction(system: String, locationBlock: String?): String =
        attachToUserText(system, locationBlock)

    fun attachToMessages(messages: List<ChatMessage>, locationBlock: String?): List<ChatMessage> {
        val block = locationBlock?.trim().orEmpty()
        if (block.isEmpty() || messages.isEmpty()) return messages
        val index = messages.indexOfLast { it.role.equals("user", ignoreCase = true) }
        if (index < 0) return messages + ChatMessage("user", block)
        return messages.mapIndexed { i, message ->
            if (i == index) message.copy(content = attachToUserText(message.content, block)) else message
        }
    }

    /** Spoken questions: clock (and photo note) plus location, capped at the relay `turn_note` limit. */
    fun spokenTurnNote(clock: String, locationBlock: String?, maxChars: Int = 600): String {
        val block = locationBlock?.trim().orEmpty()
        if (block.isEmpty()) return clock
        val combined = listOf(clock.trim(), block).filter { it.isNotEmpty() }.joinToString("\n")
        return combined.take(maxChars)
    }
}

/**
 * Process-wide location context for AI questions. iOS installs a CoreLocation [source]; other hosts leave it unset
 * and questions go out without location. [blockForQuestion] never throws: denied permission, a timeout or a missing
 * cache omit the block.
 */
object AiLocationContext {
    var source: LocationContextSource? = null
    var enabled: () -> Boolean = { AssistantPrefs.AiLocation.attachToQuestions.get() }

    private var lastBlock: String? = null

    suspend fun blockForQuestion(nowMs: Long = platformCurrentTimeMillis()): String? {
        if (!enabled()) {
            lastBlock = null
            return null
        }
        val src = source ?: return null
        val fresh = try {
            src.refresh()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        val resolved = LocationContextResolver.resolve(
            enabled = true,
            fresh = fresh,
            cached = runCatching { src.cached() }.getOrNull(),
            nowMs = nowMs,
        )
        val block = resolved?.let { LocationContextFormatter.format(it, nowMs) }
        lastBlock = block
        return block
    }

    /** Last formatted block, or the cache formatted now. Used on spoken paths that cannot suspend. */
    fun cachedBlock(nowMs: Long = platformCurrentTimeMillis()): String? {
        if (!enabled()) return null
        lastBlock?.let { return it }
        val cached = runCatching { source?.cached() }.getOrNull() ?: return null
        val resolved = LocationContextResolver.resolve(true, fresh = null, cached = cached, nowMs = nowMs) ?: return null
        return LocationContextFormatter.format(resolved, nowMs)
    }

    suspend fun attachToUserText(text: String): String =
        AiQuestionContext.attachToUserText(text, blockForQuestion())

    suspend fun attachToMessages(messages: List<ChatMessage>): List<ChatMessage> =
        AiQuestionContext.attachToMessages(messages, blockForQuestion())

    suspend fun attachToSystemInstruction(system: String): String =
        AiQuestionContext.attachToSystemInstruction(system, blockForQuestion())

    internal fun resetForTests() {
        source = null
        enabled = { AssistantPrefs.AiLocation.attachToQuestions.get() }
        lastBlock = null
    }
}
