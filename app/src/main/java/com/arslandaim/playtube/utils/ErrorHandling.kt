/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.CancellationException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

@androidx.compose.runtime.Immutable
sealed class PlayTubeError {
    object Network : PlayTubeError()
    object Timeout : PlayTubeError()
    object ServerUnavailable : PlayTubeError()
    data class ContentUnavailable(
        val reason: String,
        val debugMessage: String? = null
    ) : PlayTubeError()
    data class Extraction(
        val errorMessage: String,
        val debugMessage: String? = null
    ) : PlayTubeError()
    data class LocalIo(val debugMessage: String? = null) : PlayTubeError()
    data class Unknown(
        val errorMessage: String,
        val debugMessage: String? = null
    ) : PlayTubeError()
    object AuthError : PlayTubeError()
    object ApiThrottled : PlayTubeError()
    object StorageFull : PlayTubeError()
    data class UnsupportedFormat(val format: String) : PlayTubeError()

    val isNetworkRelated: Boolean
        get() = this is Network || this is Timeout

    val isRetryable: Boolean
        get() = when (this) {
            is ContentUnavailable, is UnsupportedFormat, is AuthError, is StorageFull -> false
            else -> true
        }

    fun getTitle(): String {
        return when (this) {
            is Network -> "No internet connection"
            is Timeout -> "Connection timed out"
            is ServerUnavailable -> "YouTube isn't responding"
            is ContentUnavailable -> "Content unavailable"
            is ApiThrottled -> "Too many requests"
            is StorageFull -> "Storage full"
            is LocalIo -> "File error"
            is AuthError -> "Permission denied"
            is UnsupportedFormat -> "Unsupported format"
            is Extraction, is Unknown -> "Something went wrong"
        }
    }

    fun getMessage(): String {
        return when (this) {
            is Network -> "No internet connection"
            is Timeout -> "The request timed out. Check your connection and try again."
            is ServerUnavailable -> "YouTube is temporarily unavailable. Please try again in a moment."
            is ContentUnavailable -> reason
            is Extraction -> errorMessage
            is LocalIo -> "Couldn't read or write the local file."
            is Unknown -> errorMessage
            is AuthError -> "Authentication required"
            is ApiThrottled -> "Service busy, try again later"
            is StorageFull -> "Storage is full"
            is UnsupportedFormat -> "Format $format is not supported"
        }
    }

