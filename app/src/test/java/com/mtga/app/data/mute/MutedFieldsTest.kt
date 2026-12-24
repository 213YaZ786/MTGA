package com.mtga.app.data.mute

import com.mtga.app.core.model.Post
import com.mtga.app.ui.component.mutedFields
import com.mtga.app.ui.component.mutedWordsBeside
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The words a muted word is looked for in, the same in every list, and Search's exception (requests.md point 87).
 * Test protocol: JUnit 4, as MutedWordsTest, which carries atproto's own cases:
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/data/mute/MutedWordsTest.kt#word
 */
class MutedFieldsTest {

    private fun word(value: String) = MutedWord(value, listOf("content"))

    private val post = Post(
        id = "1", authorHandle = "example", authorName = "Example Name", text = "The match starts at noon",
        publishedAtMillis = 0, permalink = "https://x.com/example/status/1", links = listOf("https://football.example/live")
    )

    @Test
    fun `a post is read by its text, its author and its links`() {
        // A link counts whole: atproto's matcher reads no word inside an address.
        listOf("match", "example", "Name", "https://football.example/live").forEach { value ->
            assertNotNull(value, mutedWordIn(listOf(word(value)), post.mutedFields()))
        }
        assertNull(mutedWordIn(listOf(word("evening")), post.mutedFields()))
    }

    @Test
    fun `a muted word typed in Search folds nothing there, the others still do`() {
        val muted = listOf(word("match"), word("noon"))
        assertEquals(muted, mutedWordsBeside("", muted))
        assertEquals(muted, mutedWordsBeside("starts", muted))
        assertEquals(listOf(word("noon")), mutedWordsBeside("the MATCH", muted))
    }
}
