package com.mtga.app.core.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

/**
 * One post, normalised.
 *
 * Every source produces this exact type, which is what lets a source be swapped
 * without the UI knowing. Fields a given source cannot supply stay null rather
 * than being faked, so the UI can hide what it does not have instead of showing
 * a plausible lie.
 */
@Serializable
data class Post(
    val id: String,
    val authorHandle: String,
    val authorName: String,
    val avatarUrl: String? = null,
    val text: String,
    val links: List<String> = emptyList(),
    val publishedAtMillis: Long,
    val permalink: String,
    val kind: PostKind = PostKind.ORIGINAL,
    val relatedHandle: String? = null,
    val isPinned: Boolean = false,
    val media: List<MediaItem> = emptyList(),
    val quoted: QuotedPost? = null,
    val card: LinkCard? = null,
    val poll: Poll? = null,
    val note: CommunityNote? = null,
    val stats: PostStats? = null,
    /**
     * True when [text] is only the cut head of a long post: X's page or embed
     * said the post is a note tweet (a long one) but did not give its text,
     * so only the first 280 characters came. A source that carries the whole
     * text never sets it, and a fuller text clears it, see [mergedWith].
     * Taken from FxEmbed (MIT), where a long post is the one whose
     * note_tweet.note_tweet_results.result exists and its full text is that
     * result's text: https://github.com/FxEmbed/FxEmbed/blob/main/packages/atmosphere/src/providers/twitter/processor.ts
     * Defaults to false so files stored before the field existed still load.
     */
    val textCut: Boolean = false,
    /**
     * True once the whole text was asked for and answered, so the post is not
     * asked again at every start. Feeder's per item flag, set once its full
     * text fetch ran and false by default:
     * https://github.com/spacecowboy/Feeder/blob/master/app/src/main/java/com/nononsenseapps/feeder/db/room/FeedItem.kt#L117
     * MTGA stores JSON files, not Room rows. Files written up to 2.15.17 name
     * the field `textChecked`: @JsonNames makes the decoder read that old key
     * too, so posts marked before the rename stay marked. The file is written
     * with the new key. A fuller text from another source resets it, see
     * [mergedWith]. Files stored before the field existed load as false.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @JsonNames("textChecked")
    val fullTextDownloaded: Boolean = false,
    /**
     * The author's verified mark, drawn after the name as Nitter's verifiedIcon does. Nitter's
     * VerifiedType, none by default so files stored before the field existed still load.
     * https://github.com/zedeus/nitter/blob/master/src/views/renderutils.nim#verifiedIcon
     */
    val verified: VerifiedType = VerifiedType.NONE,
    /** The author's account is protected: Nitter's lock after the name (linkUser). False by default. */
    val isProtected: Boolean = false,
    /**
     * The post was edited: Nitter's "Last edited" next to the time (renderTweet), FxTwitter's
     * edited_at. Shown as ", edited" after the time. False by default so stored files still load.
     * https://github.com/zedeus/nitter/blob/master/src/views/tweet.nim#renderTweet
     */
    val edited: Boolean = false,
    /**
     * X's possibly_sensitive mark: true, false, or null when the source gave none (Nitter, RSS, twstalker, an old
     * FxTwitter post without the key, a file stored before the field existed). FxEmbed's APIStatus carries it from
     * X's legacy.possibly_sensitive, react-tweet's Tweet from the embed's answer:
     * https://github.com/FxEmbed/FxEmbed/blob/main/packages/atmosphere/src/types/api-status.ts#APIStatus
     * A post marked true never reaches a list (FeedRepository.leaveOutSensitive); a post with media and no mark keeps
     * its media unrequested until the mark is read (SensitiveChecks). Null by default so stored caches still read.
     */
    val sensitive: Boolean? = null
) {
    /**
     * The same post seen again, possibly from a richer source. x.com gives the
     * head of a feed first, without cards or polls, and Nitter brings them a
     * moment later for the same id. The stored post keeps its identity and
     * takes whatever [fresh] knows that it does not, plus the newer counts,
     * since votes and likes move.
     *
     * Text is the fuller of the two. x.com's syndication endpoint cuts long
     * posts off mid sentence, and Nitter returns the whole thing for the same
     * id, so keeping the stored text unconditionally froze the truncated
     * version in the cache for good. A cut text is a prefix of the full one,
     * so length is the honest test and no source can shorten what is stored.
     */
    fun mergedWith(fresh: Post): Post {
        if (fresh.id != id) return this
        val fuller = fresh.text.fullerThan(text)
        val merged = copy(
            avatarUrl = avatarUrl ?: fresh.avatarUrl,
            text = fullerText(text, fresh.text),
            // A fuller text brings its own verdict. At equal length the post
            // stays cut only if both copies say so: one whole copy settles it.
            textCut = if (fuller) fresh.textCut else textCut && fresh.textCut,
            // The answer was about this text: a fuller one is a new question,
            // the same text seen again is not.
            fullTextDownloaded = if (fuller) fresh.fullTextDownloaded else fullTextDownloaded || fresh.fullTextDownloaded,
            links = if (fresh.text.fullerThan(text)) fresh.links.ifEmpty { links } else links,
            // A source that gives the pictures' sizes (FxTwitter, x.com) lends them to the
            // stored copy of the same media that has none (Nitter, RSS).
            media = media.ifEmpty { fresh.media }.let { stored ->
                if (stored.size != fresh.media.size) stored else stored.zip(fresh.media) { old, new ->
                    val sized = if (old.width == null && old.height == null) old.copy(width = new.width, height = new.height) else old
                    // The same goes for the description a picture was given.
                    if (sized.altText == null) sized.copy(altText = new.altText) else sized
                }
            },
            // A source that knows the author's marks lends them to the stored copy that has none.
            verified = if (verified != VerifiedType.NONE) verified else fresh.verified,
            isProtected = isProtected || fresh.isProtected,
            edited = edited || fresh.edited,
            // Frontr's rule (sensitive || fresh.sensitive) with X's third state: a known mark wins over none, and true
            // over false, so no source clears what another one marked.
            sensitive = if (sensitive == true || fresh.sensitive == true) true else sensitive ?: fresh.sensitive,
            quoted = quoted?.let { q -> q.mergedWith(fresh.quoted) } ?: fresh.quoted,
            card = fresh.card ?: card,
            poll = fresh.poll ?: poll,
            note = fresh.note ?: note,
            stats = stats?.let { old -> fresh.stats?.let(old::mergedWith) ?: old } ?: fresh.stats
        )
        return if (merged == this) this else merged
    }
}

