package com.mtga.app.feature.feed

import androidx.compose.ui.unit.dp
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Post
import com.mtga.app.data.mute.MutedWord
import com.mtga.app.ui.component.mediaGridColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Point 96, what the Media grid holds: each media of each post in the page's order, a post marked sensitive or folded
 * on a muted word left out, three columns on a phone and more on a wide window.
 * https://raw.githubusercontent.com/Teskann/QuaX/master/lib/profile/media_grid/media_grid_items/media_grid_item.dart#mediaItemsFromChains
 */
class AccountMediaTest {

    private fun post(id: String, medias: Int, text: String = "Post $id", sensitive: Boolean? = false) = Post(
        id = id, authorHandle = "NASA", authorName = "NASA", text = text, publishedAtMillis = 0,
        permalink = "https://x.com/NASA/status/$id", sensitive = sensitive,
        media = (0 until medias).map { MediaItem("https://pbs.twimg.com/$id-$it", "https://pbs.twimg.com/$id-$it?name=orig", MediaType.PHOTO) }
    )

    private fun keys(posts: List<Post>, muted: List<String> = emptyList(), revealed: Set<String> = emptySet(), marked: Set<String> = emptySet()) =
        mediaItemsFromChains(posts, muted.map { MutedWord(it) }, revealed) { it in marked }.map { it.key }

    @Test
    fun `every media of every post, in their order`() =
        assertEquals(listOf("1 0", "1 1", "3 0"), keys(listOf(post("1", 2), post("2", 0), post("3", 1))))

    @Test
    fun `a post marked sensitive gives no cell, whoever marked it`() {
        assertEquals(listOf("2 0"), keys(listOf(post("1", 2, sensitive = true), post("2", 1))))
        assertEquals(listOf("2 0"), keys(listOf(post("1", 1, sensitive = null), post("2", 1, sensitive = null)), marked = setOf("1")))
    }

    // The cell of a post whose mark is not read says it is being checked, it draws no picture (AccountMediaTile).
    @Test
    fun `a post without a mark keeps its cell while it is checked`() =
        assertEquals(listOf("1 0"), keys(listOf(post("1", 1, sensitive = null))))

    @Test
    fun `a post folded on a muted word is out until it is shown`() {
        val posts = listOf(post("1", 1, text = "Election night"), post("2", 1))
        assertEquals(listOf("2 0"), keys(posts, muted = listOf("election")))
        assertEquals(listOf("1 0", "2 0"), keys(posts, muted = listOf("election"), revealed = setOf("1")))
    }

    @Test
    fun `three columns on a phone, more on a wide window`() {
        assertEquals(listOf(3, 3, 3, 5), listOf(320.dp, 411.dp, 600.dp, 840.dp).map(::mediaGridColumns))
        assertTrue(mediaGridColumns(0.dp) == 3)
    }
}
