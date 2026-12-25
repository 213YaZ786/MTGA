package com.mtga.app.data.accounts

import com.mtga.app.core.model.FollowedAccount
import com.mtga.app.core.model.LinkCard
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.QuotedPost
import com.mtga.app.core.model.VerifiedType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A liked post as Fritter's saved tweet: its id, its author and, in "content", X's own tweet as a JSON text. Reads the
 * words, the author, the date and the pictures of one; writes the same without the pictures, which Fritter reads
 * again from X.
 *
 * https://raw.githubusercontent.com/jonjomckay/fritter/master/lib/database/entities.dart#SavedTweet
 * https://raw.githubusercontent.com/robertodoering/twitter_api/master/lib/api/tweets/data/tweet.g.dart
 * https://raw.githubusercontent.com/robertodoering/twitter_api/master/lib/api/users/data/user.g.dart
 */
internal object SavedTweet {

    private const val MAX_TEXT = 100_000
    private const val MAX_NAME = 200
    private const val MAX_LINKS = 50
    private const val MAX_MEDIA = 20
    private const val MAX_SIDE = 100_000
    private const val TOMORROW = 86_400_000L

    private val json = Json { ignoreUnknownKeys = true }
    private val ID = Regex("[0-9]{1,20}")

    fun toMap(post: Post): JsonObject = buildJsonObject {
        put("id", post.id)
        put("user_id", post.authorHandle)
        put("content", toJson(post).toString())
    }

    private fun toJson(post: Post): JsonObject = buildJsonObject {
        put("created_at", Instant.ofEpochMilli(post.publishedAtMillis).toString())
        put("id_str", post.id)
        put("full_text", post.text)
        put(
            "display_text_range",
            buildJsonArray {
                add(0)
                add(post.text.codePointCount(0, post.text.length))
            }
        )
        put(
            "user",
            buildJsonObject {
                put("id_str", post.authorHandle)
                put("name", post.authorName)
                put("screen_name", post.authorHandle)
                put("verified", post.verified != VerifiedType.NONE)
                put("profile_image_url_https", post.avatarUrl)
            }
        )
    }

    /** The post a saved tweet holds, null when it has no words, author or date to show. */
    fun fromMap(map: JsonObject): Post? {
        val content = json.parseToJsonElement(map.string("content") ?: return null).jsonObject
        val user = content["user"] as? JsonObject ?: return null
        val screenName = user.string("screen_name") ?: return null
        val idStr = content.string("id_str") ?: map.string("id") ?: return null
        val fullText = content.string("full_text") ?: content.string("text") ?: return null
        val media = ((content["extended_entities"] as? JsonObject)?.get("media") as? JsonArray).orEmpty()
        return Post(
            id = idStr,
            authorHandle = screenName,
            authorName = user.string("name") ?: screenName,
            avatarUrl = user.string("profile_image_url_https"),
            text = displayText(fullText, content["display_text_range"] as? JsonArray),
            publishedAtMillis = convertTwitterDateTime(content.string("created_at")) ?: return null,
            permalink = "",
            verified = if (user.flag("verified") == true) VerifiedType.BLUE else VerifiedType.NONE,
            isProtected = user.flag("protected") == true,
            media = media.mapNotNull { item ->
                val still = (item as? JsonObject)?.takeIf { it.string("type") == "photo" }?.string("media_url_https")
                still?.let { MediaItem(it, "$it?name=orig", MediaType.PHOTO, altText = item.string("ext_alt_text")) }
            },
            sensitive = content.flag("possibly_sensitive")
        )
    }

    /** The part of the text X shows: without the link to its own pictures. Counted in code points, as X counts. */
    private fun displayText(fullText: String, displayTextRange: JsonArray?): String {
        val (start, end) = displayTextRange?.map { (it as? JsonPrimitive)?.intOrNull ?: return fullText }
            ?.takeIf { it.size == 2 } ?: return fullText
        val length = fullText.codePointCount(0, fullText.length)
        if (start !in 0..end || end > length) return fullText
        return fullText.substring(fullText.offsetByCodePoints(0, start), fullText.offsetByCodePoints(0, end))
    }

