package com.mtga.app.data.archive

import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import com.mtga.app.core.common.writeTextAtomically
import android.content.Context
import android.os.SystemClock
import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.Outcome
import com.mtga.app.core.common.errorOrNull
import com.mtga.app.core.common.map
import com.mtga.app.core.common.valueOrNull
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.core.model.ArchiveCursor
import com.mtga.app.core.network.ErrorMapper
import com.mtga.app.core.network.SingleFlight
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.Post
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.xcom.SyndicationSource
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/**
 * An account's older posts, past what any source pages to: X shows a logged
 * out visitor about five posts, Nitter pages only so deep. Post ids cannot
 * be guessed (a snowflake holds its time to the millisecond, then a worker
 * and a counter), but web archives keep the addresses of posts people saved:
 *
 * - the Internet Archive's index of x.com and twitter.com status pages, deep
 *   and wide for known accounts, a few weeks behind;
 * - DuckDuckGo's results for the account's status pages, the latest weeks.
 *
 * Each post is then read from X's embed CDN by its id (SyndicationSource),
 * with its media, so nothing needs to be saved to be read again while the
 * post exists. The id list is asked once per account and kept for a while.
 *
 * Each list is its own setting. A list kept from a lookup that did not ask a
 * list switched on since is asked again; one asked of a list switched off
 * since is kept until it expires, it costs no request.
 */
