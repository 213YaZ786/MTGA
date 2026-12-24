package com.mtga.app.feature.post

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.Outcome
import com.mtga.app.core.model.Conversation
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.RankingMode
import com.mtga.app.core.web.ChallengeSolver
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.repository.FeedRepository
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.instances.InstancePool
import com.mtga.app.core.link.ShareLink
import com.mtga.app.data.xcom.SyndicationSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface ThreadState {
    data object Loading : ThreadState
    data class Ready(val conversation: Conversation) : ThreadState
    data class Failed(val error: AppError) : ThreadState
}

// A profile's paging state, for the replies under a post:
// https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/feed/FeedViewModel.kt#FeedUiState
/**
 * What the replies are doing: the order picked for this page ([sort]), page one being asked again in it ([loading]) or
 * refused ([error]) while the replies on screen stay, a further page being read ([loadingMore]) or refused ([pagingFailed]).
 */
data class RepliesUiState(
    val sort: RankingMode = RankingMode.LIKES,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: AppError? = null,
    val pagingFailed: Boolean = false
)

data class PostDetailUiState(
    val post: Post? = null,
    val lookingUp: Boolean = true,
    val thread: ThreadState = ThreadState.Loading,
    /** X marks the post sensitive: the page says so and shows nothing else (Frontr's PostDetailUiState.sensitive). */
    val sensitive: Boolean = false,
    val replies: RepliesUiState = RepliesUiState()
) {
    /** Neither the phone nor the server could produce the post. */
    val missing: Boolean get() = post == null && !lookingUp && thread !is ThreadState.Loading
}

/**
 * Shows the post at once from what the phone already has, then fetches its
 * conversation: what it answers, the author's thread, and the replies.
 * Replies are never saved, they are only worth reading fresh.
 */
