package com.mtga.app.feature.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.solvableChallenge
import com.mtga.app.core.media.AutoMediaDownloader
import com.mtga.app.core.web.ChallengeSolver
import com.mtga.app.core.model.FollowedAccount
import com.mtga.app.core.model.Post
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.ui.component.feedsToSync
import com.mtga.app.data.repository.TimelineRepository
import com.mtga.app.data.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class TimelineUiState(
    val posts: List<Post> = emptyList(),
    val loading: Boolean = false,
    val errors: Map<String, AppError> = emptyMap(),
    val followedCount: Int = 0,
    val lastUpdatedMillis: Long? = null,
    val loadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    /**
     * Set when a page request fails. Automatic prefetch stops, and the reader
     * gets a button instead. Retrying a rate limited host on a scroll gesture
     * is how a 429 turns into a fifteen minute ban.
     */
    val pagingFailed: Boolean = false,
    /** A bot check a page further down met: the pill offers it, no alert is raised for that page. */
    val pagingCheck: AppError.ChallengeRequired? = null,
    /** The folder Home shows, null for every account. */
    val folder: String? = null,
    /** Every folder, Main first. One entry means the reader has made none. */
    val folders: List<String> = emptyList(),
    /** Accounts the running refresh has finished, and how many it reads; 0 of 0 when none runs. */
    val refreshDone: Int = 0,
    val refreshTotal: Int = 0,
    /** How full the ring is, 0 to 1: the steps (heads, then feeds) over all of them. */
    val refreshFill: Float = 0f,
) {
    val isEmpty: Boolean get() = posts.isEmpty() && !loading
}