class ArchiveSource(
    context: Context,
    private val client: HttpClient,
    private val syndication: SyndicationSource,
    private val log: RequestLog,
    private val settings: SettingsStore
) {

    /** [asked] names the lists the lookup asked, [ARCHIVE] and [DUCKDUCKGO]. */
    private class Known(val atMillis: Long, val ids: List<Long>, val asked: Set<String>)

    // Known's ids and its time, each with the error that Paging's LoadResult keeps apart from a page:
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/archive/ArchiveSource.kt#Known
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/paging/paging-common/src/commonMain/kotlin/androidx/paging/PagingSource.kt#Error
    /**
     * What a lookup gives: the ids, newest first, and [error] when the archive
     * did not answer whole. The [ids] are then what DuckDuckGo and an older
     * lookup know, and their last one is not the account's end.
     */
    private class Found(val ids: List<Long>, val error: AppError? = null)

    /** A lookup not kept for the day, at [atMillis] of the clock since boot: it failed, or no list [asked] knows a post. */
    private class Failed(val atMillis: Long, val found: Found, val asked: Set<String>)

    private val known = ConcurrentHashMap<String, Known>()
    private val failedAt = ConcurrentHashMap<String, Failed>()
    /**
     * Ids X's CDN said are gone (deleted, withheld, age restricted), per
     * account: never asked again. Before 2.15.0 the same five deleted posts
     * were read again at every refresh.
     */
    private val gone = ConcurrentHashMap<String, MutableSet<Long>>()
    /**
     * Ids FxTwitter answered 404 for on every try while X's CDN refused: left
     * out until the app starts again, never written, since its 404s come in
     * bursts.
     */
    private val notFound = java.util.Collections.newSetFromMap(ConcurrentHashMap<Long, Boolean>())
    private val reading = Semaphore(PARALLEL)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flight = SingleFlight<String, Found>(scope)
    private val folder = File(context.filesDir, "archive").apply { mkdirs() }

    /**
     * Starts asking the archives for [handle]'s ids, without waiting: done
     * when a profile opens, so the list is ready by the time the reader
     * reaches the end of what the other sources give. The archive's index
     * can take a minute to answer.
     */
    fun warm(handle: String) {
        scope.launch { runCatching { ids(handle) } }
    }

    /**
     * A page of the account's posts older than [below], those the phone holds
     * ([held]) left out, and where the next starts. A failure when the archive
     * did not answer and nothing older is known, or when no post could be
     * read: the caller's cursor stays, and the same page is asked again later,
     * as Paging keeps an error apart from a page without a next key:
     * https://raw.githubusercontent.com/androidx/androidx/androidx-main/paging/paging-common/src/commonMain/kotlin/androidx/paging/PagingSource.kt#LoadResult
     *
     * Posts marked sensitive are given, for the caller to leave out and to
     * know, and do not fill a page.
     */
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/archive/ArchiveSource.kt#page
    suspend fun page(handle: String, below: Long, held: Set<String> = emptySet()): Outcome<Feed> = withContext(Dispatchers.IO) {
        val found = ids(handle)
        val ids = found.ids
        val dropped = goneFor(handle)
        var cursor = below
        val read = mutableListOf<Post>()
        var asked = 0
        var failed = 0
        val unread = AppError.InstanceError(SyndicationSource.HOST, 0)
        // A batch where every post is gone (deleted, age restricted),
        // sensitive or unread is not the end: the next batch is tried, a few
        // times at most.
        repeat(EMPTY_BATCHES_TRIED) {
            val batch = ids.filter { it < cursor && it !in dropped && it !in notFound && it.toString() !in held }.take(PAGE)
            if (batch.isEmpty()) {
                log.record(
                    RequestLog.Kind.PAGE, "archive/$handle",
                    when {
                        found.error != null -> "archive: it did not answer, asked again later"
                        failed > 0 -> "archive: the last posts could not be read, asked again later"
                        ids.isEmpty() -> "archive: no post ids known for this account"
                        else -> "archive: nothing older known, the end"
                    },
                    detail = "below ${java.time.Instant.ofEpochMilli((cursor shr 22) + 1_288_834_974_657L)}"
                )
                val error = found.error ?: unread.takeIf { failed > 0 }
                return@withContext when {
                    error == null -> Outcome.Success(feed(handle, read, null))
                    read.isEmpty() -> Outcome.Failure(error)
                    // The sensitive posts are known from here on: asked again
                    // from the same place, what is left is the failure.
                    else -> Outcome.Success(feed(handle, read, ArchiveCursor.of(below)))
                }
            }
            val started = System.currentTimeMillis()
            val (posts, missed) = readAll(handle, batch)
            read += posts
            asked += batch.size
            failed += missed
            cursor = batch.min()
            val more = found.error != null || ids.any { it < cursor }
            log.record(
                RequestLog.Kind.PAGE, "archive/$handle", "archive: ${posts.size} of ${batch.size} posts read",
                durationMillis = System.currentTimeMillis() - started,
                detail = "from ${java.time.Instant.ofEpochMilli((batch.max() shr 22) + 1_288_834_974_657L)} | ${ids.count { it < cursor }} older known"
            )
            if (posts.any { it.sensitive != true }) {
                return@withContext Outcome.Success(feed(handle, read, if (more) ArchiveCursor.of(cursor) else null))
            }
        }
        // Unread posts at the list's end are asked again, not passed over.
        val next = if (failed > 0 && ids.none { it < cursor }) below else cursor
        if (failed == asked) Outcome.Failure(unread) else Outcome.Success(feed(handle, read, ArchiveCursor.of(next)))
    }

    /**
     * The account's posts the archives know and the phone does not hold yet,
     * newest first, between [sinceMillis] and [untilMillis], [max] at most: what a refresh
     * adds to fill the gaps the other sources leave. The next pass goes on
     * where this one stopped, the posts it added being held by then.
     */
    suspend fun fill(handle: String, held: Set<String>, sinceMillis: Long, untilMillis: Long, max: Int): List<Post> = withContext(Dispatchers.IO) {
        val ids = ids(handle).ids
        val dropped = goneFor(handle)
        val missing = ids.asSequence()
            .filter { ((it shr 22) + 1_288_834_974_657L) in sinceMillis..untilMillis }
            .filter { it.toString() !in held && it !in dropped && it !in notFound }
            .take(max)
            .toList()
        if (missing.isEmpty()) {
            log.record(RequestLog.Kind.PAGE, "archive/$handle", "archive: no gap to fill", detail = "${ids.size} ids known | ${dropped.size} gone")
            return@withContext emptyList()
        }
        val started = System.currentTimeMillis()
        val posts = readAll(handle, missing).first
        log.record(
            RequestLog.Kind.PAGE, "archive/$handle", "archive: ${posts.size} of ${missing.size} missing posts read",
            durationMillis = System.currentTimeMillis() - started,
            detail = "newest ${java.time.Instant.ofEpochMilli((missing.max() shr 22) + 1_288_834_974_657L)}, oldest ${java.time.Instant.ofEpochMilli((missing.min() shr 22) + 1_288_834_974_657L)}"
        )
        posts
    }

    /**
     * Reads [ids] from X's CDN, 4 at a time, and remembers those that are
     * gone. A post by someone else (an address that named the wrong account)
     * will never be this account's either. The whole text of a long post is
     * asked of FxTwitter only while that source is on. With the posts, how
     * many reads failed, worth asking again.
     */
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/archive/ArchiveSource.kt#readAll
    private suspend fun readAll(handle: String, ids: List<Long>): Pair<List<Post>, Int> {
        val longText = settings.current.useFxTwitter
        val reads = coroutineScope {
            ids.map { id -> async { id to reading.withPermit { syndication.read(id.toString(), throttled = false, completeLongText = longText) } } }.awaitAll()
        }
        val posts = mutableListOf<Post>()
        val newlyGone = mutableListOf<Long>()
        for ((id, read) in reads) {
            when (read) {
                is SyndicationSource.Read.Found ->
                    if (read.post.authorHandle.equals(handle, ignoreCase = true)) posts += read.post else newlyGone += id
                SyndicationSource.Read.Gone -> newlyGone += id
                SyndicationSource.Read.Missing -> notFound += id
                SyndicationSource.Read.Failed -> Unit
            }
        }
        val missing = reads.count { (_, read) -> read is SyndicationSource.Read.Missing }
        if (missing > 0) log.record(RequestLog.Kind.PAGE, "archive/$handle", "archive: $missing posts not found, not asked again before the next start")
        if (newlyGone.isNotEmpty()) {
            val set = goneFor(handle)
            set += newlyGone
            runCatching { File(folder, "${handle.lowercase()}.gone").writeTextAtomically(set.joinToString("\n")) }
            log.record(RequestLog.Kind.PAGE, "archive/$handle", "archive: ${newlyGone.size} posts gone, not asked again", detail = "${set.size} gone in all")
        }
        return posts to reads.count { (_, read) -> read is SyndicationSource.Read.Failed }
    }

    private fun goneFor(handle: String): MutableSet<Long> =
        gone.getOrPut(handle.lowercase()) {
            val stored = runCatching { File(folder, "${handle.lowercase()}.gone").readLines().mapNotNull { it.trim().toLongOrNull() } }.getOrDefault(emptyList())
            java.util.Collections.newSetFromMap(ConcurrentHashMap<Long, Boolean>()).apply { addAll(stored) }
        }

    private fun feed(handle: String, posts: List<Post>, next: String?) = Feed(
        handle = handle,
        // Blank: the stored profile keeps its name.
        displayName = "",
        posts = posts.sortedByDescending { it.publishedAtMillis },
        fetchedFromHost = SyndicationSource.HOST,
        fetchedAtMillis = System.currentTimeMillis(),
        nextCursor = next
    )

    /**
     * Every id the archives know for [handle], newest first. Kept a day in
     * memory and on disk; one lookup at a time per account. One that failed or
     * found no id waits a quarter of an hour, its result told again meanwhile.
     */
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/archive/ArchiveSource.kt#ids
    private suspend fun ids(handle: String): Found {
        val key = handle.lowercase()
        val now = System.currentTimeMillis()
        val wanted = wanted()
        if (wanted.isEmpty()) return Found(emptyList())
        fun usable(entry: Known?) = entry?.takeIf { now - it.atMillis < KEEP_MS && it.asked.containsAll(wanted) }
        usable(known[key])?.let { return Found(it.ids) }
        usable(stored(key))?.let { known[key] = it; return Found(it.ids) }
        failedAt[key]?.takeIf { SystemClock.elapsedRealtime() - it.atMillis < RETRY_AFTER_MS && it.asked.containsAll(wanted) }?.let { return it.found }
        // One lookup in flight per key, in this class's own scope: it is a warm-up meant
        // to finish, so a profile closed and opened again joins the lookup still running
        // instead of starting a second one (two index calls of 13 to 60 s each made the
        // archive answer 503). A lookup that throws resolves to null: a failure, and the
        // next call asks again.
        return flight.run(key) { lookUp(handle, wanted) } ?: withOlder(key, emptyList(), AppError.InstanceError(ARCHIVE_HOST, 0))
    }

    // usable's entries whatever their age: https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/archive/ArchiveSource.kt#ids
    /** The [ids] a failed lookup still found, with those of an older one still in memory or on disk. */
    private fun withOlder(key: String, ids: List<Long>, error: AppError): Found =
        Found((ids + (known[key] ?: stored(key))?.ids.orEmpty()).distinct().sortedDescending(), error)

    /** The lists switched on. */
    private fun wanted(): Set<String> = buildSet {
        if (settings.current.olderFromArchives) add(ARCHIVE)
        if (settings.current.useDuckDuckGo) add(DUCKDUCKGO)
    }

    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/archive/ArchiveSource.kt#lookUp
    private suspend fun lookUp(handle: String, wanted: Set<String>): Found {
        val key = handle.lowercase()
        val archive = ARCHIVE in wanted
        val duck = DUCKDUCKGO in wanted
        // The lookups at once: the archive's index can take many seconds.
        // Null for a list switched off.
        val answers = coroutineScope {
            listOf(
                async { if (archive) read(ARCHIVE_HOST, cdx("x.com", handle)).map { ArchiveIds.fromCdx(it, handle) } else null },
                async { if (archive) read(ARCHIVE_HOST, cdx("twitter.com", handle)).map { ArchiveIds.fromCdx(it, handle) } else null },
                async { if (duck) read(DUCKDUCKGO_HOST, "https://$DUCKDUCKGO_HOST/html/?q=site%3Ax.com%2F$handle%2Fstatus", tries = 1).map { ArchiveIds.fromLinks(it, handle) } else null }
            ).awaitAll()
        }
        val (onX, onTwitter, onSearch) = answers.map { it?.valueOrNull().orEmpty() }
        val found = onX + onTwitter + onSearch
        // Only the archive's two lists go down to an account's first posts:
        // without both, DuckDuckGo's latest weeks are no whole list. It is
        // the whole one for a reader who switched the archive off.
        val error = (if (archive) answers.take(2) else answers).firstNotNullOfOrNull { it?.errorOrNull() }
        // What each source brought, and what only DuckDuckGo knew: the latest
        // weeks the archive has not caught yet.
        log.record(
            RequestLog.Kind.LIST, "archive/$handle", "archive: ids by source",
            detail = (if (archive) "archive x.com ${onX.size}, archive twitter.com ${onTwitter.size}" else "Internet Archive off") +
                ", " + (if (duck) "DuckDuckGo ${onSearch.size} (${(onSearch - onX - onTwitter).size} only there)" else "DuckDuckGo off")
        )
        val ids = ArchiveIds.plausible(found, System.currentTimeMillis())
        log.record(RequestLog.Kind.LIST, "archive/$handle", "archive: ${ids.size} post ids known" + if (error != null) ", the list is not whole" else "")
        val result = if (error != null) withOlder(key, ids, error) else Found(ids)
        if (error != null || ids.isEmpty()) {
            failedAt[key] = Failed(SystemClock.elapsedRealtime(), result, wanted)
        } else {
            failedAt.remove(key)
            val entry = Known(System.currentTimeMillis(), ids, wanted)
            known[key] = entry
            runCatching { File(folder, "$key.txt").writeTextAtomically("${entry.atMillis}|${wanted.joinToString(",")}\n" + ids.joinToString("\n")) }
        }
        return result
    }

    /** A file written before 2.15.0 has no list names: both were asked then. */
    private fun stored(key: String): Known? = runCatching {
        val lines = File(folder, "$key.txt").readLines()
        val head = lines.first()
        val asked = if ('|' in head) head.substringAfter('|').split(',').filter { it.isNotBlank() }.toSet() else setOf(ARCHIVE, DUCKDUCKGO)
        Known(head.substringBefore('|').toLong(), lines.drop(1).mapNotNull { it.toLongOrNull() }, asked)
    }.getOrNull()

    /**
     * The index sorts addresses as text, so the newest ids come last; a
     * negative limit takes the rows from the end, the newest when an account
     * has more than the limit.
     */
    private fun cdx(host: String, handle: String) =
        "https://$ARCHIVE_HOST/cdx/search/cdx?url=$host/$handle/status/*&output=json&fl=original&collapse=urlkey&limit=-$CDX_LIMIT"

    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/archive/ArchiveSource.kt#read
    /** A slow answer is tried again once: the archive's index is often just busy. */
    private suspend fun read(host: String, url: String, tries: Int = 2): Outcome<String> {
        repeat(tries - 1) { readOnce(host, url).let { if (it is Outcome.Success) return it } }
        return readOnce(host, url)
    }

    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/archive/ArchiveSource.kt#readOnce
    private suspend fun readOnce(host: String, url: String): Outcome<String> {
        val started = System.currentTimeMillis()
        return try {
            val response = client.get(url) {
                header("User-Agent", BROWSER_USER_AGENT)
                header("Accept", "text/html,application/json")
                timeout {
                    requestTimeoutMillis = LOOKUP_TIMEOUT_MS
                    socketTimeoutMillis = LOOKUP_TIMEOUT_MS
                }
            }
            val body = response.bodyAsText()
            log.record(
                RequestLog.Kind.LIST, url, if (response.status.value == 200) "ok" else "http ${response.status.value}",
                httpStatus = response.status.value, bodyBytes = body.length,
                durationMillis = System.currentTimeMillis() - started
            )
            if (response.status.value == 200) Outcome.Success(body)
            else Outcome.Failure(ErrorMapper.fromResponse(host, response) ?: AppError.InstanceError(host, response.status.value))
        } catch (failure: Throwable) {
            if (failure is CancellationException) throw failure
            log.record(RequestLog.Kind.LIST, url, "transport failure", durationMillis = System.currentTimeMillis() - started, detail = failure.toString())
            Outcome.Failure(ErrorMapper.fromThrowable(host, failure))
        }
    }

    companion object {
        const val PAGE = 12
        private const val ARCHIVE = "archive"
        private const val DUCKDUCKGO = "duckduckgo"
        private const val ARCHIVE_HOST = "web.archive.org"
        private const val DUCKDUCKGO_HOST = "html.duckduckgo.com"
        private const val PARALLEL = 4
        private const val EMPTY_BATCHES_TRIED = 3
        private const val CDX_LIMIT = 20_000
        private const val KEEP_MS = 24 * 60 * 60_000L
        private const val LOOKUP_TIMEOUT_MS = 60_000L
        private const val RETRY_AFTER_MS = 15 * 60_000L
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    }
}

