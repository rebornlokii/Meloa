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
    private val URL_IN_TEXT = Regex(
        "(?:mornye|spotify-callback|https?)://[^\\s<>\"']+",
        RegexOption.IGNORE_CASE,
    )
    private val ALLOWED_SCHEMES = setOf("mornye", "spotify-callback", "https")
    private val RECOGNIZED_HOSTS = setOf("session-grant", "callback", "spotify-callback")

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
        val path = uri.rawPath?.lowercase().orEmpty()
        if (scheme !in ALLOWED_SCHEMES) return null

        val fragmentQuery = uri.rawFragment?.let { it.substringAfter('?', it) }
        val query = queryParameters(uri.rawQuery) + queryParameters(fragmentQuery)
        val nested = NESTED_KEYS.firstNotNullOfOrNull { query[it] }
        val nestedResult = nested?.let { parse(it, depth + 1) }
        if (nestedResult != null) return nestedResult

        val recognizedMornye = scheme == "mornye" &&
            (host in RECOGNIZED_HOSTS || path.contains("callback"))
        val recognizedSpotify = scheme == "spotify-callback"
        val httpsCallback = scheme == "https" && (
            path.contains("callback") ||
                (depth > 0 && (query.containsKey("state") || query.containsKey("code") || query.containsKey("grant")))
            )
        // Top-level browser/paste input and unrecognized custom schemes are not credentials.
        if (!recognizedMornye && !recognizedSpotify && !httpsCallback) return null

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
            val key = part.substring(0, split).decodePercent()
            val value = part.substring(split + 1).decodePercent()
            if (key.isBlank()) null else key to value
        }.toMap()
    }

    /** Percent-decodes like URLComponents/Rust: a literal '+' stays a plus. */
    private fun String.decodePercent(): String = runCatching {
        URLDecoder.decode(replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrDefault(this)
}
