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
    fun parsesRedirectCallbackVariants() {
        assertThat(
            MornyeAuthCallbackParser.parse(
                "spotify-callback://callback?state=spotify-state&code=spotify-code",
            ),
        ).isEqualTo(
            MornyeAuthCallback("spotify-state", "spotify-code", sessionGrant = false),
        )
        assertThat(
            MornyeAuthCallbackParser.parse(
                "https://accounts.example.com/oauth/callback?state=https-state&code=https-code",
            ),
        ).isEqualTo(
            MornyeAuthCallback("https-state", "https-code", sessionGrant = false),
        )
        assertThat(
            MornyeAuthCallbackParser.parse(
                "mornye://provider/callback?state=path-state&grant=path-grant",
            ),
        ).isEqualTo(
            MornyeAuthCallback("path-state", "path-grant", sessionGrant = true),
        )
        assertThat(
            MornyeAuthCallbackParser.parse(
                "mornye://callback#state=fragment-state&grant=fragment-grant",
            ),
        ).isEqualTo(
            MornyeAuthCallback("fragment-state", "fragment-grant", sessionGrant = true),
        )
    }

    @Test
    fun parsesNestedHttpsCallbackWithoutCorruptingPlusSigns() {
        val nested = "https://accounts.example.com/callback?state=nested-https&grant=grant%2Bvalue"
        val encoded = URLEncoder.encode(nested, Charsets.UTF_8.name())
        val result = MornyeAuthCallbackParser.parse(
            "https://app.example.com/finish?callback=$encoded",
        )
        assertThat(result).isEqualTo(
            MornyeAuthCallback("nested-https", "grant+value", sessionGrant = true),
        )
        assertThat(
            MornyeAuthCallbackParser.parse("mornye://callback?state=s&code=a%2Bb+c")?.credential,
        ).isEqualTo("a+b+c")
    }

    @Test
    fun rejectsArbitraryUrlsAndCustomHosts() {
        assertThat(MornyeAuthCallbackParser.parse("https://example.com/?state=a&code=b")).isNull()
        assertThat(MornyeAuthCallbackParser.parse("https://example.com/oauth/callback?state=a")).isNull()
        assertThat(MornyeAuthCallbackParser.parse("mornye://unknown?state=a&code=b")).isNull()
        assertThat(MornyeAuthCallbackParser.parse("javascript:alert(1)")).isNull()
    }
}
