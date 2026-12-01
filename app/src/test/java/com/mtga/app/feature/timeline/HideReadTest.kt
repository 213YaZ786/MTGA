package com.mtga.app.feature.timeline

import com.mtga.app.core.model.Post
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Plain JUnit 4 tests, as the project's other unit tests (PostTextCutTest) and JUnit's own recipe:
// https://github.com/junit-team/junit4/wiki/Getting-started
// They check HideRead.kt, itself ported from NetNewsWire's readFiltered:
// https://raw.githubusercontent.com/Ranchero-Software/NetNewsWire/main/Modules/Account/Sources/Account/SidebarItem.swift#readFiltered
class HideReadTest {

    private fun post(id: String) = Post(
        id = id, authorHandle = "a", authorName = "A", text = "t",
        publishedAtMillis = id.toLong(), permalink = "https://x.com/a/status/$id"
    )

    private val posts = listOf(post("4"), post("3"), post("2"), post("1"))

    @Test
    fun readPostsAreLeftOut() {
        assertEquals(listOf("4", "2"), withoutRead(posts, setOf("3", "1")).map { it.id })
    }

    @Test
    fun aPostMarkedAfterTheSnapshotStays() {
        val snapshot = setOf("1")
        val readNow = snapshot + "4"
        assertEquals(listOf("4", "3", "2"), withoutRead(posts, snapshot).map { it.id })
        assertTrue(readNow.contains("4"))
    }

    @Test
    fun aNewSnapshotDropsIt() {
        assertEquals(listOf("3", "2"), withoutRead(posts, setOf("1", "4")).map { it.id })
    }

    @Test
    fun readFilteredPerFeedAndOffByDefault() {
        val table = mapOf("" to true, "News" to false)
        assertTrue(readFiltered(table, ""))
        assertFalse(readFiltered(table, "News"))
        assertFalse(readFiltered(table, "Friends"))
        assertFalse(readFiltered(emptyMap(), ""))
    }

    @Test
    fun anEmptyTableShowsAll() {
        assertEquals(posts, withoutRead(posts, emptySet()))
    }
}
