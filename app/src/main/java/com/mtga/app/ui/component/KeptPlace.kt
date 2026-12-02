package com.mtga.app.ui.component

import com.mtga.app.data.read.FeedPlace
import com.mtga.app.data.read.FeedPlaces
import com.mtga.app.data.read.placeIndex
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/** The offset a place keeps while a header item is the first visible: the feed is at its top. */
private const val TOP_OFFSET = -1

private const val KEY_SEPARATOR = '\u0000'

/**
 * The key of a post's item in a feed's list: the feed, then the post's id, so a switch of feed replaces the items
 * instead of sliding the posts two feeds share (LazyColumn keys are what animateItem follows).
 * Ported from https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/LazyListState.kt#requestScrollToItem
 */
fun feedItemKey(feed: String, id: String): String = "$feed$KEY_SEPARATOR$id"

/** The post's id inside an item's key: a key without a feed (a plain id) is its own id. */
fun idOfItemKey(key: String): String = key.substringAfterLast(KEY_SEPARATOR)

/** What the list follows of one feed's place: set once the feed has been restored. */
private class LazyListScrollPosition {
    var lastKnownFirstItemKey: String? = null
    var pendingScrollToItem: String? = null
}

/**
 * The list of a Home feed, opened where the reader left it.
 *
 * Restores once per feed visit, when the items are first not empty and the
 * file is read: the kept post's index (placeIndex) goes to LazyListState's
 * requestScrollToItem with its scrollOffset, after the [header] items before
 * the posts. Afterwards the first visible post's key and offset are followed (a
 * snapshotFlow on the index and offset, the key read from layoutInfo) and kept
 * in memory per feed, so a folder switch keeps the old feed's place and opens
 * the new one at its own. The file is written at ON_PAUSE through
 * LifecycleEventEffect. [times] runs with [ids], newest first. With [enabled]
 * off the list opens at the top.
 *
 * requestScrollToItem: https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/LazyListState.kt#requestScrollToItem
 * LifecycleEventEffect: https://raw.githubusercontent.com/androidx/androidx/androidx-main/lifecycle/lifecycle-runtime-compose/src/commonMain/kotlin/androidx/lifecycle/compose/LifecycleEffect.kt#LifecycleEventEffect
 */
// not ported: requestScrollToItem (LazyListState's own, called as it is), LifecycleEventEffect (androidx's own, called from lifecycle-runtime-compose)
@Composable
fun rememberKeptPlace(
    feed: String,
    ids: List<String>,
    times: List<Long>,
    header: Int,
    places: FeedPlaces,
    enabled: Boolean
): LazyListState {
    val state = rememberLazyListState()
    val scrollPosition = remember { LazyListScrollPosition() }
    val items by rememberUpdatedState(ids)
    val itemTimes by rememberUpdatedState(times)
    val itemCount = ids.size

    LaunchedEffect(feed, itemCount > 0, enabled) {
        if (!enabled) {
            // Forgotten, so the feed's place is restored when the list comes back to it (from Liked, or the setting on).
            scrollPosition.lastKnownFirstItemKey = null
            return@LaunchedEffect
        }
        if (itemCount == 0 || scrollPosition.lastKnownFirstItemKey == feed) return@LaunchedEffect
        places.load()
        val place = places.get(feed)
        scrollPosition.lastKnownFirstItemKey = feed
        if (place == null || place.offset == TOP_OFFSET) {
            // At its top, or never seen: the header items stay, item 0 at 0.
            scrollPosition.pendingScrollToItem = null
            state.requestScrollToItem(0, 0)
            return@LaunchedEffect
        }
        val index = placeIndex(items, itemTimes, place)
        scrollPosition.pendingScrollToItem = items[index]
        val scrollOffset = if (items[index] == place.postId) place.offset else 0
        state.requestScrollToItem(index + header, scrollOffset)
    }

    LaunchedEffect(feed, enabled) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collect { (index, scrollOffset) ->
                val visibleItemsInfo = state.layoutInfo.visibleItemsInfo
                if (scrollPosition.lastKnownFirstItemKey != feed || visibleItemsInfo.size == 0 || items.size == 0) return@collect
                val first = visibleItemsInfo.firstOrNull { it.index >= header } ?: return@collect
                val key = idOfItemKey(first.key as? String ?: return@collect)
                val newIndex = first.index - header
                if (newIndex >= items.size) return@collect
                if (scrollPosition.pendingScrollToItem != null) {
                    // The jump has not landed yet: a list too short to scroll that far never will.
                    if (key != scrollPosition.pendingScrollToItem && state.canScrollForward) return@collect
                    scrollPosition.pendingScrollToItem = null
                }
                places.put(feed, FeedPlace(key, if (index >= header) scrollOffset else TOP_OFFSET, itemTimes.getOrElse(newIndex) { 0L }))
            }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (enabled) places.save()
    }
    return state
}

/**
 * A post counts as seen once it has been in the viewport, as Bluesky's List
 * onItemSeen (viewableItems of onViewableItemsChanged, isViewable), and only
 * a seen post is marked read when it is passed: when the first visible index
 * moves, the posts above it that are in the seen set are handed to [mark]. Only
 * the index is watched, the visible keys read when it moves. Posts jumped over
 * (a kept place, the way back to the top) stay unread.
 *
 * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/view/com/util/List.tsx#onItemSeen
 */
@Composable
fun MarkSeenPassed(
    state: LazyListState,
    ids: List<String>,
    header: Int,
    mark: (List<String>) -> Unit
) {
    val items by rememberUpdatedState(ids)
    val onItemSeen by rememberUpdatedState(mark)
    val viewableItems = remember { HashSet<String>() }
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex }.collect { index ->
            for (item in state.layoutInfo.visibleItemsInfo) {
                val key = item.key
                if (key is String && item.index >= header) viewableItems += idOfItemKey(key)
            }
            if (index <= header) return@collect
            val info = items.take(index - header).filter { it in viewableItems }
            if (info.size > 0) {
                viewableItems -= info.toSet()
                onItemSeen(info)
            }
        }
    }
}

/** The unread posts above the first visible one, a count that falls as the reader scrolls up. */
@Composable
fun unreadAbove(
    state: LazyListState,
    ids: List<String>,
    header: Int,
    isUnread: (String) -> Boolean
): Int {
    val items by rememberUpdatedState(ids)
    val isViewable by rememberUpdatedState(isUnread)
    val index by remember(state) { derivedStateOf { state.firstVisibleItemIndex } }
    return if (index > header) items.take(index - header).count(isViewable) else 0
}
