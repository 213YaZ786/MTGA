package com.mtga.app.data.repository

import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// Test protocol: JUnit 4 (https://github.com/junit-team/junit4). The quartiles on Guava's own dataset, the sixteen squares of
// https://raw.githubusercontent.com/google/guava/master/guava-tests/test/com/google/common/math/QuantilesTest.java#SIXTEEN_SQUARES_QUARTILE_3
// The dates written out are those servers gave on 2026-12-27, the others follow their shape; no text of theirs.
/** What of a Nitter server's first page stands apart from its recent posts (requests.md point 103). */
class StrayPostsTest {

    private var number = 0

    private fun post(day: LocalDate, kind: PostKind = PostKind.ORIGINAL, pinned: Boolean = false) = Post(
        id = "${++number}", authorHandle = "example", authorName = "Example", text = "Post", kind = kind, isPinned = pinned,
        publishedAtMillis = day.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli() - number, permalink = "https://x.com/example/status/$number"
    )

    private fun posts(vararg days: String) = days.map { post(LocalDate.parse(it)) }

    private val today = LocalDate.parse("2026-12-27")

    /** [count] posts, one every [every] days, the newest [from] days ago. */
    private fun regular(count: Int, every: Long, from: Long = 0) = (0 until count).map { post(today.minusDays(from + it * every)) }

    private fun assertWhole(posts: List<Post>) {
        assertEquals(emptyList<Post>(), StrayPosts.below(posts))
        assertSame(posts, StrayPosts.leaveOut(posts))
    }

    @Test
    fun `quartiles as Guava's`() {
        val squares = DoubleArray(16) { (it * it).toDouble() }
        assertEquals(0.25 * 9 + 0.75 * 16, StrayPosts.computeInPlace(1, 4, *squares), 1e-10)
        assertEquals(0.5 * 49 + 0.5 * 64, StrayPosts.computeInPlace(2, 4, *squares.reversedArray()), 1e-10)
        assertEquals(0.75 * 121 + 0.25 * 144, StrayPosts.computeInPlace(3, 4, *squares), 1e-10)
        assertEquals(225.0, StrayPosts.computeInPlace(4, 4, *squares), 1e-10)
        assertEquals(7.0, StrayPosts.computeInPlace(3, 4, 7.0), 0.0)
        assertTrue(StrayPosts.computeInPlace(1, 4, 1.0, Double.NaN).isNaN())
        assertThrows(IllegalArgumentException::class.java) { StrayPosts.computeInPlace(1, 4) }
    }

    @Test
    fun `a busy account's three days, then 99 posts of years before`() {
        val recent = (0 until 53).map { post(today.minusDays(it / 18L)) }
        val old = posts("2025-08-03", "2023-06-29", "2023-06-15", "2018-02-23") + (1..95).map { post(LocalDate.parse("2023-06-01").minusDays(20L * it)) }
        // The order the server gives them in stays.
        assertEquals(recent, StrayPosts.leaveOut(old.take(2) + recent + old.drop(2)))
        assertEquals(99, StrayPosts.below(old + recent).size)
    }

    /** The own posts of a page whose server had this account's year whole, then a choice of the years before. */
    private val slow = arrayOf(
        "2026-12-21", "2026-12-21", "2026-12-18", "2026-12-16", "2026-10-23", "2026-10-03", "2026-09-30", "2026-08-18", "2026-07-26", "2026-07-24",
        "2026-07-24", "2026-07-24", "2026-07-23", "2026-07-22", "2026-07-10", "2026-07-03", "2026-05-22", "2026-04-29", "2026-04-28", "2026-04-17", "2026-04-05"
    )

    @Test
    fun `an account that posts by fits, its year kept and the choice of older ones left out`() {
        val year = posts(*slow)
        val older = posts("2025-12-26", "2025-11-23", "2025-10-19", "2025-06-05", "2025-03-21", "2024-09-11", "2022-12-18", "2018-03-01", "2006-03-21")
        assertWhole(year)
        assertEquals(older, StrayPosts.below(year + older))
        assertEquals(year, StrayPosts.leaveOut(year + older))
    }

