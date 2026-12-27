package com.mtga.app.data.cache

import com.mtga.app.core.common.writeTextAtomically
import android.content.Context
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.core.model.ArchiveCursor
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.FxCursor
import com.mtga.app.core.model.LegacyCursor
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostId
import com.mtga.app.data.repository.withoutSensitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * On disk cache of the last fetched feed per account.
 *
 * One JSON file per handle rather than a database. For a few hundred posts this
 * is faster to read than opening a database, adds no code generation to the
 * build, and keeps everything the app stores inspectable. Room earns its place
 * when full text search across the archive arrives, not before.
 *
 * Lives in filesDir, not cacheDir, because the system is free to delete cacheDir
 * under storage pressure and an offline reader that loses its content when the
 * phone gets full is not much of an offline reader.
 */
class FeedCache(
    context: Context,
    private val log: RequestLog,
    /** Days to keep saved posts, 0 for no limit. Read at each write. */
    private val retentionDays: () -> Int = { 0 }
) {

    private val directory = File(context.filesDir, "feeds").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Posts the reader scrolled back to in this session that the disk does
     * not keep: older than "Keep posts", or past the per account cap. Memory
     * only, per lowercased handle, gone when the app closes.
     *
     * Before 2.4.2 they were dropped at the write that fetched them, so a page
     * of older posts arrived and vanished at once. Home and profiles saw no
     * new posts, took it as a failure and stopped loading older ones. Kept
     * here, they show until the app closes, which is what the setting
     * promises: older posts can be read, they are simply not kept.
     */
    private val scrolledBack = ConcurrentHashMap<String, List<Post>>()

    suspend fun read(handle: String): Feed? = withContext(Dispatchers.IO) {
        val file = fileFor(handle)
        if (!file.exists()) return@withContext null
        runCatching { json.decodeFromString<Feed>(file.readText()) }.getOrNull()
            ?.let(::canonical)
            ?.let(::withScrolledBack)
    }

    suspend fun write(feed: Feed) = withContext(Dispatchers.IO) {
        // Only what the retention drops is remembered for the session: a post left out as sensitive never comes back
        // (Frontr's write, through canonical first).
        val screened = canonical(feed)
        val kept = trim(screened)
        if (kept !== screened) {
            val keptIds = kept.posts.mapTo(HashSet()) { it.id }
            remember(feed.handle, screened.posts.filterNot { it.id in keptIds })
        }
        runCatching {
            fileFor(feed.handle).writeTextAtomically(json.encodeToString(kept))
        }
        Unit
    }

    /** Adds what the disk dropped to this session's memory, newest version first. */
    private fun remember(handle: String, dropped: List<Post>) {
        if (dropped.isEmpty()) return
        scrolledBack.merge(handle.lowercase(), dropped) { old, new ->
            (new + old).distinctBy { it.id }
                .sortedByDescending { it.publishedAtMillis }
                .take(MAX_SCROLLED_BACK_PER_ACCOUNT)
        }
    }

    /** The stored feed plus the posts of this session the disk does not keep. */
    private fun withScrolledBack(feed: Feed): Feed {
        val extra = scrolledBack[feed.handle.lowercase()].orEmpty()
        if (extra.isEmpty()) return feed
        val known = feed.posts.mapTo(HashSet()) { it.id }
        val missing = extra.filterNot { it.id in known }
        if (missing.isEmpty()) return feed
        return feed.copy(posts = (feed.posts + missing).sortedWith(PROFILE_ORDER))
    }

    /**
     * Appends a newly fetched page to what is already stored, keeping the newer
     * cursor. Deduplicated by post id, because Nitter pages overlap at their
     * boundary and a repeated post breaks LazyColumn's key contract.
     */
    suspend fun append(page: Feed, isPagedFetch: Boolean = false): Feed = withContext(Dispatchers.IO) {
        val incoming = canonical(page)
        // Posts this read found marked sensitive (Feed.leftOut): a copy stored, or kept for the session, before the
        // mark was read goes now, so a refreshed page replaces it (Frontr's append).
        if (page.leftOut.isNotEmpty()) {
            scrolledBack.computeIfPresent(incoming.handle.lowercase()) { _, posts -> posts.filterNot { it.id in page.leftOut } }
        }
        val existing = read(incoming.handle)?.let { stored ->
            if (page.leftOut.isEmpty()) stored else stored.copy(posts = stored.posts.filterNot { it.id in page.leftOut })
        }
        if (existing == null) {
            log.record(
                kind = RequestLog.Kind.CACHE,
                url = "cache/${incoming.handle}",
                outcome = "first",
                detail = "nothing stored yet | in: ${incoming.posts.size} | " +
                    "in newest: ${incoming.posts.maxByOrNull { it.publishedAtMillis }?.id ?: "NONE"}" +
                    " oldest: ${incoming.posts.minByOrNull { it.publishedAtMillis }?.id ?: "NONE"}"
            )
            write(incoming)
            return@withContext incoming
        }

        val merge = FeedMerge.combine(existing, incoming, isPagedFetch)
        val combined = merge.feed
        val newPosts = merge.newPosts
        val seenAgain = merge.seenAgain
        val statesPins = merge.statesPins
        val exhausted = merge.exhausted
        val keepDeeperCursor = merge.keepDeeperCursor
        val gapAt = merge.gapAt
        // Everything needed to tell a post that was dropped from a post that
        // was never fetched. A refresh whose page meets nothing already stored
        // has landed clear of the store, which leaves a hole between the two.
        val newestStored = existing.posts.maxOfOrNull { it.publishedAtMillis } ?: 0L
        val oldestIncoming = incoming.posts.minOfOrNull { it.publishedAtMillis } ?: 0L
        val hole = !isPagedFetch && seenAgain.isEmpty() &&
            existing.posts.isNotEmpty() && incoming.posts.isNotEmpty() &&
            oldestIncoming > newestStored
        log.record(
            kind = RequestLog.Kind.CACHE,
            url = "cache/${incoming.handle}",
            outcome = if (hole) "gap" else "ok",
            detail = buildString {
                append(if (isPagedFetch) "paged" else "refresh")
                append(" | in: ${incoming.posts.size}")
                append(" | new: ${newPosts.size}")
                append(" | seen again: ${seenAgain.size}")
                append(" | stored was: ${existing.posts.size} now: ${combined.posts.size}")
                append(" | in newest: ${incoming.posts.maxByOrNull { it.publishedAtMillis }?.id ?: "NONE"}")
                append(" oldest: ${incoming.posts.minByOrNull { it.publishedAtMillis }?.id ?: "NONE"}")
                append(" | stored newest was: ${existing.posts.maxByOrNull { it.publishedAtMillis }?.id ?: "NONE"}")
                append(" | pins in: ${incoming.posts.count { it.isPinned }} stored: ${combined.posts.count { it.isPinned }}")
                append(" | pin authority: ${if (statesPins) "yes" else if (merge.namedPin != null) "names ${merge.namedPin}" else "no"}")
                append(
                    " | cursor: " + when {
                        exhausted -> "STOPPED, page brought nothing new"
                        keepDeeperCursor -> "kept deeper"
                        incoming.nextCursor != null -> "from this page"
                        existing.nextCursor != null -> "kept existing"
                        else -> "none"
                    }
                )
                if (hole) append(" | GAP, posts between the two are not stored and nothing will fetch them")
                if (gapAt != null) append(" | gap below this page, filled from FxTwitter")
            }
        )
        write(combined)
        combined
    }

    /**
     * Finds one stored post. [hint] is the account whose file most likely holds
     * it. Otherwise every file is scanned, which is a few local reads and only
     * happens when a post is opened from a place that could not tell.
     */
    suspend fun find(id: String, hint: String?): Post? = withContext(Dispatchers.IO) {
        val wanted = PostId.normalize(id)
        hint?.let { read(it) }?.posts?.firstOrNull { it.id == wanted }?.let { return@withContext it }
        feedFiles().asSequence()
            .mapNotNull { file -> runCatching { json.decodeFromString<Feed>(file.readText()) }.getOrNull() }
            .map(::canonical)
            .firstNotNullOfOrNull { feed -> feed.posts.firstOrNull { it.id == wanted } }
    }

    /** Every saved post across all accounts, each once, newest first. */
    suspend fun allPosts(): List<Post> = withContext(Dispatchers.IO) {
        feedFiles().asSequence()
            .mapNotNull { file -> runCatching { json.decodeFromString<Feed>(file.readText()) }.getOrNull() }
            .flatMap { canonical(it).posts.asSequence() }
            .distinctBy { it.id }
            .sortedByDescending { it.publishedAtMillis }
            .toList()
    }

    suspend fun forget(handle: String) = withContext(Dispatchers.IO) {
        scrolledBack.remove(handle.lowercase())
        runCatching { fileFor(handle).delete() }
        Unit
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        scrolledBack.clear()
        runCatching { directory.listFiles()?.forEach { it.delete() } }
        Unit
    }

    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) {
        directory.listFiles()?.sumOf { it.length() } ?: 0L
    }

    /**
     * Rewrites ids to their canonical form and drops duplicates. Also repairs
     * caches written before 1.1.3, where the same post could be stored twice
     * under two id formats. The cleaned version is persisted on the next write.
     */
    private fun canonical(feed: Feed): Feed {
        val posts = feed.posts
            .map { post -> PostId.normalize(post.id).let { if (it == post.id) post else post.copy(id = it) } }
            .distinctBy { it.id }
            // The store's own guard, as Frontr's canonical: on every read and write a post X marks sensitive goes,
            // and a quote of one keeps only its mark, whoever wrote the file.
            .let(::withoutSensitive)
        return if (posts == feed.posts) feed else feed.copy(posts = posts)
    }

    /**
     * Drops posts older than the reader's retention, and nothing else.
     *
     * There used to be a hard cap of 300 posts per account here. On an account
     * that posts twenty times in two hours that is barely three days of
     * history, and it could never be passed: each page fetched deeper pushed
     * the oldest posts straight back out at the next write, so scrolling back
     * looked like an upstream failure when it was this line. Depth is now the
     * reader's own business, governed by "Keep posts" alone.
     */
    private fun trim(feed: Feed): Feed {
        val days = retentionDays()
        val cutoff = if (days > 0) System.currentTimeMillis() - days * DAY_MS else Long.MIN_VALUE
        val kept = feed.posts
            // A pin survives the retention window. It is the author's own
            // statement about their profile, not a post that happens to be old.
            .filter { it.isPinned || it.publishedAtMillis <= 0L || it.publishedAtMillis >= cutoff }
        return if (kept.size == feed.posts.size) feed else feed.copy(posts = kept)
    }

    /**
     * Applies the retention to every saved account now, rather than at each
     * account's next fetch. Run at launch and when the setting changes.
     */
    suspend fun applyRetention() = withContext(Dispatchers.IO) {
        if (retentionDays() <= 0) return@withContext
        feedFiles().forEach { file ->
            runCatching {
                val feed = json.decodeFromString<Feed>(file.readText())
                val trimmed = trim(feed)
                if (trimmed !== feed) file.writeTextAtomically(json.encodeToString(trimmed))
            }
        }
    }

    /**
     * Every post id the disk still holds.
     *
     * Read by the media store so a saved picture never outlives the post it
     * belongs to. Retention is set once, in "Keep posts", and it governs the
     * files as well as the text.
     */
    suspend fun storedPostIds(): Set<String> = withContext(Dispatchers.IO) {
        feedFiles().flatMapTo(HashSet()) { file ->
            runCatching { json.decodeFromString<Feed>(file.readText()).posts.map { it.id } }
                .getOrDefault(emptyList())
        }
    }

    /**
     * Adds posts found elsewhere (the archives) to an account's store, the
     * ones it does not hold yet, by id. The cursor and everything else stay
     * as they are. Returns the posts actually added.
     */
    suspend fun addPosts(handle: String, posts: List<Post>): List<Post> = withContext(Dispatchers.IO) {
        val stored = read(handle) ?: return@withContext emptyList()
        // A post the archives or FxTwitter read marked sensitive takes its stored copy with it, as append does with
        // Feed.leftOut, and is not added.
        val leftOut = posts.filter { it.sensitive == true }.mapTo(HashSet()) { PostId.normalize(it.id) }
        val existing = if (leftOut.isEmpty()) stored else stored.copy(posts = stored.posts.filterNot { it.id in leftOut })
        val known = existing.posts.mapTo(HashSet()) { it.id }
        val fresh = withoutSensitive(posts.map { it.copy(id = PostId.normalize(it.id)) }).filter { known.add(it.id) }
        if (fresh.isEmpty()) {
            if (existing !== stored) write(existing)
            return@withContext emptyList()
        }
        write(existing.copy(posts = (existing.posts + fresh).sortedWith(PROFILE_ORDER)))
        log.record(RequestLog.Kind.CACHE, "cache/$handle", "posts added", detail = "added: ${fresh.size} | stored now: ${existing.posts.size + fresh.size}")
        fresh
    }

    /**
     * Gives an account stored without a way further down one, [cursor].
     * A cursor already there is kept: it knows where paging stood.
     */
    suspend fun continueAt(handle: String, cursor: String) = withContext(Dispatchers.IO) {
        val existing = read(handle) ?: return@withContext
        if (existing.nextCursor != null) return@withContext
        write(existing.copy(nextCursor = cursor))
    }

    /** Sets or clears where a hole starts, see Feed.gapCursor. */
    suspend fun setGap(handle: String, cursor: String?) = withContext(Dispatchers.IO) {
        val existing = read(handle) ?: return@withContext
        if (existing.gapCursor != cursor) write(existing.copy(gapCursor = cursor))
    }

    /**
     * Replaces the text of stored posts, by id, for posts found cut, and the
     * text of their quoted posts ([quotedTexts], by the id of the post that
     * quotes). The cut marker goes with it. [fullTextDownloaded] are the status
     * ids to mark, see [markAsFullTextDownloaded].
     */
    suspend fun replaceTexts(
        handle: String,
        texts: Map<String, String>,
        quotedTexts: Map<String, String> = emptyMap(),
        fullTextDownloaded: Set<String> = emptySet()
    ) = withContext(Dispatchers.IO) {
        if (texts.isEmpty() && quotedTexts.isEmpty() && fullTextDownloaded.isEmpty()) return@withContext
        val existing = read(handle) ?: return@withContext
        write(FeedMerge.withWholeTexts(existing, texts, quotedTexts, fullTextDownloaded))
        log.record(
            RequestLog.Kind.CACHE, "cache/$handle", "long posts completed",
            detail = "${texts.size} | quoted: ${quotedTexts.size} | marked: ${fullTextDownloaded.size}"
        )
    }

    /**
     * Port of Feeder's `markAsFullTextDownloaded` (UPDATE feed_items SET
     * fulltext_downloaded = 1 WHERE id = :feedItemId): the flag set on the
     * post of the stored feed of [handle] whose id is in [feedItemIds], or on the
     * quote that points to it. Batched, one write for the whole pass, because
     * a JSON file is rewritten whole where a Room UPDATE is cheap:
     * https://github.com/spacecowboy/Feeder/blob/master/app/src/main/java/com/nononsenseapps/feeder/db/room/FeedItemDao.kt#L458-L479
     */
    suspend fun markAsFullTextDownloaded(handle: String, feedItemIds: Set<String>) =
        replaceTexts(handle, emptyMap(), emptyMap(), feedItemIds)

    // Ported from https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/data/cache/FeedCache.kt#replaceTexts
    // (an answer by status id written into the stored posts and the quotes that point to it, through FeedMerge, one
    // write per file), over every file: a post's mark is asked once, by id, whichever accounts' files hold it.
    /**
     * Writes the marks SensitiveChecks read ([marks], by status id) into every stored copy: a post's own and a quote's.
     * A post read sensitive goes at the write (canonical), the posts kept for this session too; a quote of it keeps
     * only its mark. Only files that hold one of the ids are written.
     */
    suspend fun settleMarks(marks: Map<String, Boolean>) = withContext(Dispatchers.IO) {
        if (marks.isEmpty()) return@withContext
        scrolledBack.replaceAll { _, posts -> withoutSensitive(FeedMerge.withMarks(posts, marks)) }
        var written = 0
        feedFiles().forEach { file ->
            val existing = runCatching { json.decodeFromString<Feed>(file.readText()) }.getOrNull() ?: return@forEach
            val posts = FeedMerge.withMarks(existing.posts, marks)
            if (posts != existing.posts) {
                write(existing.copy(posts = posts))
                written++
            }
        }
        log.record(RequestLog.Kind.CACHE, "cache/marks", "marks read", detail = "${marks.size} | sensitive: ${marks.count { it.value }} | files: $written")
    }

    /** Every stored post's id with the time it was published. */
    suspend fun storedPostTimes(): Map<String, Long> = withContext(Dispatchers.IO) {
        val times = HashMap<String, Long>()
        feedFiles().forEach { file ->
            runCatching { json.decodeFromString<Feed>(file.readText()).posts.forEach { times[it.id] = it.publishedAtMillis } }
        }
        times
    }

    private fun fileFor(handle: String) = File(directory, "${handle.lowercase()}.json")

    /**
     * The feed files, and only those. A write goes through a temporary file
     * beside the real one, and a crash between the two can leave it behind:
     * read as a feed, it would bring back posts retention already dropped.
     */
    private fun feedFiles(): List<File> = directory.listFiles().orEmpty().filter { it.name.endsWith(".json") }

    private companion object {
        /** Scrolling back further than this in one session drops the oldest again. */
        const val MAX_SCROLLED_BACK_PER_ACCOUNT = 1_000
        const val DAY_MS = 24L * 60 * 60 * 1000

        val PROFILE_ORDER: Comparator<Post> = FeedMerge.PROFILE_ORDER
    }
}

