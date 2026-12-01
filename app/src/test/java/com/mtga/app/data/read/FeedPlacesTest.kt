package com.mtga.app.data.read

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FeedPlacesTest {

    @get:Rule val tmp = TemporaryFolder()

    private val ids = listOf("e", "d", "c", "b", "a")
    private val times = listOf(50L, 40L, 30L, 20L, 10L)

    private fun opened(dir: File = tmp.root) = FeedPlaces(dir).also { runBlocking { it.load() } }

    @Test
    fun `the exact key wins`() {
        assertEquals(2, placeIndex(ids, times, FeedPlace("c", 12, 30L)))
    }

    @Test
    fun `a trimmed post falls to the next older one`() {
        assertEquals(3, placeIndex(ids, times, FeedPlace("gone", 0, 25L)))
        assertEquals(0, placeIndex(ids, times, FeedPlace("gone", 0, 99L)))
    }

    @Test
    fun `nothing kept or nothing older opens at the top`() {
        assertEquals(0, placeIndex(ids, times, null))
        assertEquals(0, placeIndex(ids, times, FeedPlace("gone", 0, 5L)))
        assertEquals(0, placeIndex(emptyList(), emptyList(), FeedPlace("c", 0, 30L)))
    }

    @Test
    fun `a place is written and read back`() {
        val first = opened()
        first.put("", FeedPlace("c", 7, 30L))
        runBlocking { first.save().join() }
        assertEquals(FeedPlace("c", 7, 30L), opened().get(""))
        assertTrue(!File(tmp.root, "feed-places.json.tmp").exists())
    }

    @Test
    fun `a missing, broken or oversized file reads as empty`() {
        assertNull(opened().get(""))
        File(tmp.root, "feed-places.json").writeText("{not json")
        assertNull(opened().get(""))
        File(tmp.root, "feed-places.json").writeText("""{"a":{"postId":"x","offset":1,"time":2}}""" + " ".repeat(300_000))
        assertNull(opened().get("a"))
    }

    @Test
    fun `at most 64 feeds, the oldest dropped`() {
        val places = opened()
        repeat(70) { places.put("f$it", FeedPlace("p$it", 0, it.toLong())) }
        assertNull(places.get("f0"))
        assertNull(places.get("f5"))
        assertEquals(FeedPlace("p6", 0, 6L), places.get("f6"))
        assertEquals(FeedPlace("p69", 0, 69L), places.get("f69"))
        runBlocking { places.save().join() }
        assertNull(opened().get("f5"))
        assertEquals(FeedPlace("p6", 0, 6L), opened().get("f6"))
    }

    @Test
    fun `a put again makes the feed the newest`() {
        val places = opened()
        repeat(64) { places.put("f$it", FeedPlace("p$it", 0, 0L)) }
        places.put("f0", FeedPlace("again", 0, 0L))
        places.put("new", FeedPlace("n", 0, 0L))
        assertEquals("again", places.get("f0")?.postId)
        assertNull(places.get("f1"))
    }
}
