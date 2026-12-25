package com.mtga.app.feature.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import com.mtga.app.R
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mtga.app.BuildConfig
import com.mtga.app.core.system.BatteryExemption
import com.mtga.app.core.update.UpdateMode
import com.mtga.app.core.update.Updates
import com.mtga.app.data.settings.AutoDownload
import com.mtga.app.data.settings.StartTab
import com.mtga.app.data.settings.ThemeMode
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.navigation.WidthClass
import com.mtga.app.sync.NewPostNotifier
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.ui.component.ChoiceDialog
import com.mtga.app.ui.component.FloatingFrame
import com.mtga.app.ui.component.GlassSlider
import com.mtga.app.ui.component.SyncFrequency
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import com.mtga.app.ui.component.FloatingTop
import com.mtga.app.ui.component.LocalDockPadding
import com.mtga.app.ui.component.QuietButton
import com.mtga.app.ui.component.SettingsActionTile
import com.mtga.app.ui.component.SettingsFoldedSections
import com.mtga.app.ui.component.SettingsHeaderSpacer
import com.mtga.app.ui.component.SettingsListDetail
import com.mtga.app.ui.component.SettingsSection
import com.mtga.app.ui.component.SettingsSectionTitle
import com.mtga.app.ui.component.SettingsSwitchTile
import com.mtga.app.ui.component.SettingsTile
import com.mtga.app.ui.component.SettingsTileGrid
import com.mtga.app.ui.component.SideDockClearance
import com.mtga.app.ui.component.ZoneAlertDialog
import com.mtga.app.ui.icon.MtgaIcons
import com.mtga.app.ui.theme.TEXT_SCALES
import com.mtga.app.ui.theme.textScaleLabel
import com.mtga.app.ui.theme.textScaleOf
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import com.mtga.app.data.mute.MutedWordStore
import com.mtga.app.ui.component.MutedWordsDialog

private enum class OpenDialog { NONE, THEME, TEXT_SIZE, KEEP, FREQUENCY, CLEAR, START_TAB, AUTO_DOWNLOAD, UPDATES, LAUNCH_REFRESH, MUTED_WORDS }

/** The groups of settings: one page after another on a phone, a list and the chosen one's page on a wide window. */
private val APPEARANCE = SettingsSection("appearance", "Appearance", SettingsIcons.Palette)
private val MEDIA = SettingsSection("media", "Media", SettingsIcons.Image)
private val SOURCES = SettingsSection("sources", "Sources", SettingsIcons.Dns)
private val READING = SettingsSection("reading", "Reading", MtgaIcons.Comment)
private val BACKGROUND = SettingsSection("background", "Background updates", MtgaIcons.Refresh)
private val STORAGE = SettingsSection("storage", "Storage", MtgaIcons.Folder)
private val ACCOUNTS_FILE = SettingsSection("accounts", "Backup", MtgaIcons.Person)
private val SUPPORT = SettingsSection("support", "Support", MtgaIcons.Pulse)
private val ABOUT = SettingsSection("about", "About", MtgaIcons.Info)
private val SECTIONS = listOf(APPEARANCE, MEDIA, SOURCES, READING, BACKGROUND, STORAGE, ACCOUNTS_FILE, SUPPORT, ABOUT)

private fun updatesLabel(mode: UpdateMode): String = when (mode) {
    UpdateMode.OFF -> "Off"
    UpdateMode.NOTIFY -> "Notify me"
    UpdateMode.INSTALL -> "Install"
}

private fun autoDownloadLabel(value: AutoDownload): String = when (value) {
    AutoDownload.OFF -> "Never"
    AutoDownload.UNMETERED -> "On Wi-Fi only"
    AutoDownload.ANY -> "On Wi-Fi or mobile data"
}

