package com.mtga.app.core.link

import org.junit.Assert.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RedirectResolverTest {

    @Test
    fun `reads the address out of Google's redirect notice`() {
        // The shape Google answered a coded /url link with, October 2026.
        val notice = """La page que vous consultiez essaie de vous rediriger vers <a href="/goto?url=CAESYgHrOzAV">""" +
            """https://fr.linkedin.com/company/chu-nantes?a=1&amp;b=2</a>.<br><br>"""
        assertEquals("https://fr.linkedin.com/company/chu-nantes?a=1&b=2", RedirectResolver.noticeTarget(notice))
    }

    @Test
    fun `another page names nothing`() {
        assertNull(RedirectResolver.noticeTarget("""<a href="/search?q=x">https://example.org</a>"""))
    }

    // Expand's hosts: URLCheck's StatusModule hop (https://github.com/TrianguloY/URLCheck), with the guard of SMS's LinkPreview.public.
    @Test
    fun `expand never reaches this phone, the home network or a link-local address`() {
        // Hosts written as addresses; names are judged by PublicOnlyDns at connection (PublicOnlyDnsTest).
        listOf("127.0.0.1", "0.0.0.0", "10.0.0.1", "192.168.1.1", "172.16.0.1", "169.254.169.254", "[::1]", "[fc00::1]", "[fe80::1]", "224.0.0.1", "100.64.0.1", "[::ffff:10.0.0.1]")
            .forEach { assertFalse(it, PublicOnlyDns.isPublicHost(it)) }
    }

    @Test
    fun `expand refuses what is not a public web address, without any request`() {
        val resolver = RedirectResolver()
        listOf("http://127.0.0.1/x", "https://192.168.0.1/", "javascript:alert(1)", "file:///data/x", "intent:#Intent;end", "https://exa mple.org")
            .forEach { assertEquals(it, LinkExpansion.Unreached, runBlocking { resolver.expand(it) }) }
    }

    // The hop decision, after Ktor's HttpRedirect (isRedirect, Location resolved against the address, no downgrade):
    // https://raw.githubusercontent.com/ktorio/ktor/main/ktor-client/ktor-client-core/common/src/io/ktor/client/plugins/HttpRedirect.kt#HttpRedirect
    @Test
    fun `a redirect follows its Location, relative ones against the address asked`() {
        val absolute = RedirectResolver.handleCall("https://t.co/abc", 301, "https://example.com/a")
        assertEquals("https://example.com/a", (absolute as RedirectResolver.Call.Redirect).location)
        val relative = RedirectResolver.handleCall("https://t.co/x/abc", 302, "../next?a=1")
        assertEquals("https://t.co/next?a=1", (relative as RedirectResolver.Call.Redirect).location)
        listOf(301, 302, 303, 307, 308).forEach { assertTrue(it.toString(), RedirectResolver.isRedirect(it)) }
    }

    @Test
    fun `an answer that is no redirect ends the chain with its status`() {
        listOf(200, 204, 300, 304, 404, 500).forEach {
            val call = RedirectResolver.handleCall("https://t.co/abc", it, "https://example.com/")
            assertEquals(it, (call as RedirectResolver.Call.Response).status)
        }
    }

    @Test
    fun `a redirect with no usable Location, or down to http, leads nowhere`() {
        assertEquals(RedirectResolver.Call.Missing, RedirectResolver.handleCall("https://t.co/abc", 301, null))
        assertEquals(RedirectResolver.Call.Missing, RedirectResolver.handleCall("https://t.co/abc", 301, "  "))
        assertEquals(RedirectResolver.Call.Missing, RedirectResolver.handleCall("https://t.co/abc", 301, "nope:/x y"))
        assertEquals(RedirectResolver.Call.Missing, RedirectResolver.handleCall("https://t.co/abc", 301, "http://example.com/"))
        assertTrue(RedirectResolver.handleCall("http://t.co/abc", 301, "http://example.com/") is RedirectResolver.Call.Redirect)
    }
}