/**
 * True when this text carries more of the post than [other]. A source that cuts
 * a long post off produces a prefix of the whole text, so length is the test.
 */
internal fun String.fullerThan(other: String): Boolean = trim().length > other.trim().length

/** The more complete of the two, [stored] winning a tie so identity is stable. */
internal fun fullerText(stored: String, fresh: String): String =
    if (fresh.fullerThan(stored)) fresh else stored

// Source: FxEmbed (MIT), the note tweet test of
// https://github.com/FxEmbed/FxEmbed/blob/main/packages/atmosphere/src/providers/twitter/processor.ts
// (lines 517 to 534). Its is_note_tweet is the marker; the window below is
// MTGA's own earlier guess, kept for posts stored without a marker.
/**
 * Whether a text may be the cut head of a long post. [marked] is the source's
 * own word (see [Post.textCut]). Posts stored before that marker existed have
 * none, so the old guess stays as a fallback: X cuts at 280 characters, and
 * a text of 240 to 290 counted in code points (an emoji is one, as X counts
 * it), without a trailing t.co link that X adds to the cut text, may be one.
 */
internal fun looksCut(text: String, marked: Boolean): Boolean {
    if (marked) return true
    val body = text.trimEnd().replace(TRAILING_TCO, "")
    return body.codePointCount(0, body.length) in CUT_WINDOW
}

private val TRAILING_TCO = Regex("\\s*https://t\\.co/\\w+$")
private val CUT_WINDOW = 240..290

@Serializable
enum class PostKind { ORIGINAL, REPOST, REPLY, QUOTE }

/** Nitter's VerifiedType: the three kinds of verified mark, which differ by colour only. */
@Serializable
enum class VerifiedType { NONE, BLUE, BUSINESS, GOVERNMENT }