// Each section's switches, functions of their own: SettingsScreen is past the limit of what Robolectric's
// instrumentation can rewrite (ASM's "Too many operations"), as Frontr's appearanceTiles.
// https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsScreen.kt#appearanceTiles
// not ported: keepPlaceTile (Keep my place sits in readingTiles beside Share as Nitter, the one switch list per section)
private fun appearanceTiles(settings: com.mtga.app.data.settings.Settings, viewModel: SettingsViewModel) = listOf(
    SettingsSwitchTile(
        id = "black", name = "Pure black", title = "Pure black", icon = SettingsIcons.Night,
        summary = "Deeper blacks at night",
        checked = settings.pureBlack, enabled = settings.themeMode != ThemeMode.LIGHT,
        onChange = viewModel::setPureBlack
    ),
    SettingsSwitchTile(
        id = "glass", name = "Glass effects", title = "Glass effects", icon = SettingsIcons.AutoAwesome,
        summary = "Liquid glass over your wallpaper's colours",
        checked = settings.glass, onChange = viewModel::setGlass
    ),
    SettingsSwitchTile(
        id = "counts", name = "Counts", title = "Show counts", icon = MtgaIcons.Heart,
        summary = "Replies, reposts and likes under each post",
        checked = settings.showCounts, onChange = viewModel::setShowCounts
    ),
    SettingsSwitchTile(
        id = "compact", name = "Compact posts", title = "Compact posts", icon = SettingsIcons.GridView,
        summary = "More posts on screen",
        checked = settings.compactPosts, onChange = viewModel::setCompactPosts
    ),
    SettingsSwitchTile(
        id = "square", name = "Square avatars", title = "Square avatars", icon = MtgaIcons.Person,
        summary = "Rounded squares instead of circles",
        checked = settings.squareAvatars, onChange = viewModel::setSquareAvatars
    ),
    SettingsSwitchTile(
        id = "lefthanded", name = "Left-handed", title = "Left-handed", icon = SettingsIcons.SwipeLeft,
        summary = "",
        checked = settings.leftHanded, onChange = viewModel::setLeftHanded
    )
)

// Media's, Sources' and Reading's switches, split out the same way, as appearanceTiles above.
private fun mediaTiles(settings: com.mtga.app.data.settings.Settings, viewModel: SettingsViewModel) = listOf(
    SettingsSwitchTile(
        id = "mediaWifi", name = "Media on Wi-Fi", title = "Media on Wi-Fi only", icon = SettingsIcons.Wifi,
        summary = "On mobile data, media waits for a tap",
        checked = settings.mediaOnWifiOnly, onChange = viewModel::setMediaOnWifiOnly
    ),
    SettingsSwitchTile(
        id = "autoplay", name = "Autoplay", title = "Play videos automatically", icon = MtgaIcons.Play,
        summary = "Silently, as you scroll",
        checked = settings.autoplayVideos, onChange = viewModel::setAutoplayVideos
    ),
    SettingsSwitchTile(
        id = "muted", name = "Start muted", title = "Start videos muted", icon = MtgaIcons.VolumeOff,
        summary = "Sound off until you tap the speaker",
        checked = settings.startMuted, onChange = viewModel::setStartMuted
    )
)

private fun sourceTiles(settings: com.mtga.app.data.settings.Settings, viewModel: SettingsViewModel) =
    SOURCE_OPTIONS.map { option ->
        SettingsSwitchTile(
            id = "source:${option.title}", name = option.title, title = option.title, icon = SettingsIcons.Dns,
            summary = option.summary,
            checked = option.isOn(settings), onChange = { viewModel.setSource(option, it) }
        )
    }

private fun readingTiles(settings: com.mtga.app.data.settings.Settings, viewModel: SettingsViewModel) = listOf(
    SettingsSwitchTile(
        id = "nitter", name = "Share as Nitter", title = "Share links as Nitter", icon = MtgaIcons.Share,
        summary = "Links that open without X",
        checked = settings.shareAsNitter, onChange = viewModel::setShareAsNitter
    ),
    SettingsSwitchTile(
        id = "keepPlace", name = "Keep my place", title = "Keep my place", icon = MtgaIcons.Bookmark,
        summary = "Home opens where you left it",
        checked = settings.keepPlace, onChange = viewModel::setKeepPlace
    )
)

private val KEEP_DAYS = listOf(7, 30, 90, 365, 0)

private fun keepLabel(days: Int): String = when (days) {
    0 -> "Forever"
    7 -> "One week"
    30 -> "One month"
    90 -> "Three months"
    365 -> "One year"
    else -> "$days days"
}

