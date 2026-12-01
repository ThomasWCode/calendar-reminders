package com.thomaswcode.calendarreminders.claude

import com.anthropic.errors.AnthropicServiceException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException

/** A failed call to Claude, in words the owner can act on. Never the request or its headers, which carry the key. */
object Failures {
    private val CREDIT = Regex("credit|balance|billing", RegexOption.IGNORE_CASE)

    fun say(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }.take(8).toList()
        chain.filterIsInstance<AnthropicServiceException>().firstOrNull()?.let { return say(it.statusCode(), it.message) }
        return when {
            chain.any { it is UnknownHostException || it is ConnectException || it is NoRouteToHostException } -> "You're offline: Claude can't be reached."
            chain.any { it is InterruptedIOException } -> "Claude took too long to answer. Try again."
            chain.any { it is java.io.IOException } -> "The connection to Claude was lost. Try again."
            else -> "Something went wrong asking Claude (${error.javaClass.simpleName})."
        }
    }

    /** By the HTTP status and the API's message: pure, for the tests. */
    fun say(status: Int, message: String?): String = when {
        status == 401 -> "Claude's API key was rejected. Check it in Settings."
        status == 402 || (status == 400 && message != null && CREDIT.containsMatchIn(message)) -> "The Anthropic account has run out of credit, or reached its spend limit."
        status == 403 -> "This API key isn't allowed to use the model. Check its workspace in the Anthropic Console."
        status == 408 -> "Claude took too long to answer. Try again."
        status == 429 -> "Too many requests, or the key's limit is reached. Wait a minute and try again."
        status == 529 -> "Claude is overloaded. Try again in a few minutes."
        status in 500..599 -> "Claude's service had a problem (error $status). Try again."
        else -> "Claude couldn't take this request (error $status)."
    }
}
