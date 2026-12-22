package com.meloa.music.data.provider

import com.google.common.truth.Truth.assertThat
import java.net.URLEncoder
import org.junit.jupiter.api.Test

class MornyeAuthCallbackParserTest {
    @Test
    fun parsesSessionGrant() {
        val result = MornyeAuthCallbackParser.parse(
            "mornye://session-grant?state=abc123&grant=secret-grant",
        )
        assertThat(result).isEqualTo(
            MornyeAuthCallback("abc123", "secret-grant", sessionGrant = true),
        )
    }

    @Test
    fun parsesStandardAuthorizationCode() {
        val result = MornyeAuthCallbackParser.parse(
            "mornye://callback?state=state-1&code=code-1",
        )
        assertThat(result).isEqualTo(
            MornyeAuthCallback("state-1", "code-1", sessionGrant = false),
        )
    }

    @Test
    fun parsesNestedEncodedCallbackVariants() {
        val nested = "mornye://session-grant?state=nested-state&grant=nested-grant"
        val encoded = URLEncoder.encode(nested, Charsets.UTF_8.name())
        val result = MornyeAuthCallbackParser.parse("mornye://callback?cb=$encoded")
        assertThat(result).isEqualTo(
            MornyeAuthCallback("nested-state", "nested-grant", sessionGrant = true),
        )
    }

    @Test
    fun parsesCallbackFromPastedTextWithoutLoggingIt() {
        val result = MornyeAuthCallbackParser.parse(
            "Return to Meloa: mornye://callback?state=pasted&code=authorization-code",
        )
        assertThat(result?.state).isEqualTo("pasted")
        assertThat(result?.credential).isEqualTo("authorization-code")
    }

    @Test
    fun rejectsMissingOrUnboundedCredentials() {
        assertThat(MornyeAuthCallbackParser.parse("mornye://callback?code=no-state")).isNull()
        assertThat(MornyeAuthCallbackParser.parse("mornye://callback?state=no-code")).isNull()
        assertThat(
            MornyeAuthCallbackParser.parse("mornye://callback?state=${"x".repeat(4097)}&code=ok"),
        ).isNull()
        assertThat(
            MornyeAuthCallbackParser.parse("mornye://callback?state=ok&code=${"x".repeat(16385)}"),
        ).isNull()
    }

    @Test
    fun rejectsArbitraryUrlsAndCustomHosts() {
        assertThat(MornyeAuthCallbackParser.parse("https://example.com/?state=a&code=b")).isNull()
        assertThat(MornyeAuthCallbackParser.parse("mornye://unknown?state=a&code=b")).isNull()
        assertThat(MornyeAuthCallbackParser.parse("javascript:alert(1)")).isNull()
    }
}
