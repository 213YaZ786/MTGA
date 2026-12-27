package com.mtga.app.data.repository

import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.Outcome
import com.mtga.app.core.model.Conversation
import com.mtga.app.core.model.Feed
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.core.model.ArchiveCursor
import com.mtga.app.core.model.FxCursor
import com.mtga.app.core.model.LegacyCursor
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.SearchCursor
import com.mtga.app.core.model.fullerThan
import com.mtga.app.core.model.looksCut
import com.mtga.app.data.archive.ArchiveSource
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.html.HtmlSource
import com.mtga.app.data.read.ReadMarks
import com.mtga.app.core.system.LoadingNotice
import com.mtga.app.data.xcom.SyndicationSource
import com.mtga.app.core.model.PostKind
import com.mtga.app.data.instances.InstancePool
import com.mtga.app.data.rss.RssSource
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.xcom.XComSource
import com.mtga.app.data.fxtwitter.FxTwitterSource
import com.mtga.app.core.common.writeTextAtomically
import com.mtga.app.core.model.QuotedPost
import com.mtga.app.core.model.RankingMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The only place that decides which source to use, following the reader's
 * choice of sources, see [Sources].
 *
 * A first page comes from FxTwitter, then Nitter (HTML, RSS when the page
 * itself was the problem) when FxTwitter fails or is off. x.com's few newest
 * posts come beside, see [loadHead]. Further down, each cursor goes back to
 * the source that wrote it while that source is on; past a source's end,
 * after a failure mid scroll, or once its source is switched off, paging
 * goes on below the oldest post through post ids.
 */