// AGPL-3.0, ported from Nitter, parseVerifiedType: the type named by a source's string, or the
// current one when the string is none of them (parseEnum raising ValueError).
// https://github.com/zedeus/nitter/blob/master/src/parser.nim#parseVerifiedType
internal fun parseVerifiedType(s: String, current: VerifiedType): VerifiedType =
    try {
        VerifiedType.valueOf(s.uppercase())
    } catch (e: IllegalArgumentException) {
        current
    }

@Serializable
enum class MediaType { PHOTO, VIDEO, GIF }

/**
 * [previewUrl] is what gets shown, [downloadUrl] is the full resolution
 * original. Nitter serves both, and conflating them means either a blurry
 * gallery or a very slow timeline.
 */
@Serializable
data class MediaItem(
    val previewUrl: String,
    val downloadUrl: String,
    val type: MediaType,
    val durationLabel: String? = null,
    /**
     * The picture's own size in pixels where the source gives it (FxTwitter's width and
     * height, x.com's original_info), null otherwise (Nitter, RSS). PostCard draws the
     * media at this ratio, as Squawker's TweetMedia does from sizes.large.w and h.
     * Null by default so stored caches still read.
     */
    val width: Int? = null,
    val height: Int? = null,
    /**
     * The description the author wrote for the picture: Nitter's img alt, FxTwitter's
     * altText, x.com's ext_alt_text. Given to TalkBack as the picture's contentDescription,
     * never drawn. Null by default so stored caches still read.
     * https://github.com/zedeus/nitter/blob/master/src/views/tweet.nim#renderPhotoAttachment
     */
    val altText: String? = null
)

@Serializable
data class QuotedPost(
    val handle: String,
    val name: String,
    val text: String,
    val permalink: String,
    val note: CommunityNote? = null,
    /** As [Post.textCut], for the quoted post's own text. */
    val textCut: Boolean = false,
    /** As [Post.fullTextDownloaded], for the quoted post's own text, with the same old key. */
    @OptIn(ExperimentalSerializationApi::class)
    @JsonNames("textChecked")
    val fullTextDownloaded: Boolean = false,
    /** The photos and videos of the quoted post, drawn under its text as Nitter's renderQuoteMedia does. */
    val media: List<MediaItem> = emptyList(),
    /**
     * The tombstone's text when the quoted post is gone (deleted, withheld, protected):
     * Nitter's renderQuote "unavailable-quote", Squawker's TweetWithCard.tombstone. Null
     * for a quote that can be read. The other fields are then blank.
     */
    val unavailable: String? = null,
    /** As [Post.sensitive], the quoted post's own mark. True draws "Hidden post" in the quote's place. */
    val sensitive: Boolean? = null
) {
    /**
     * Same rule as the post itself: the fuller text wins, and a note is kept. A quote that
     * could be read is never replaced by a tombstone, a tombstone gives way to a real quote.
     * The mark merges as the post's does, whichever copy is kept.
     */
    fun mergedWith(fresh: QuotedPost?): QuotedPost {
        if (fresh == null) return this
        val mark = if (sensitive == true || fresh.sensitive == true) true else sensitive ?: fresh.sensitive
        if (fresh.unavailable != null && unavailable == null) return if (mark == sensitive) this else copy(sensitive = mark)
        if (unavailable != null && fresh.unavailable == null) return if (mark == fresh.sensitive) fresh else fresh.copy(sensitive = mark)
        return copy(
            sensitive = mark,
            media = media.ifEmpty { fresh.media },
            text = fullerText(text, fresh.text),
            note = fresh.note ?: note,
            textCut = if (fresh.text.fullerThan(text)) fresh.textCut else textCut && fresh.textCut,
            fullTextDownloaded = if (fresh.text.fullerThan(text)) fresh.fullTextDownloaded else fullTextDownloaded || fresh.fullTextDownloaded
        )
    }

    /** The post this one quotes, read from its permalink (status/<id>), or null. */
    val quotedId: String?
        get() = permalink.substringAfterLast("/status/", "").takeWhile(Char::isDigit).ifEmpty { null }
}

/**
 * Context written by X's community notes, as the source shows it under a post.
 * [links] are the sources the note cites, in order of appearance.
 */
@Serializable
data class CommunityNote(
    val text: String,
    val links: List<String> = emptyList()
)

/**
 * [large] mirrors Nitter's own split: summary, app and player cards are small,
 * with a thumbnail beside the text, the others put a wide picture on top.
 * [isArticle] marks an X article preview, which Nitter draws with a badge.
 */
