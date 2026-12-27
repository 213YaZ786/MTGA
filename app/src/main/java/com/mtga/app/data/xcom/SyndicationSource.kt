package com.mtga.app.data.xcom

import com.mtga.app.core.common.AppError
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import com.mtga.app.core.model.PostStats
import com.mtga.app.core.model.QuotedPost
import com.mtga.app.core.network.CircuitBreaker
import com.mtga.app.core.network.FailedRead
import com.mtga.app.core.network.HostThrottle
import com.mtga.app.core.text.Entities
import com.mtga.app.data.fxtwitter.FxTwitterSource
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes

/**
 * Reads one post from X's own embed CDN.
 *
 * This is the endpoint behind Twitter's embed widget, so it is public,
 * unauthenticated, and returns a complete copy of a post including media
 * variants. Nothing here is scraped: the response is structured JSON that X
 * publishes deliberately for third party sites.
 *
 * Known limits: age restricted posts answer 404, and there is no timeline
 * equivalent, one post per call. When it refuses, the post comes from
 * FxTwitter, see [read].
 */
class SyndicationSource(
    private val client: HttpClient,
    private val throttle: HostThrottle,
    private val fx: FxTwitterSource? = null,
    /**
     * Whether FxTwitter is on in Sources, read at each call as
     * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/cache/FeedCache.kt#retentionDays
     */
    private val useFxTwitter: () -> Boolean = { false }
) {

    /**
     * [throttled] false skips the host spacing, for the archive's batches:
     * this is a CDN made for pages that embed many posts at once, and the
     * caller bounds how many run together.
     */
    suspend fun fetchPost(id: String, throttled: Boolean = true, completeLongText: Boolean = false): Post? =
        (read(id, throttled, completeLongText) as? Read.Found)?.post

    /** What reading a post by its id gave: the post, a post X no longer serves, or a failure worth retrying. */
    sealed interface Read {
        class Found(val post: Post) : Read
        /** Deleted, withheld, age restricted: this endpoint will not give it, now or later. */
        data object Gone : Read
        /**
         * The embed did not answer and FxTwitter gave a 404 on every try (FxTwitterSource.Status.Gone). Its 404s come in
         * bursts: not to be asked again soon, never kept as [Gone].
         * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/fxtwitter/FxTwitterSource.kt#Gone
         */
        data object Missing : Read
        data object Failed : Read
    }

    /**
     * The embed answers 403 to every post since late December 2026: refused 3 times in a row, it is left for a minute,
     * then twice as long after each test that fails, up to 15. A post, a tombstone and a 404 are answers.
     */
    private val embed = CircuitBreaker(
        resetTimeout = EMBED_RESET,
        openingStrategy = CircuitBreaker.OpeningStrategy.Count(maxFailures = EMBED_MAX_FAILURES),
        exponentialBackoffFactor = EMBED_BACKOFF_FACTOR,
        maxResetTimeout = EMBED_MAX_RESET,
        ignoreException = FailedRead.ignoreException
    )

    /**
     * As [fetchPost], telling a post that is gone from a read that failed. A post the embed refuses, or does not answer
     * for, is read from FxTwitter while that source is on.
     */
    suspend fun read(id: String, throttled: Boolean = true, completeLongText: Boolean = false): Read = withContext(Dispatchers.IO) {
        try {
            embed.protectOrThrow { readEmbed(id, throttled, completeLongText) }
        } catch (rejected: CircuitBreaker.ExecutionRejected) {
            readFxTwitter(id)
        } catch (failed: FailedRead) {
            readFxTwitter(id)
        }
    }

    /**
     * The embed's own answer about the post, else a [FailedRead]. Its body as it was in
     * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/xcom/SyndicationSource.kt#read
     */
    private suspend fun readEmbed(id: String, throttled: Boolean, completeLongText: Boolean): Read {
        if (throttled && !throttle.acquire(HOST)) throw FailedRead(AppError.RateLimited(HOST, null), counted = false)

        val url = "https://$HOST/tweet-result?id=$id&token=${tokenFor(id)}&lang=en"
        val (status, body) = try {
            val response = client.get(url) {
                header("User-Agent", BROWSER_USER_AGENT)
                header("Accept", "application/json")
            }
            response.status.value to response.bodyAsText()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            throw FailedRead.fromThrowable(HOST, t)
        }
        if (status == 404) return Read.Gone
        if (status !in 200..299) throw FailedRead(AppError.ClientRefused(HOST, status))

        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: throw FailedRead(AppError.ParseFailure(HOST, PARSER_VERSION, null))
        // A deleted or withheld post answers 200 with a tombstone in its place.
        if ((root["__typename"] as? JsonPrimitive)?.content == "TweetTombstone") return Read.Gone

        val post = toPost(root) ?: throw FailedRead(AppError.ParseFailure(HOST, PARSER_VERSION, null))
        // A long post comes cut at 280 characters: this endpoint names its
        // whole text (note_tweet) without giving it.
        if (completeLongText && isCut(root)) {
            longText(post.authorHandle, id)?.takeIf { it.length > post.text.length }?.let { return Read.Found(post.copy(text = it, textCut = false)) }
        }
        return Read.Found(post)
    }

    /**
     * The same post from FxTwitter, which carries its whole text and possibly_sensitive:
     * https://raw.githubusercontent.com/FxEmbed/FxEmbed/main/packages/atmosphere/src/types/api-status.ts#APIStatus
     */
    private suspend fun readFxTwitter(id: String): Read {
        if (fx == null || !useFxTwitter()) return Read.Failed
        return when (val status = fx.post(id)) {
            is FxTwitterSource.Status.Found -> Read.Found(status.post)
            FxTwitterSource.Status.Gone -> Read.Missing
            FxTwitterSource.Status.Failed -> Read.Failed
        }
    }

    /**
     * True when the post has a note_tweet (a long post) but no text of it.
     * Marker from FxEmbed (MIT), where a long post is the one whose note_tweet
     * result exists: https://github.com/FxEmbed/FxEmbed/blob/main/packages/atmosphere/src/providers/twitter/processor.ts
     */
    internal fun isCut(obj: JsonObject): Boolean {
        val note = obj["note_tweet"] as? JsonObject ?: return false
        return note["text"] == null && note["note_tweet_results"] == null
    }

    /**
     * The whole text of a long post, from FxTwitter's public API (the service
     * behind post previews in chat apps), which reads it from X. Used only
     * for posts X's embed gives cut, and only with the archives allowed.
     */
    suspend fun longText(handle: String, id: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val response = client.get("https://$FX_HOST/$handle/status/$id") {
                header("User-Agent", "MTGA")
                header("Accept", "application/json")
            }
            if (response.status.value != 200) return@runCatching null
            val tweet = (json.parseToJsonElement(response.bodyAsText()) as? JsonObject)?.get("tweet") as? JsonObject
            tweet?.get("text")?.string()?.let(Entities::unescape)?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    internal fun toPost(obj: JsonObject): Post? {
        val id = obj["id_str"]?.string() ?: return null
        val user = obj["user"] as? JsonObject
        val handle = user?.get("screen_name")?.string() ?: return null

        return Post(
            id = id,
            authorHandle = handle,
            authorName = user["name"]?.string() ?: handle,
            avatarUrl = user["profile_image_url_https"]?.string(),
            text = fullText(obj),
            textCut = isCut(obj),
            publishedAtMillis = snowflakeToMillis(id),
            permalink = "https://x.com/$handle/status/$id",
            kind = if (obj["quoted_tweet"] is JsonObject) PostKind.QUOTE else PostKind.ORIGINAL,
            // react-tweet's Tweet: possibly_sensitive?: boolean, on the tweet. Absent reads as no mark.
            // https://github.com/vercel/react-tweet/blob/main/packages/react-tweet/src/api/types/tweet.ts#Tweet
            sensitive = (obj["possibly_sensitive"] as? JsonPrimitive)?.booleanOrNull,
            media = readMedia(obj["mediaDetails"]),
            quoted = (obj["quoted_tweet"] as? JsonObject)?.let { quote ->
                val quoteUser = quote["user"] as? JsonObject
                val quoteHandle = quoteUser?.get("screen_name")?.string().orEmpty()
                QuotedPost(
                    handle = quoteHandle,
                    name = quoteUser?.get("name")?.string().orEmpty(),
                    text = fullText(quote),
                    permalink = "https://x.com/$quoteHandle/status/" +
                        quote["id_str"]?.string().orEmpty(),
                    textCut = isCut(quote),
                    media = readMedia(quote["mediaDetails"])
                )
            },
            stats = PostStats(
                replies = obj["conversation_count"]?.int(),
                likes = obj["favorite_count"]?.int()
            )
        )
    }

    /**
     * X keeps only the first 280 characters of a long post in "text" and ends
     * it with the t.co link of the post's own media, which is why a post could
     * stop mid sentence. The whole text of a long post lives under note_tweet.
     * The exact shape of that field on this endpoint could not be checked from
     * the sandbox, so both spellings seen on x.com are tried and the short text
     * stays the fallback.
     */
    private fun fullText(obj: JsonObject): String {
        val note = obj["note_tweet"] as? JsonObject
        val noteText = note?.get("text")?.string()
            ?: ((note?.get("note_tweet_results") as? JsonObject)?.get("result") as? JsonObject)
                ?.get("text")?.string()
        return Entities.unescape(trimTrailingLink(noteText ?: obj["text"]?.string().orEmpty(), obj))
    }

    /**
     * Drops the t.co link X appends for the post's own media or quote, which
     * points back at the post and is already shown as media. A link the author
     * typed is listed in entities.urls and is kept.
     */
    private fun trimTrailingLink(text: String, obj: JsonObject): String {
        val trimmed = text.trimEnd()
        val at = trimmed.lastIndexOf("https://t.co/")
        if (at < 0) return trimmed
        val tail = trimmed.substring(at)
        if (tail.any(Char::isWhitespace)) return trimmed
        val typed = ((obj["entities"] as? JsonObject)?.get("urls") as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.get("url")?.string() }
            .orEmpty()
        if (tail in typed) return trimmed
        return trimmed.substring(0, at).trimEnd()
    }

    /**
     * Picks the highest bitrate mp4 for each video, which is the whole reason
     * to come here rather than take whatever a front end re-serves.
     */
    private fun readMedia(element: JsonElement?): List<MediaItem> {
        val details = element as? JsonArray ?: return emptyList()
        return details.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val still = obj["media_url_https"]?.string() ?: return@mapNotNull null
            // The answer carries original_info {width, height} for every media (checked on a
            // NASA post of 2026-11-06), and for a video video_info.aspect_ratio [w, h] as well.
            val original = obj["original_info"] as? JsonObject
            val ratio = (obj["video_info"] as? JsonObject)?.get("aspect_ratio") as? JsonArray
            val width = original?.get("width")?.int() ?: ratio?.getOrNull(0)?.int()
            val height = original?.get("height")?.int() ?: ratio?.getOrNull(1)?.int()
            when (obj["type"]?.string()) {
                "photo" -> MediaItem(still, "$still?name=orig", MediaType.PHOTO, width = width, height = height)
                "video", "animated_gif" -> {
                    val best = (obj["video_info"] as? JsonObject)
                        ?.let { it["variants"] as? JsonArray }
                        ?.mapNotNull { it as? JsonObject }
                        ?.filter { it["content_type"]?.string() == "video/mp4" }
                        ?.maxByOrNull { it["bitrate"]?.int() ?: 0 }
                        ?.get("url")?.string()
                    MediaItem(
                        previewUrl = still,
                        downloadUrl = best ?: still,
                        type = if (obj["type"]?.string() == "animated_gif") {
                            MediaType.GIF
                        } else {
                            MediaType.VIDEO
                        },
                        width = width,
                        height = height
                    )
                }
                else -> null
            }
        }
    }

    private fun JsonElement.string(): String? =
        (this as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }

    private fun JsonElement.int(): Int? = (this as? JsonPrimitive)?.content?.toIntOrNull()

    companion object {
        const val HOST = "cdn.syndication.twimg.com"
        private const val FX_HOST = "api.fxtwitter.com"
        private const val PARSER_VERSION = 1

        /** Refusals in a row let by, the next one opens [embed]. */
        private const val EMBED_MAX_FAILURES = 2
        private val EMBED_RESET = 1.minutes
        private const val EMBED_BACKOFF_FACTOR = 2.0
        private val EMBED_MAX_RESET = 15.minutes

        fun snowflakeToMillis(id: String): Long {
            val numeric = id.toLongOrNull() ?: return 0L
            return (numeric shr 22) + 1_288_834_974_657L
        }

        /**
         * The widget derives this from the id. Any stable value is accepted, so
         * this is deterministic rather than random, which keeps requests
         * cacheable instead of looking like a new client every time.
         */
        private fun tokenFor(id: String): String {
            val numeric = id.toLongOrNull() ?: return "mtga"
            return java.lang.Long.toString(numeric % 1_000_000_007L, 36)
        }

        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Mobile Safari/537.36"
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
}