class FeedRepository(
    private val pool: InstancePool,
    private val html: HtmlSource,
    private val rss: RssSource,
    private val xcom: XComSource,
    private val fx: FxTwitterSource,
    private val settings: SettingsStore,
    private val archive: ArchiveSource,
    private val cache: FeedCache,
    private val log: RequestLog,
    private val marks: ReadMarks,
    private val syndication: SyndicationSource,
    private val notice: LoadingNotice,
    /** Where the marks read are kept: a post left out here is known sensitive everywhere, Liked and Archived too. */
    private val checks: SensitiveChecks? = null
) {

    // Ported from Frontr's leaveOutSensitive (github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/data/repository/FeedRepository.kt#leaveOutSensitive,
    // not in the source cache yet: its repository is empty), written over this file's own loadFeed and its Outcome,
    // https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/data/repository/FeedRepository.kt#loadFeed
    // and Bluesky's https://github.com/bluesky-social/social-app/blob/main/src/components/moderation/ContentHider.tsx#ContentHider
    // (its blur with noOverride: content no tap can show). What X marks possibly_sensitive never leaves this repository,
    // so no list, Coil, the player, a save or a notification ever sees it, and there is no setting to show it.
    // Frontr's community mark is left out: an X account has none, X marks posts.
    // not ported: loadFeed (kept as it is below, under the name readFeed), ContentHider (its drawing is PostCard's MarkPane), ContentHiderActive (nothing here can be shown), labelName, ModerationDetailsDialog, ignoreMute, isJustAMute (muted words fold a post in FoldedPost)
    /**
     * A feed read, without what is marked sensitive. A post marked so is left out, and its id rides along
     * ([Feed.leftOut]) so FeedCache.append drops a copy stored before the mark was read; a quote of it keeps no word
     * of it ([withHiddenQuote]).
     */
    private fun leaveOutSensitive(outcome: Outcome<Feed>): Outcome<Feed> {
        if (outcome !is Outcome.Success) return outcome
        val feed = outcome.value
        val blur = feed.posts.filter { it.sensitive == true }.mapTo(HashSet()) { it.id }
        val posts = withoutSensitive(feed.posts)
        if (blur.isEmpty() && posts == feed.posts) return outcome
        if (blur.isNotEmpty()) checks?.leftOut(blur)
        return Outcome.Success(feed.copy(posts = posts, leftOut = blur))
    }

    /** Read at each call: a switch flipped in Settings takes effect at once. */
    private val sources: Sources get() = Sources.of(settings.current)

    /**
     * Posts FxTwitter gave a final answer for this session, a whole text or
     * gone. A post it could not answer stays out, so the next pass asks again.
     */
    private val settledCut = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /**
     * The newest posts straight from x.com, when enabled. Head only, no
     * cursor, so it is fetched alongside [loadFeed] rather than instead of it.
     * Returns null when the setting is off.
     */
    suspend fun loadHead(handle: String, onStep: () -> Unit = {}): Outcome<Feed>? {
        if (!sources.xcom) return null
        return leaveOutSensitive(xcom.fetchLatest(handle)).also { onStep() }
    }

    /**
     * How many sources a profile's first load reads, for the pull's count: one step per source switched on in Sources
     * (x.com, FxTwitter, Nitter, the archives), each counted through the onStep of [loadHead], [loadFeed] and
     * [fillGapsShown] when it answers or gives up, as TimelineRepository.refresh counts through onProgress (done, total).
     * https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/data/repository/TimelineRepository.kt#refresh
     * not ported: refresh's gate, its parallel fetches and its finished counter (a profile reads its sources in turn)
     */
    fun total(): Int {
        val targets = settings.current
        var done = 0
        if (targets.useXcomDirect) done++
        if (targets.useFxTwitter) done++
        if (targets.useNitter) done++
        if (targets.olderFromArchives || targets.useDuckDuckGo) done++
        return done
    }

    /**
     * After a refresh whose first page brought nothing (every page source
     * failed or is off), x.com's few posts may be all there is: an account
     * stored without a way further down gets one through post ids. Before
     * 2.15.0 the head itself carried that cursor, and a first page arriving
     * just after kept it as the deeper one, so a new account paged through
     * the archives' gaps rather than its own timeline.
     */
    suspend fun keepPaging(handle: String) {
        val stored = cache.read(handle) ?: return
        if (stored.nextCursor != null || stored.posts.isEmpty()) return
        val next = sources.below(stored.posts) ?: return
        cache.continueAt(handle, next)
        log.record(RequestLog.Kind.PAGE, "page/$handle", "no page source answered, older posts through ${sources.via(next)}")
    }

    /**
     * Fills the account's gaps from the archives after a refresh: the posts
     * of the last weeks the phone does not hold, read from X by their ids,
     * see ArchiveSource.fill. No duplicate: only ids not stored are read,
     * and the cache adds only ids it does not hold. What was published
     * before the reader's previous visit is not new. Returns the count added.
     */
    suspend fun fillGaps(handle: String, onStep: () -> Unit = {}): Int {
        val sources = sources
        var count = if (sources.fxtwitter) fillFromFx(handle) else 0
        if (sources.idLists) count += fillFromArchives(handle).also { onStep() }
        if (sources.fxtwitter) completeCutPosts(handle)
        return count
    }

    /**
     * The archives' posts that fall between the oldest and the newest post
     * stored: holes only. Before 2.15.0 any post of the last month was
     * added, and the archive lagging a day or two behind, its newest posts
     * landed under the first page with a hole of a day between, which
     * paging filled only once the reader had scrolled past the whole store.
     * Older posts are paging's own business.
     */
    private suspend fun fillFromArchives(handle: String): Int {
        val stored = cache.read(handle) ?: return 0
        val own = stored.posts.filterNot { it.isPinned }
        val newest = own.maxOfOrNull { it.publishedAtMillis } ?: return 0
        val oldest = own.minOf { it.publishedAtMillis }
        val days = settings.current.keepPostsDays.takeIf { it in 1..FILL_DAYS } ?: FILL_DAYS
        val since = maxOf(System.currentTimeMillis() - days * DAY_MS, oldest)
        if (since >= newest) return 0
        val found = archive.fill(handle, stored.posts.mapTo(HashSet()) { it.id }, since, newest, FILL_MAX)
        val added = cache.addPosts(handle, found)
        marks.markReadIfOld(added.map { it.id to it.publishedAtMillis })
        return added.size
    }

    /**
     * The hole a refresh left (see Feed.gapCursor), read from FxTwitter page
     * after page down to the posts stored before it, a few pages a pass.
     */
    private suspend fun fillFromFx(handle: String): Int {
        val stored = cache.read(handle) ?: return 0
        var cursor = FxCursor.parse(stored.gapCursor) ?: return 0
        val held = stored.posts.mapTo(HashSet()) { it.id }
        var added = 0
        repeat(FX_GAP_PAGES) {
            val page = (fx.timeline(handle, cursor) as? Outcome.Success)?.value ?: return added.also {
                log.record(RequestLog.Kind.PAGE, "fx/$handle", "gap: FxTwitter failed, tried again at the next refresh", detail = "added: $added")
            }
            val fresh = cache.addPosts(handle, page.posts.filter { it.id !in held })
            marks.markReadIfOld(fresh.map { it.id to it.publishedAtMillis })
            added += fresh.size
            val next = FxCursor.parse(page.nextCursor)
            if (page.posts.isEmpty() || page.posts.any { !it.isPinned && it.id in held } || next == null) {
                cache.setGap(handle, null)
                log.record(RequestLog.Kind.PAGE, "fx/$handle", "gap filled from FxTwitter", detail = "added: $added")
                return added
            }
            cursor = next
        }
        cache.setGap(handle, FxCursor.of(cursor))
        log.record(RequestLog.Kind.PAGE, "fx/$handle", "gap: $FX_GAP_PAGES pages read, the rest at the next refresh", detail = "added: $added")
        return added
    }

    /**
     * Long posts saved cut at 280 characters: a few per pass get their whole
     * text from FxTwitter, see [CutCompletion]. The ones x.com or the embed
     * marked cut come first, then those of the old length window. FxTwitter
     * gives the text, so only while it is on.
     */
    private suspend fun completeCutPosts(handle: String) {
        val stored = cache.read(handle) ?: return
        val done = CutCompletion.run(stored.posts, settledCut, CUT_PER_PASS, fx::wholeText)
        if (done.asked == 0) return
        log.record(
            RequestLog.Kind.CACHE, "cache/$handle", "long posts asked",
            detail = "asked: ${done.asked} | whole: ${done.texts.size + done.quotedTexts.size} | not answered, again next pass: ${done.unanswered}"
        )
        cache.replaceTexts(handle, done.texts, done.quotedTexts)
        cache.markAsFullTextDownloaded(handle, done.fullTextDownloaded)
    }

    /** [fillGaps] with the loading notification, for a profile the reader opened. */
    suspend fun fillGapsShown(handle: String, onStep: () -> Unit = {}): Int =
        notice.during("Looking up older posts") { fillGaps(handle, onStep) }

    /** Starts the archives' lookup for an account opened by the reader, see ArchiveSource.warm. */
    fun warmArchive(handle: String) {
        if (sources.idLists) archive.warm(handle)
    }

    /**
     * A post's conversation, never cached: FxTwitter first, which needs only
     * the post's number, then whichever Nitter server is healthy, which also
     * needs the author ([handle], null when nothing named one). A [cursor] or a [ranking] the reader chose belongs to
     * FxTwitter alone: Nitter knows neither, so it is never asked with them.
     */
    suspend fun loadConversation(handle: String?, id: String, cursor: String? = null, ranking: RankingMode? = null): Outcome<Conversation> {
        val outcome = readConversation(handle, id, cursor, ranking)
        if (outcome !is Outcome.Success) return outcome
        val conversation = outcome.value
        // Ported from Frontr's loadConversation (github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/data/repository/FeedRepository.kt#loadConversation):
        // a post marked sensitive comes back as an empty conversation that says so ([Conversation.sensitive]): no post, no
        // reply, no address of its media reaches the screen. MTGA's conversation also carries the posts around it, each
        // left out when marked, as leaveOutSensitive leaves a feed's.
        val main = conversation.main
        if (main?.sensitive == true) {
            checks?.leftOut(setOf(main.id))
            return Outcome.Success(
                Conversation(ancestors = emptyList(), main = null, continuation = emptyList(), replies = emptyList(), host = conversation.host, sensitive = true)
            )
        }
        return Outcome.Success(
            conversation.copy(
                ancestors = withoutSensitive(conversation.ancestors),
                main = main?.withHiddenQuote(),
                continuation = withoutSensitive(conversation.continuation),
                replies = conversation.replies.map(::withoutSensitive).filter { it.isNotEmpty() }
            )
        )
    }

    // Ported from https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/data/repository/FeedRepository.kt#loadConversation
    // (its body as it was, under this name: loadConversation now leaves out what is marked sensitive).
    private suspend fun readConversation(handle: String?, id: String, cursor: String?, ranking: RankingMode?): Outcome<Conversation> {
        val sources = sources
        var failed: Outcome<Conversation>? = null
        if (cursor != null || ranking != null) {
            return if (sources.fxtwitter) fx.conversation(id, cursor, ranking ?: RankingMode.LIKES) else Outcome.Failure(AppError.SourcesOff)
        }
        if (sources.fxtwitter) {
            val viaFx = fx.conversation(id)
            if (viaFx is Outcome.Success) return viaFx
            failed = viaFx
        }
        if (sources.nitter) {
            if (handle == null) return failed ?: Outcome.Failure(AppError.AuthorUnknown(id, askedX = sources.xcom))
            return pool.withInstance { instance -> html.fetchConversation(instance, handle, id) }
        }
        return failed ?: Outcome.Failure(AppError.SourcesOff)
    }

    /** A page of [handle]'s posts, without what X marks sensitive (leaveOutSensitive), the archives' pages included. */
    suspend fun loadFeed(handle: String, cursor: String? = null, onStep: () -> Unit = {}): Outcome<Feed> =
        leaveOutSensitive(readFeed(handle, cursor, onStep))

    // Ported from https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/data/repository/FeedRepository.kt#loadFeed
    // (its body as it was, under this name, as Frontr's readFeed: loadFeed now passes what it reads through leaveOutSensitive).
    private suspend fun readFeed(handle: String, cursor: String?, onStep: () -> Unit): Outcome<Feed> {
        // Cursors are not interchangeable between sources, and handing one to
        // the wrong source silently restarts the feed.
        if (LegacyCursor.fromDroppedSource(cursor)) {
            // A cursor from a source MTGA no longer has, still sitting in a
            // cache written by an older version. Nothing can continue it, so
            // the honest answer is that it has nothing more. The empty page
            // makes the cache drop the cursor, and paging stops instead of
            // failing on every scroll.
            return Outcome.Success(empty(handle))
        }
        val sources = sources
        if (cursor != null) return loadOlder(handle, cursor, sources)

        if (sources.none) return Outcome.Failure(AppError.SourcesOff)

        var fxFailure: Outcome<Feed>? = null
        if (sources.fxtwitter) {
            val viaFx = fx.timeline(handle, null)
            onStep()
            // An empty timeline (a protected account, an answer without posts)
            // is not trusted over Nitter's own reading.
            if (viaFx is Outcome.Success && viaFx.value.posts.isNotEmpty()) {
                // Nitter is not asked: its step is over with the page.
                if (sources.nitter) onStep()
                return Outcome.Success(withBeyond(viaFx.value, firstPage = true))
            }
            fxFailure = viaFx
        }

        // No page source: x.com's head and the id lists do the work, see
        // keepPaging. An empty page, so no account is reported as failing.
        if (!sources.nitter) return fxFailure?.takeIf { it is Outcome.Failure } ?: Outcome.Success(empty(handle))

        // RSS only helps when the page itself was the problem, and it has no
        // concept of paging, so it can only ever stand in for the first page.
        // It is asked before the pages of the servers that wait after a
        // failure: on 2026-12-27 those took 16 s to refuse again, one of them
        // 12 s alone, before a feed that answered in 3 s.
        var viaRss: Outcome<Feed>? = null
        val viaHtml = pool.withInstance(
            beforeBackedOff = { error -> if (error == null || worthTryingRss(error)) rss.fetchFeed(handle).also { viaRss = it } else null }
        ) { instance -> html.fetchProfile(instance, handle, null) }
        if (viaHtml is Outcome.Success) return Outcome.Success(withBeyond(leaveOutStrays(viaHtml.value), firstPage = true)).also { onStep() }

        val htmlError = (viaHtml as Outcome.Failure).error
        if (viaRss != null || !worthTryingRss(htmlError)) return viaHtml.also { onStep() }

        val last = rss.fetchFeed(handle)
        if (last is Outcome.Success) return Outcome.Success(withBeyond(leaveOutStrays(last.value), firstPage = true)).also { onStep() }

        return viaHtml.also { onStep() }
    }

    /**
     * A Nitter server's first page without the old posts it mixes in, before the cache and the paging cursor, see
     * [StrayPosts]. Its shape is leaveOutSensitive's:
     * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/repository/FeedRepository.kt#leaveOutSensitive
     */
    private fun leaveOutStrays(feed: Feed): Feed {
        val posts = StrayPosts.leaveOut(feed.posts)
        if (posts == feed.posts) return feed
        log.record(
            RequestLog.Kind.PAGE, "page/${feed.handle}", "old posts apart from the others left out",
            detail = "left out: ${feed.posts.size - posts.size} | from ${feed.fetchedFromHost}"
        )
        return feed.copy(posts = posts)
    }

    /** A page further down, from the source that wrote [cursor] while it is on. */
    private suspend fun loadOlder(handle: String, cursor: String, sources: Sources): Outcome<Feed> {
        // Which source the next page is asked of, so a log sent in shows why
        // a scroll to the end brought nothing.
        log.record(RequestLog.Kind.PAGE, "page/$handle", "older posts asked of ${sources.via(cursor)}")

        if (!sources.follows(cursor)) {
            val next = sources.translate(cursor, cache.read(handle)?.posts.orEmpty())
            if (next == null) {
                log.record(RequestLog.Kind.PAGE, "page/$handle", "every source that goes further is off, the end")
                return Outcome.Success(empty(handle))
            }
            return loadOlder(handle, next, sources)
        }

        FxCursor.parse(cursor)?.let { return fxOlder(handle, it, sources) }

        // Old posts apart from the others left the cursor below them (see
        // StrayPosts): the reading goes back up to the hole. Only ids not
        // stored are asked, as in the archives' fill, so a hole with nothing
        // to find costs nothing and the page goes on below it. Those known
        // sensitive are passed over too: never stored, they would come back
        // at each page and fill it.
        ArchiveCursor.parse(cursor)?.let { below ->
            val stored = cache.read(handle)?.posts.orEmpty()
            val stray = StrayPosts.below(stored, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE).firstOrNull()?.id?.toLongOrNull()
            val cut = if (stray != null && below <= stray) ArchiveCursor.parse(ArchiveCursor.below(StrayPosts.leaveOut(stored, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE))) else null
            val held = stored.mapTo(HashSet()) { it.id }
            checks?.marks?.value?.filterValues { it == SensitiveChecks.Check.SENSITIVE }?.keys?.let(held::addAll)
            return archive.page(handle, cut ?: below, held)
        }

        SearchCursor.parse(cursor)?.let { position ->
            return pool.withInstance { instance -> html.fetchSearch(instance, handle, position) }
        }

        // Paging cannot cross sources, so a mid-scroll failure stays failed:
        // the cursor is kept and the next scroll tries again.
        return when (val viaHtml = pool.withInstance { instance -> html.fetchProfile(instance, handle, cursor) }) {
            is Outcome.Success -> Outcome.Success(withBeyond(viaHtml.value, firstPage = false))
            is Outcome.Failure -> viaHtml
        }
    }

    /**
     * FxTwitter's next page. A page holding only posts already stored is
     * passed over, a few at most: after a refresh met a hole, the timeline
     * is read again from the top through what the phone holds. Past its
     * end, after a failure, or past too many known pages, paging goes on
     * below the oldest stored post through post ids.
     */
    private suspend fun fxOlder(handle: String, start: String, sources: Sources): Outcome<Feed> {
        val held = cache.read(handle)?.posts?.mapTo(HashSet()) { it.id }.orEmpty()
        var next = start
        var passed = 0
        repeat(FX_KNOWN_PAGES) {
            when (val page = fx.timeline(handle, next)) {
                is Outcome.Failure -> return beyond(handle, "FxTwitter failed", sources, page)
                is Outcome.Success -> {
                    val feed = page.value
                    if (feed.posts.isEmpty()) return beyond(handle, "FxTwitter has nothing older", sources, Outcome.Success(feed))
                    val following = FxCursor.parse(feed.nextCursor)
                    if (feed.posts.any { it.id !in held } || following == null) {
                        if (passed > 0) log.record(RequestLog.Kind.PAGE, "fx/$handle", "passed over $passed posts already stored")
                        return Outcome.Success(withBeyond(feed, firstPage = false))
                    }
                    passed += feed.posts.size
                    next = following
                }
            }
        }
        return beyond(handle, "$passed posts in a row already stored", sources, Outcome.Success(empty(handle)))
    }

    /** Below the oldest stored post through post ids, else [otherwise]. */
    private suspend fun beyond(handle: String, why: String, sources: Sources, otherwise: Outcome<Feed>): Outcome<Feed> {
        val next = sources.below(cache.read(handle)?.posts.orEmpty())
        log.record(RequestLog.Kind.PAGE, "fx/$handle", "$why, " + (next?.let { "older posts through ${sources.via(it)}" } ?: "no other source goes further"))
        return if (next == null) otherwise else loadOlder(handle, next, sources)
    }

    /**
     * A page with no further page, the end of what a source shows, goes on
     * below its oldest post through post ids (the archives' lists, else
     * Nitter search). When those have nothing older either, their empty page
     * ends paging as any source's does.
     */
    private suspend fun withBeyond(feed: Feed, firstPage: Boolean): Feed = when {
        feed.nextCursor != null || feed.posts.isEmpty() -> feed
        firstPage -> feed.copy(nextCursor = belowStored(feed.handle, feed.posts))
        else -> feed.copy(nextCursor = sources.below(feed.posts))
    }

    /**
     * Below the oldest post the phone already has for the account, not only
     * below this first page: a page of posts all stored already reads to the
     * cache as the end, and paging would stop there. Right below the first
     * hole, though (see [StrayPosts]), when the archives go on: they pass over
     * what is stored further down. Nitter's search does not, its page of
     * stored posts would be the end.
     */
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/repository/FeedRepository.kt#belowStored
    private suspend fun belowStored(handle: String, posts: List<Post>): String? {
        val stored = (posts + cache.read(handle)?.posts.orEmpty()).distinctBy { it.id }
        val cursor = sources.below(if (sources.idLists) StrayPosts.leaveOut(stored, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE) else stored)
        log.record(
            RequestLog.Kind.PAGE, "page/$handle",
            cursor?.let { "next page through ${sources.via(it)}" } ?: "no source goes further than this page",
            detail = (ArchiveCursor.parse(cursor) ?: SearchCursor.parse(cursor)?.maxId)
                ?.let { "below ${java.time.Instant.ofEpochMilli((it shr 22) + 1_288_834_974_657L)}" }
        )
        return cursor
    }

    private fun empty(handle: String) =
        Feed(handle = handle, displayName = "", posts = emptyList(), fetchedFromHost = "", fetchedAtMillis = System.currentTimeMillis())

    private fun worthTryingRss(error: AppError): Boolean = when (error) {
        // A server may check or refuse its pages and still give its RSS: on
        // 2026-12-27 one answered a bot check on the page and 42 posts in
        // RSS. The pool's error is that of the last server tried, so a limit
        // or a server that is gone says nothing of the others' feeds.
        is AppError.ChallengeRequired,
        is AppError.RateLimited,
        is AppError.NoHealthyInstance,
        is AppError.DnsFailure,
        is AppError.TlsFailure,
        is AppError.ParseFailure,
        is AppError.ClientRefused,
        is AppError.InstanceError,
        is AppError.Timeout -> true
        else -> false
    }

    private companion object {
        /** How far back a refresh fills, and how many posts a pass adds per account. */
        const val FILL_DAYS = 30
        const val FILL_MAX = 100
        const val CUT_PER_PASS = 15
        const val DAY_MS = 86_400_000L
        /** FxTwitter pages of known posts passed over before going on through ids. */
        const val FX_KNOWN_PAGES = 6
        /** FxTwitter pages read into a hole per pass. */
        const val FX_GAP_PAGES = 10
    }
}

