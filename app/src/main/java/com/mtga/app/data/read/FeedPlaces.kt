package com.mtga.app.data.read

import com.mtga.app.core.common.writeTextAtomically
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Where a feed was left: the first visible post's key, its offset and its
 * time. The pair kept is the one of androidx's LazyListState Saver
 * (firstVisibleItemIndex, firstVisibleItemScrollOffset), here the key and the
 * offset, since a feed's indexes move as posts arrive; the time lets a post
 * trimmed from the cache fall to the next older one.
 *
 * Saver: https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/LazyListState.kt#Saver
 */
@Serializable
data class FeedPlace(val postId: String, val offset: Int, val time: Long)

/**
 * One place per Home feed (All or a folder), kept on this phone only in
 * dir/feed-places.json, at most [MAX_FEEDS] feeds, the oldest dropped. The file
 * is read as hostile: a broken or oversized one is an empty map.
 */
class FeedPlaces(dir: File) {

    private val file = File(dir, "feed-places.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(String.serializer(), FeedPlace.serializer())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loading = Mutex()
    private val writing = Mutex()
    private val places = LinkedHashMap<String, FeedPlace>()
    private var loaded = false

    init {
        scope.launch { load() }
    }

    /** Reads the file on IO, once; a feed is restored only after it. */
    suspend fun load() = loading.withLock {
        if (loaded) return@withLock
        val read = withContext(Dispatchers.IO) { read() }
        synchronized(places) {
            read.forEach { (feed, place) -> places.putIfAbsent(feed, place) }
            trim()
        }
        loaded = true
    }

    fun get(feed: String): FeedPlace? = synchronized(places) { places[feed] }

    fun put(feed: String, place: FeedPlace) = synchronized(places) {
        places.remove(feed)
        places[feed] = place
        trim()
    }

    /** Writes the file in one step; the returned job ends when it is on disk. */
    fun save(): Job {
        val text = synchronized(places) { json.encodeToString(serializer, LinkedHashMap(places)) }
        // A place not written is a place lost, never a crash: the folder can be gone when the app is torn down.
        return scope.launch { writing.withLock { runCatching { file.writeTextAtomically(text) } } }
    }

    private fun trim() {
        while (places.size > MAX_FEEDS) places.remove(places.keys.first())
    }

    private fun read(): Map<String, FeedPlace> {
        if (!file.isFile || file.length() > MAX_BYTES) return emptyMap()
        return runCatching { json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyMap())
    }

    companion object {
        const val MAX_FEEDS = 64
        const val MAX_BYTES = 262_144L
    }
}

/**
 * The index a feed opens at: the place's post found by its key, as androidx's
 * updateScrollPositionIfTheFirstItemWasMoved does with findIndexByKey (the
 * lastKnownFirstItemKey sought in the list, the old index when it is gone);
 * else the first post not newer than the place's time (a post trimmed from
 * the cache, [times] running newest first like [ids]); else the top.
 *
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/LazyListScrollPosition.kt#updateScrollPositionIfTheFirstItemWasMoved
 */
fun placeIndex(ids: List<String>, times: List<Long>, place: FeedPlace?): Int {
    if (place == null) return 0
    val newIndex = findIndexByKey(ids, place.postId)
    if (newIndex >= 0) return newIndex
    val older = times.indexOfFirst { it <= place.time }
    return if (older >= 0) older else 0
}

private fun findIndexByKey(ids: List<String>, lastKnownFirstItemKey: String): Int =
    ids.indexOf(lastKnownFirstItemKey)
