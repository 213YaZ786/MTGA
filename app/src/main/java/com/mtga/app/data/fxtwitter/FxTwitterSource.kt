package com.mtga.app.data.fxtwitter

import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.Outcome
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.core.model.Conversation
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.FxCursor
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import com.mtga.app.core.model.RankingMode
import com.mtga.app.core.network.CircuitBreaker
import com.mtga.app.core.network.ErrorMapper
import com.mtga.app.core.network.FailedRead
import com.mtga.app.core.network.HostThrottle
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes

/**
 * An account's whole timeline, page after page, through FxTwitter's public
 * API (the open source service behind post previews in chat apps). Its
 * server reads X's own timeline and answers plain JSON: twenty posts a page
 * with X's cursor, long posts whole, videos with their files. Checked in
 * October 2026 down to June on an account posting daily.
 *
 * Cost to be honest about: FxTwitter sees which accounts are read. It is a
 * source the reader can switch off in Settings.
 *
 * Its answers fail now and then with a 404 that the same request passes a
 * second later, so each read is tried a few times. A 404 is therefore never
 * taken to mean the account is gone.
 */
class FxTwitterSource(
    private val client: HttpClient,
    private val log: RequestLog,
    private val throttle: HostThrottle,
    private val retryDelayMs: Long = RETRY_DELAY_MS
) {

    /** A page of [handle]'s timeline, the newest when [cursor] is null. */
    suspend fun timeline(handle: String, cursor: String?): Outcome<Feed> = withContext(Dispatchers.IO) {
        val url = "https://$HOST/2/profile/$handle/statuses" +
            (cursor?.let { "?cursor=" + URLEncoder.encode(it, "UTF-8") } ?: "")
        when (val read = read(url, RequestLog.Kind.PROFILE, profiles)) {
            is Read.Failed -> Outcome.Failure(read.error)
            is Read.Body -> {
                val page = FxTwitterParser.timeline(read.text)
                if (page == null) {
                    log.record(RequestLog.Kind.PROFILE, url, "not a timeline", bodyBytes = read.text.length, durationMillis = read.millis)
                    return@withContext Outcome.Failure(AppError.ParseFailure(HOST, PARSER_VERSION, read.text.take(200)))
                }
                // https://github.com/FxEmbed/FxEmbed/blob/main/packages/atmosphere/src/types/api-schemas.ts#UserAPIResponseSchema
                // When no post of the account's own is on the page (or only its stub), /2/profile/<h> answers
                // {code, message, user}: asked once, on a first page. Its 404 is not "no account", the stored
                // card stays.
                val profile = FxTwitterParser.profile(read.text, handle)?.takeIf { it.stats != null || it.joined != null }
                    ?: (if (cursor == null) user(handle) else null)
                    ?: FxTwitterParser.profile(read.text, handle)
                log.record(
                    RequestLog.Kind.PROFILE, url, "ok",
                    httpStatus = 200, bodyBytes = read.text.length, durationMillis = read.millis,
                    detail = "posts: ${page.posts.size} | reposts: ${page.posts.count { it.kind == PostKind.REPOST }}" +
                        (page.posts.minByOrNull { it.publishedAtMillis }?.let { " | oldest: ${java.time.Instant.ofEpochMilli(it.publishedAtMillis)}" } ?: "") +
                        " | next: ${if (page.bottomCursor != null && page.posts.isNotEmpty()) "yes" else "none"}"
                )
                Outcome.Success(
                    Feed(
                        handle = handle,
                        // Blank when no post of the account's own is on the
                        // page: the stored profile keeps its name.
                        displayName = profile?.name.orEmpty(),
                        posts = page.posts,
                        fetchedFromHost = HOST,
                        fetchedAtMillis = System.currentTimeMillis(),
                        avatarUrl = profile?.avatarUrl,
                        bio = profile?.bio,
                        bannerUrl = profile?.bannerUrl,
                        location = profile?.location,
                        website = profile?.website,
                        joined = profile?.joined,
                        stats = profile?.stats,
                        verified = profile?.verified,
                        nextCursor = page.bottomCursor?.takeIf { page.posts.isNotEmpty() }?.let(FxCursor::of)
                    )
                )
            }
        }
    }

    // https://github.com/FxEmbed/FxEmbed/blob/main/packages/atmosphere/src/types/api-schemas.ts#UserAPIResponseSchema
    /** The user block of `/2/profile/<h>` (UserAPIResponse: code, message, user), or null on any failure. */
    private suspend fun user(handle: String): FxTwitterParser.Profile? {
        val url = "https://$HOST/2/profile/$handle"
        val body = (read(url, RequestLog.Kind.PROFILE, profiles) as? Read.Body) ?: return null
        return FxTwitterParser.profile(body.text, handle)
    }

    // The route's query: ranking_mode (likes when absent) and cursor, the bottom cursor of the page before, URL-encoded.
    // https://raw.githubusercontent.com/FxEmbed/FxEmbed/main/src/realms/api/routes.ts#conversationV2Route
    /** A post with the posts around it and a page of its replies in the order [ranking] asks, the first when [cursor] is null. */
    suspend fun conversation(
        id: String,
        cursor: String? = null,
        ranking: RankingMode = RankingMode.LIKES
    ): Outcome<Conversation> = withContext(Dispatchers.IO) {
        val query = listOfNotNull(
            "ranking_mode=${ranking.query}".takeIf { ranking != RankingMode.LIKES },
            cursor?.let { "cursor=" + URLEncoder.encode(it, "UTF-8") }
        )
        val url = "https://$HOST/2/conversation/$id" + if (query.isEmpty()) "" else query.joinToString("&", prefix = "?")
        when (val read = read(url, RequestLog.Kind.THREAD)) {
            is Read.Failed -> Outcome.Failure(read.error)
            is Read.Body -> FxTwitterParser.conversation(read.text, HOST)
                ?.let { conversation ->
                    log.record(
                        RequestLog.Kind.THREAD, url, "ok", httpStatus = 200, bodyBytes = read.text.length, durationMillis = read.millis,
                        detail = "above: ${conversation.ancestors.size} | thread below: ${conversation.continuation.size} | replies: ${conversation.replies.size}" +
                            " | next: ${if (conversation.cursor != null) "yes" else "none"}"
                    )
                    Outcome.Success(conversation)
                }
                ?: Outcome.Failure(AppError.PostUnavailable(HOST, null))
        }
    }

    /** What asking FxTwitter for one post's whole text gave. */
    sealed interface Whole {
        /** The post's text, whole: FxTwitter carries the note tweet's text for long posts. */
        class Text(val text: String) : Whole
        /** A 404 repeated on every try: the post is gone, asking again will not change it. */
        data object Gone : Whole
        /** A transport failure, a 5xx, a limit or a body without text: worth asking again later. */
        data object Unavailable : Whole
    }

    /**
     * The whole text of one post by its id, from `/2/status/<id>`. A long post
     * comes whole there (`is_note_tweet` in FxEmbed's API specification,
     * https://github.com/FxEmbed/FxEmbed/blob/main/docs/specs/fxtwitter-openapi.json,
     * MIT). Only a 404 that every try repeated counts as an answer that the
     * post is gone, see [read]: FxTwitter's 404s are often transient.
     */
    suspend fun wholeText(id: String): Whole = withContext(Dispatchers.IO) {
        when (val read = status(id)) {
            is Read.Body -> FxTwitterParser.statusText(read.text)?.let { Whole.Text(it) } ?: Whole.Unavailable
            is Read.Failed -> if (read.missing) Whole.Gone else Whole.Unavailable
        }
    }

    /** What asking FxTwitter for one post gave, as [Whole] tells its text. */
    sealed interface Status {
        class Found(val post: Post) : Status
        /** A 404 repeated on every try, as [Whole.Gone]. */
        data object Gone : Status
        data object Failed : Status
    }

    /**
     * One post by its id, from `/2/status/<id>`: its whole text, its media and possibly_sensitive.
     * https://raw.githubusercontent.com/FxEmbed/FxEmbed/main/packages/atmosphere/src/types/api-status.ts#APIStatus
     */
    suspend fun post(id: String): Status = withContext(Dispatchers.IO) {
        when (val read = status(id)) {
            is Read.Body -> FxTwitterParser.status(read.text)?.let { Status.Found(it) } ?: Status.Failed
            is Read.Failed -> if (read.missing) Status.Gone else Status.Failed
        }
    }

    private suspend fun status(id: String): Read = read("https://$HOST/2/status/$id", RequestLog.Kind.THREAD)

    private sealed interface Read {
        class Body(val text: String, val millis: Long) : Read
        /** [missing] is true when every try answered 404. */
        class Failed(val error: AppError, val missing: Boolean = false) : Read
    }

    /**
     * The profile routes fail together, in bursts of 404 and 500 of about 4 s a try, while the post routes answer
     * (seen on 2026-12-27). After 4 failed tries in a row, one account alone making 3, they are left for a minute, then
     * twice as long after each test that fails, up to 15. The post routes never go through it.
     */
    private val profiles = CircuitBreaker(
        resetTimeout = PROFILE_RESET,
        openingStrategy = CircuitBreaker.OpeningStrategy.Count(maxFailures = PROFILE_MAX_FAILURES),
        exponentialBackoffFactor = PROFILE_BACKOFF_FACTOR,
        maxResetTimeout = PROFILE_MAX_RESET,
        ignoreException = FailedRead.ignoreException
    )

    /** The last failure [profiles] counted, told while it rejects. */
    @Volatile
    private var profileError: AppError = AppError.Unknown(null)

    /**
     * Up to [TRIES] tries of [url], each under [breaker] when its route has one: a try it rejects ends the read at once.
     * Its tries as they were in
     * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/fxtwitter/FxTwitterSource.kt#read
     */
    private suspend fun read(url: String, kind: RequestLog.Kind, breaker: CircuitBreaker? = null): Read {
        var last: AppError = AppError.Unknown(null)
        var notFound = 0
        repeat(TRIES) { attempt ->
            // Opened by the try before: rejected below, nothing to wait for.
            if (attempt > 0 && breaker?.state() !is CircuitBreaker.State.Open) delay(retryDelayMs)
            try {
                return if (breaker == null) readOnce(url, kind, attempt) else breaker.protectOrThrow { readOnce(url, kind, attempt) }
            } catch (rejected: CircuitBreaker.ExecutionRejected) {
                val remaining = (rejected.state as? CircuitBreaker.State.Open)?.expiresAt?.elapsedNow()?.absoluteValue?.inWholeSeconds
                log.record(
                    kind, url, "skipped, cooling down",
                    detail = remaining?.let { "${it}s left on this route" } ?: "another read is trying this route"
                )
                return Read.Failed(if (attempt > 0) last else profileError)
            } catch (failed: FailedRead) {
                last = failed.error
                if (breaker != null && failed.counted) profileError = last
                if (last is AppError.RateLimited) return Read.Failed(last)
                if (last == AppError.InstanceError(HOST, 404)) notFound++
            }
        }
        return Read.Failed(last, missing = notFound == TRIES)
    }

    /** One try: the body of a 200, else a [FailedRead]. */
    private suspend fun readOnce(url: String, kind: RequestLog.Kind, attempt: Int): Read.Body {
        if (!throttle.acquire(HOST)) throw FailedRead(AppError.RateLimited(HOST, null), counted = false)
        val started = System.currentTimeMillis()
        val (response, text) = try {
            val response = client.get(url) {
                header("User-Agent", "MTGA")
                header("Accept", "application/json")
            }
            response to response.bodyAsText()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            log.record(kind, url, "transport failure", durationMillis = System.currentTimeMillis() - started, detail = "${t::class.java.simpleName}: ${t.message}")
            throw FailedRead.fromThrowable(HOST, t)
        }
        val millis = System.currentTimeMillis() - started
        val status = response.status.value
        if (status == 200) {
            throttle.clear(HOST)
            return Read.Body(text, millis)
        }
        val error = if (status == 404) AppError.InstanceError(HOST, 404) else ErrorMapper.fromResponse(HOST, response, text) ?: AppError.InstanceError(HOST, status)
        if (status == 429) throttle.penalise(HOST, response.headers["Retry-After"]?.toLongOrNull())
        log.record(kind, url, if (attempt < TRIES - 1) "http $status, trying again" else "http $status", httpStatus = status, bodyBytes = text.length, durationMillis = millis)
        throw FailedRead(error)
    }

    companion object {
        const val HOST = "api.fxtwitter.com"
        private const val TRIES = 3
        private const val RETRY_DELAY_MS = 1_500L
        private const val PARSER_VERSION = 1

        /** Failed tries in a row let by, the next one opens [profiles]. */
        private const val PROFILE_MAX_FAILURES = 3
        private val PROFILE_RESET = 1.minutes
        private const val PROFILE_BACKOFF_FACTOR = 2.0
        private val PROFILE_MAX_RESET = 15.minutes
    }
}
