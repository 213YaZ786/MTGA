package com.mtga.app.data.xcom

import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.Outcome
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.Post
import com.mtga.app.core.network.CircuitBreaker
import com.mtga.app.core.network.ErrorMapper
import com.mtga.app.core.network.FailedRead
import com.mtga.app.core.network.HostThrottle
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.minutes

/**
 * Reads the newest posts straight from x.com.
 *
 * X server side renders the top of a public profile for logged out visitors.
 * That payload is small, roughly five posts, with no cursor, because scrolling
 * further calls authenticated endpoints. So this source is the most accurate
 * available for the head of a feed and useless for depth.
 *
 * Since September 2026 the page carries those posts whole, as a streamed
 * GraphQL answer, and [XPagePayload] reads them from there. When it finds
 * nothing, the page is mined for status ids and each post comes from
 * [SyndicationSource] instead. A digit run after "/status/" is about as stable
 * as markup gets, so that fallback survives a redesign.
 *
 * Cost to be honest about: these requests go to X directly, so X sees the
 * device's address and which profiles it opens. Nitter proxies that away. This
 * source is therefore switchable in Settings.
 */
class XComSource(
    private val client: HttpClient,
    private val syndication: SyndicationSource,
    private val log: RequestLog,
    private val throttle: HostThrottle
) {

    /**
     * x.com may answer every profile with an empty shell, neither posts nor ids (seen on 2026-12-27): after 3 such
     * pages in a row it is not read for a quarter of an hour. A request that fails is not counted.
     */
    private val pages = CircuitBreaker(
        resetTimeout = EMPTY_PAGE_RESET,
        openingStrategy = CircuitBreaker.OpeningStrategy.Count(maxFailures = EMPTY_PAGES_ALLOWED),
        ignoreException = FailedRead.ignoreException
    )

    /** What an account's page holds: its [posts], else the [ids] its links name. */
    private class Page(val body: String, val elapsed: Long, val posts: List<Post>, val ids: List<String>)

    /**
     * The account's page, else a [FailedRead]. Its body as it was in
     * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/xcom/XComSource.kt#fetchLatest
     */
    private suspend fun readPage(url: String, handle: String): Page {
        if (!throttle.acquire(HOST)) throw FailedRead(AppError.RateLimited(HOST, null), counted = false)

        val startedAt = System.nanoTime()
        val (response, body) = try {
            val response = client.get(url) {
                header("User-Agent", BROWSER_USER_AGENT)
                header("Accept", "text/html,application/xhtml+xml")
                header("Accept-Language", "en;q=0.9")
            }
            response to response.bodyAsText()
        } catch (t: Throwable) {
            // Leaving the screen cancels the read. That is not a failure of
            // the host and must not be logged or recorded as one.
            if (t is CancellationException) throw t
            log.record(
                RequestLog.Kind.PROFILE, url, "transport failure",
                durationMillis = (System.nanoTime() - startedAt) / 1_000_000,
                detail = "${t::class.java.simpleName}: ${t.message}"
            )
            throw FailedRead(ErrorMapper.fromThrowable(HOST, t), counted = false)
        }

        val elapsed = (System.nanoTime() - startedAt) / 1_000_000
        ErrorMapper.fromResponse(HOST, response, body, handle)?.let { error ->
            log.record(
                RequestLog.Kind.PROFILE, url, "HTTP error",
                response.status.value, body.length, elapsed,
                error::class.java.simpleName
            )
            throw FailedRead(error, counted = false)
        }

        // The page's own timeline first. When it is there, it is complete and
        // costs no further request. The ids are for pages rendered without it.
        val fromPage = runCatching { XPagePayload.posts(body) }.getOrDefault(emptyList())
        val ids = if (fromPage.isEmpty()) extractStatusIds(body, handle) else emptyList()
        if (fromPage.isEmpty() && ids.isEmpty()) {
            log.record(
                RequestLog.Kind.PROFILE, url, "no status ids in page",
                bodyBytes = body.length, durationMillis = elapsed,
                detail = "logged out rendering may have changed, or the account is protected"
            )
            throw FailedRead(EMPTY_PAGE)
        }
        return Page(body, elapsed, fromPage, ids)
    }

    suspend fun fetchLatest(handle: String): Outcome<Feed> = withContext(Dispatchers.IO) {
        val url = "https://$HOST/$handle"
        val page = try {
            pages.protectOrThrow { readPage(url, handle) }
        } catch (rejected: CircuitBreaker.ExecutionRejected) {
            log.record(RequestLog.Kind.PROFILE, url, "skipped, cooling down", detail = "its last pages held no posts")
            return@withContext Outcome.Failure(EMPTY_PAGE)
        } catch (failed: FailedRead) {
            return@withContext Outcome.Failure(failed.error)
        }
        val body = page.body
        val elapsed = page.elapsed
        val ids = page.ids

        if (page.posts.isNotEmpty()) {
            log.record(
                RequestLog.Kind.PROFILE, url, "ok",
                bodyBytes = body.length, durationMillis = elapsed,
                detail = "posts: ${page.posts.size} | read from the page, no syndication request" +
                    " | long posts: ${page.posts.count { it.text.length > 280 }}"
            )
            return@withContext Outcome.Success(feedOf(handle, page.posts, fromPage = true))
        }

        val fetched = ids.mapNotNull { syndication.fetchPost(it) }
        val posts = NoteTweetText.complete(fetched, body)
        if (posts.isEmpty()) {
            log.record(
                RequestLog.Kind.PROFILE, url, "ids found but no posts fetched",
                bodyBytes = body.length, durationMillis = elapsed,
                detail = "ids: ${ids.size}, syndication returned nothing for all of them"
            )
            return@withContext Outcome.Failure(
                AppError.ParseFailure(HOST, SELECTOR_SET_VERSION, "syndication returned nothing")
            )
        }

        log.record(
            RequestLog.Kind.PROFILE, url, "ok",
            bodyBytes = body.length, durationMillis = elapsed,
            detail = "ids: ${ids.size} | posts: ${posts.size} | head of feed only, no cursor" +
                " | long posts completed: ${posts.count { p -> fetched.none { it.id == p.id && it.text == p.text } }}"
        )

        Outcome.Success(feedOf(handle, posts))
    }

    private fun feedOf(handle: String, posts: List<Post>, fromPage: Boolean = false): Feed {
        // The first post may be a repost, whose author is someone else. Take
        // the profile's name and avatar only from a post it wrote itself, and
        // otherwise leave them blank so the cache keeps what it already knows.
        val own = posts.firstOrNull { it.authorHandle.equals(handle, ignoreCase = true) }
        return Feed(
            handle = handle,
            displayName = own?.authorName.orEmpty(),
            posts = posts.sortedByDescending { it.publishedAtMillis },
            fetchedFromHost = HOST,
            fetchedAtMillis = System.currentTimeMillis(),
            avatarUrl = own?.avatarUrl,
            // No cursor exists here. Depth is Nitter's job.
            nextCursor = null,
            // The page's TimelinePinEntry names the pinned post, and only the
            // page-read path carries it: syndication posts have no pin, so
            // their feed says nothing about pins, see FeedMerge.combine.
            pinNamed = fromPage && posts.any { it.isPinned }
        )
    }

    /**
     * Pulls every "/status/<digits>" out of the page, keeping order and
     * dropping duplicates. Replies and quotes inside the payload belong to
     * other authors, so anything not under this handle's path is discarded.
     */
    internal fun extractStatusIds(body: String, handle: String): List<String> {
        val marker = "/status/"
        val ids = LinkedHashSet<String>()
        var cursor = 0

        while (ids.size < MAX_POSTS) {
            val at = body.indexOf(marker, cursor).takeIf { it >= 0 } ?: break
            val idStart = at + marker.length
            var idEnd = idStart
            while (idEnd < body.length && body[idEnd].isDigit()) idEnd++

            if (idEnd > idStart) {
                // Confirm the link belongs to this profile rather than to
                // someone quoted or replied to inside the same payload.
                val prefixStart = (at - handle.length - 1).coerceAtLeast(0)
                val owner = body.substring(prefixStart, at)
                if (owner.equals("/$handle", ignoreCase = true)) {
                    ids += body.substring(idStart, idEnd)
                }
            }
            cursor = idEnd.coerceAtLeast(at + marker.length)
        }
        return ids.toList()
    }

    companion object {
        const val HOST = "x.com"
        private const val MAX_POSTS = 10
        private const val SELECTOR_SET_VERSION = 1
        private val EMPTY_PAGE = AppError.ParseFailure(HOST, SELECTOR_SET_VERSION, "no /status/ links found")

        /** Empty pages in a row let by, the next one opens [pages]. */
        private const val EMPTY_PAGES_ALLOWED = 2
        private val EMPTY_PAGE_RESET = 15.minutes

        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Mobile Safari/537.36"
    }
}
