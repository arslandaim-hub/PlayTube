/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.utils

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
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
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@OptIn(UnstableApi::class)
class ErrorHandlingTest {

    @Before
    fun setUp() {
        mockkStatic(SystemClock::class)
        every { SystemClock.elapsedRealtime() } returns 1_000L
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        unmockkStatic(Uri::class)
        unmockkStatic(SystemClock::class)
    }

    @Test
    fun `fromThrowable maps Network errors correctly including nested causes`() {
        assertTrue(PlayTubeError.fromThrowable(UnknownHostException()) is PlayTubeError.Network)
        assertTrue(PlayTubeError.fromThrowable(IOException()) is PlayTubeError.Network)

        // NewPipe wraps network failures inside ExtractionException
        val nested = ExtractionException(
            "Could not get JSON response",
            UnknownHostException("Unable to resolve host www.youtube.com")
        )
        val mapped = PlayTubeError.fromThrowable(nested)
        assertTrue(mapped is PlayTubeError.Network)
        assertTrue(mapped.isNetworkRelated)
        assertTrue(mapped.isRetryable)
        assertFalse(mapped.getMessage().contains("Unable to resolve host"))
    }

    @Test
    fun `fromThrowable maps SocketTimeoutException to Timeout distinct from Network`() {
        val nestedTimeout = ExtractionException("Failed", SocketTimeoutException("Read timed out"))
        val mapped = PlayTubeError.fromThrowable(nestedTimeout)
        assertTrue(mapped is PlayTubeError.Timeout)
        assertTrue(mapped.isNetworkRelated)
        assertTrue(mapped.isRetryable)
        assertEquals("Connection timed out", mapped.getTitle())
    }

    @Test
    fun `fromThrowable maps local file and storage errors separately from Network`() {
        val storageFull = PlayTubeError.fromThrowable(IOException("write failed: ENOSPC (No space left on device)"))
        assertTrue(storageFull is PlayTubeError.StorageFull)
        assertFalse(storageFull.isNetworkRelated)

        val missingFile = PlayTubeError.fromThrowable(FileNotFoundException("/data/user/0/missing.mp4"))
        assertTrue(missingFile is PlayTubeError.LocalIo)
        assertFalse(missingFile.isNetworkRelated)
        assertFalse(missingFile.getMessage().contains("/data/user/0"))
    }

    @Test
    fun `fromThrowable maps NewPipe content restriction and captcha exceptions cleanly`() {
        val geo = PlayTubeError.fromThrowable(GeographicRestrictionException("raw geo msg"))
        assertTrue(geo is PlayTubeError.ContentUnavailable)
        assertFalse(geo.isRetryable)
        assertTrue(geo.getMessage().contains("region", ignoreCase = true))

        val priv = PlayTubeError.fromThrowable(PrivateContentException("raw private msg"))
        assertTrue(priv is PlayTubeError.ContentUnavailable)
        assertFalse(priv.isRetryable)
        assertTrue(priv.getMessage().contains("private", ignoreCase = true))

        val age = PlayTubeError.fromThrowable(AgeRestrictedContentException("raw age msg"))
        assertTrue(age is PlayTubeError.ContentUnavailable)
        assertFalse(age.isRetryable)

        val captcha = PlayTubeError.fromThrowable(ReCaptchaException("captcha", "https://youtube.com"))
        assertTrue(captcha is PlayTubeError.ApiThrottled)
        assertTrue(captcha.isRetryable)
    }

    @Test
    fun `fromThrowable maps Media3 PlaybackException HTTP status and network error codes`() {
        val timeoutPlayback = PlaybackException(
            "Source error",
            SocketTimeoutException("timeout"),
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        )
        assertTrue(PlayTubeError.fromThrowable(timeoutPlayback) is PlayTubeError.Timeout)

        val invalid410 = HttpDataSource.InvalidResponseCodeException(
            410,
            "Gone",
            null,
            emptyMap(),
            DataSpec.Builder().setUri("https://rr1.googlevideo.com/v").build(),
            ByteArray(0)
        )
        val gonePlayback = PlaybackException(
            "Source error",
            invalid410,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        )
        val mapped410 = PlayTubeError.fromThrowable(gonePlayback)
        assertTrue(mapped410 is PlayTubeError.Extraction)
        assertTrue(mapped410.isRetryable)

        val invalid404 = HttpDataSource.InvalidResponseCodeException(
            404,
            "Not Found",
            null,
            emptyMap(),
            DataSpec.Builder().setUri("https://rr1.googlevideo.com/v").build(),
            ByteArray(0)
        )
        assertTrue(PlayTubeError.fromThrowable(invalid404) is PlayTubeError.ContentUnavailable)
    }

    @Test
    fun `fromThrowable maps AuthError and ApiThrottled correctly`() {
        assertTrue(PlayTubeError.fromThrowable(SecurityException()) is PlayTubeError.AuthError)

        val throttledException = Exception("HTTP 429 Too Many Requests")
        assertTrue(PlayTubeError.fromThrowable(throttledException) is PlayTubeError.ApiThrottled)
    }

