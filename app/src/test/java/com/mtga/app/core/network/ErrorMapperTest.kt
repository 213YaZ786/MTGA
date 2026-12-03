package com.mtga.app.core.network

import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.ChallengeKind
import com.mtga.app.core.common.ErrorPresentation
import com.mtga.app.core.common.PageNotFound
import com.mtga.app.core.common.present
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ErrorMapper.fromStatus with and without a handle, and what present() then shows: the account when the call named
 * one, the page alone when it did not, never the host, the status code, a number of seconds or an exception's text.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/core/network/ErrorMapperTest.kt#ErrorMapperTest
 * not ported: Reddit's 400 and 403 bodies (banned, private, closed), which MTGA's mapper does not read.
 */
class ErrorMapperTest {

    private val host = "nitter.example.net"
    private val url = "https://$host/jack"

    private fun assertNothingTechnical(shown: ErrorPresentation, vararg numbers: Number) {
        val words = shown.headline + " " + shown.explanation
        assertFalse(words, "example.net" in words)
        assertFalse(words, "nitter" in words.lowercase())
        assertFalse(words, "seconds" in words)
        assertFalse(words, "Exception" in words)
        assertFalse(words, "server" in words.lowercase())
        numbers.forEach { assertFalse(words, it.toString() in words) }
        // One short line each: no final period, no second sentence.
        assertFalse(words, shown.headline.endsWith("."))
        assertFalse(words, shown.explanation.endsWith("."))
        assertFalse(words, ". " in words)
    }

    @Test
    fun `a usable answer is no error`() {
        assertNull(ErrorMapper.fromStatus(host, url, 200, null))
        assertNull(ErrorMapper.fromStatus(host, url, 204, null, handle = "jack"))
    }

    @Test
    fun `a page gone with a handle names the account`() {
        listOf(404, 410).forEach { code ->
            val error = ErrorMapper.fromStatus(host, url, code, null, handle = "jack")
            assertEquals(AppError.AccountNotFound("jack"), error)
            assertEquals("@jack doesn't exist", error!!.present().headline)
            assertNothingTechnical(error.present(), code)
        }
    }

    @Test
    fun `a page gone without a handle names the page, never the host`() {
        listOf(404, 410).forEach { code ->
            val error = ErrorMapper.fromStatus(host, url, code, null)
            assertEquals(PageNotFound(host), error)
            val shown = error!!.present()
            assertEquals("This page can't be found", shown.headline)
            assertEquals("", shown.explanation)
            assertNothingTechnical(shown, code)
        }
    }

    @Test
    fun `other refusals stay the server's, with or without a handle`() {
        assertEquals(AppError.RateLimited(host, 30), ErrorMapper.fromStatus(host, url, 429, 30, handle = "jack"))
        assertEquals(AppError.InstanceError(host, 503), ErrorMapper.fromStatus(host, url, 503, null))
        assertEquals(AppError.ClientRefused(host, 403), ErrorMapper.fromStatus(host, url, 403, null))
    }

    @Test
    fun `no case shows a host, a code, seconds or an exception`() {
        val cases = listOf(
            AppError.Offline,
            AppError.DnsFailure(host),
            AppError.TlsFailure(host, "javax.net.ssl.SSLHandshakeException: trust anchor"),
            AppError.Timeout(host, 15_000),
            AppError.ClientRefused(host, 403),
            AppError.ClientRefused(host, 200),
            AppError.ChallengeRequired(host, url, ChallengeKind.WAF_BLOCK, 403),
            AppError.ChallengeRequired(host, url, ChallengeKind.PROOF_OF_WORK, 200),
            AppError.RateLimited(host, 45),
            AppError.RateLimited(host, null),
            AppError.InstanceError(host, 502),
            AppError.NoHealthyInstance(listOf(host, "xcancel.com", "nitter.poast.org")),
            AppError.AccountUnavailable("jack", null),
            AppError.PostUnavailable(host, null),
            AppError.PostUnavailable(host, "This Post is from a suspended account."),
            AppError.AuthorUnknown("1234567890", askedX = true),
            AppError.AuthorUnknown("1234567890", askedX = false),
            AppError.ParseFailure(host, 7, "<html>"),
            AppError.FeedGated(host, "abc123"),
            AppError.SourcesOff,
            AppError.StorageFailure("java.io.IOException: ENOSPC"),
            AppError.Unknown("IllegalStateException: boom"),
            PageNotFound(host)
        )
        cases.forEach { error ->
            val shown = error.present()
            assertTrue(error.toString(), shown.headline.isNotBlank())
            assertNothingTechnical(shown, 403, 502, 45, 15, 7)
        }
    }
}