@Serializable
data class LinkCard(
    val title: String,
    val description: String?,
    val destination: String?,
    val imageUrl: String?,
    val url: String?,
    val large: Boolean = true,
    val isArticle: Boolean = false
)

/**
 * A poll as the server last showed it. Percentages come rounded from the
 * source, so they may not add up to exactly 100. [status] is the source's own
 * wording, for example "Final results" or "2 days left".
 */
@Serializable
data class Poll(
    val options: List<PollOption>,
    val votes: Long? = null,
    val status: String? = null
)

@Serializable
data class PollOption(
    val label: String,
    val percent: Int,
    val leader: Boolean = false
)

@Serializable
data class PostStats(
    val replies: Int? = null,
    val reposts: Int? = null,
    val likes: Int? = null,
    val views: Int? = null
) {
    /** Newer counts win, a count the fresh source does not carry is kept. */
    fun mergedWith(fresh: PostStats) = PostStats(
        replies = fresh.replies ?: replies,
        reposts = fresh.reposts ?: reposts,
        likes = fresh.likes ?: likes,
        views = fresh.views ?: views
    )
}

/** A single account's feed as fetched from one instance. */
@Serializable
data class Feed(
    val handle: String,
    val displayName: String,
    val posts: List<Post>,
    val fetchedFromHost: String,
    val fetchedAtMillis: Long,
    val avatarUrl: String? = null,
    val bio: String? = null,
    val nextCursor: String? = null,
    /**
     * Where a refresh left a hole: the FxTwitter cursor below a first page
     * that did not reach the posts stored before it. The gap filling reads
     * from there down to them, see FeedRepository.fillGaps.
     */
    val gapCursor: String? = null,
    /**
     * True when this feed's source marks pinned posts, which only a Nitter
     * profile page does. x.com's embed endpoint and RSS never
     * mention pins, so their word on [Post.isPinned] carries no weight and
     * must not overwrite what a Nitter page said.
     */
    val pinAware: Boolean = false,
    /**
     * True when this feed's first page held x.com's TimelinePinEntry: the pinned
     * post of [posts] is then THE pinned post, and a stored pin that is not it
     * is stale. A page without that entry leaves this false and says nothing
     * about pins. Distinct from [pinAware], whose absence of a pin also
     * counts. See FeedCache.append.
     */
    val pinNamed: Boolean = false,
    /** Profile card details. Only Nitter pages carry them, other sources leave them null. */
    val bannerUrl: String? = null,
    val location: String? = null,
    val website: String? = null,
    /** As Nitter words it, for example "Joined March 2007". */
    val joined: String? = null,
    val stats: ProfileStats? = null,
    /** The name's mark when the source states it for the account itself (FxTwitter's user block). */
    val verified: VerifiedType? = null,
    /**
     * Ids of posts this read found marked sensitive and left out (FeedRepository): FeedCache.append drops a copy
     * stored before the mark was read. Never written to disk.
     */
    @kotlinx.serialization.Transient
    val leftOut: Set<String> = emptySet()
)

/** The numbers on a profile card. Any may be missing. */
@Serializable
data class ProfileStats(
    val posts: Long? = null,
    val following: Long? = null,
    val followers: Long? = null,
    val likes: Long? = null
)

/**
 * A post with its surroundings, as read from its own page. Not cached: replies
 * change constantly and are only worth reading fresh.
 *
 * [ancestors] are the posts it answers, oldest first. [continuation] is the
 * author's own thread under it. [replies] are grouped in the small chains the
 * server shows, a reply followed by the answers to it.
 */
data class Conversation(
    val ancestors: List<Post>,
    val main: Post?,
    val continuation: List<Post>,
    val replies: List<List<Post>>,
    val host: String,
    /** X marks the post sensitive: FeedRepository empties the conversation and the page says so alone. */
    val sensitive: Boolean = false,
    /** The bottom cursor: the next page of replies, null when the source gives none (Nitter) or the last page is read. */
    val cursor: String? = null
)

// The two orders the replies can be asked in, FxEmbed's ranking_mode with its default first.
// https://raw.githubusercontent.com/FxEmbed/FxEmbed/main/src/realms/api/routes.ts#conversationV2Route
enum class RankingMode(val query: String) { LIKES("likes"), RECENCY("recency") }