/**
 * Completes the long posts stored cut, pass after pass. Which posts are cut
 * comes from the marker the sources set (Post.textCut, FxEmbed's note tweet
 * test: https://github.com/FxEmbed/FxEmbed/blob/main/packages/atmosphere/src/providers/twitter/processor.ts),
 * and the whole text from FxTwitter's `/2/status/<id>`, which carries the
 * note tweet's text. The selection and the per pass cap are MTGA's own
 * earlier rule (FeedRepository.completeCutPosts), changed in three ways: a
 * post is settled only by a final answer, so a timeout or a 5xx is asked
 * again at the next pass; marked posts go first; quoted posts count too.
 * A final answer is also marked on the stored post (Post.fullTextDownloaded),
 * as Feeder does after its full text fetch (FullTextParser.
 * parseFullArticleIfMissing calls markAsFullTextDownloaded in its finally,
 * https://github.com/spacecowboy/Feeder/blob/master/app/src/main/java/com/nononsenseapps/feeder/model/FullTextParser.kt#L66).
 * MTGA marks only after a final answer, never on a timeout or a 5xx, which
 * Feeder's finally would also mark.
 */
internal object CutCompletion {

    /**
     * Port of Feeder's `getFeedsItemsWithDefaultFullTextNeedingDownload`, the
     * items fi with fulltext_downloaded <> 1:
     * https://github.com/spacecowboy/Feeder/blob/master/app/src/main/java/com/nononsenseapps/feeder/db/room/FeedItemDao.kt#L458-L479
     */
    private fun getFeedsItemsWithDefaultFullTextNeedingDownload(fi: List<Post>): List<Post> =
        fi.filter { !it.fullTextDownloaded }

