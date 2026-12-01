package com.mtga.app.data.mute

import kotlinx.serialization.Serializable

/*
 * Muted words, ported from Bluesky's atproto (dual MIT and Apache-2.0):
 * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/moderation/mutewords.ts#matchMuteWords
 * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/moderation/mutewords.ts#hasMutedWord
 *
 * not ported: actorTarget and the exclude-following branch (every post in a reader comes from an account followed)
 * not ported: Params.facets and Params.actor (a reader gives the tags itself, as tags, and has no actor record)
 * not ported: REGEX.ESCAPE and REGEX.SEPARATORS (declared in the file, read by no function of matchMuteWords)
 */

/**
 * List of 2-letter lang codes for languages that either don't use spaces, or don't use spaces in a way conducive to
 * word-based filtering. For these, we use a simple `String.includes` to check for a match.
 * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/moderation/mutewords.ts#LANGUAGE_EXCEPTIONS
 */
private val LANGUAGE_EXCEPTIONS = listOf(
    "ja", // Japanese
    "zh", // Chinese
    "ko", // Korean
    "th", // Thai
    "vi" // Vietnamese
)

// JavaScript's `\s` (ECMAScript WhiteSpace and LineTerminator), spelled out: Java's own `\s` is ASCII only and
// Android's regex engine reads it differently from the JVM's.
private const val JS_SPACE = "\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF"

// https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/moderation/mutewords.ts#REGEX
// `$` of the source is `\z` here: Java's `$` also matches before a final line terminator, JavaScript's does not.
private object REGEX {
    val LEADING_TRAILING_PUNCTUATION = Regex("(?:^\\p{P}+|\\p{P}+\\z)")
    val WORD_BOUNDARY = Regex("[$JS_SPACE]+?")
    val SPACE_OR_PUNCTUATION = Regex("(?:[$JS_SPACE]|\\p{P})+?")
    val PUNCTUATION = Regex("\\p{P}+")
    val SLASH = Regex("[/]+")
    val SPACE = Regex("[$JS_SPACE]")
}

/**
 * One muted word or phrase. [targets] is Bluesky's: "content" (the text, and the tags) or "tag" (the tags only).
 * [expiresAt] is in epoch milliseconds, null for ever (Bluesky keeps a date string).
 */
@Serializable
data class MutedWord(
    val value: String,
    val targets: List<String> = listOf("tag", "content"),
    val expiresAt: Long? = null
)

/**
 * The `MutedWord` that matched, and the string that matched the muted word.
 * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/moderation/mutewords.ts#MuteWordMatch
 */
data class MuteWordMatch(val word: MutedWord, val predicate: String)

/**
 * Checks if the given text matches any of the muted words, returning an array of matches. If no matches are found,
 * returns null.
 *
 * Posts of a reader come with no language, so [languages] stays empty and the substring branch of LANGUAGE_EXCEPTIONS
 * is taken from the script instead: a muted word or a text in Japanese, Chinese, Korean, Thai or Vietnamese script
 * (see [usesSpacelessScript]) is looked for with `contains`, as Bluesky does when the post says its language is one
 * of them. [tags] are the post's hashtags without the `#` ([outlineTags] and the facets' tags of the source), [now]
 * the clock the expiry reads.
 *
 * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/moderation/mutewords.ts#matchMuteWords
 */
