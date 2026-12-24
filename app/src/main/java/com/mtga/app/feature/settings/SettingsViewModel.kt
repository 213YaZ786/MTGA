package com.mtga.app.feature.settings

import com.mtga.app.core.update.UpdateMode
import com.mtga.app.R
import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.accounts.SubscriptionCodec
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.settings.Settings
import coil3.SingletonImageLoader
import com.mtga.app.core.media.OfflineMedia
import com.mtga.app.data.settings.AutoDownload
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.settings.StartTab
import com.mtga.app.data.settings.ThemeMode
import com.mtga.app.sync.SyncWorker
import com.mtga.app.ui.component.SyncFrequency
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(
    private val store: SettingsStore,
    private val cache: FeedCache,
    private val accounts: AccountStore,
    private val offline: OfflineMedia,
    private val context: Context
) : ViewModel() {

    /** One line to show after an import or export, then cleared. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun messageShown() {
        _message.value = null
    }

    fun setKeepPostsDays(days: Int) {
        store.update { it.copy(keepPostsDays = days) }
        viewModelScope.launch {
            cache.applyRetention()
            offline.keepOnly(cache.storedPostIds())
            measureStorage()
        }
    }

    /** Writes the followed list to a file the reader picked. */
    fun exportAccounts(uri: Uri) {
        val list = accounts.accounts.value
        val folders = accounts.folders.value
        viewModelScope.launch {
            val text = SubscriptionCodec.export(list, folders)
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null
                }.getOrDefault(false)
            }
            _message.value = if (written) {
                "Exported ${list.size} accounts"
            } else {
                "Could not write that file"
            }
        }
    }

    /**
     * Follows every account found in a file the reader picked. Accepts
     * Fritter, Squawker and MTGA exports, or plain text with handles.
     */
    fun importAccounts(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        // An account list is a few kilobytes. A huge file is
                        // not one, and reading it whole would only cost memory.
                        // readNBytes would be shorter, but needs Android 13.
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(8 * 1024)
                        while (out.size() < MAX_IMPORT_BYTES) {
                            val read = stream.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                        }
                        String(out.toByteArray())
                    }
                }.getOrNull()
            }
            if (text == null) {
                _message.value = "Could not read that file"
                return@launch
            }
            val entries = SubscriptionCodec.import(text)
            // One account or one folder said in the singular (requests.md point 82, Frontr's point 33).
            // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/settings/SettingsViewModel.kt#importAccounts
            _message.value = if (entries.isEmpty()) {
                "No accounts found in that file"
            } else {
                val added = accounts.addAll(entries)
                val already = entries.size - added
                val folders = entries.mapNotNull { it.folder }.distinct().size
                context.resources.getQuantityString(R.plurals.followed_new_accounts, added, added.toString()) +
                    (if (already > 0) ", $already already followed" else "") +
                    (if (folders > 0) ", in ${context.resources.getQuantityString(R.plurals.folders_count, folders, folders.toString())}" else "")
            }
        }
    }

    private companion object {
        const val MAX_IMPORT_BYTES = 2 * 1024 * 1024
    }

    val settings: StateFlow<Settings> = store.settings

    private val _storageBytes = MutableStateFlow<Long?>(null)
    val storageBytes: StateFlow<Long?> = _storageBytes.asStateFlow()

    /**
     * Pictures Coil keeps on disk so a second look at a post costs nothing.
     *
     * Counted separately because it is what makes the number Android shows in
     * app info far larger than the saved posts. Those are text and weigh
     * kilobytes, the images weigh megabytes, and reading one number for the
     * other looks like the app is lying about its own size.
     */
    private val _imageCacheBytes = MutableStateFlow<Long?>(null)
    val imageCacheBytes: StateFlow<Long?> = _imageCacheBytes.asStateFlow()

    /** Media saved for offline reading, and how many files that is. */
    private val _offlineBytes = MutableStateFlow<Long?>(null)
    val offlineBytes: StateFlow<Long?> = _offlineBytes.asStateFlow()

    private val _offlineCount = MutableStateFlow(0)
    val offlineCount: StateFlow<Int> = _offlineCount.asStateFlow()

    init {
        measureStorage()
    }

    fun setTheme(mode: ThemeMode) = store.update { it.copy(themeMode = mode) }

    fun setPureBlack(enabled: Boolean) = store.update { it.copy(pureBlack = enabled) }

    fun setGlass(enabled: Boolean) = store.update { it.copy(glass = enabled) }

    // https://raw.githubusercontent.com/213YaZ786/LinkedOut/main/app/src/main/java/com/linkedout/app/feature/settings/SettingsViewModel.kt#setLeftHanded
    fun setLeftHanded(enabled: Boolean) = store.update { it.copy(leftHanded = enabled) }

    fun setShowCounts(enabled: Boolean) = store.update { it.copy(showCounts = enabled) }

    fun setTextScale(scale: Float) = store.update { it.copy(textScale = scale) }

    fun setCompactPosts(enabled: Boolean) = store.update { it.copy(compactPosts = enabled) }

    fun setSquareAvatars(enabled: Boolean) = store.update { it.copy(squareAvatars = enabled) }

    fun setMediaOnWifiOnly(enabled: Boolean) = store.update { it.copy(mediaOnWifiOnly = enabled) }

    fun setAutoplayVideos(enabled: Boolean) = store.update { it.copy(autoplayVideos = enabled) }

    fun setStartMuted(enabled: Boolean) = store.update { it.copy(startMuted = enabled) }

    fun setSource(option: SourceOption, enabled: Boolean) = store.update { option.set(it, enabled) }

    fun setStartTab(tab: StartTab) = store.update { it.copy(startTab = tab) }

    // As Feeder's setSyncFrequency stores the choice (not ported: its schedulePeriodicRssSync, nothing runs in the background):
    // https://github.com/spacecowboy/Feeder/blob/master/app/src/main/java/com/nononsenseapps/feeder/archmodel/SettingsStore.kt#setSyncFrequency
    fun setSyncFrequency(value: SyncFrequency) = store.update { it.copy(launchRefresh = value) }

    fun setShareAsNitter(enabled: Boolean) = store.update { it.copy(shareAsNitter = enabled) }

    // A plain switch stored as Feeder's setSyncFrequency stores its choice:
    // https://github.com/spacecowboy/Feeder/blob/master/app/src/main/java/com/nononsenseapps/feeder/archmodel/SettingsStore.kt#setSyncFrequency
    fun setKeepPlace(enabled: Boolean) = store.update { it.copy(keepPlace = enabled) }

    fun setBackgroundSync(enabled: Boolean) {
        store.update { it.copy(backgroundSync = enabled) }
        applySchedule()
    }

    /**
     * Turning notifications on starts the clock: only posts published after
     * this moment are ever announced. The permission is asked by the screen
     * before this is called.
     */
    /**
     * The watermark is cleared either way. Zero means "first pass", and the
     * first pass saves the newest posts already on screen rather than waiting
     * for the next one to be published.
     */
    fun setUpdates(mode: UpdateMode) = store.update { it.copy(updates = mode) }

    fun setAutoDownloadMedia(value: AutoDownload) = store.update {
        it.copy(autoDownloadMedia = value, autoDownloadedUntilMillis = 0)
    }

    fun setNotifyNewPosts(enabled: Boolean) = store.update {
        it.copy(
            notifyNewPosts = enabled,
            notifySinceMillis = if (enabled) System.currentTimeMillis() else it.notifySinceMillis
        )
    }

    fun setInterval(minutes: Int) {
        store.update { it.copy(syncIntervalMinutes = minutes) }
        applySchedule()
    }

    fun setWifiOnly(enabled: Boolean) {
        store.update { it.copy(syncOnWifiOnly = enabled) }
        applySchedule()
    }

    /** Deletes saved posts only. Followed accounts and settings stay. */
    fun clearSavedPosts() {
        viewModelScope.launch {
            cache.clear()
            measureStorage()
        }
    }

    fun measureStorage() {
        viewModelScope.launch {
            _storageBytes.value = cache.sizeBytes()
            _imageCacheBytes.value = withContext(Dispatchers.IO) {
                runCatching { SingletonImageLoader.get(context).diskCache?.size ?: 0L }
                    .getOrDefault(0L)
            }
            _offlineBytes.value = offline.sizeBytes()
            _offlineCount.value = offline.entries().size
        }
    }

    fun clearOfflineMedia() {
        viewModelScope.launch {
            offline.clear()
            _message.value = "Saved media cleared"
            measureStorage()
        }
    }

    /** Frees the pictures. They come back on their own the next time a post is read. */
    fun clearImageCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { SingletonImageLoader.get(context).diskCache?.clear() }
            }
            _message.value = "Cached images cleared"
            measureStorage()
        }
    }

    private fun applySchedule() {
        val current = store.current
        if (current.backgroundSync) {
            SyncWorker.schedule(context, current.syncIntervalMinutes, current.syncOnWifiOnly)
        } else {
            SyncWorker.cancel(context)
        }
    }
}