    class Done(
        /** Whole texts by the id of the stored post. */
        val texts: Map<String, String>,
        /** Whole texts of quoted posts, by the id of the post that quotes them. */
        val quotedTexts: Map<String, String>,
        val asked: Int,
        val unanswered: Int,
        /** Status ids that got a final answer this pass, to mark with FeedCache.markAsFullTextDownloaded. */
        val fullTextDownloaded: Set<String>
    )

    /** A pass stops early when this many answers in a row failed: FxTwitter is down. */
    private const val GIVE_UP_AFTER = 3

    /**
     * Asks [ask] for the status ids of up to [limit] suspects of [posts] not
     * in [settled], and adds to [settled] the ids that got a final answer.
     */
    suspend fun run(
        posts: List<Post>,
        settled: MutableSet<String>,
        limit: Int,
        ask: suspend (String) -> FxTwitterSource.Whole
    ): Done {
        val suspects = LinkedHashMap<String, Boolean>()
        for (post in getFeedsItemsWithDefaultFullTextNeedingDownload(posts)) {
            if (post.kind != PostKind.REPOST && post.id.all(Char::isDigit) && post.id !in settled &&
                looksCut(post.text, post.textCut)
            ) {
                suspects[post.id] = (suspects[post.id] ?: false) || post.textCut
            }
        }
        for (post in posts) {
            val quote = post.quoted ?: continue
            val quotedId = quote.quotedId ?: continue
            if (quotedId !in settled && !quote.fullTextDownloaded && looksCut(quote.text, quote.textCut)) {
                suspects[quotedId] = (suspects[quotedId] ?: false) || quote.textCut
            }
        }
        val asking = suspects.entries.sortedByDescending { it.value }.take(limit).map { it.key }

        val answers = HashMap<String, String>()
        val fullTextDownloaded = HashSet<String>()
        var inARow = 0
        var asked = 0
        for (id in asking) {
            asked++
            when (val answer = ask(id)) {
                is FxTwitterSource.Whole.Text -> { answers[id] = answer.text; settled += id; fullTextDownloaded += id; inARow = 0 }
                FxTwitterSource.Whole.Gone -> { settled += id; fullTextDownloaded += id; inARow = 0 }
                FxTwitterSource.Whole.Unavailable -> inARow++
            }
            if (inARow >= GIVE_UP_AFTER) break
        }

        // The stored text stays when FxTwitter's is not fuller (it drops the
        // links of the post's own media); a marked post is rewritten anyway,
        // since a final answer clears its marker.
        val texts = HashMap<String, String>()
        val quotedTexts = HashMap<String, String>()
        for (post in posts) {
            answers[post.id]?.let { whole ->
                if (whole.fullerThan(post.text)) texts[post.id] = whole
                else if (post.textCut) texts[post.id] = post.text
            }
            val quote = post.quoted ?: continue
            quote.quotedId?.let(answers::get)?.let { whole ->
                if (whole.fullerThan(quote.text)) quotedTexts[post.id] = whole
                else if (quote.textCut) quotedTexts[post.id] = quote.text
            }
        }
        return Done(texts, quotedTexts, asked = asked, unanswered = asking.take(asked).count { it !in settled }, fullTextDownloaded = fullTextDownloaded)
    }
}

