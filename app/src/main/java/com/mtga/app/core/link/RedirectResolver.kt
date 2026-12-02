package com.mtga.app.core.link

import com.mtga.app.core.network.ResponseLimit
import com.mtga.app.core.network.SizeLimits
import com.mtga.app.core.network.isTooLarge
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException

/**
 * Where a Google link leads, for the links whose address Google keeps to
 * itself (see LinkCleaner.needsResolving): the /goto links of its search
 * results and share.google short links.
 *
 * One request, to Google only, as a click would make it, and nothing more:
 * redirects are not followed and the page is never opened, only the address
 * Google answers with is read. A client of its own, without cookies, so
 * nothing Google sets is kept or sent back, and nothing of the app's own
 * sessions goes to Google.
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.sh.
 */
class RedirectResolver {

    private val client = HttpClient(OkHttp) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = TIMEOUT_MS
            requestTimeoutMillis = TIMEOUT_MS
        }
        // The notice is a few kB: anything near the cap is not one. The names are resolved by
        // PublicOnlyDns and the connection checked, through Ktor's OkHttpConfig.config and
        // addNetworkInterceptor:
        // https://raw.githubusercontent.com/ktorio/ktor/main/ktor-client/ktor-client-okhttp/jvm/src/io/ktor/client/engine/okhttp/OkHttpConfig.kt#config
        engine {
            config { dns(PublicOnlyDns()) }
            addNetworkInterceptor(PublicOnlyDns.connectionGuard())
            addInterceptor(ResponseLimit(SizeLimits.NOTICE))
        }
    }

    /** The cleaned address [url] leads to, or null when Google did not say. */
    suspend fun resolve(url: String): String? = withContext(Dispatchers.IO) {
        try {
            val response = client.get(url) { header(HttpHeaders.UserAgent, USER_AGENT) }
            val target = response.headers[HttpHeaders.Location]
                ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                // A /url link with a coded address answers a page saying
                // where it leads, the address written out as the link's text.
                ?: noticeTarget(response.bodyAsText())
            target?.let(LinkCleaner::clean)
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            null
        }
    }

    /**
     * Where [url] ends after its redirects, for the link sheet's Expand, asked on a tap: the shortener
     * is contacted and nobody else (no unshortening service). Followed one hop at a time as URLCheck's
     * StatusModule does (https://github.com/TrianguloY/URLCheck/blob/master/app/src/main/java/com/trianguloy/urlchecker/modules/list/StatusModule.java,
     * CC BY 4.0): a GET that follows nothing, the Location header read and resolved against the address
     * it came from (relative ones too), at most [MAX_HOPS]. Only the headers are read, never the page.
     * Each hop must be a web address a person could open (SafeLinks) on a host of the internet (never
     * this phone, the home network or a link-local address): a host written as an address is checked
     * here before the hop (PublicOnlyDns.isPublicHost), a name is judged by the client's PublicOnlyDns
     * when it connects, and the connection uses the very answer it checked (SMS's PublicOnlyDns, from
     * Stash). Asked as a plain client, the app's name as its agent (t.co answers a browser's agent with a
     * page that refreshes and a plain client with its 301), and three answers told apart: [LinkExpansion.Lands]
     * where the chain ends, [LinkExpansion.Stays] when the first answer is no redirect, [LinkExpansion.Unreached]
     * when a hop is refused, fails, has no Location or the chain is too long. Which statuses are redirects, the
     * Location resolved against the address it came from and the refused downgrade from https to http are Ktor's
     * HttpRedirect ([handleCall], [isRedirect]).
     * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/core/link/RedirectResolver.kt#expand
     */
    suspend fun expand(url: String): LinkExpansion = withContext(Dispatchers.IO) {
        try {
            withTimeoutOrNull(EXPAND_TIMEOUT_MS) {
                var at = url
                repeat(MAX_HOPS) { hops ->
                    if (!SafeLinks.isOpenable(at) || !PublicOnlyDns.isPublicHost(java.net.URL(at).host)) return@withTimeoutOrNull LinkExpansion.Unreached
                    val call = try {
                        client.prepareGet(at) { header(HttpHeaders.UserAgent, EXPAND_USER_AGENT) }.execute { response ->
                            handleCall(at, response.status.value, response.headers[HttpHeaders.Location])
                        }
                    } catch (failure: Throwable) {
                        if (failure is CancellationException) throw failure
                        // A page over the cap (ResponseLimit) is a page, not a redirect: the end.
                        if (failure.isTooLarge()) Call.Response(200) else return@withTimeoutOrNull LinkExpansion.Unreached
                    }
                    when (call) {
                        is Call.Redirect -> at = call.location
                        is Call.Response -> return@withTimeoutOrNull if (hops == 0) LinkExpansion.Stays(call.status) else LinkExpansion.Lands(at)
                        Call.Missing -> return@withTimeoutOrNull LinkExpansion.Unreached
                    }
                }
                LinkExpansion.Unreached
            } ?: LinkExpansion.Unreached
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            LinkExpansion.Unreached
        }
    }

    /** What one answer of a site means for [expand]. */
    internal sealed interface Call {
        /** A redirect: the next address, already resolved against the one asked. */
        class Redirect(val location: String) : Call

        /** Not a redirect: the chain ends here. */
        class Response(val status: Int) : Call

        /** A redirect that leads nowhere usable: no Location, no address, or a downgrade to http. */
        data object Missing : Call
    }

    companion object {
        private const val MAX_HOPS = 8
        private const val EXPAND_TIMEOUT_MS = 20_000L

        // The agent Expand asks with, no browser's: the app's name.
        private const val EXPAND_USER_AGENT = "Frontr"

        // Ktor's `ALLOWED_FOR_REDIRECT` and `checkHttpMethod` are not ported: Expand only ever sends GET.
        // not ported: removeDotSegments (java.net.URL resolves "." and ".." when it joins a Location),
        // HttpRedirectConfig, HttpResponseRedirectEvent, CROSS_AUTHORITY_REDIRECT_STRIPPED_HEADERS (no credential is sent)

        /**
         * The decision of one hop, pure (Ktor's HttpRedirect handleCall): a status that is no redirect ends the
         * chain; a redirect without a Location, with one that is no address, or that goes from https down to
         * http (allowHttpsDowngrade, false) leads nowhere; else the Location resolved against [previous].
         */
        internal fun handleCall(previous: String, status: Int, location: String?, allowHttpsDowngrade: Boolean = false): Call {
            if (!isRedirect(status)) return Call.Response(status)
            if (location.isNullOrBlank()) return Call.Missing
            val next = try {
                java.net.URL(java.net.URL(previous), location.trim())
            } catch (failure: java.net.MalformedURLException) {
                return Call.Missing
            }
            val previousProtocol = java.net.URL(previous).protocol
            if (!allowHttpsDowngrade && previousProtocol == "https" && next.protocol != "https") return Call.Missing
            return Call.Redirect(next.toExternalForm())
        }

        /** 301, 302, 303, 307 and 308: the statuses Ktor's HttpRedirect follows. */
        internal fun isRedirect(status: Int): Boolean = when (status) {
            301, 302, 307, 308, 303 -> true
            else -> false
        }

        /** The address Google's redirect notice names, or null on any other page. */
        fun noticeTarget(html: String): String? =
            Regex("""<a href="/goto\?url=[^"]*">(https?://[^<\s]+)</a>""").find(html)?.groupValues?.get(1)
                ?.replace("&amp;", "&")

        private const val TIMEOUT_MS = 8_000L
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/150.0.0.0 Mobile Safari/537.36"
    }
}
