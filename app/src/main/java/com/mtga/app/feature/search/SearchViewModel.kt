package com.mtga.app.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mtga.app.core.model.Post
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.settings.SettingsStore
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val loaded: Boolean = false,
    val savedCount: Int = 0,
    val results: List<Post> = emptyList()
)

/**
 * Searches the posts saved on this phone. Works offline and sends nothing
 * anywhere. Every word typed must appear, in any order, in the text, the
 * author's name or handle, or the quoted post.
 *
 * With an [author] only that account's own posts are searched and counted (requests.md point 94), Bluesky's
 * fixedParams, kept apart from what is typed.
 */
@OptIn(FlowPreview::class)
class SearchViewModel(
    private val cache: FeedCache,
    private val settingsStore: SettingsStore,
    private val author: String? = null
) : ViewModel() {

    /**
     * The recent searches, the newest first, kept in the app's own settings file and never sent anywhere (point 77):
     * Now in Android's recentSearchQueriesUiState with its onSearchTriggered and clearRecentSearches, and Bluesky's
     * searchHistory with onRemoveItemClick and onClearAll, as Frontr's SearchViewModel holds them.
     * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/search/SearchViewModel.kt#SearchViewModel
     * https://github.com/android/nowinandroid/blob/main/feature/search/impl/src/main/kotlin/com/google/samples/apps/nowinandroid/feature/search/impl/SearchScreen.kt#SearchScreen
     * https://github.com/bluesky-social/social-app/blob/main/src/screens/Search/components/SearchHistory.tsx#SearchHistory
     * not ported: SearchScreen (its view model's other states, results and topics, drawn by SearchContent)
     * not ported: SearchHistory (its rows, drawn by SearchScreen.kt's RecentSearchesBody; its profiles, MTGA has none)
     * not ported: query (MTGA's own already, the same code, below)
     * not ported: posts (MTGA's own already, the same code, below)
     * not ported: state (MTGA's own already, the same code, below)
     * not ported: typed (MTGA's own already, the same code, below)
     * not ported: setQuery (MTGA's own already, the same code, below)
     * not ported: matches (MTGA's own already, the same code, below)
     */
    val recentSearchQueries: StateFlow<List<String>> = settingsStore.settings
        .map { it.recentSearches }
        .stateIn(viewModelScope, SharingStarted.Eagerly, settingsStore.current.recentSearches)

    /**
     * A search submitted (the keyboard's Search, or a recent one tapped) goes first in the recent searches, once, the
     * oldest dropped past [MAX_RECENT_SEARCHES]; a blank one changes nothing. Bluesky's history keeps an item once, the
     * newest first (its updateSearchHistory lives in Search/Shell.tsx, not in the files cited here).
     */
    fun onSearchTriggered(query: String) {
        val historyItem = query.trim()
        if (historyItem.isEmpty()) return
        settingsStore.update { settings ->
            val searchHistory = listOf(historyItem) + settings.recentSearches.filterNot { it == historyItem }
            settings.copy(recentSearches = searchHistory.take(MAX_RECENT_SEARCHES))
        }
    }

    fun onRemoveItemClick(historyItem: String) = settingsStore.update { it.copy(recentSearches = it.recentSearches - historyItem) }

    fun clearRecentSearches() = settingsStore.update { it.copy(recentSearches = emptyList()) }

    private val query = MutableStateFlow("")
    private val posts = MutableStateFlow<List<Post>?>(null)

    val state: StateFlow<SearchUiState> = combine(query.debounce(150), posts) { q, all ->
        val words = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        SearchUiState(
            query = q,
            loaded = all != null,
            savedCount = all?.size ?: 0,
            results = if (all == null || words.isEmpty()) emptyList() else all.filter { it.matches(words) }
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    /** Kept outside [state] so the field never lags behind typing. */
    val typed: StateFlow<String> = query

    init {
        viewModelScope.launch {
            posts.value = cache.allPosts().filter { author == null || it.authorHandle.equals(author, ignoreCase = true) }
        }
    }

    fun setQuery(value: String) {
        query.value = value
    }

    private fun Post.matches(words: List<String>): Boolean {
        val haystack = buildString {
            append(text).append(' ')
            append(authorName).append(' ')
            append(authorHandle).append(' ')
            quoted?.let { append(it.text).append(' ').append(it.name).append(' ').append(it.handle) }
        }.lowercase()
        return words.all { word -> haystack.contains(word.removePrefix("@")) }
    }
}

/** Ten recent searches at most, the number Now in Android's recent searches show. */
const val MAX_RECENT_SEARCHES = 10