    companion object {
        private const val MAX_CAUSE_DEPTH = 12
        private val HTTP_5XX_REGEX = Regex(
            "\\b(?:http|status|code|response)\\s*(?:code)?\\s*[:=]?\\s*50[0-4]\\b|\\b50[0-4]\\s+(?:internal server error|bad gateway|service unavailable|gateway timeout|not implemented)\\b",
            RegexOption.IGNORE_CASE
        )

        @OptIn(UnstableApi::class)
        fun fromThrowable(t: Throwable): PlayTubeError {
            if (t is CancellationException) throw t

            val chain = generateSequence(t) { it.cause }.take(MAX_CAUSE_DEPTH).toList()

            // 1. Media3 PlaybackException classification (inspect error code + HTTP status first)
            val playbackEx = chain.filterIsInstance<PlaybackException>().firstOrNull()
            if (playbackEx != null) {
                val invalidResp = chain.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
                if (invalidResp != null) {
                    return mapHttpStatus(invalidResp.responseCode, invalidResp.message)
                }
                when (playbackEx.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> return Timeout
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> return Network
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> return UnsupportedFormat("video")
                }
            }

            // 2. Direct HTTP invalid response code anywhere in cause chain
            chain.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.let {
                return mapHttpStatus(it.responseCode, it.message)
            }

            // 3. Specific NewPipe content restriction & captcha errors
            for (cause in chain) {
                when (cause) {
                    is GeographicRestrictionException -> {
                        return ContentUnavailable("This video is not available in your region.", cause.message)
                    }
                    is AgeRestrictedContentException -> {
                        return ContentUnavailable("This video is age-restricted and can't be played without signing in.", cause.message)
                    }
                    is PrivateContentException -> {
                        return ContentUnavailable("This video is private.", cause.message)
                    }
                    is ReCaptchaException -> return ApiThrottled
                    is SignInConfirmNotBotException -> {
                        return Extraction(
                            errorMessage = "YouTube requested verification for this network. Wait a moment, try switching between Wi‑Fi and mobile data, or turn off any VPN.",
                            debugMessage = cause.message
                        )
                    }
                    is ContentNotAvailableException -> {
                        val msg = cause.message.orEmpty()
                        if (msg.contains("confirm your age", ignoreCase = true)) {
                            return ContentUnavailable("This video is age-restricted and can't be played without signing in.", cause.message)
                        }
                        if (msg.contains("page needs to be reloaded", ignoreCase = true) ||
                            msg.contains("player response is not valid", ignoreCase = true) ||
                            msg.contains("something went wrong", ignoreCase = true)
                        ) {
                            return Extraction(
                                errorMessage = "Couldn't load this video stream from YouTube. Please try again.",
                                debugMessage = cause.message
                            )
                        }
                        return ContentUnavailable("This content is no longer available.", cause.message)
                    }
                }
            }

            // 4. Timeouts (must precede generic IOException)
            for (cause in chain) {
                if (cause is SocketTimeoutException) return Timeout
                if (cause is InterruptedIOException && cause.message?.contains("timeout", ignoreCase = true) == true) {
                    return Timeout
                }
            }

            // 5. Storage / local file errors (must precede generic IOException)
            for (cause in chain) {
                val msg = cause.message.orEmpty()
                if (msg.contains("ENOSPC", ignoreCase = true) ||
                    msg.contains("No space left", ignoreCase = true) ||
                    msg.contains("disk full", ignoreCase = true)
                ) {
                    return StorageFull
                }
                if (cause is FileNotFoundException) {
                    return LocalIo(cause.message)
                }
            }

            // 6. Explicit network / DNS / TLS / socket failures
            for (cause in chain) {
                when (cause) {
                    is UnknownHostException,
                    is ConnectException,
                    is NoRouteToHostException,
                    is SocketException,
                    is SSLException,
                    is HttpDataSource.HttpDataSourceException -> return Network
                }
            }

            // 7. Security / permissions
            if (chain.any { it is SecurityException }) return AuthError

            // 8. Rate-limiting or HTTP 5xx hints in messages
            for (cause in chain) {
                val msg = cause.message.orEmpty()
                if (msg.contains("429") || msg.contains("Too Many Requests", ignoreCase = true)) {
                    return ApiThrottled
                }
                if (HTTP_5XX_REGEX.containsMatchIn(msg)) {
                    return ServerUnavailable
                }
            }

            // 9. Remaining IOExceptions (default to network)
            if (chain.any { it is IOException }) return Network

            // 10. NewPipe parsing / extraction failures — never expose raw internal parser text
            val extractionCause = chain.firstOrNull { it is ParsingException || it is ExtractionException }
            if (extractionCause != null) {
                val rawMsg = extractionCause.message.orEmpty()
                if (rawMsg.contains("confirm your age", ignoreCase = true)) {
                    return ContentUnavailable(
                        "This video is age-restricted and can't be played without signing in.",
                        extractionCause.message
                    )
                }
                val userMessage = when {
                    rawMsg.contains("not a bot", ignoreCase = true) ||
                        rawMsg.contains("LOGIN_REQUIRED", ignoreCase = true) ||
                        rawMsg.contains("Sign in to confirm", ignoreCase = true) ->
                        "YouTube requested verification for this network. Wait a moment, try switching between Wi‑Fi and mobile data, or turn off any VPN."
                    rawMsg.contains("player response is not valid", ignoreCase = true) ->
                        "Couldn't load this video stream from YouTube. Please try again."
                    else -> "Couldn't load this video right now. Please try again."
                }
                return Extraction(errorMessage = userMessage, debugMessage = extractionCause.message)
            }

            // 11. Safe user-facing fallback (keep raw exception text strictly in debugMessage)
            return Unknown(
                errorMessage = "Something went wrong. Please try again.",
                debugMessage = t.message
            )
        }

        private fun mapHttpStatus(code: Int, rawMessage: String?): PlayTubeError {
            return when (code) {
                429 -> ApiThrottled
                404 -> ContentUnavailable("This video is no longer available.", rawMessage)
                410 -> Extraction("Stream link expired. Please try again.", rawMessage)
                401, 403 -> Extraction("Couldn't load this stream. Please try again.", rawMessage)
                in 500..599 -> ServerUnavailable
                else -> Network
            }
        }
    }
}
