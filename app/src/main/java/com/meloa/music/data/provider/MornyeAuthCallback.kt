package com.meloa.music.data.provider

import java.net.URI
import java.net.URLDecoder

/** Validated callback input; secrets remain inside the native/auth flow and are never logged. */
data class MornyeAuthCallback(
    val state: String,
    val credential: String,
    val sessionGrant: Boolean,
)

object MornyeAuthCallbackParser {
    private const val MAX_STATE = 4096
    private const val MAX_CREDENTIAL = 16384
    private val NESTED_KEYS = listOf("cb", "callback", "callback_url", "redirect_uri")
    private val URL_IN_TEXT = Regex("(?:mornye|https?)://[^\\s<>\"']+", RegexOption.IGNORE_CASE)

    fun parse(input: String): MornyeAuthCallback? {
        val candidate = URL_IN_TEXT.find(input.trim())?.value
            ?.trimEnd('.', ',', ';', ')', ']')
            ?: input.trim()
        return parse(candidate, depth = 0)
    }

    private fun parse(raw: String, depth: Int): MornyeAuthCallback? {
        if (depth > 4 || raw.length > 32768) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase().orEmpty()
        if (scheme != "mornye" && scheme != "https" && scheme != "http") return null

        val recognized = scheme == "mornye" && host in setOf(
            "session-grant",
            "callback",
            "spotify-callback",
        )
        // Top-level browser/paste input and unrecognized custom schemes are not credentials.
        if (scheme == "mornye" && !recognized) return null
        if (scheme != "mornye" && depth == 0) return null

        val query = queryParameters(uri.rawQuery) + queryParameters(uri.rawFragment?.substringAfter('?'))
        val nested = NESTED_KEYS.firstNotNullOfOrNull { query[it] }
        val nestedResult = nested?.let { parse(it, depth + 1) }
        if (nestedResult != null) return nestedResult
        val state = query["state"]?.trim().orEmpty()
        val grant = query["grant"]?.trim().orEmpty()
        val code = grant.ifBlank { query["code"]?.trim().orEmpty() }
        if (state.isEmpty() || state.length > MAX_STATE || code.isEmpty() || code.length > MAX_CREDENTIAL) {
            return null
        }
        return MornyeAuthCallback(
            state = state,
            credential = code,
            sessionGrant = host == "session-grant" || grant.isNotEmpty(),
        )
    }

    private fun queryParameters(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split('&').mapNotNull { part ->
            val split = part.indexOf('=')
            if (split <= 0) return@mapNotNull null
            val key = part.substring(0, split).decode()
            val value = part.substring(split + 1).decode()
            if (key.isBlank()) null else key to value
        }.toMap()
    }

    private fun String.decode(): String = runCatching {
        URLDecoder.decode(this, Charsets.UTF_8.name())
    }.getOrDefault(this)
}