class TimelineViewModel(
    private val repository: TimelineRepository,
    private val accounts: AccountStore,
    private val settings: SettingsStore,
    private val solver: ChallengeSolver,
    private val autoDownloader: AutoMediaDownloader,
    private val feedCache: FeedCache
) : ViewModel() {

    @Volatile
    private var filling = false

    private val _state = MutableStateFlow(TimelineUiState())
    val state: StateFlow<TimelineUiState> = _state.asStateFlow()


    /**
     * One timeline operation at a time: launch, refresh, follow, unfollow,
     * paging. Each reads the cache and replaces the post list, so two running
     * together would overwrite each other, and two fetches together would
     * double the requests against a fragile host.
     */
    private val work = Mutex()

    /** Followed handles, lowercased, that the state reflects. Touched only under [work]. */
    private var known: Set<String> = emptySet()

    /** Set from a pull until it runs, so a second pull cannot queue a second pass. */
    private var fullRefreshQueued = false

    /** The folder Home shows, null for every account. Kept across launches. */
    @Volatile
    private var folder: String? = settings.current.homeFolder

    /**
     * Where each followed handle is filed and what it hides, as the state
     * reflects it. Moving an account between folders, or hiding its reposts,
     * leaves [known] unchanged, so without this the stream shown would not
     * notice. Touched only under [work].
     */
    private var filed: Map<String, FollowedAccount> = emptyMap()

    /**
     * True once a pass over every followed account, whatever its folder, has
     * finished in this run. From then on switching folders is a repaint from
     * disk. Touched only under [work].
     */
    private var everythingFetched = false

    init {
        viewModelScope.launch {
            // Paint from disk first so the timeline is readable before any
            // request goes out, then refresh over the top.
            val due = work.withLock {
                known = followedKeys()
                filed = filedIn()
                val cached = repository.cached(folder)
                _state.value = _state.value.copy(
                    posts = cached.posts,
                    followedCount = known.size,
                    lastUpdatedMillis = cached.oldestFetchedAtMillis,
                    canLoadMore = cached.canLoadMore,
                    folder = folder,
                    folders = accounts.folders.value
                )
                // Feeder's feedsToSync with a staleTime: only the accounts whose last read is older than the chosen
                // age are read, an account never read always. Each read time comes from the account's cached feed.
                // https://github.com/spacecowboy/Feeder/blob/master/app/src/main/java/com/nononsenseapps/feeder/model/RssLocalSync.kt#feedsToSync
                // not ported: the feedId and tag branches, syncLoadFeedsIfStale (see ui/component/LaunchRefresh.kt)
                feedsToSync(
                    fetchedAt = known.associateWith { feedCache.read(it)?.fetchedAtMillis },
                    frequency = settings.current.launchRefresh,
                    now = System.currentTimeMillis()
                )
            }
            if (due.isEmpty()) {
                // Nothing is due: no request goes out, and a folder switch reads nothing, as after a full pass.
                work.withLock { everythingFetched = true }
            } else {
                refresh(everything = true, only = due)
            }
        }

        // Home follows the list live. Before 1.3.1 it read the list once at
        // launch, so an account followed later stayed off Home until a restart.
        // The flow is conflated, so a burst of changes becomes one pass.
        viewModelScope.launch {
            accounts.accounts.collect { reconcile() }
        }

        // The folder list is its own flow: creating or renaming a folder
        // moves no handle, so reconcile would not see it.
        viewModelScope.launch {
            accounts.folders.collect { onFolders(it) }
        }
    }

    /**
     * [everything] reads every followed account, whichever folder is on
     * screen. The launch does that, once, so each folder is fresh when the
     * reader moves to it instead of every switch starting its own round of
     * requests. A pull reads the folder on screen, which is what was asked
     * for, at a lower cost to hosts that are already rate limiting.
     */
    fun refresh(everything: Boolean = false, only: Set<String>? = null) {
        if (_state.value.loading || fullRefreshQueued) return
        fullRefreshQueued = true
        viewModelScope.launch {
            work.withLock {
                fullRefreshQueued = false
                known = followedKeys()
                filed = filedIn()
                fetch(only = only, everything = everything)
            }
            fillGaps(everything)
        }
    }

    /**
     * After a refresh, the archives fill the gaps the other sources left,
     * and Home repaints when posts were added. In the background: the first
     * lookup of an account can take a minute. See TimelineRepository.fillGaps.
     */
    private suspend fun fillGaps(everything: Boolean) {
        if (filling) return
        filling = true
        try {
            val added = repository.fillGaps(if (everything) null else folder)
            if (added > 0) {
                val cached = repository.cached(folder)
                _state.value = _state.value.copy(posts = cached.posts, canLoadMore = cached.canLoadMore)
            }
        } finally {
            filling = false
        }
    }

    /**
     * Switches Home to another folder, from disk and at once. Only when the
     * pass over everything never finished, the launch having been offline
     * for instance, does the switch fetch the folder's own accounts.
     *
     * The repaint does not wait for [work], so a switch made while the launch
     * is still reading shows the new folder immediately rather than when the
     * last request returns. The fetch in flight paints the folder shown at
     * the moment it finishes, see [fetch].
     */
    // Turns "Hide read" on or off for one feed ("" for All), kept in settings as keepPlace is (SettingsViewModel.setKeepPlace).
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/settings/SettingsStore.kt#keepPlace
    fun setHideRead(feed: String, enabled: Boolean) =
        settings.update { it.copy(hideRead = it.hideRead + (feed to enabled)) }

    fun showFolder(name: String?) {
        if (folder == name) return
        folder = name
        settings.update { it.copy(homeFolder = name) }
        viewModelScope.launch {
            val cached = repository.cached(name)
            if (folder != name) return@launch
            _state.value = _state.value.copy(
                folder = name,
                posts = cached.posts,
                lastUpdatedMillis = cached.oldestFetchedAtMillis,
                canLoadMore = cached.canLoadMore,
                errors = errorsIn(_state.value.errors, name),
                pagingFailed = false,
                pagingCheck = null
            )
            if (_state.value.loading) return@launch
            work.withLock {
                if (everythingFetched || folder != name) return@withLock
                known = followedKeys()
                filed = filedIn()
                fetch(only = null)
            }
        }
    }

    /**
     * Takes the folder list as it is now. Costs no request. The one case that
     * touches the stream is the folder being read having gone. A rename is
     * followed, since the screen that renames also moves the Home setting to
     * the new name, and a delete falls back to every account rather than to
     * an empty Home.
     */
    private fun onFolders(names: List<String>) {
        _state.value = _state.value.copy(folders = names)
        val shown = folder ?: return
        if (shown in names) return
        showFolder(settings.current.homeFolder?.takeIf { it in names })
    }

    /**
     * Brings the state in line with the followed list. An unfollow costs no
     * request, its posts simply leave. A follow fetches that account only,
     * after showing whatever its cache already holds, for example from having
     * just opened its feed.
     */
    private suspend fun reconcile() = work.withLock {
        val current = followedKeys()
        val added = current - known
        val removed = known - current
        val placed = filedIn()
        if (added.isEmpty() && removed.isEmpty() && placed == filed) return@withLock
        known = current
        filed = placed

        val cached = repository.cached(folder)
        _state.value = _state.value.copy(
            posts = cached.posts,
            followedCount = current.size,
            canLoadMore = cached.canLoadMore,
            errors = _state.value.errors.filterKeys { it.lowercase() in current },
            lastUpdatedMillis = if (current.isEmpty()) null else _state.value.lastUpdatedMillis
        )

        if (added.isNotEmpty()) fetch(only = added)
    }

    /**
     * Runs under [work]. [only] limits the network to those handles, and the
     * errors of every other account are kept, since they were not retried.
     */
    private suspend fun fetch(only: Set<String>?, everything: Boolean = false) {
        val before = _state.value
        _state.value = before.copy(loading = true, followedCount = known.size)
        val asked = folder

        // x.com's heads are in the cache before the slower feeds answer, so
        // the folder on screen is repainted from the cache at once, as the
        // profile does (FeedViewModel.refresh). The folder is read again here
        // because it may have changed while the requests were out.
        val paintHeads: suspend () -> Unit = {
            val cached = repository.cached(folder)
            _state.value = _state.value.copy(posts = cached.posts, canLoadMore = cached.canLoadMore)
        }

        // The accounts finished, reported from the fetching coroutines: the count goes in the state for the pull's ring.
        // The text counts accounts (steps rounded down to whole accounts), the ring fills with the steps.
        val onProgress: (Int, Int, Int) -> Unit = { steps, totalSteps, accounts ->
            _state.update {
                it.copy(
                    refreshDone = if (totalSteps > 0) steps * accounts / totalSteps else 0,
                    refreshTotal = accounts,
                    refreshFill = if (totalSteps > 0) steps.toFloat() / totalSteps else 0f
                )
            }
        }

        val network = if (everything && only == null && asked != null) {
            // Two steps when a folder is on screen: its accounts first, painted
            // as soon as they are in, then everyone else. One pass over every
            // account left the reader looking at stale posts until the last
            // account of the last folder had answered.
            val shown = repository.refresh(null, asked, paintHeads, onProgress)
            if (folder == asked) _state.value = _state.value.copy(posts = shown.posts, errors = shown.errors)
            val inShown = accounts.accounts.value.filter { it.folder == asked }.map { it.handle.lowercase() }.toSet()
            val rest = known - inShown
            val others = if (rest.isEmpty()) repository.cached(null) else repository.refresh(rest, null, paintHeads, onProgress)
            others.copy(
                errors = shown.errors + others.errors,
                oldestFetchedAtMillis = listOfNotNull(shown.oldestFetchedAtMillis, others.oldestFetchedAtMillis).minOrNull()
            )
        } else {
            repository.refresh(only, if (everything) null else asked, paintHeads, onProgress)
        }
        // The launch's pass reads only the accounts that are due, the others are fresh enough: it still counts as the
        // pass over everything, so a folder switch reads nothing.
        if (everything) everythingFetched = true
        // What goes on screen is the folder shown now. It differs from what
        // was fetched after a pass over everything, and after a switch made
        // while the requests were out.
        val merged = if (everything || folder != asked) {
            repository.cached(folder).copy(errors = errorsIn(network.errors, folder))
        } else {
            network
        }

        val errors = if (only == null) {
            merged.errors
        } else {
            _state.value.errors.filterKeys { it.lowercase() !in only } + merged.errors
        }
        val lastUpdated = if (only == null) {
            merged.oldestFetchedAtMillis ?: _state.value.lastUpdatedMillis
        } else {
            // One account fetched does not make the whole timeline fresh.
            _state.value.lastUpdatedMillis ?: merged.oldestFetchedAtMillis
        }
        _state.value = _state.value.copy(
            posts = merged.posts,
            loading = false,
            refreshDone = 0,
            refreshTotal = 0,
            refreshFill = 0f,
            errors = errors,
            followedCount = known.size,
            lastUpdatedMillis = lastUpdated,
            canLoadMore = merged.canLoadMore,
            loadingMore = false,
            pagingFailed = false,
            pagingCheck = null
        )
        // Automatic media saving runs here and nowhere else, so it only ever
        // happens with Home on screen. It always sees every account: it keeps
        // a watermark on the newest post it handled, and given one folder
        // only, it would move that mark past posts of other folders it never
        // saw, which would then never be saved. What an account hides is given too, for the same reason.
        val hiding = accounts.accounts.value.any { it.hideReposts || it.hideReplies }
        autoDownloader.consider(if (!hiding && (everything || asked == null)) network.posts else repository.stored())
    }

    /** Creates the folder if it is new and returns the name to show, see AccountStore.createFolder. */
    fun createFolder(name: String): String? = accounts.createFolder(name)

    private fun followedKeys(): Set<String> =
        accounts.accounts.value.map { it.handle.lowercase() }.toSet()

    private fun filedIn(): Map<String, FollowedAccount> =
        // Without the name, which a refresh learns: only the folder and what is hidden repaint Home.
        accounts.accounts.value.associate { it.handle.lowercase() to it.copy(displayName = null) }

    /** The errors of the accounts in [folder], all of them for null. */
    private fun errorsIn(errors: Map<String, AppError>, folder: String?): Map<String, AppError> {
        if (folder == null) return errors
        val inFolder = accounts.accounts.value.filter { it.folder == folder }.map { it.handle.lowercase() }.toSet()
        return errors.filterKeys { it.lowercase() in inFolder }
    }

    /**
     * The user tapped the check pill. On success the host is cleared for the
     * session and the whole timeline is read again, since one bot check
     * usually blocked every account served by that host.
     */
    fun verify(error: AppError.ChallengeRequired) {
        viewModelScope.launch {
            val result = solver.solve(error.url, error.host, interactive = true)
            if (result is ChallengeSolver.Result.Cleared) refresh()
        }
    }

    /**
     * Called when the reader nears the bottom, and by the retry button.
     * [manual] bypasses the failure latch, so a person can insist, but a scroll
     * gesture cannot. Skipped while another operation holds the timeline, the
     * next scroll asks again.
     */
    /**
     * When the last paging attempt gave up. The whole pool is swept on every
     * attempt, so a failed attempt has just asked seven servers and re-armed
     * two bot checks. The log showed three sweeps in eight seconds, which
     * deepens the very rate limits that caused the failure. Automatic attempts
     * wait this out, a deliberate one from the reader does not.
     */
    private var pagingFailedAtMillis = 0L

    fun loadMore(manual: Boolean = false) {
        val current = _state.value
        if (current.loadingMore || current.loading || !current.canLoadMore) return
        if (current.pagingFailed && !manual) return
        if (!manual &&
            System.currentTimeMillis() - pagingFailedAtMillis < PAGING_RETRY_PAUSE_MS
        ) {
            return
        }
        if (!work.tryLock()) return

        _state.value = current.copy(loadingMore = true, pagingFailed = false)
        viewModelScope.launch {
            try {
                val before = current.posts.size
                val merged = repository.loadMore(folder)
                // One account's page failing says nothing of Home: the others go on, and the footer alone tells a page
                // that brought no post at all. The alert is the refresh's.
                val failed = merged.posts.size <= before && merged.added <= 0
                if (failed) pagingFailedAtMillis = System.currentTimeMillis()
                _state.value = _state.value.copy(
                    posts = merged.posts,
                    loadingMore = false,
                    canLoadMore = merged.canLoadMore,
                    pagingFailed = failed,
                    pagingCheck = merged.errors.values.solvableChallenge()
                )
            } finally {
                work.unlock()
            }
        }
    }

}

/** A failed sweep of the whole pool is not worth repeating sooner. */
private const val PAGING_RETRY_PAUSE_MS = 30_000L