    /** 29 posts of two days, then three posts 9, 24 and 11 days apart, as a server's page held them on 2026-12-27. */
    private val nineDays = (0 until 29).map { post(today.minusDays(it / 15L)) } + posts("2026-12-17", "2026-11-23", "2026-11-12")

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above.
    @Test
    fun `a 9 day hole hides nothing, and is where paging goes on`() {
        assertWhole(nineDays)
        assertEquals(nineDays.drop(29), StrayPosts.below(nineDays, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE))
        assertEquals(nineDays.take(29), StrayPosts.leaveOut(nineDays, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE))
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above.
    @Test
    fun `an account's usual pace is no hole for paging, nor are six days off`() {
        for (every in listOf(1L, 7L, 10L, 60L)) {
            val posts = regular(20, every)
            assertSame(posts, StrayPosts.leaveOut(posts, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE))
        }
        val six = regular(20, every = 1) + regular(20, every = 1, from = 25)
        assertSame(six, StrayPosts.leaveOut(six, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE))
        val eight = regular(20, every = 1) + regular(20, every = 1, from = 27)
        assertEquals(20, StrayPosts.below(eight, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE).size)
        // Fewer than five posts above it say nothing yet.
        val few = regular(4, every = 1) + regular(20, every = 1, from = 40)
        assertSame(few, StrayPosts.leaveOut(few, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE))
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above; a server's page of 2026-12-27.
    @Test
    fun `five posts of twenty minutes, then years before, hide nothing, and paging goes on below the fifth`() {
        val fresh = listOf(50, 45, 40, 35, 30).map {
            post(today).copy(publishedAtMillis = today.atTime(16, it).toInstant(ZoneOffset.UTC).toEpochMilli())
        }
        val old = posts("2025-08-03", "2023-06-29", "2023-06-15", "2021-11-05")
        assertWhole(fresh + old)
        assertEquals(old, StrayPosts.below(fresh + old, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE))
        assertEquals(fresh, StrayPosts.leaveOut(fresh + old, StrayPosts.PAGING_GAP_MILLIS, StrayPosts.PAGING_ABOVE))
    }

    @Test
    fun `an account with a post every two months loses nothing`() {
        assertWhole(regular(20, every = 60))
        // Ten days early or late.
        assertWhole((0 until 20).map { post(today.minusDays(60L * it + (it * 7) % 11)) })
    }

    @Test
    fun `an account back after a year's silence loses nothing`() {
        for (few in 0..9) assertWhole(regular(few, every = 1) + regular(30, every = 1, from = 365))
    }

    @Test
    fun `a page in order loses nothing, a week off included`() {
        assertWhole(regular(40, every = 1))
        assertWhole(regular(20, every = 1) + regular(20, every = 1, from = 28))
        assertWhole(emptyList())
        assertWhole(regular(1, every = 1))
        // Many a day, all at the same hour.
        assertWhole((0 until 40).map { post(today) })
    }

    @Test
    fun `reposts, pins and posts without a date are kept whatever their age and count for nothing`() {
        val recent = regular(12, every = 1)
        val stray = posts("2023-01-05")
        val kept = listOf(
            post(LocalDate.parse("2019-05-01"), kind = PostKind.REPOST), post(LocalDate.parse("2012-05-01"), pinned = true),
            post(today).copy(publishedAtMillis = 0)
        )
        assertEquals(kept + recent, StrayPosts.leaveOut(kept + recent + stray))
        assertWhole(kept + recent)
        // Nine own posts and any number of reposts are still nine.
        assertWhole(regular(9, every = 1) + (0L until 20L).map { post(today.minusDays(it), kind = PostKind.REPOST) } + stray)
    }
}