    @Test
    fun `fromThrowable never leaks raw internal exception strings to users`() {
        val raw = RuntimeException("java.lang.IllegalStateException: token=0xdeadbeef at parser:42")
        val mapped = PlayTubeError.fromThrowable(raw)
        assertTrue(mapped is PlayTubeError.Unknown)
        assertEquals("Something went wrong. Please try again.", mapped.getMessage())
        assertEquals(raw.message, (mapped as PlayTubeError.Unknown).debugMessage)
    }

    @Test
    fun `fromThrowable maps extraction and parsing errors separately from ServerUnavailable`() {
        val parsing = PlayTubeError.fromThrowable(ParsingException("Could not parse video details"))
        assertTrue(parsing is PlayTubeError.Extraction)
        assertTrue(parsing.isRetryable)
        assertFalse(parsing.getMessage().contains("Could not parse"))
        assertEquals("Could not parse video details", (parsing as PlayTubeError.Extraction).debugMessage)

        val invalidResponse = PlayTubeError.fromThrowable(ExtractionException("VISIONOS player response is not valid"))
        assertTrue(invalidResponse is PlayTubeError.Extraction)
        assertFalse(invalidResponse.getMessage().contains("VISIONOS"))
        assertEquals(
            "VISIONOS player response is not valid",
            (invalidResponse as PlayTubeError.Extraction).debugMessage
        )

        val botCheck = PlayTubeError.fromThrowable(SignInConfirmNotBotException("Sign in to confirm you're not a bot"))
        assertTrue(botCheck is PlayTubeError.Extraction)
        assertTrue(botCheck.getMessage().contains("verification", ignoreCase = true))
        assertTrue(botCheck.getMessage().contains("VPN", ignoreCase = true))
        assertEquals(
            "Sign in to confirm you're not a bot",
            (botCheck as PlayTubeError.Extraction).debugMessage
        )

        val wrappedBotCheck = PlayTubeError.fromThrowable(ExtractionException("LOGIN_REQUIRED: Sign in to confirm"))
        assertTrue(wrappedBotCheck is PlayTubeError.Extraction)
        assertTrue(wrappedBotCheck.getMessage().contains("verification", ignoreCase = true))

        val ageGateUnavailable = PlayTubeError.fromThrowable(
            ContentNotAvailableException("Got error LOGIN_REQUIRED: \"Sign in to confirm your age\"")
        )
        assertTrue(ageGateUnavailable is PlayTubeError.ContentUnavailable)
        assertTrue(ageGateUnavailable.getMessage().contains("age-restricted", ignoreCase = true))

        val ageGateExtraction = PlayTubeError.fromThrowable(
            ExtractionException("Got error LOGIN_REQUIRED: \"Sign in to confirm your age\"")
        )
        assertTrue(ageGateExtraction is PlayTubeError.ContentUnavailable)
        assertTrue(ageGateExtraction.getMessage().contains("age-restricted", ignoreCase = true))

        val transientReload = PlayTubeError.fromThrowable(
            ContentNotAvailableException("The page needs to be reloaded.")
        )
        assertTrue(transientReload is PlayTubeError.Extraction)
        assertTrue(transientReload.isRetryable)

        val permanentUnavailable = PlayTubeError.fromThrowable(
            ContentNotAvailableException("This video is unavailable")
        )
        assertTrue(permanentUnavailable is PlayTubeError.ContentUnavailable)
        assertFalse(permanentUnavailable.isRetryable)
    }

    @Test
    fun `fromThrowable maps only real HTTP 5xx errors to ServerUnavailable`() {
        val invalid503 = HttpDataSource.InvalidResponseCodeException(
            503,
            "Service Unavailable",
            null,
            emptyMap(),
            DataSpec.Builder().setUri("https://rr1.googlevideo.com/v").build(),
            ByteArray(0)
        )
        assertTrue(PlayTubeError.fromThrowable(invalid503) is PlayTubeError.ServerUnavailable)
        assertTrue(PlayTubeError.fromThrowable(Exception("HTTP 503 Service Unavailable")) is PlayTubeError.ServerUnavailable)

        val nonHttp502 = RuntimeException("Failed parsing video item at index 502")
        val mapped = PlayTubeError.fromThrowable(nonHttp502)
        assertTrue(mapped is PlayTubeError.Unknown)
        assertFalse(mapped is PlayTubeError.ServerUnavailable)
    }

    @Test
    fun `getMessage returns human readable strings`() {
        assertEquals("No internet connection", PlayTubeError.Network.getMessage())
        assertEquals("Authentication required", PlayTubeError.AuthError.getMessage())
        assertEquals("Custom Error", PlayTubeError.Unknown("Custom Error").getMessage())
    }
}