// Frontr's FeedCache.canonical keeps `posts.filterNot { it.sensitive }` (github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/data/cache/FeedCache.kt#canonical),
// written over this file's own CutCompletion.run, which walks posts and their quotes the same way:
// https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/data/repository/FeedRepository.kt#CutCompletion
// not ported: run (the queue below, MarkCompletion, is its port), getFeedsItemsWithDefaultFullTextNeedingDownload (a post's mark is not a text to download)
/**
 * [posts] without what X marks sensitive, each quote of a marked post kept as "Hidden post" alone. The same list when
 * nothing changes, so a caller can tell. Used where posts enter (FeedRepository) and where they are stored (FeedCache).
 */
internal fun withoutSensitive(posts: List<Post>): List<Post> {
    val kept = posts.filterNot { it.sensitive == true }.map { it.withHiddenQuote() }
    return if (kept == posts) posts else kept
}

/** The post, its quote of a post marked sensitive reduced to the mark: no name, text or address of its media is kept. */
internal fun Post.withHiddenQuote(): Post {
    val quote = quoted ?: return this
    if (quote.sensitive != true || quote == HIDDEN_QUOTE) return this
    return copy(quoted = HIDDEN_QUOTE)
}

private val HIDDEN_QUOTE = QuotedPost(handle = "", name = "", text = "", permalink = "", sensitive = true)

