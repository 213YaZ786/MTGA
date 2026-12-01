package com.mtga.app.data.mute

import com.mtga.app.ui.component.timeLeft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * atproto's cases, translated from
 * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/tests/moderation-mutewords.test.ts#hasMutedWord
 * (its `describe` blocks are the comments below), then the store's.
 * not ported: the "facet with multiple features" cases (a reader has no facets, it passes the tags),
 * "doesn't mute own post" and "actor-based mute words" (no actor), "gallery embed alt text" (moderatePost's embeds),
 * the RichText detection (the tags are given), "returning MuteWordMatch" beyond the first test
 */
class MutedWordsTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun word(value: String, vararg targets: String) = MutedWord(value, targets.toList().ifEmpty { listOf("content") })

    private fun match(value: String, text: String, tags: List<String> = emptyList(), languages: List<String> = emptyList()) =
        matchMuteWords(listOf(word(value)), text, tags, languages)

    // tags
    @Test
    fun `match outline tag`() {
        val muteWord = word("outlineTag", "tag")
        val match = matchMuteWords(listOf(muteWord), "This is a post #inlineTag", tags = listOf("inlineTag", "outlineTag"))
        assertEquals(listOf(MuteWordMatch(muteWord, muteWord.value)), match)
    }

    @Test
    fun `match inline tag`() {
        val muteWord = word("inlineTag", "tag")
        val match = matchMuteWords(listOf(muteWord), "This is a post #inlineTag", tags = listOf("inlineTag", "outlineTag"))
        assertEquals(listOf(MuteWordMatch(muteWord, muteWord.value)), match)
    }

    @Test
    fun `content target matches inline tag`() {
        assertNotNull(match("inlineTag", "This is a post #inlineTag", tags = listOf("inlineTag")))
    }

    @Test
    fun `no match only tag targets`() {
        assertNull(matchMuteWords(listOf(word("inlineTag", "tag")), "This is a post"))
    }

    // early exits
    @Test
    fun `match single character`() {
        val muteWord = word("希")
        assertEquals(listOf(MuteWordMatch(muteWord, muteWord.value)), matchMuteWords(listOf(muteWord), "改善希望です"))
    }

    @Test
    fun `match single char with length over 1`() {
        assertNotNull(match("☠︎", "Idk why ☠︎ but maybe"))
    }

    @Test
    fun `no match long muted word, short post`() {
        assertNull(match("politics", "hey"))
    }

    @Test
    fun `match exact text`() {
        assertNotNull(match("javascript", "javascript"))
    }

    // general content
    @Test
    fun `match word within post`() {
        val muteWord = word("javascript")
        assertEquals(
            listOf(MuteWordMatch(muteWord, muteWord.value)),
            matchMuteWords(listOf(muteWord), "This is a post about javascript")
        )
    }

    @Test
    fun `no match partial word`() {
        assertNull(match("ai", "Use your brain, Eric"))
    }

    @Test
    fun `match multiline`() {
        assertNotNull(match("brain", "Use your\n\tbrain, Eric"))
    }

    @Test
    fun `match smiley`() {
        assertNotNull(match(":)", "So happy :)"))
    }

    // punctuation semi-fuzzy
    @Test
    fun `yay`() {
        val text = "We're federating, yay!"
        assertNotNull(match("yay!", text))
        assertNotNull(match("yay", text))
    }

    @Test
    fun `ypee`() {
        val text = "We're federating, y!ppee!!"
        assertNotNull(match("y!ppee", text))
        // single exclamation point, source's own expectation: the text has two
        assertNotNull(match("y!ppee!", text))
    }

    @Test
    fun `apostrophes`() {
        val text = "Yay, Bluesky's mutewords work"
        assertNotNull(match("Bluesky's", text))
        assertNotNull(match("Bluesky", text))
        assertNotNull(match("bluesky", text))
        assertNotNull(match("blueskys", text))
    }

    @Test
    fun `sassy`() {
        val text = "Why so S@assy?"
        assertNotNull(match("S@assy", text))
        assertNotNull(match("s@assy", text))
    }

    @Test
    fun `new york times`() {
        assertNotNull(match("new york times", "New York Times"))
    }

    @Test
    fun `command`() {
        val text = "Idk maybe a bot !command"
        assertNotNull(match("!command", text))
        assertNotNull(match("command", text))
        assertNull(match("!command", "Idk maybe a bot command"))
    }

    @Test
    fun `and or`() {
        val text = "Tomatoes are fruits and/or vegetables"
        assertNotNull(match("and/or", text))
        assertNull(match("Andor", text))
    }

    @Test
    fun `super-bad`() {
        val text = "I'm super-bad"
        assertNotNull(match("super-bad", text))
        assertNotNull(match("super", text))
        assertNotNull(match("bad", text))
        assertNotNull(match("super bad", text))
        assertNotNull(match("superbad", text))
    }

    @Test
    fun `idk_what_this_would_be`() {
        val text = "Weird post with idk_what_this_would_be"
        assertNotNull(match("idk what this would be", text))
        assertNull(match("idk what this would be for", text))
        assertNotNull(match("idk", text))
        assertNotNull(match("idkwhatthiswouldbe", text))
    }

    @Test
    fun `parentheses`() {
        val text = "Post with context(iykyk)"
        assertNotNull(match("context(iykyk)", text))
        assertNotNull(match("context", text))
        assertNotNull(match("iykyk", text))
        assertNotNull(match("(iykyk)", text))
    }

    @Test
    fun `emoji`() {
        assertNotNull(match("🦋", "Post with 🦋"))
    }

    // phrases
    @Test
    fun `phrases`() {
        val text = "I like turtles, or how I learned to stop worrying and love the internet."
        assertNotNull(match("stop worrying", text))
        assertNotNull(match("turtles, or how", text))
    }

    // languages without spaces
    @Test
    fun `japanese with its language`() {
        val text = "私はカメが好きです、またはどのようにして心配するのをやめてインターネットを愛するようになったのか"
        assertNotNull(match("インターネット", text, languages = listOf("ja")))
    }

    @Test
    fun `japanese by its script when no language comes`() {
        val text = "私はカメが好きです、またはどのようにして心配するのをやめてインターネットを愛するようになったのか"
        assertNotNull(match("インターネット", text))
    }

    @Test
    fun `thai and vietnamese words by their script`() {
        assertNotNull(match("กาแฟ", "ฉันชอบกาแฟมาก"))
        assertNotNull(match("phở", "Tôi thích ăn phởrất nhiều"))
    }

    @Test
    fun `a latin word is still a word`() {
        assertNull(match("ai", "Use your brain, Eric"))
    }

    // timed mute words
    @Test
    fun `non-expired word`() {
        val now = 1_000_000L
        assertTrue(hasMutedWord(listOf(MutedWord("words", listOf("content"), now + 1_000)), "Mute words!", now = now))
    }

    @Test
    fun `expired word`() {
        val now = 1_000_000L
        assertFalse(hasMutedWord(listOf(MutedWord("words", listOf("content"), now - 1_000)), "Mute words!", now = now))
    }

    // returning MuteWordMatch
    @Test
    fun `matches all`() {
        val list = listOf(word("one"), word("two"), word("three"))
        assertEquals(2, matchMuteWords(list, "one two", now = 0)?.size)
    }

    // the glue
    @Test
    fun `a word is found in the quote, the card, the author or the tags of a post`() {
        val list = listOf(word("crypto"), word("rust", "tag"))
        assertEquals("crypto", mutedWordIn(list, listOf("Hello", "A quote about Crypto", "https://x.com/a")))
        assertEquals("rust", mutedWordIn(list, listOf("learning #rust today", "title")))
        assertNull(mutedWordIn(list, listOf("learning rust today", "title")))
        assertNull(mutedWordIn(emptyList(), listOf("anything")))
    }

    @Test
    fun `sanitized values`() {
        assertEquals("rust", sanitizeMutedWordValue("  #rust "))
        assertEquals("a b", sanitizeMutedWordValue("a b"))
        assertEquals("ab", sanitizeMutedWordValue("a​b"))
        assertEquals("#️", sanitizeMutedWordValue("#️"))
    }

    // the store
    private fun opened(dir: File = tmp.root) = MutedWordStore(dir)

    @Test
    fun `a word is added, trimmed, written and read back`() {
        val store = opened()
        assertTrue(store.addMutedWord("  Crypto  "))
        runBlocking { store.writeScope().join() }
        assertEquals(listOf("Crypto"), opened().items.value.map { it.value })
    }

    @Test
    fun `a duplicate in other letter case, an empty word and a long word are refused`() {
        val store = opened()
        assertTrue(store.addMutedWord("Crypto"))
        assertFalse(store.addMutedWord("crypto"))
        assertFalse(store.addMutedWord("   "))
        assertFalse(store.addMutedWord("x".repeat(MutedWordStore.MAX_LENGTH + 1)))
        assertTrue(store.addMutedWord("x".repeat(MutedWordStore.MAX_LENGTH)))
        assertEquals(2, store.items.value.size)
    }

    @Test
    fun `the list holds 1000 words at most`() {
        val store = opened()
        repeat(MutedWordStore.MAX_WORDS) { assertTrue(store.addMutedWord("word$it")) }
        assertFalse(store.addMutedWord("one more"))
        assertEquals(MutedWordStore.MAX_WORDS, store.items.value.size)
    }

    @Test
    fun `a word is removed in any letter case`() {
        val store = opened()
        store.addMutedWord("Crypto")
        store.addMutedWord("rust")
        store.removeMutedWord("CRYPTO")
        runBlocking { store.writeScope().join() }
        assertEquals(listOf("rust"), opened().items.value.map { it.value })
    }

    @Test
    fun `expired words are dropped at load`() {
        val store = opened()
        store.addMutedWord("old", expiresAt = System.currentTimeMillis() - 1_000)
        store.addMutedWord("new", expiresAt = System.currentTimeMillis() + 60_000)
        store.addMutedWord("forever")
        runBlocking { store.writeScope().join() }
        assertEquals(listOf("new", "forever"), opened().items.value.map { it.value })
    }

    @Test
    fun `a broken file is an empty list`() {
        File(tmp.root, "muted-words.json").writeText("{not json")
        assertTrue(opened().items.value.isEmpty())
    }

    @Test
    fun `an oversized file is an empty list`() {
        File(tmp.root, "muted-words.json").writeText("[" + " ".repeat(1_100_000) + "]")
        assertTrue(opened().items.value.isEmpty())
    }

    @Test
    fun `a hostile file is cleaned at load`() {
        File(tmp.root, "muted-words.json").writeText(
            """[{"value":"ok"},{"value":""},{"value":"OK"},{"value":"${"y".repeat(101)}"},{"value":"fine","targets":["content"],"extra":1}]"""
        )
        assertEquals(listOf("ok", "fine"), opened().items.value.map { it.value })
    }

    // the time left
    @Test
    fun `time left`() {
        val now = 10_000_000L
        val day = 24 * 60 * 60 * 1000L
        assertEquals("Forever", timeLeft(null, now))
        assertEquals("6 days left", timeLeft(now + 6 * day, now))
        assertEquals("1 day left", timeLeft(now + day, now))
        assertEquals("5 hours left", timeLeft(now + 5 * 60 * 60 * 1000L, now))
        assertEquals("1 hour left", timeLeft(now + 60 * 60 * 1000L, now))
        assertEquals("12 minutes left", timeLeft(now + 12 * 60 * 1000L, now))
        assertEquals("Expired", timeLeft(now - 1, now))
    }
}
