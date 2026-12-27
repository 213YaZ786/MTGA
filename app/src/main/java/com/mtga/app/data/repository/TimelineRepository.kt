package com.mtga.app.data.repository

import android.os.SystemClock
import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.Outcome
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.Post
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.xcom.XComSource
import kotlinx.coroutines.async
import com.mtga.app.core.system.LoadingNotice
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Everything you follow, merged into one stream.
 *
 * Cache first, then network. The reader sees content immediately and watches it
 * update, rather than staring at a spinner while several instances are polled.
 * When a fetch fails the cached posts stay on screen and the failure is
 * reported per account, because losing one account is not losing the timeline.
 */
class TimelineRepository(
    private val accounts: AccountStore,
    private val feeds: FeedRepository,
    private val cache: FeedCache,
    private val xcom: XComSource,
    private val settings: SettingsStore,
    private val notice: LoadingNotice
) {

    /** When an account whose page failed may be asked again, by its lowercased handle, on the clock since boot. */
    private val retryAfter = ConcurrentHashMap<String, Long>()

    data class Merged(
        val posts: List<Post> = emptyList(),
        val errors: Map<String, AppError> = emptyMap(),
        val fromCache: Boolean = false,
        val oldestFetchedAtMillis: Long? = null,
        val canLoadMore: Boolean = false,
        /** Posts [loadMore] brought into the cache, those an account hides included: a page of them is no failure. */
        val added: Int = 0
    )

    /** Null means every account, which is Home with no folder chosen. */
    private fun handlesIn(folder: String?): List<String> =
        accounts.accounts.value.filter { folder == null || it.folder == folder }.map { it.handle }

    /**
     * Fills every account's gaps from the archives, two accounts at a time,
     * see FeedRepository.fillGaps. Returns how many posts were added.
     */
    suspend fun fillGaps(folder: String? = null): Int = notice.during("Looking up older posts") {
        coroutineScope {
            val gate = Semaphore(FILL_PARALLEL)
            handlesIn(folder).map { handle ->
                async { gate.withPermit { runCatching { feeds.fillGaps(handle) }.getOrDefault(0) } }
            }.awaitAll().sum()
        }
    }

    // cached's own lines, the posts passed through each account's tuners (requests.md point 89):
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/repository/TimelineRepository.kt#cached
    /** What [loaded] feeds show, each without what its own account hides: a repost hidden for one still shows from another. */
    private fun shown(loaded: List<Feed>): List<Post> =
        loaded.flatMap { FeedTuner.of(accounts.accounts.value, it.handle).tune(it.posts) }

    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/repository/TimelineRepository.kt#cached
    /**
     * Every stored post of every account, what they hide included: automatic saving keeps one mark for all, and it must
     * not pass a post it was never given.
     */
    suspend fun stored(): List<Post> {
        val loaded = handlesIn(null).mapNotNull { cache.read(it) }
        return merge(loaded.flatMap { it.posts })
    }

    /** Instant, offline, no network touched. [folder] as in [handlesIn]. */
    suspend fun cached(folder: String? = null): Merged {
        val handles = handlesIn(folder)
        if (handles.isEmpty()) return Merged()

        val loaded = handles.mapNotNull { cache.read(it) }
        return Merged(
            posts = merge(shown(loaded)),
            fromCache = true,
            oldestFetchedAtMillis = loaded.minOfOrNull { it.fetchedAtMillis },
            canLoadMore = loaded.any { it.nextCursor != null }
        )
    }

    /**
     * Fetches followed accounts, a few at a time, and returns the whole merged
     * timeline.
     *
     * [only] narrows the fetch to those handles, lowercased, and leaves every
     * other account to its cache. Following one account then costs one read,
     * not a pass over the whole list against a fragile host. Null fetches all.
     *
     * The concurrency limit is the point. Firing twenty simultaneous requests at
     * a single surviving instance is the fastest way to get rate limited, and
     * the pool's backoff would then punish every later read. Two at a time is
     * the count fillGaps already runs with, and HostThrottle still spaces the
     * requests to any one host, so a pair of accounts never asks a host faster
     * than one account did. Squawker reads its subscriptions in parallel
     * groups the same way
     * (https://github.com/j-fbriere/squawker/blob/master/lib/group/_feed.dart,
     * MIT). It stops at the first rate limit, which is not needed here: a
     * host in cooldown makes HostThrottle.acquire refuse at once, and the
     * account falls through to its next source without sending anything.
     *
     * x.com heads are read first when that source is on, and [onHeads] is
     * called once they are in the cache, so Home repaints before the slower
     * feeds answer. It is the order of the profile screen
     * (FeedViewModel.refresh, MTGA's own).
     */
    suspend fun refresh(
        only: Set<String>? = null,
        folder: String? = null,
        onHeads: suspend () -> Unit = {},
        onProgress: (done: Int, total: Int, accounts: Int) -> Unit = { _, _, _ -> }
    ): Merged = coroutineScope {
        val handles = handlesIn(folder)
        if (handles.isEmpty()) return@coroutineScope Merged()

        val targets = if (only == null) handles else handles.filter { it.lowercase() in only }

        val gate = Semaphore(MAX_PARALLEL_FETCHES)
        // One step per account in each phase: the heads, then the feeds.
        val total = targets.size * (if (settings.current.useXcomDirect) 2 else 1)
        val finished = java.util.concurrent.atomic.AtomicInteger(0)
        // done and total are steps (the ring's fill); accounts is how many accounts the steps are made of.
        onProgress(0, total, targets.size)

        val errors = mutableMapOf<String, AppError>()
        var oldest: Long? = null
        var more = false

        // The head of the feed comes from X itself when that is switched on.
        // It is the only source that cannot be a stale re-serving of someone
        // else's parse, and the cache merges it with whatever the instances
        // provide for depth.
        //
        // A fresh head means the account is readable, so a failure on the
        // depth side is not reported as the account failing. Before 1.3.4 the
        // error was removed here, before the loop below had recorded it, so
        // the removal did nothing and Home flagged accounts that had just
        // updated.
        val headOk = mutableSetOf<String>()
        if (settings.current.useXcomDirect) {
            // Through the repository, which knows whether x.com is on. The
            // reads run two at a time and the cache is written one account
            // after the other.
            val heads = targets.map { handle ->
                async { gate.withPermit { (handle to feeds.loadHead(handle)).also { onProgress(finished.incrementAndGet(), total, targets.size) } } }
            }.map { it.await() }
            for ((handle, head) in heads) {
                when (head) {
                    is Outcome.Success -> {
                        if (cache.append(head.value).nextCursor != null) more = true
                        headOk += handle
                    }
                    else -> Unit // instances still get their turn
                }
            }
            if (headOk.isNotEmpty()) onHeads()
        }

        val results = targets.map { handle ->
            async {
                gate.withPermit { (handle to feeds.loadFeed(handle)).also { onProgress(finished.incrementAndGet(), total, targets.size) } }
            }
        }.map { it.await() }

        for ((handle, outcome) in results) {
            when (outcome) {
                is Outcome.Success -> {
                    // Merge rather than overwrite, so a refresh does not throw
                    // away every page the reader already scrolled through.
                    val merged = cache.append(outcome.value)
                    accounts.updateDisplayName(handle, outcome.value.displayName)
                    if (merged.nextCursor != null) more = true
                    oldest = minOf(oldest ?: outcome.value.fetchedAtMillis, outcome.value.fetchedAtMillis)
                }
                is Outcome.Failure -> {
                    if (handle !in headOk) errors[handle] = outcome.error
                    cache.read(handle)?.let { if (it.nextCursor != null) more = true }
                }
            }
            // No first page (every page source failed or is off): what x.com
            // gave still goes further down through post ids.
            if (outcome !is Outcome.Success || outcome.value.posts.isEmpty()) {
                feeds.keepPaging(handle)
                cache.read(handle)?.let { if (it.nextCursor != null) more = true }
            }
        }

        // Read back from the cache rather than from this run's results, so the
        // merged view includes everything ever collected, not only what today's
        // fetch happened to return. This is what makes background polling
        // accumulate history instead of replacing it. The list is read again
        // here, so an account unfollowed during the fetch does not come back.
        val stored = handlesIn(folder).mapNotNull { cache.read(it) }

        Merged(
            posts = merge(shown(stored)),
            errors = errors,
            fromCache = false,
            oldestFetchedAtMillis = oldest,
            canLoadMore = more || stored.any { it.nextCursor != null }
        )
    }

    /**
     * Extends the merged timeline further back.
     *
     * The trick is choosing whom to ask. An account whose oldest loaded post is
     * recent is the one capping how far back the merged view can honestly go,
     * so those get paged first. Asking every account for another page instead
     * would waste requests on accounts that already reach back weeks, and with
     * one fragile instance in the pool, wasted requests are the scarce resource.
     *
     * Only the accounts of [folder] are paged. LinkedOut pages every account
     * whatever folder is on screen, which spends requests on posts the
     * reader is not looking at.
     *
     * An account whose page failed is passed over for [PAGE_RETRY_MS], or it
     * would hold its place among the accounts asked at every scroll. When the
     * accounts asked bring nothing, the next ones have their turn, a few times
     * at most. With every account waiting, they are asked again: the reader's
     * Try again.
     */
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/repository/TimelineRepository.kt#loadMore
    // The wait of one account that leaves the others alone is Feeder's (GPL-3.0), its retryAfter kept here in memory:
    // https://raw.githubusercontent.com/spacecowboy/Feeder/master/app/src/main/java/com/nononsenseapps/feeder/model/RssLocalSync.kt#L242-L265
    // not ported: syncFeed (platform: its fetch, parser and database are Feeder's; the page is read by FeedRepository.loadFeed)
    suspend fun loadMore(folder: String? = null): Merged = coroutineScope {
        val handles = handlesIn(folder)
        if (handles.isEmpty()) return@coroutineScope Merged()

        val cached = handles.mapNotNull { cache.read(it) }
        val waiting = cached
            .filter { it.nextCursor != null && it.posts.isNotEmpty() }
            .sortedByDescending { feed -> feed.oldestUnpinnedMillis() }

        if (waiting.isEmpty()) {
            return@coroutineScope Merged(
                posts = merge(shown(cached)),
                canLoadMore = false
            )
        }

        val gate = Semaphore(MAX_PARALLEL_FETCHES)
        val errors = mutableMapOf<String, AppError>()

        val now = SystemClock.elapsedRealtime()
        val ready = waiting.filter { (retryAfter[it.handle.lowercase()] ?: 0L) <= now }.ifEmpty { waiting }
        for (blocking in ready.chunked(MAX_PARALLEL_FETCHES).take(EMPTY_ROUNDS_TRIED)) {
            var added = 0
            blocking.map { feed ->
                async {
                    gate.withPermit { feed to feeds.loadFeed(feed.handle, feed.nextCursor) }
                }
            }.map { it.await() }.forEach { (feed, outcome) ->
                when (outcome) {
                    is Outcome.Success -> {
                        retryAfter.remove(feed.handle.lowercase())
                        added += cache.append(outcome.value, isPagedFetch = true).posts.size - feed.posts.size
                    }
                    is Outcome.Failure -> {
                        errors[feed.handle] = outcome.error
                        retryAfter[feed.handle.lowercase()] = SystemClock.elapsedRealtime() + PAGE_RETRY_MS
                    }
                }
            }
            if (added > 0) break
        }

        val refreshed = handles.mapNotNull { cache.read(it) }
        Merged(
            posts = merge(shown(refreshed)),
            errors = errors,
            fromCache = false,
            oldestFetchedAtMillis = refreshed.minOfOrNull { it.fetchedAtMillis },
            canLoadMore = refreshed.any { it.nextCursor != null },
            added = refreshed.sumOf { it.posts.size } - cached.sumOf { it.posts.size }
        )
    }

    /**
     * How far back this feed actually reaches, ignoring the pinned post. A pin
     * can be months old while the feed has only been read back an hour, and
     * counting it made the account look already deep, so it was never chosen
     * for the next page and its older posts were never fetched.
     */
    private fun Feed.oldestUnpinnedMillis(): Long =
        posts.filterNot { it.isPinned }.minOfOrNull { it.publishedAtMillis }
            ?: posts.minOfOrNull { it.publishedAtMillis }
            ?: Long.MAX_VALUE

    /**
     * Pinned posts first, then newest first, deduplicated. Until 2.4.8 a pin
     * lost its pin here and fell to its own date, which for a pin that is
     * months old means the very bottom of Home. The author's choice is now
     * honoured across accounts too, so every followed account's pin sits at
     * the top, each still labelled "Pinned" on its card.
     */
    private fun merge(posts: List<Post>): List<Post> =
        distinctKeepingPin(posts)
            .sortedWith(
                compareByDescending<Post> { it.isPinned }
                    .thenByDescending { it.publishedAtMillis }
            )
            .take(MAX_TIMELINE_POSTS)

    private companion object {
        /**
         * Two at a time, like FILL_PARALLEL. With a single healthy instance in
         * the pool, "parallel" means simultaneous requests to the same small
         * server, which is what earns a 429, so the count stays small and the
         * throttle paces every host anyway. loadMore pages with the same count.
         */
        const val MAX_PARALLEL_FETCHES = 2
        const val FILL_PARALLEL = 2
        const val MAX_TIMELINE_POSTS = 20_000
        /** How long an account whose page failed is passed over, TimelineViewModel's own pause after a failed page. */
        const val PAGE_RETRY_MS = 30_000L
        /** Rounds of accounts asked for one page while none brings a post, as ArchiveSource tries its empty batches. */
        const val EMPTY_ROUNDS_TRIED = 3
    }
}

// Source: kotlinlang.org, Kotlin standard library groupBy
// (https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.collections/group-by.html).
/**
 * One copy per post id, the pinned one when both are there. Split out of
 * TimelineRepository.merge (MTGA's own distinctBy) so a test can run it: the
 * same id can sit in two accounts' files, and keeping the first copy made
 * the pin depend on which file was read first.
 */
internal fun distinctKeepingPin(posts: List<Post>): List<Post> =
    posts.groupBy { it.id }.values.map { copies -> copies.firstOrNull { it.isPinned } ?: copies.first() }