/** Whether the post draws anything fetched from its media's hosts: a photo, a GIF, a video or a link card's picture. */
val Post.hasMedia: Boolean get() = media.isNotEmpty() || card?.imageUrl != null

/** A post whose media wait for its mark: some media, and no source said whether X marks it sensitive. */
val Post.markUnknown: Boolean get() = sensitive == null && hasMedia

/** A quote whose media wait for its own mark, as [markUnknown]. */
val QuotedPost.markUnknown: Boolean get() = sensitive == null && unavailable == null && media.isNotEmpty()

/**
 * Reads the marks of posts that came without one (Nitter, RSS, twstalker, a file stored before), a pass at a time:
 * this file's CutCompletion with X's embed answer in place of FxTwitter's whole text, its shape and its limits as
 * they are. A post is settled only by a final answer (a mark, or a post the embed no longer serves), so a timeout or
 * a 5xx is asked again when the reader taps Try again; a pass stops when [GIVE_UP_AFTER] answers in a row failed.
 * https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/data/repository/FeedRepository.kt#CutCompletion
 * not ported: getFeedsItemsWithDefaultFullTextNeedingDownload (the ids asked are the ones on screen, chosen by SensitiveChecks)
 */
object MarkCompletion {

    /** What asking X's embed for one post's mark gave, as FxTwitterSource.Whole tells a whole text. */
    sealed interface Answer {
        /** possibly_sensitive, read on the post's own answer. */
        data class Known(val sensitive: Boolean) : Answer
        /** Deleted, withheld or age restricted: the embed will not give it, now or later. */
        data object Gone : Answer
        /** A transport failure, a 5xx, or an answer without the key: worth asking again. */
        data object Unavailable : Answer
    }

