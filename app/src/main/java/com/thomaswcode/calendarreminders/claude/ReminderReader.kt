package com.thomaswcode.calendarreminders.claude

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.MessageParam
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.thomaswcode.calendarreminders.calendar.Occurrence
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A request to Claude so far: what's been said, so an answer to its question keeps the context. */
class Conversation private constructor(internal val turns: List<MessageParam>) {
    constructor(first: String) : this(listOf(user(first)))

    val turnCount: Int get() = turns.size

    /** Claude's [message] and then the owner's answer to it. */
    internal fun then(message: MessageParam, answer: String) = Conversation(turns + message + user(answer))

    companion object {
        private fun user(text: String): MessageParam = MessageParam.builder().role(MessageParam.Role.USER).content(text).build()
    }
}

/** What came back: the answer, and how to go on from it if it was a question. */
class Reply(val answer: Answer, private val conversation: Conversation, private val message: MessageParam?) {
    /** The conversation with [text] answering the question; null where there's no turn of Claude's to answer. */
    fun answered(text: String): Conversation? = message?.let { conversation.then(it, text) }
}

/** Claude reading one request: one call a message, no tools, nothing saved. */
interface ReminderReader {
    suspend fun ask(key: String, conversation: Conversation, occurrence: Occurrence): Reply
}

/** [ReminderReader] through the Anthropic SDK. */
class ClaudeReader : ReminderReader {
    private var made: Pair<String, AnthropicClient>? = null

    /** The one client for [key], kept between calls; made again only when the key changes. */
    @Synchronized
    private fun client(key: String): AnthropicClient =
        made?.takeIf { it.first == key }?.second
            ?: AnthropicOkHttpClient.builder().apiKey(key).timeout(TIMEOUT).maxRetries(2).build().also { made = key to it }

    override suspend fun ask(key: String, conversation: Conversation, occurrence: Occurrence): Reply {
        val message = withContext(Dispatchers.IO) { client(key).messages().create(params(conversation)) }
        val text = message.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
        val answer = when (message.stopReason().orElse(null)) {
            StopReason.REFUSAL -> Answer.Unreadable("Claude declined to answer this request. Try wording it differently.")
            StopReason.MAX_TOKENS -> Answer.Unreadable("Claude's answer was cut short. Try a simpler request.")
            else -> ReminderAnswers.parse(text, occurrence)
        }
        return Reply(answer, conversation, turn(message))
    }

    companion object {
        const val MODEL = "claude-opus-5-5"
        private const val MAX_TOKENS = 8_000L
        private val TIMEOUT: Duration = Duration.ofMinutes(2)

        /** The API's built-in fallback to another model, should Claude decline. */
        private const val FALLBACK_BETA = "server-side-fallback-2026-07-01"

        fun params(conversation: Conversation): MessageCreateParams {
            val schema = JsonOutputFormat.Schema.builder().apply { ReminderPrompts.SCHEMA.forEach { (k, v) -> putAdditionalProperty(k, JsonValue.from(v)) } }.build()
            return MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(MAX_TOKENS)
                .system(ReminderPrompts.SYSTEM)
                .messages(conversation.turns)
                .outputConfig(
                    OutputConfig.builder().effort(OutputConfig.Effort.LOW).format(JsonOutputFormat.builder().schema(schema).build()).build(),
                )
                .putAdditionalHeader("anthropic-beta", FALLBACK_BETA)
                .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
                .build()
        }

        /** Claude's turn as it's sent back: whole, thinking included, or null if it can't be. */
        private fun turn(message: Message): MessageParam? = runCatching { message.toParam() }.getOrNull()
    }
}