/**
 * How a fetched page joins what is stored, kept apart from the file handling
 * so unit tests can run it without a device. The body of [FeedCache.append]
 * moved here as it was (MTGA's own code, this file in its previous form).
 *
 * The pin rule is the one idea taken from Nitter (AGPL-3.0, idea only,
 * https://github.com/zedeus/nitter/blob/master/src/parser.nim,
 * parseGraphTimeline): the TimelinePinEntry of a timeline's first page names
 * the pinned post, and only a first page carries it.
 */
internal object FeedMerge {

    /**
     * A profile's own order: the pinned post first, then newest first, which
     * is how Nitter draws it. Sorting by date alone parked a pin that was a
     * week old at the very bottom of the feed, where it also became the
     * oldest post on screen, so paging behaved as though the account had
     * already been read back a week.
     */
    val PROFILE_ORDER: Comparator<Post> = compareByDescending<Post> { it.isPinned }
        .thenByDescending { it.publishedAtMillis }

    class Combined(
        val feed: Feed,
        val newPosts: List<Post>,
        val seenAgain: Map<String, Post>,
        val statesPins: Boolean,
        /** The id x.com named as the pinned post, when it did. */
        val namedPin: String?,
        val exhausted: Boolean,
        val keepDeeperCursor: Boolean,
        val gapAt: String?
    )