    class Done(
        /** The marks read, by status id. */
        val marks: Map<String, Boolean>,
        /** Ids the embed no longer serves: their media stay covered, settled for the session. */
        val gone: Set<String>,
        /** Ids asked without an answer, or left when the pass gave up: "Couldn't check". */
        val unanswered: Set<String>,
        val asked: Int
    )

    /** A pass stops early when this many answers in a row failed: X's embed is down. */
    private const val GIVE_UP_AFTER = 3

    /** Posts asked at once, as ArchiveSource.PARALLEL. */
    private const val PARALLEL = 4

    /**
     * Asks [ask] for the marks of up to [limit] of [ids] not in [settled], and adds to [settled] the ids that got a
     * final answer. Every id of [ids] the pass does not settle and does not leave for the next pass is unanswered,
     * so a caller never waits on an id forever.
     */
    suspend fun run(
        ids: List<String>,
        settled: MutableSet<String>,
        limit: Int,
        ask: suspend (String) -> Answer
    ): Done {
        val suspects = LinkedHashSet<String>()
        val unanswered = HashSet<String>()
        for (id in ids) {
            // A status id is digits: anything else has no answer to ask for.
            if (id.isNotEmpty() && id.all(Char::isDigit) && id !in settled) suspects += id else unanswered += id
        }
        val asking = suspects.take(limit)

        val answers = LinkedHashMap<String, Boolean>()
        val gone = LinkedHashSet<String>()
        var inARow = 0
        var asked = 0
        // PARALLEL at a time and their answers in order, as the archives read theirs:
        // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/archive/ArchiveSource.kt#readAll
        for (batch in asking.chunked(PARALLEL)) {
            asked += batch.size
            val reads = coroutineScope { batch.map { id -> async { id to ask(id) } }.awaitAll() }
            for ((id, read) in reads) {
                when (read) {
                    is Answer.Known -> { answers[id] = read.sensitive; inARow = 0 }
                    Answer.Gone -> { gone += id; inARow = 0 }
                    Answer.Unavailable -> { unanswered += id; inARow++ }
                }
            }
            if (inARow >= GIVE_UP_AFTER) {
                // The embed is down: the rest of this pass is not asked, and says so rather than waiting.
                unanswered += suspects.drop(asked)
                break
            }
        }
        // Only with the answers handed over: a pass stopped midway loses them, and its posts have to be asked again.
        settled += answers.keys
        settled += gone
        return Done(answers, gone, unanswered, asked)
    }
}

/**
 * The marks of the posts on screen whose source gave none, and of every post left out. A card whose media wait asks
 * for its post's mark while it is composed (on screen or about to be) and lets go when it leaves; a pass of
 * [MarkCompletion] runs while some card waits, never with nothing on screen, so nothing is read with the app closed.
 * A definitive answer is kept on disk and in the stored posts ([settle]), so it is never asked twice; a post read
 * sensitive leaves Liked and Archived too ([forget]).
 *
 * The store is MTGA's ReadMarks: ids in a JSON file, a StateFlow of them, each change written through
 * writeTextAtomically on the IO dispatcher, bounded to [MAX_IDS] with the lowest (oldest) ids dropped first.
 * https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/data/read/ReadMarks.kt#ReadMarks
 * not ported: markReadIfOld, load, markReadBeforeLastVisit, markRead (read marks; here [read] loads at construction as PostMarks does, and the ids come from [want] and [leftOut])
 */