class PostDetailViewModel(
    private val cache: FeedCache,
    private val repository: FeedRepository,
    private val solver: ChallengeSolver,
    private val syndication: SyndicationSource,
    private val settings: SettingsStore,
    private val pool: InstancePool
) : ViewModel() {

    /**
     * What Share and Copy link hand out. The first enabled server in the
     * reader's own order, not the fastest one right now, so the same post
     * always shares the same link. x.com when the setting is off or the list
     * is empty.
     */
    fun shareLink(post: Post): String {
        val host = if (settings.current.shareAsNitter) {
            pool.instances.value.firstOrNull { it.enabled }?.host
        } else {
            null
        }
        return ShareLink.forPost(post.authorHandle, post.id, post.permalink, host)
    }

    private val _state = MutableStateFlow(PostDetailUiState())
    val state: StateFlow<PostDetailUiState> = _state.asStateFlow()

    private var loadedId: String? = null
    private var hint: String? = null

    fun load(id: String, from: String?) {
        if (loadedId == id) return
        loadedId = id
        hint = from
        viewModelScope.launch {
            // A post opened from a link is usually not on the phone. X's embed
            // endpoint returns it in one quick request, and it also names the
            // author, which a /i/web/status link does not. Only when reading
            // from X is switched on, since X sees the request.
            val known = cache.find(id, from) ?: RecentPosts.get(id)
                ?: if (settings.current.useXcomDirect) syndication.fetchPost(id) else null
            // X's embed marks it sensitive: nothing of it is kept, and its replies are not asked for.
            if (known?.sensitive == true) {
                _state.value = PostDetailUiState(
                    lookingUp = false,
                    thread = ThreadState.Ready(Conversation(emptyList(), null, emptyList(), emptyList(), host = "", sensitive = true)),
                    sensitive = true
                )
                return@launch
            }
            _state.value = PostDetailUiState(post = known, lookingUp = false, thread = ThreadState.Loading)
            fetchThread()
        }
    }

    /** Starts over from the lookup, for a link whose author X did not name the first time. */
    fun reload() {
        val id = loadedId ?: return
        loadedId = null
        pageJob?.cancel()
        shownRanking = RankingMode.LIKES
        _state.value = PostDetailUiState()
        load(id, hint)
    }

    fun retryThread() {
        if (_state.value.thread is ThreadState.Loading) return
        _state.value = _state.value.copy(thread = ThreadState.Loading)
        viewModelScope.launch { fetchThread() }
    }

    fun verify(error: AppError.ChallengeRequired) {
        viewModelScope.launch {
            val result = solver.solve(error.url, error.host, interactive = true)
            if (result is ChallengeSolver.Result.Cleared) retryThread()
        }
    }

    /** The order the replies on screen came in: their cursor belongs to it, whatever order is being asked. */
    private var shownRanking = RankingMode.LIKES
    private var pageJob: Job? = null

    // The profile's own paging, over a conversation's cursor: one page at a time, a failure waits for "Try again".
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/feed/FeedViewModel.kt#loadMore
    /** The next page of replies, each post once by its id. A page with nothing new ends the list. */
    fun loadMore(manual: Boolean = false) {
        val current = _state.value
        val replies = current.replies
        val feed = (current.thread as? ThreadState.Ready)?.conversation ?: return
        val cursor = feed.cursor ?: return
        if (replies.loadingMore || replies.loading) return
        if (replies.pagingFailed && !manual) return

        _state.value = current.copy(replies = replies.copy(loadingMore = true, pagingFailed = false))
        pageJob = viewModelScope.launch {
            when (val outcome = repository.loadConversation(current.post?.authorHandle, loadedId ?: return@launch, cursor, shownRanking)) {
                is Outcome.Success -> {
                    if (outcome.value.sensitive) return@launch hide(outcome.value)
                    RecentPosts.remember(outcome.value.copy(main = null))
                    val before = (listOfNotNull(feed.main) + feed.continuation + feed.replies.flatten()).mapTo(HashSet()) { it.id }
                    val merged = outcome.value.replies.map { posts -> posts.filter { before.add(it.id) } }.filter { it.isNotEmpty() }
                    _state.value = _state.value.copy(
                        thread = ThreadState.Ready(
                            feed.copy(replies = feed.replies + merged, cursor = outcome.value.cursor.takeIf { merged.isNotEmpty() })
                        ),
                        replies = _state.value.replies.copy(loadingMore = false)
                    )
                }
                is Outcome.Failure -> _state.value = _state.value.copy(
                    replies = _state.value.replies.copy(loadingMore = false, pagingFailed = true)
                )
            }
        }
    }

    // FeedViewModel's refresh, for the replies alone: what is on screen stays while page one is read again.
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/feed/FeedViewModel.kt#refresh
    /** Another order for this page's replies, or the refused one again ([retry]). The post and its thread stay as they are. */
    fun refresh(sort: RankingMode, retry: Boolean = false) {
        val current = _state.value
        val feed = (current.thread as? ThreadState.Ready)?.conversation ?: return
        if (if (retry) current.replies.loading else sort == current.replies.sort) return
        pageJob?.cancel()
        // Back to the order still on screen: nothing to ask.
        val asked = sort != shownRanking
        _state.value = current.copy(replies = RepliesUiState(sort = sort, loading = asked))
        if (!asked) return
        pageJob = viewModelScope.launch {
            when (val outcome = repository.loadConversation(current.post?.authorHandle, loadedId ?: return@launch, ranking = sort)) {
                is Outcome.Success -> {
                    if (outcome.value.sensitive) return@launch hide(outcome.value)
                    RecentPosts.remember(outcome.value.copy(main = null))
                    shownRanking = sort
                    _state.value = _state.value.copy(
                        thread = ThreadState.Ready(feed.copy(replies = outcome.value.replies, cursor = outcome.value.cursor)),
                        replies = _state.value.replies.copy(loading = false, loadingMore = false, error = null, pagingFailed = false)
                    )
                }
                is Outcome.Failure -> _state.value = _state.value.copy(
                    replies = _state.value.replies.copy(loading = false, error = outcome.error)
                )
            }
        }
    }

    /** A page says the post is sensitive: everything shown goes and the page says so alone (Frontr's PostDetailViewModel). */
    private fun hide(conversation: Conversation) {
        _state.value = PostDetailUiState(lookingUp = false, thread = ThreadState.Ready(conversation), sensitive = true)
    }

    private suspend fun fetchThread() {
        val id = loadedId ?: return
        val handle = _state.value.post?.authorHandle ?: hint?.takeIf { it.isNotBlank() }
        if (handle == null && !settings.current.useFxTwitter) {
            // Nitter needs the author in the address, and nothing named one.
            // FxTwitter needs only the number.
            _state.value = _state.value.copy(
                thread = ThreadState.Failed(AppError.AuthorUnknown(id, askedX = settings.current.useXcomDirect))
            )
            return
        }
        when (val outcome = repository.loadConversation(handle, id)) {
            is Outcome.Success -> {
                val conversation = outcome.value
                // FeedRepository.loadConversation empties a sensitive post's conversation: the copy the phone showed
                // goes with it, and the page says so alone (Frontr's PostDetailViewModel).
                if (conversation.sensitive) return hide(conversation)
                RecentPosts.remember(conversation)
                // The post shown may have come from x.com's embed endpoint,
                // which cuts long posts off at 280 characters. Nitter returns
                // the whole text for the same id, so the two are merged rather
                // than the first one winning outright.
                val known = _state.value.post
                _state.value = _state.value.copy(
                    post = conversation.main?.let { fresh -> known?.mergedWith(fresh) ?: fresh } ?: known,
                    thread = ThreadState.Ready(conversation)
                )
            }
            is Outcome.Failure -> _state.value = _state.value.copy(thread = ThreadState.Failed(outcome.error))
        }
    }
}

/**
 * Posts seen in conversations during this session, so tapping a reply opens
 * it at once instead of waiting for the network. Memory only, never saved.
 */
internal object RecentPosts {
    private const val CAPACITY = 300
    private val posts = object : LinkedHashMap<String, Post>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Post>?) = size > CAPACITY
    }

    @Synchronized
    fun get(id: String): Post? = posts[id]

    @Synchronized
    fun remember(conversation: Conversation) {
        (conversation.ancestors + listOfNotNull(conversation.main) + conversation.continuation +
            conversation.replies.flatten()).forEach { posts[it.id] = it }
    }
}