/**
 * Settings as tiles, ported from SMS's SettingsScreen (our own app, which follows Android's Quick Settings
 * tile): https://github.com/213YaZ786/SMS/blob/main/app/src/main/java/com/yaz/sms/feature/settings/SettingsScreen.kt
 * Sections, switches, actions and the page are laid out as there; MTGA's Settings is a tab of the dock,
 * so the header has no back button.
 *
 * The title pinned, the list fading under it, a switch tile toggled by a tap or a long press, a setting whose
 * parent is off left out, the version and Thanks as plain text after About's tiles (requests.md point 70), as
 * Frontr's Settings: https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsScreen.kt#SettingsScreen
 * not ported: sectionTiles (MTGA's About has no switch, so switches then actions is already Frontr's order)
 * not ported: Frontr's "self" tile, redditLinksEnabled, setup's leftText (Reddit only or not in MTGA's Settings yet)
 */
@Composable
fun SettingsScreen(
    onOpenDiagnostics: () -> Unit,
    onOpenDebugLog: () -> Unit,
    onOpenWelcome: () -> Unit,
    onOpenSavedMedia: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel()
) {
    val settings by viewModel.settings.collectAsState()
    val mutedStore: MutedWordStore = koinInject()
    val mutedWords by mutedStore.items.collectAsState()
    val settingsToImport by viewModel.settingsToImport.collectAsState()
    val storageBytes by viewModel.storageBytes.collectAsState()
    val imageCacheBytes by viewModel.imageCacheBytes.collectAsState()
    val offlineBytes by viewModel.offlineBytes.collectAsState()
    val offlineCount by viewModel.offlineCount.collectAsState()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    // Changed in system settings, so read again each time the screen returns.
    var xLinksOn by remember { mutableStateOf(xLinksEnabled(context)) }
    LifecycleResumeEffect(Unit) {
        xLinksOn = xLinksEnabled(context)
        onPauseOrDispose { }
    }
    var dialog by rememberSaveable { mutableStateOf(OpenDialog.NONE) }
    var sectionId by rememberSaveable { mutableStateOf(APPEARANCE.id) }
    val section = SECTIONS.first { it.id == sectionId }
    // On a phone every section starts folded; the one open stays open across a turn of the screen.
    var openId by rememberSaveable { mutableStateOf("") }
    val openSection = SECTIONS.firstOrNull { it.id == openId }
    // The page's scroll, held here so a drag on the header drives it (FloatingFrame's `scroll`): the folded
    // list on a phone, the chosen section's page on a wide window (it starts at the top again for each section).
    val compactScroll = rememberScrollState()
    val detailScroll = rememberSaveable(sectionId, saver = ScrollState.Saver) { ScrollState(0) }
    // not ported: topBarScroll (exitUntilCollapsedScrollBehavior, point 70: the title stays, as Frontr's point 50)

    LaunchedEffect(Unit) { viewModel.measureStorage() }

    // The system file picker, so no storage permission is ever needed.
    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let(viewModel::exportAccounts) }
    val importer = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::importAccounts) }

    // Notifications can be blocked in Android at any time, so this is read
    // again whenever the screen comes back, like the X links state.
    val notifier = remember { NewPostNotifier(context) }
    var notificationsAllowed by remember { mutableStateOf(notifier.canNotify()) }
    LifecycleResumeEffect(Unit) {
        notificationsAllowed = notifier.canNotify()
        onPauseOrDispose { }
    }
    /*
     * The progress line of automatic saving is a notification like any
     * other, so Android 13 and later want the same permission. Asked at the
     * moment automatic saving is turned on, and a refusal changes nothing to
     * the saving itself, only to seeing how far it is. Same as LinkedOut.
     */
    val downloadNotificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { notificationsAllowed = notifier.canNotify() }
    val askForDownloadNotifications: () -> Unit = {
        if (!notifier.canNotify() &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            downloadNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Asked at the moment the reader turns notifications on, never before.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsAllowed = notifier.canNotify()
        if (granted && notificationsAllowed) {
            viewModel.setNotifyNewPosts(true)
        } else {
            // Refused now or earlier. Android will not ask twice, so its own
            // screen is the only way left, and the reader decides there.
            Toast.makeText(context, "Notifications are off for MTGA in Android", Toast.LENGTH_SHORT).show()
            openNotificationSettings(context)
        }
    }
    val onNotifyChange: (Boolean) -> Unit = { enabled ->
        when {
            !enabled -> viewModel.setNotifyNewPosts(false)
            notifier.canNotify() -> viewModel.setNotifyNewPosts(true)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED ->
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> {
                // Permission granted or not needed, but switched off in Android.
                Toast.makeText(context, "Notifications are off for MTGA in Android", Toast.LENGTH_SHORT).show()
                openNotificationSettings(context)
            }
        }
    }

    val message by viewModel.message.collectAsState()
    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.messageShown()
        }
    }

    val measuring = "Measuring"
    val mutedLabel = if (mutedWords.isEmpty()) "None" else pluralStringResource(R.plurals.muted_words, mutedWords.size, mutedWords.size)
    val storageSize = storageBytes?.let { Formatter.formatShortFileSize(context, it) }
    val cacheSize = imageCacheBytes?.let { Formatter.formatShortFileSize(context, it) }
    val mediaSize = offlineBytes?.let { "${pluralStringResource(R.plurals.files, offlineCount, offlineCount)}, ${Formatter.formatShortFileSize(context, it)}" }

    val tiles: Map<SettingsSection, List<SettingsSwitchTile>> = mapOf(
        APPEARANCE to appearanceTiles(settings, viewModel),
        MEDIA to mediaTiles(settings, viewModel),
        SOURCES to sourceTiles(settings, viewModel),
        READING to readingTiles(settings, viewModel),
        BACKGROUND to listOf(
            SettingsSwitchTile(
                id = "sync", name = "New posts", title = "Check for new posts", icon = MtgaIcons.Refresh,
                summary = "Even when the app is closed",
                checked = settings.backgroundSync,
                onChange = { enabled ->
                    viewModel.setBackgroundSync(enabled)
                    // Asked here and nowhere else: the reader just asked for
                    // work that runs with the app closed. See BatteryExemption.
                    if (enabled) BatteryExemption.request(context)
                }
            ),
            SettingsSwitchTile(
                id = "syncWifi", name = "Wi-Fi only", title = "Wi-Fi only", icon = SettingsIcons.Wifi,
                summary = if (!settings.backgroundSync) "Needs Check for new posts" else "No mobile data for background checks",
                checked = settings.syncOnWifiOnly, enabled = settings.backgroundSync,
                onChange = viewModel::setWifiOnly
            ),
            SettingsSwitchTile(
                id = "notify", name = "Notify", title = "Notify about new posts", icon = MtgaIcons.Bell,
                summary = when {
                    !settings.backgroundSync -> "Needs Check for new posts"
                    settings.notifyNewPosts && !notificationsAllowed -> "Blocked by Android"
                    else -> "Grouped, one sound per check"
                },
                // Shown off while Android blocks it, so a tap then means
                // "make it work" and leads to the permission or Android's page.
                checked = settings.notifyNewPosts && notificationsAllowed, enabled = settings.backgroundSync,
                onChange = onNotifyChange
            )
        )
    )

    // What opens a choice, a page or a link: tiles of the same grid, the value as the second line.
    val actions: Map<SettingsSection, List<SettingsActionTile>> = mapOf(
        APPEARANCE to listOf(
            SettingsActionTile(
                id = "theme", name = "Theme", title = "Theme", icon = SettingsIcons.Brightness,
                value = themeLabel(settings.themeMode), summary = themeLabel(settings.themeMode),
                onClick = { dialog = OpenDialog.THEME }
            ),
            SettingsActionTile(
                id = "textSize", name = "Text size", title = "Text size", icon = SettingsIcons.FormatSize,
                value = textScaleLabel(settings.textScale),
                summary = textScaleLabel(settings.textScale),
                onClick = { dialog = OpenDialog.TEXT_SIZE }
            )
        ),
        MEDIA to listOf(
            SettingsActionTile(
                id = "autoSave", name = "Save media", title = "Save media automatically", icon = MtgaIcons.Download,
                value = autoDownloadLabel(settings.autoDownloadMedia), summary = autoDownloadLabel(settings.autoDownloadMedia),
                onClick = { dialog = OpenDialog.AUTO_DOWNLOAD }
            )
        ),
        READING to listOf(
            SettingsActionTile(
                id = "startTab", name = "Start on", title = "Start on", icon = MtgaIcons.Home,
                value = startTabLabel(settings.startTab), summary = startTabLabel(settings.startTab),
                onClick = { dialog = OpenDialog.START_TAB }
            ),
            SettingsActionTile(
                id = "refreshLaunch", name = "Refresh at launch", title = "Refresh at launch", icon = SettingsIcons.Timer,
                value = settings.launchRefresh.tile, summary = settings.launchRefresh.line,
                onClick = { dialog = OpenDialog.LAUNCH_REFRESH }
            ),
            SettingsActionTile(
                id = "xLinks", name = "X links", title = "Open X links in MTGA", icon = SettingsIcons.Link,
                value = if (xLinksOn) "On" else "Off",
                summary = if (xLinksOn) "x.com links open here" else "Turn on Open supported links",
                onClick = { openLinkSettings(context) }
            ),
            SettingsActionTile(
                id = "mutedWords", name = "Muted words", title = "Muted words", icon = MtgaIcons.VisibilityOff,
                value = mutedLabel, summary = mutedLabel,
                onClick = { dialog = OpenDialog.MUTED_WORDS }
            )
        ),
        // Shown only while Check for new posts is on, as the kit hides the switch tiles that depend on it (androidx
        // Preference's setVisible, iOS's Settings), Frontr's Frequency tile:
        // https://github.com/androidx/androidx/blob/androidx-main/preference/preference/src/main/java/androidx/preference/Preference.java#setVisible
        BACKGROUND to listOfNotNull(
            SettingsActionTile(
                id = "frequency", name = "Frequency", title = "Frequency", icon = SettingsIcons.Timer,
                value = intervalLabel(settings.syncIntervalMinutes),
                summary = "Checks run " + intervalLabel(settings.syncIntervalMinutes).replaceFirstChar { it.lowercase() },
                onClick = { dialog = OpenDialog.FREQUENCY }
            ).takeIf { settings.backgroundSync }
        ),
        STORAGE to listOf(
            SettingsActionTile(
                id = "keep", name = "Keep posts", title = "Keep posts", icon = SettingsIcons.Timer,
                value = keepLabel(settings.keepPostsDays),
                summary = keepLabel(settings.keepPostsDays),
                onClick = { dialog = OpenDialog.KEEP }
            ),
            SettingsActionTile(
                id = "savedPosts", name = "Saved posts", title = "Saved posts", icon = MtgaIcons.Delete,
                value = storageSize ?: measuring, summary = storageSize ?: measuring,
                onClick = { dialog = OpenDialog.CLEAR }
            ),
            SettingsActionTile(
                id = "savedMedia", name = "Saved media", title = "Saved media", icon = MtgaIcons.Download,
                value = mediaSize ?: measuring, summary = mediaSize ?: measuring,
                onClick = onOpenSavedMedia
            ),
            SettingsActionTile(
                id = "cache", name = "Cached images", title = "Cached images", icon = SettingsIcons.Image,
                value = cacheSize ?: measuring, summary = cacheSize ?: measuring,
                onClick = viewModel::clearImageCache
            )
        ),
        ACCOUNTS_FILE to listOf(
            SettingsActionTile(
                id = "export", name = "Back up", title = "Back up", icon = SettingsIcons.Upload,
                value = "To a file", summary = "Accounts, likes, muted words and settings",
                onClick = { exporter.launch("mtga-backup.json") }
            ),
            SettingsActionTile(
                id = "import", name = "Restore", title = "Restore", icon = MtgaIcons.Download,
                value = "From a file", summary = "An MTGA, Fritter or Squawker file, or handles",
                onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
            )
        ),
        SUPPORT to listOf(
            SettingsActionTile(
                id = "connection", name = "Connection check", title = "Connection check", icon = MtgaIcons.Pulse,
                value = "Servers", summary = "Which servers answer",
                onClick = onOpenDiagnostics
            ),
            SettingsActionTile(
                id = "log", name = "Activity log", title = "Activity log", icon = SettingsIcons.Code,
                value = "Open", summary = "What MTGA did lately",
                onClick = onOpenDebugLog
            )
        ),
        ABOUT to listOf(
            // Dialer's About "Guide" tile (YAZ/Dialer feature/settings/SettingsScreen.kt, id "guide"):
            // the same first tile in every app. The guide opens over Settings and shows the current choices,
            // so welcomeSeen is kept instead of reset as Dialer does.
            SettingsActionTile(
                id = "guide", name = "Guide", title = "Guide", icon = MtgaIcons.Play,
                value = "Show again", summary = "See the welcome pages again",
                onClick = onOpenWelcome
            ),
            SettingsActionTile(
                id = "updates", name = "Updates", title = "Updates", icon = SettingsIcons.Update,
                value = updatesLabel(settings.updates), summary = updatesLabel(settings.updates),
                onClick = { dialog = OpenDialog.UPDATES }
            ),
            SettingsActionTile(
                id = "version", name = "MTGA", title = "MTGA ${BuildConfig.VERSION_NAME}", icon = MtgaIcons.Info,
                value = BuildConfig.VERSION_NAME, summary = "No account, no tracking, no ads"
            ),
            SettingsActionTile(
                id = "source", name = "Source code", title = "Source code", icon = SettingsIcons.Code,
                value = "github.com/213YaZ786/MTGA", summary = "github.com/213YaZ786/MTGA",
                onClick = { uriHandler.openUri("https://github.com/213YaZ786/MTGA") }
            ),
            SettingsActionTile(
                id = "thanks", name = "Thanks", title = "Thanks", icon = MtgaIcons.Heart,
                value = "Nitter", summary = "To Nitter and the people who run its servers"
            )
        )
    )

    // One section's page: its name, then its tiles: the switches first, then what opens something.
    val page: @Composable ColumnScope.(SettingsSection) -> Unit = { which ->
        SettingsSectionTitle(which.title)
        val list: List<SettingsTile> = tiles[which].orEmpty() + actions[which].orEmpty()
        if (list.isNotEmpty()) SettingsTileGrid(list)
    }

    // The window decides: a list and a page side by side from Medium up, as a phone held upright
    // keeps one page. The panes take the whole width, so the readable inset is dropped; the side dock
    // still needs its room when the readable column no longer clears it (see MtgaApp's clearsPill).
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = WidthClass.of(maxWidth) != WidthClass.COMPACT
        val inset = LocalReadableInset.current
        val dockRoom = if (wide && inset >= SideDockClearance) SideDockClearance else 0.dp
        val dockPadding = LocalDockPadding.current
        CompositionLocalProvider(LocalReadableInset provides if (wide) 0.dp else inset) {
          Box(Modifier.fillMaxSize().padding(start = dockRoom)) {
            // Point 70: the title never moves (no scroll behaviour), the sections fade under it (softEdge).
            FloatingFrame(
                bottom = 0.dp,
                scroll = if (wide) detailScroll else compactScroll,
                softEdge = true,
                // "Settings" small and centred on the top line, no large title: the sections start 16 dp under it.
                top = { FloatingTop("Settings") }
            ) { padding ->
                if (wide) {
                    SettingsListDetail(
                        // SettingsListDetail adds its own 24 dp: 8 dp less in the header gives the 16.
                        padding = PaddingValues(top = (padding.calculateTopPadding() - 8.dp).coerceAtLeast(0.dp)),
                        sections = SECTIONS,
                        section = section,
                        onSection = { sectionId = it.id },
                        detailScroll = detailScroll,
                        detail = { page(section) }
                    )
                } else {
                    // Scrolls at full width, rows pushed in by the readable inset, so the
                    // margins of a tablet scroll like the rest. See ReadableScroll.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(compactScroll)
                            .padding(horizontal = LocalReadableInset.current)
                    ) {
                        SettingsHeaderSpacer(padding)
                        Spacer(Modifier.height(16.dp))
                        SettingsFoldedSections(SECTIONS, open = openSection, onOpen = { openId = it?.id.orEmpty() }) { which ->
                            val list: List<SettingsTile> = tiles[which].orEmpty() + actions[which].orEmpty()
                            if (list.isNotEmpty()) SettingsTileGrid(list)
                        }
                        Spacer(Modifier.height(24.dp))
                        // The floating dock covers the bottom: the last section stays above it.
                        Spacer(Modifier.height(dockPadding))
                    }
                }
            }
          }
        }
    }

    when (dialog) {
        OpenDialog.LAUNCH_REFRESH -> RefreshDialog(
            selected = settings.launchRefresh,
            onPick = viewModel::setSyncFrequency,
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.START_TAB -> ChoiceDialog(
            title = "Start on",
            options = StartTab.entries.map { it to startTabLabel(it) },
            selected = settings.startTab,
            onPick = viewModel::setStartTab,
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.THEME -> ChoiceDialog(
            title = "Theme",
            options = ThemeMode.entries.map { it to themeLabel(it) },
            selected = settings.themeMode,
            onPick = viewModel::setTheme,
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.TEXT_SIZE -> ChoiceDialog(
            title = "Text size",
            options = TEXT_SCALES.map { it to textScaleLabel(it) },
            // A 0.9 stored by an older version shows Default chosen (point 77).
            selected = textScaleOf(settings.textScale),
            onPick = viewModel::setTextScale,
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.UPDATES -> ChoiceDialog(
            title = "Updates",
            options = UpdateMode.entries.map { it to updatesLabel(it) },
            selected = settings.updates,
            onPick = { mode ->
                viewModel.setUpdates(mode)
                // Installing needs Android's leave, asked when chosen.
                if (mode == UpdateMode.INSTALL && !Updates.canInstall(context)) Updates.allowInstalls(context)
            },
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.AUTO_DOWNLOAD -> ChoiceDialog(
            title = "Save media automatically",
            options = AutoDownload.entries.map { it to autoDownloadLabel(it) },
            selected = settings.autoDownloadMedia,
            onPick = { choice ->
                viewModel.setAutoDownloadMedia(choice)
                if (choice != AutoDownload.OFF) askForDownloadNotifications()
            },
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.KEEP -> ChoiceDialog(
            title = "Keep posts",
            options = KEEP_DAYS.map { it to keepLabel(it) },
            selected = settings.keepPostsDays,
            onPick = viewModel::setKeepPostsDays,
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.FREQUENCY -> ChoiceDialog(
            title = "Check for new posts",
            options = INTERVALS.map { it to intervalLabel(it) },
            selected = settings.syncIntervalMinutes,
            onPick = viewModel::setInterval,
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.CLEAR -> ZoneAlertDialog(
            onDismissRequest = { dialog = OpenDialog.NONE },
            // The title alone, as Frontr's Clear saved posts dialog.
            title = { Text("Clear saved posts?") },
            confirmButton = {
                BoldButton(filled = true, onClick = {
                    viewModel.clearSavedPosts()
                    dialog = OpenDialog.NONE
                }) { Text("Clear") }
            },
            dismissButton = {
                QuietButton(onClick = { dialog = OpenDialog.NONE }) { Text("Cancel") }
            }
        )
        OpenDialog.MUTED_WORDS -> MutedWordsDialog(
            store = mutedStore,
            timerIcon = SettingsIcons.Timer,
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.NONE -> Unit
    }

    // A file's settings are used on a yes alone, everything else of it is already in.
    if (settingsToImport != null) {
        ZoneAlertDialog(
            onDismissRequest = viewModel::keepSettings,
            title = { Text("Use this file's settings?") },
            confirmButton = { BoldButton(filled = true, onClick = viewModel::importSettings) { Text("Use them") } },
            dismissButton = { QuietButton(onClick = viewModel::keepSettings) { Text("Keep mine") } }
        )
    }
}

/**
 * The choice dialog of Refresh at launch, as ChoiceDialog draws its frame (ZoneAlertDialog, title, a centred line, one
 * button): the line says the stop, the glass slider moves over the nine stops and the value is saved as it moves.
 * https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/ui/component/ChoiceDialog.kt#ChoiceDialog
 * not ported: ChoiceDialog's option capsules, Tick, danger and icon (a slider takes their place), its Cancel button
 * (nothing is pending, Done closes)
 */
@Composable
internal fun RefreshDialog(selected: SyncFrequency, onPick: (SyncFrequency) -> Unit, onDismiss: () -> Unit) {
    val options = SyncFrequency.entries
    ZoneAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Refresh at launch") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    selected.line,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                GlassSlider(
                    value = selected.ordinal.toFloat(),
                    onValueChange = { onPick(options[it.toInt().coerceIn(0, options.lastIndex)]) },
                    valueRange = 0f..options.lastIndex.toFloat(),
                    steps = options.size - 2,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
                )
            }
        },
        confirmButton = { QuietButton(onClick = onDismiss) { Text("Done") } }
    )
}

private fun startTabLabel(tab: StartTab): String = when (tab) {
    StartTab.HOME -> "Home"
    StartTab.ACCOUNTS -> "Accounts"
    StartTab.LAST -> "Last tab used"
}

private fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> "Same as the system"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

private val INTERVALS = listOf(15, 30, 60, 180, 360)

private fun intervalLabel(minutes: Int): String = when {
    minutes < 60 -> "Every $minutes minutes"
    minutes == 60 -> "Every hour"
    else -> "Every ${minutes / 60} hours"
}

// xLinksEnabled, openNotificationSettings and openLinkSettings live in SystemPages.kt, shared with the welcome guide.