    /**
     * The date X writes ("Fri Sep 11 10:12:00 +0000 2026") or Fritter's own ISO 8601, null when it is neither. X's is
     * always in UTC, and so is one without a zone.
     * https://raw.githubusercontent.com/robertodoering/twitter_api/master/lib/src/utils/date_utils.dart
     */
    fun convertTwitterDateTime(twitterDateString: String?): Long? {
        if (twitterDateString == null) return null
        return runCatching { Instant.parse(twitterDateString) }
            .recoverCatching { LocalDateTime.parse(twitterDateString).toInstant(ZoneOffset.UTC) }
            .recoverCatching {
                val dateFormat = DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss yyyy", Locale.US)
                LocalDateTime.parse(formatTwitterDateString(twitterDateString), dateFormat).toInstant(ZoneOffset.UTC)
            }
            .getOrNull()?.toEpochMilli()
    }

    /** Removes the timezone, always 0, so no information is lost. */
    private fun formatTwitterDateString(twitterDateString: String): String =
        twitterDateString.split(' ').filterNot { part -> part.startsWith("+") }.joinToString(" ")

    /**
     * A post from a file, null when it cannot be one of X's or is marked sensitive (such a post reaches no list).
     * Its link is made again from its author and its id, every picture and film comes by https, every text has an end:
     * nothing the file says can open a file of the phone or a site in X's place.
     * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/core/model/Post.kt#Post
     * not ported: mergedWith, fullerThan, fullerText, looksCut, parseVerifiedType, quotedId (in
     * app/src/main/java/com/mtga/app/core/model/Post.kt#Post)
     */
    fun checked(post: Post): Post? {
        val authorHandle = FollowedAccount.normalise(post.authorHandle) ?: return null
        if (!ID.matches(post.id) || post.sensitive == true || post.publishedAtMillis !in 0..System.currentTimeMillis() + TOMORROW) return null
        return post.copy(
            authorHandle = authorHandle,
            authorName = post.authorName.take(MAX_NAME).ifBlank { authorHandle },
            avatarUrl = post.avatarUrl?.takeIf(::isHttps),
            text = post.text.take(MAX_TEXT),
            links = webLinks(post.links),
            permalink = "https://x.com/$authorHandle/status/${post.id}",
            relatedHandle = post.relatedHandle?.let(FollowedAccount::normalise),
            media = checked(post.media),
            quoted = post.quoted?.let(::checked),
            card = post.card?.let(::checked),
            poll = post.poll?.let { poll ->
                poll.copy(options = poll.options.take(MAX_MEDIA).map { it.copy(label = it.label.take(MAX_NAME), percent = it.percent.coerceIn(0, 100)) })
            },
            note = post.note?.let { it.copy(text = it.text.take(MAX_TEXT), links = webLinks(it.links)) }
        )
    }

    private fun checked(quoted: QuotedPost): QuotedPost? {
        if (quoted.unavailable == null && FollowedAccount.normalise(quoted.handle) == null) return null
        val handle = FollowedAccount.normalise(quoted.handle).orEmpty()
        val quotedId = quoted.quotedId?.takeIf { ID.matches(it) && handle.isNotEmpty() }
        return quoted.copy(
            handle = handle,
            name = quoted.name.take(MAX_NAME),
            text = quoted.text.take(MAX_TEXT),
            permalink = quotedId?.let { "https://x.com/$handle/status/$it" }.orEmpty(),
            note = quoted.note?.let { it.copy(text = it.text.take(MAX_TEXT), links = webLinks(it.links)) },
            media = checked(quoted.media)
        )
    }

    private fun checked(card: LinkCard): LinkCard = card.copy(
        title = card.title.take(MAX_NAME),
        description = card.description?.take(MAX_TEXT),
        destination = card.destination?.take(MAX_NAME),
        imageUrl = card.imageUrl?.takeIf(::isHttps),
        url = card.url?.takeIf(::isWeb)
    )

    private fun checked(media: List<MediaItem>): List<MediaItem> =
        media.filter { isHttps(it.previewUrl) && isHttps(it.downloadUrl) }.take(MAX_MEDIA).map { item ->
            // A picture is drawn at its ratio: a side of zero or below is no size.
            val sized = item.width in 1..MAX_SIDE && item.height in 1..MAX_SIDE
            item.copy(
                durationLabel = item.durationLabel?.take(MAX_MEDIA),
                width = item.width.takeIf { sized },
                height = item.height.takeIf { sized },
                altText = item.altText?.take(MAX_TEXT)
            )
        }

    private fun webLinks(links: List<String>): List<String> = links.filter(::isWeb).take(MAX_LINKS)

    private fun isHttps(url: String) = url.startsWith("https://")

    private fun isWeb(url: String) = isHttps(url) || url.startsWith("http://")

    private operator fun IntRange.contains(side: Int?): Boolean = side != null && side >= first && side <= last

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
}
