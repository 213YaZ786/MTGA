package com.mtga.app.data.rss

import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.Outcome
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.core.model.Feed
import com.mtga.app.core.network.ErrorMapper
import com.mtga.app.core.network.HostThrottle
import com.mtga.app.data.instances.InstancePool
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withContext

/**
 * Fetches one account's feed, letting the pool decide which instance to use and
 * failing over automatically. This class never picks a host.
 */
class RssSource(
    private val client: HttpClient,
    private val pool: InstancePool,
    private val parser: RssFeedParser,
    private val log: RequestLog,
    private val throttle: HostThrottle
) {

    /**
     * Detects the "RSS reader not yet whitelisted" notice some instances serve.
     * It is valid RSS with a 200, so nothing else in the stack would catch it,
     * and treating it as a feed means showing the reader a non post.
     */
    private fun gateRequestId(body: String): String? {
        if ("not yet whitelist" !in body.lowercase()) return null
        return longestHexRun(body).takeIf { it.length >= 32 } ?: ""
    }

    /** The operator's ID is a long hex string, so find the longest one present. */
    private fun longestHexRun(body: String): String {
        var best = ""
        var current = StringBuilder()
        for (c in body) {
            if (c.isDigit() || c in 'a'..'f') {
                current.append(c)
            } else {
                if (current.length > best.length) best = current.toString()
                current = StringBuilder()
            }
        }
        if (current.length > best.length) best = current.toString()
        return best
    }

    /** The instance that gave the last feed, asked first for the next one: few give their RSS. */
    @Volatile
    private var lastInstanceId: String? = null

    /**
     * Paced and logged as the pages are, on the host that serves the feed:
     * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/html/HtmlSource.kt#fetchTimeline
     */
    suspend fun fetchFeed(handle: String): Outcome<Feed> = pool.withInstance(preferred = lastInstanceId) { instance ->
        withContext(Dispatchers.IO) {
            val url = instance.rssUrlFor(handle)
            val feedHost = url.substringAfter("://").substringBefore('/')
            val startedAt = System.nanoTime()

            if (!throttle.acquire(feedHost)) {
                val remaining = throttle.cooldownRemainingMs(feedHost) / 1_000
                log.record(kind = RequestLog.Kind.RSS, url = url, outcome = "skipped, cooling down", detail = "${remaining}s left on this host")
                return@withContext Outcome.Failure(AppError.RateLimited(instance.host, remaining))
            }

            try {
                val response = client.get(url)
                val body = response.bodyAsText()
                val status = response.status.value
                val elapsed = (System.nanoTime() - startedAt) / 1_000_000

                if (status == 429) {
                    throttle.penalise(feedHost, response.headers["Retry-After"]?.toLongOrNull())
                } else {
                    throttle.clear(feedHost)
                }

                val transportError = ErrorMapper.fromResponse(
                    host = instance.host,
                    response = response,
                    bodyHint = body,
                    handle = handle
                )
                if (transportError != null) {
                    log.record(RequestLog.Kind.RSS, url, "HTTP error", status, body.length, elapsed, transportError::class.java.simpleName)
                    return@withContext Outcome.Failure(transportError)
                }

                gateRequestId(body)?.let { id ->
                    log.record(RequestLog.Kind.RSS, url, "feed gated", status, body.length, elapsed)
                    return@withContext Outcome.Failure(AppError.FeedGated(instance.host, id))
                }

                val feed = parser.parse(body, handle, instance.host)
                if (feed == null) {
                    log.record(RequestLog.Kind.RSS, url, "parse found no posts", status, body.length, elapsed)
                    return@withContext Outcome.Failure(
                        AppError.ParseFailure(
                            host = instance.host,
                            selectorSetVersion = RSS_SELECTOR_SET_VERSION,
                            snippet = body.take(200)
                        )
                    )
                }

                log.record(RequestLog.Kind.RSS, url, "ok", status, body.length, elapsed, "posts: ${feed.posts.size}")
                lastInstanceId = instance.id
                Outcome.Success(feed)
            } catch (t: Throwable) {
                // Leaving the screen cancels the read. That is not a failure of
                // the host and must not be logged or recorded as one.
                if (t is CancellationException) throw t
                log.record(
                    kind = RequestLog.Kind.RSS,
                    url = url,
                    outcome = "transport failure",
                    durationMillis = (System.nanoTime() - startedAt) / 1_000_000,
                    detail = "${t::class.java.simpleName}: ${t.message}"
                )
                Outcome.Failure(ErrorMapper.fromThrowable(instance.host, t))
            }
        }
    }

    private companion object {
        const val RSS_SELECTOR_SET_VERSION = 1
    }
}