    /** Moved from FeedCache.append (MTGA), with the x.com pin rule added beside Nitter's. */
    fun combine(existing: Feed, incoming: Feed, isPagedFetch: Boolean): Combined {
        val known = existing.posts.mapTo(HashSet()) { it.id }
        val newPosts = incoming.posts.filterNot { it.id in known }

        // A post already stored may come back richer: x.com serves the head
        // without cards or polls and with long texts cut off, Nitter serves
        // them whole for the same ids. Keep the stored post and fill in what
        // it lacked, take the fuller text, plus fresher counts.
        //
        // Pin status is the exception to "the stored post keeps its identity".
        // Two readings state it with authority, both only on a first page.
        // A Nitter profile page marks the pin, and its absence there means the
        // author unpinned. An x.com page holding a TimelinePinEntry names the
        // one pinned post, so a stored pin that is not it is stale, while a
        // page without that entry says nothing. mergedWith leaves isPinned
        // alone, so a post stored before its author pinned it could otherwise
        // never become pinned. FxTwitter, RSS and syndication say nothing.
        val statesPins = !isPagedFetch && incoming.pinAware
        val namedPin = if (!isPagedFetch && incoming.pinNamed) {
            incoming.posts.firstOrNull { it.isPinned }?.id
        } else {
            null
        }
        val seenAgain = incoming.posts.filter { it.id in known }.associateBy { it.id }
        val refreshed = existing.posts.map { post ->
            val fresh = seenAgain[post.id]
            val merged = if (fresh != null) post.mergedWith(fresh) else post
            val pinned = when {
                namedPin != null -> merged.id == namedPin
                statesPins && fresh != null -> fresh.isPinned
                else -> merged.isPinned
            }
            if (pinned != merged.isPinned) merged.copy(isPinned = pinned) else merged
        }

        // A paged fetch that brings back nothing new means the cursor did not
        // advance. Continuing would loop forever on the same page, so stop
        // offering to load more rather than spinning against the instance.
        // Not so for a page left empty that says where to go on: its posts
        // were all sensitive, gone or unread. An archive's position only goes
        // down through its list; another source's has to have moved.
        val goesOn = incoming.posts.isEmpty() && incoming.nextCursor != null &&
            (ArchiveCursor.parse(incoming.nextCursor) != null ||
                (incoming.leftOut.isNotEmpty() && incoming.nextCursor != existing.nextCursor))
        val exhausted = isPagedFetch && newPosts.isEmpty() && !goesOn

        // A refresh reads the first page again. When that page meets posts
        // already stored, what is stored runs on from the head without a
        // hole, so the deeper cursor kept from earlier paging is still where
        // to continue. Before 2.4.2 the page's own cursor replaced it, the
        // next scroll asked for page two, found only known posts, and paging
        // ended for that account. Only between cursors of the same source: a
        // cursor left by the source MTGA dropped cannot continue a Nitter one.
        val keepDeeperCursor = !isPagedFetch &&
            seenAgain.isNotEmpty() &&
            existing.nextCursor != null &&
            (incoming.nextCursor == null ||
                LegacyCursor.fromDroppedSource(incoming.nextCursor) ==
                LegacyCursor.fromDroppedSource(existing.nextCursor))

        // A first page whose oldest post was not stored, above posts that
        // were: what lies between is not stored. Its own cursor is where to
        // read it from, kept apart from the paging cursor (often kept deeper).
        val oldestOwnIn = incoming.posts.filterNot { it.isPinned }.minByOrNull { it.publishedAtMillis }
        val gapAt = incoming.nextCursor?.takeIf {
            !isPagedFetch && FxCursor.parse(it) != null && oldestOwnIn != null && oldestOwnIn.id !in known &&
                existing.posts.any { post -> !post.isPinned && post.publishedAtMillis < oldestOwnIn.publishedAtMillis }
        }

        val combined = incoming.copy(
            gapCursor = gapAt ?: existing.gapCursor,
            posts = (refreshed + newPosts).sortedWith(PROFILE_ORDER),
            // An empty page (no page source on) names no server.
            fetchedFromHost = incoming.fetchedFromHost.ifBlank { existing.fetchedFromHost },
            displayName = incoming.displayName.ifBlank { existing.displayName },
            avatarUrl = incoming.avatarUrl ?: existing.avatarUrl,
            bio = incoming.bio ?: existing.bio,
            bannerUrl = incoming.bannerUrl ?: existing.bannerUrl,
            location = incoming.location ?: existing.location,
            website = incoming.website ?: existing.website,
            joined = incoming.joined ?: existing.joined,
            stats = incoming.stats ?: existing.stats,
            verified = incoming.verified ?: existing.verified,
            nextCursor = when {
                exhausted -> null
                keepDeeperCursor -> existing.nextCursor
                else -> incoming.nextCursor ?: existing.nextCursor
            }
        )
        return Combined(combined, newPosts, seenAgain, statesPins, namedPin, exhausted, keepDeeperCursor, gapAt)
    }

