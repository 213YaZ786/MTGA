package com.mtga.app.feature.feed

import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * On a profile, a post's header opens its author's profile only when that is another profile (requests.md point 82),
 * the rule of Frontr's post row on a profile, `onOpenProfile.takeIf { !post.authorHandle.equals(handle, ignoreCase = true) }`:
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/feed/FeedScreen.kt#FeedScreen
 * Written as MTGA's PostCardTextTest, plain JUnit on the pure function.
 */
class FeedOwnPostTest {

    private val own = Post(
        id = "1850000000000000001",
        authorHandle = "NASA",
        authorName = "NASA",
        text = "The crew finished their spacewalk today.",
        publishedAtMillis = 0L,
        permalink = "https://x.com/NASA/status/1850000000000000001"
    )

    @Test
    fun `the profile's own post does not open the same profile`() {
        assertFalse(opensAnotherProfile(own, "NASA"))
    }

    @Test
    fun `the handle is compared case blind`() {
        assertFalse(opensAnotherProfile(own, "nasa"))
    }

    @Test
    fun `a repost on the profile opens its author's profile`() {
        val repost = own.copy(authorHandle = "BBCWorld", authorName = "BBC News (World)", kind = PostKind.REPOST, relatedHandle = "NASA")
        assertTrue(opensAnotherProfile(repost, "NASA"))
    }
}
