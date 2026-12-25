package com.meloa.music.presentation.jellyfin

import com.google.common.truth.Truth.assertThat
import com.meloa.music.R
import com.meloa.music.data.network.jellyfin.JellyfinHttpException
import com.meloa.music.data.stream.ServerUrlError
import com.meloa.music.data.stream.ServerUrlException
import com.meloa.music.utils.userText
import org.json.JSONException
import org.junit.jupiter.api.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class JellyfinErrorTextTest {

    @Test
    fun `a refused sign-in is about the password, a refused sync about the session`() {
        val unauthorized = JellyfinHttpException(401, "Unauthorized")

        assertThat(jellyfinErrorText(unauthorized, signingIn = true))
            .isEqualTo(userText(R.string.jellyfin_error_wrong_credentials))
        assertThat(jellyfinErrorText(unauthorized, signingIn = false))
            .isEqualTo(userText(R.string.jellyfin_error_session_expired))
    }

    @Test
    fun `an address without Jellyfin is recognised while signing in`() {
        listOf(JellyfinHttpException(404, "Not Found"), JSONException("<html>")).forEach { error ->
            assertThat(jellyfinErrorText(error, signingIn = true))
                .isEqualTo(userText(R.string.jellyfin_error_not_jellyfin))
        }
    }

    @Test
    fun `connection and address problems say what to check`() {
        listOf(UnknownHostException("jellyfin.lan"), SocketTimeoutException()).forEach { error ->
            assertThat(jellyfinErrorText(error, signingIn = false))
                .isEqualTo(userText(R.string.navidrome_error_unreachable))
        }
        assertThat(jellyfinErrorText(ServerUrlException(ServerUrlError.HTTPS_REQUIRED), signingIn = true))
            .isEqualTo(userText(R.string.server_url_error_https_required))
        assertThat(jellyfinErrorText(JellyfinHttpException(503, "Unavailable"), signingIn = false))
            .isEqualTo(userText(R.string.navidrome_error_server_error, 503))
    }
}