class SensitiveChecks(
    private val ask: suspend (String) -> MarkCompletion.Answer,
    /** Writes definitive marks into the stored posts (FeedCache.settleMarks). */
    private val settle: suspend (Map<String, Boolean>) -> Unit = {},
    /** Takes posts read sensitive out of Liked and Archived. */
    private val forget: (Set<String>) -> Unit = {},
    private val file: File? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {

    /** Where a post's mark stands. */
    enum class Check { CHECKING, FAILED, CLEAR, SENSITIVE }

    private val json = Json { ignoreUnknownKeys = true }
    private val writing = Mutex()
    private var stored: Map<String, Boolean> = read()

    private val _marks = MutableStateFlow(stored.mapValues { (_, sensitive) -> if (sensitive) Check.SENSITIVE else Check.CLEAR })
    val marks: StateFlow<Map<String, Check>> = _marks.asStateFlow()

    /** Ids with a final answer this session, as CutCompletion's settled set. */
    private val settled = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    /** How many cards on screen wait for each id. */
    private val onScreen = HashMap<String, Int>()
    private var job: Job? = null

    /** The mark read for [id]: true, false, or null while none is known. */
    fun known(id: String): Boolean? = when (_marks.value[id]) {
        Check.SENSITIVE -> true
        Check.CLEAR -> false
        else -> null
    }

    /** A card waiting for [id]'s mark is on screen: its mark is read unless it is known or failed. */
    @Synchronized
    fun want(id: String) {
        onScreen[id] = (onScreen[id] ?: 0) + 1
        if (_marks.value[id] == null) _marks.update { it + (id to Check.CHECKING) }
        start()
    }

    /** The card left the screen. With no card waiting, the pass under way stops. */
    @Synchronized
    fun release(id: String) {
        val left = (onScreen[id] ?: 0) - 1
        if (left > 0) onScreen[id] = left else onScreen.remove(id)
        if (onScreen.isEmpty()) {
            job?.cancel()
            job = null
        }
    }

    /** Try again on "Couldn't check": [id] is asked once more. */
    @Synchronized
    fun retry(id: String) {
        if (_marks.value[id] != Check.FAILED) return
        settled -= id
        _marks.update { it + (id to Check.CHECKING) }
        start()
    }

    /** Posts a source marked sensitive and the repository left out: known so everywhere, Liked and Archived too. */
    fun leftOut(ids: Set<String>) {
        val fresh = ids.filterTo(HashSet()) { _marks.value[it] != Check.SENSITIVE }
        if (fresh.isEmpty()) return
        _marks.update { current -> current + fresh.associateWith { Check.SENSITIVE } }
        forget(fresh)
        scope.launch { add(fresh.associateWith { true }) }
    }

    @Synchronized
    private fun start() {
        if (job?.isActive == true) return
        job = scope.launch { drain() }
    }

    private suspend fun drain() {
        while (true) {
            val waiting = synchronized(this) {
                val ids = onScreen.keys.filter { _marks.value[it] == Check.CHECKING }
                // Cleared under the lock, so a card that asks right after starts a new pass.
                if (ids.isEmpty()) job = null
                ids
            }
            if (waiting.isEmpty()) return
            val done = MarkCompletion.run(waiting, settled, CHECK_PER_PASS, ask)
            val failed = done.gone + done.unanswered
            if (failed.isNotEmpty()) _marks.update { it + failed.associateWith { Check.FAILED } }
            if (done.marks.isNotEmpty()) {
                _marks.update { current -> current + done.marks.mapValues { (_, sensitive) -> if (sensitive) Check.SENSITIVE else Check.CLEAR } }
                forget(done.marks.filterValues { it }.keys)
                settle(done.marks)
                add(done.marks)
            }
        }
    }

    /** ReadMarks.add over a map: merged, bounded, written once, one write at a time. */
    private suspend fun add(ids: Map<String, Boolean>) {
        if (ids.isEmpty()) return
        val merged = synchronized(this) { trim(stored + ids).also { stored = it } }
        val target = file ?: return
        withContext(Dispatchers.IO) {
            writing.withLock { runCatching { target.writeTextAtomically(json.encodeToString(MARKS, merged)) } }
        }
    }

    private fun read(): Map<String, Boolean> =
        file?.let { runCatching { json.decodeFromString(MARKS, it.readText()) }.getOrNull() } ?: emptyMap()

    companion object {
        /** Ids asked per pass, CutCompletion's CUT_PER_PASS. */
        const val CHECK_PER_PASS = 15

        /** ReadMarks' bound: more than any cache holds, still small enough to write in one go. */
        const val MAX_IDS = 20_000

        private val MARKS = MapSerializer(String.serializer(), Boolean.serializer())

        /** ReadMarks.trim over a map: post ids are snowflakes, so the lowest is the oldest and goes first. */
        internal fun trim(ids: Map<String, Boolean>, max: Int = MAX_IDS): Map<String, Boolean> {
            if (ids.size <= max) return ids
            return ids.entries.sortedByDescending { it.key.toLongOrNull() ?: 0L }.take(max).associate { it.key to it.value }
        }

        /**
         * The mark from X's embed (cdn.syndication.twimg.com/tweet-result), the reader the archives use, unthrottled
         * as theirs (a CDN made for pages that embed many posts; a pass asks one at a time), else from FxTwitter, see
         * SyndicationSource.read. An answer without the key is no answer: the media stay covered.
         */
        fun fromSyndication(syndication: SyndicationSource): suspend (String) -> MarkCompletion.Answer = { id ->
            when (val read = syndication.read(id, throttled = false)) {
                is SyndicationSource.Read.Found -> read.post.sensitive?.let { MarkCompletion.Answer.Known(it) } ?: MarkCompletion.Answer.Unavailable
                SyndicationSource.Read.Gone, SyndicationSource.Read.Missing -> MarkCompletion.Answer.Gone
                SyndicationSource.Read.Failed -> MarkCompletion.Answer.Unavailable
            }
        }
    }
}
