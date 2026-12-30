package com.meloa.music.data.stream

import androidx.annotation.StringRes
import com.meloa.music.R

/** Why a music server's address was refused before any request was made. */
enum class ServerUrlError(@StringRes val messageRes: Int) {
    INVALID(R.string.server_url_error_invalid),
    CONTAINS_CREDENTIALS(R.string.server_url_error_credentials),
    HTTPS_REQUIRED(R.string.server_url_error_https_required)
}

class ServerUrlException(val error: ServerUrlError) : IllegalArgumentException("Server URL refused: $error")