/** Post ids out of what the archives answer. Pure, tested. */
internal object ArchiveIds {

    /** The Internet Archive's CDX answer: a JSON list of rows holding the original address. */
    fun fromCdx(body: String, handle: String): Set<Long> = fromLinks(body, handle)

    /**
     * Every "<handle>/status/<id>" in a page, whatever the host and the case,
     * links written for an address bar (%2F) included. A plain search: a
     * case blind pattern over the archive's 2.6 MB answer for a busy account
     * took about a minute on a phone.
     */
    fun fromLinks(body: String, handle: String): Set<Long> {
        val text = (if ('%' in body) body.replace("%2F", "/").replace("%2f", "/") else body).lowercase()
        val needle = handle.lowercase() + "/status"
        val ids = HashSet<Long>()
        var at = text.indexOf(needle)
        while (at >= 0) {
            val before = if (at == 0) '/' else text[at - 1]
            var i = at + needle.length
            if (text.startsWith("es", i)) i += 2
            if ((before == '/' || before == '"' || before == '\'') && i < text.length && text[i] == '/') {
                val start = ++i
                while (i < text.length && text[i].isDigit() && i - start <= MAX_DIGITS) i++
                if (i - start in MIN_DIGITS..MAX_DIGITS) text.substring(start, i).toLongOrNull()?.let(ids::add)
            }
            at = text.indexOf(needle, at + needle.length)
        }
        return ids
    }

    /**
     * Newest first, keeping only ids whose time is possible: a mistyped or
     * padded id in an archived address would otherwise land in 2100.
     */
    fun plausible(ids: Set<Long>, nowMillis: Long): List<Long> =
        ids.filter { id ->
            val at = (id shr 22) + 1_288_834_974_657L
            id < 100_000_000_000_000L || at in EPOCH..(nowMillis + DAY)
        }.sortedDescending()

    private const val MIN_DIGITS = 6
    private const val MAX_DIGITS = 20
    private const val EPOCH = 1_288_834_974_657L
    private const val DAY = 86_400_000L
}