    /**
     * Puts whole texts into stored posts, by id, and into the posts they
     * quote. A whole text clears the cut marker, the post is complete.
     * [fullTextDownloaded] ids (a post's own, or the id a quote points to) are
     * marked [Post.fullTextDownloaded], so they are not selected again.
     * Moved from FeedCache.replaceTexts (MTGA), quoted posts added.
     */
    fun withWholeTexts(
        feed: Feed,
        texts: Map<String, String>,
        quotedTexts: Map<String, String>,
        fullTextDownloaded: Set<String> = emptySet()
    ): Feed =
        feed.copy(posts = feed.posts.map { post ->
            val text = texts[post.id]
            val quotedText = quotedTexts[post.id]
            var next = post
            if (text != null) next = next.copy(text = text, textCut = false)
            if (post.id in fullTextDownloaded) next = next.copy(fullTextDownloaded = true)
            val quote = next.quoted
            if (quote != null) {
                var marked = quote
                if (quotedText != null) marked = marked.copy(text = quotedText, textCut = false)
                if (quote.quotedId in fullTextDownloaded) marked = marked.copy(fullTextDownloaded = true)
                if (marked != quote) next = next.copy(quoted = marked)
            }
            next
        })

    // Ported from https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/data/cache/FeedCache.kt#withWholeTexts
    // (a post's own answer by id, then its quote's by quotedId, the post copied only when something moved).
    /**
     * Puts marks into posts, by id, and into the quotes that point to them, as [withWholeTexts] puts whole texts. A
     * known mark is kept unless the new one is true.
     */
    fun withMarks(posts: List<Post>, marks: Map<String, Boolean>): List<Post> =
        posts.map { post ->
            var next = post
            marks[post.id]?.let { mark -> if (next.sensitive != true && next.sensitive != mark) next = next.copy(sensitive = mark) }
            val quote = next.quoted
            if (quote != null) {
                val mark = quote.quotedId?.let(marks::get)
                if (mark != null && quote.sensitive != true && quote.sensitive != mark) next = next.copy(quoted = quote.copy(sensitive = mark))
            }
            next
        }
}
