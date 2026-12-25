package com.mtga.app.data.mute

import com.mtga.app.core.common.writeTextAtomically
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * The muted words: Bluesky keeps them in the account's preferences (mutedWordsPref.items), here they are kept on this
 * phone only, in dir/muted-words.json written in one step. At most [MAX_WORDS] words of at most [MAX_LENGTH]
 * characters, the ones expired at load dropped (the "expired, ignore" of MutedWords.kt's matchMuteWords); a broken or
 * oversized file is an empty list.
 *
 * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/agent.ts#addMutedWord
 * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/agent.ts#removeMutedWord
 * not ported: removeMutedWords (the dialog removes one at a time), upsertMutedWords (deprecated),
 * updateMutedWord (a word is removed and added again, never renewed), updatePreferences, the TID id and
 * migrateLegacyMutedWordsItems (no account, no legacy list: a word is told by its value)
 *
 * The file is written as DataStore's FileStorage writes (Apache-2.0): under a mutex, a scratch file beside it moved over
 * it; read as its FileReadScope reads, a file that cannot be read being the default value, an empty list.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/datastore/datastore-core/src/jvmAndAndroidMain/kotlin/androidx/datastore/core/FileStorage.kt#writeScope
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/datastore/datastore-core/src/jvmAndAndroidMain/kotlin/androidx/datastore/core/FileStorage.kt#readData
 * not ported: checkNotClosed and close (the store is never closed), createParentDirectories (filesDir exists),
 * the exception text about several instances of DataStore, runFileDiagnosticsIfNotCorruption and wrapExceptionIfDueToDirectBoot
 * (no diagnostics: a failed read is an empty list, a failed write is retried at the next change), FileWriteScope's
 * fsync and scratch move (writeTextAtomically does them)
 */
class MutedWordStore(parentDirPath: File) {

    private val file = File(parentDirPath, "muted-words.json")
    private val transactionMutex = Mutex()
    private val mutedWordsPref = MutableStateFlow(readData())

    /** The muted words in the order they were added: the dialog shows the newest first. */
    val items: StateFlow<List<MutedWord>> get() = mutedWordsPref

    /** Add a muted word to the list; false when its sanitizedValue is empty, too long, there already in any letter case, or the list is full. */
    fun addMutedWord(value: String, expiresAt: Long? = null, targets: List<String> = listOf("tag", "content")): Boolean {
        val sanitizedValue = sanitizeMutedWordValue(value)
        if (sanitizedValue.isEmpty() || sanitizedValue.length > MAX_LENGTH) return false
        var match = false
        mutedWordsPref.update { items ->
            match = items.size >= MAX_WORDS || items.any { it.value.lowercase() == sanitizedValue.lowercase() }
            if (match) items else items + MutedWord(sanitizedValue, targets, expiresAt)
        }
        if (!match) writeScope()
        return !match
    }

    /**
     * Add several, a backup's, each by the rules of [addMutedWord]; how many were new. A word whose end has passed is
     * left out, as [readData] does.
     * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/agent.ts#addMutedWords
     */
    fun addMutedWords(newMutedWords: List<MutedWord>): Int = newMutedWords
        .filter { word -> word.expiresAt == null || word.expiresAt >= System.currentTimeMillis() }
        .count { word -> addMutedWord(word.value, word.expiresAt, word.targets) }

    /** Remove a muted word from the list, told by its value in any letter case. */
    fun removeMutedWord(value: String) {
        var match = false
        mutedWordsPref.update { items ->
            match = items.any { it.value.lowercase() == value.lowercase() }
            items.filter { it.value.lowercase() != value.lowercase() }
        }
        if (match) writeScope()
    }

    /** Writes the file in one step; the returned job ends when it is on disk. */
    fun writeScope(): Job = CoroutineScope(Dispatchers.IO).launch {
        transactionMutex.withLock {
            // The list is read once the lock is held, so the last write is always the newest list.
            try {
                file.writeTextAtomically(JSON.encodeToString(MUTED_WORDS, mutedWordsPref.value))
            } catch (cause: IOException) {
                // A list not written is lost at the next start, never a crash: the folder can be gone when the app is torn down.
            }
        }
    }

    private fun readData(): List<MutedWord> {
        if (!file.exists() || file.length() > MAX_FILE_BYTES) return listOf()
        val mutedWords = runCatching { JSON.decodeFromString(MUTED_WORDS, file.readText()) }.getOrNull() ?: return listOf()
        val seen = HashSet<String>()
        val items = mutedWords
            .filter { muteWord -> muteWord.value.isNotBlank() && muteWord.value.length <= MAX_LENGTH }
            .filter { muteWord -> muteWord.expiresAt == null || muteWord.expiresAt >= System.currentTimeMillis() }
            .filter { muteWord -> seen.add(muteWord.value.lowercase()) }
        return items.subList(0, minOf(MAX_WORDS, items.size))
    }

    companion object {
        const val MAX_WORDS = 1000
        const val MAX_LENGTH = 100
        private const val MAX_FILE_BYTES = 1_000_000L
        private val JSON = Json { ignoreUnknownKeys = true }
        private val MUTED_WORDS = ListSerializer(MutedWord.serializer())
    }
}

/**
 * The value trimmed, a leading `#` (not one before the emoji selector) and the soft hyphen, word joiner, zero width
 * joiners and space, and the line breaks removed.
 * https://raw.githubusercontent.com/bluesky-social/atproto/main/packages/api/src/util.ts#sanitizeMutedWordValue
 */
fun sanitizeMutedWordValue(value: String): String =
    value
        .trim()
        .replace(Regex("^#(?!\\uFE0F)"), "")
        // The source's pattern has no `g` flag: only the first run of these characters goes.
        .replaceFirst(Regex("[\\r\\n\\u00AD\\u2060\\u200D\\u200C\\u200B]+"), "")