fun matchMuteWords(
    mutedWords: List<MutedWord>,
    text: String,
    tags: List<String> = emptyList(),
    languages: List<String> = emptyList(),
    now: Long = System.currentTimeMillis()
): List<MuteWordMatch>? {
    val exception = LANGUAGE_EXCEPTIONS.contains(languages.firstOrNull() ?: "") ||
        (languages.isEmpty() && usesSpacelessScript(text))
    val outlineTags = tags.map { it.lowercase() }

    val matches = mutableListOf<MuteWordMatch>()

    outer@ for (muteWord in mutedWords) {
        val mutedWord = muteWord.value.lowercase()
        val postText = text.lowercase()

        // expired, ignore
        if (muteWord.expiresAt != null && muteWord.expiresAt < now) continue

        // `content` applies to tags as well
        if (outlineTags.contains(mutedWord)) {
            matches.add(MuteWordMatch(muteWord, muteWord.value))
            continue
        }
        // rest of the checks are for `content` only
        if (!muteWord.targets.contains("content")) continue
        // single character or other exception, has to use includes
        val spaceless = exception || (languages.isEmpty() && usesSpacelessScript(mutedWord))
        if ((mutedWord.length == 1 || spaceless) && postText.contains(mutedWord)) {
            matches.add(MuteWordMatch(muteWord, muteWord.value))
            continue
        }
        // too long
        if (mutedWord.length > postText.length) continue
        // exact match
        if (mutedWord == postText) {
            matches.add(MuteWordMatch(muteWord, muteWord.value))
            continue
        }
        // any muted phrase with space or punctuation
        if (REGEX.SPACE_OR_PUNCTUATION.containsMatchIn(mutedWord) && postText.contains(mutedWord)) {
            matches.add(MuteWordMatch(muteWord, muteWord.value))
            continue
        }

        // check individual character groups
        val words = postText.split(REGEX.WORD_BOUNDARY)
        for (word in words) {
            if (word == mutedWord) {
                matches.add(MuteWordMatch(muteWord, word))
                continue@outer
            }

            // compare word without leading/trailing punctuation, but allow internal
            // punctuation (such as `s@ssy`)
            val wordTrimmedPunctuation = word.replace(REGEX.LEADING_TRAILING_PUNCTUATION, "")

            if (mutedWord == wordTrimmedPunctuation) {
                matches.add(MuteWordMatch(muteWord, word))
                continue@outer
            }

            if (mutedWord.length > wordTrimmedPunctuation.length) continue

            if (REGEX.PUNCTUATION.containsMatchIn(wordTrimmedPunctuation)) {
                /**
                 * Exit case for any punctuation within the predicate that we _do_
                 * allow e.g. `and/or` should not match `Andor`.
                 */
                if (REGEX.SLASH.containsMatchIn(wordTrimmedPunctuation)) {
                    continue@outer
                }

                val spacedWord = wordTrimmedPunctuation.replace(REGEX.PUNCTUATION, " ")
                if (spacedWord == mutedWord) {
                    matches.add(MuteWordMatch(muteWord, word))
                    continue@outer
                }

                val contiguousWord = spacedWord.replace(REGEX.SPACE, "")
                if (contiguousWord == mutedWord) {
                    matches.add(MuteWordMatch(muteWord, word))
                    continue@outer
                }

                val wordParts = wordTrimmedPunctuation.split(REGEX.PUNCTUATION)
                for (wordPart in wordParts) {
                    if (wordPart == mutedWord) {
                        matches.add(MuteWordMatch(muteWord, word))
                        continue@outer
                    }
                }
            }
        }
    }

    return matches.ifEmpty { null }
}

/**
 * Checks if the given text matches any of the muted words, returning a boolean if any matches are found.
 * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/moderation/mutewords.ts#hasMutedWord
 */
fun hasMutedWord(
    mutedWords: List<MutedWord>,
    text: String,
    tags: List<String> = emptyList(),
    languages: List<String> = emptyList(),
    now: Long = System.currentTimeMillis()
): Boolean = matchMuteWords(mutedWords, text, tags, languages, now) != null

/**
 * The first muted word found in any of a post's [fields] (its text, its quote, its card, its links, its author's handle
 * and name), or null: the `#words` of every field are the tags. Glue of ours around [matchMuteWords], a reader's post
 * having several texts where Bluesky's has one.
 */
fun mutedWordIn(mutedWords: List<MutedWord>, fields: List<String>, now: Long = System.currentTimeMillis()): String? {
    if (mutedWords.isEmpty()) return null
    val tags = fields.flatMap { field -> HASHTAG.findAll(field).map { it.groupValues[1] }.toList() }
    for (field in fields) {
        matchMuteWords(mutedWords, field, tags, now = now)?.let { return it.first().word.value }
    }
    // A word that is only a tag is found even when no field holds it as text.
    return matchMuteWords(mutedWords, "", tags, now = now)?.first()?.word?.value
}

private val HASHTAG = Regex("#([\\p{L}\\p{N}_]+)")

/**
 * True when [s] holds a character of a script Bluesky's LANGUAGE_EXCEPTIONS names: Hiragana, Katakana and Han
 * (ja, zh), Hangul (ko), Thai (th), and the letters of Vietnamese (đ, ơ, ư and Latin Extended Additional's
 * U+1EA0 to U+1EF9). Not in the source, which is told the post's language: a reader's posts carry none.
 */
private fun usesSpacelessScript(s: String): Boolean {
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        i += Character.charCount(cp)
        when (Character.UnicodeScript.of(cp)) {
            Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HAN,
            Character.UnicodeScript.HANGUL, Character.UnicodeScript.THAI -> return true
            else -> Unit
        }
        if (cp in 0x1EA0..0x1EF9 || cp == 0x0110 || cp == 0x0111 || cp == 0x01A0 || cp == 0x01A1 || cp == 0x01AF || cp == 0x01B0) return true
    }
    return false
}
