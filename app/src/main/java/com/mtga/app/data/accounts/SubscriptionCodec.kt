package com.mtga.app.data.accounts

import com.mtga.app.core.link.XLink
import com.mtga.app.core.model.FollowedAccount
import com.mtga.app.core.model.Post
import com.mtga.app.data.marks.Marks
import com.mtga.app.data.mute.MutedWord
import com.mtga.app.data.mute.MutedWordStore
import com.mtga.app.data.settings.Settings
import com.mtga.app.data.settings.ThemeMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Reads and writes the backup: the followed accounts and their folders, the
 * likes and archives, the muted words and the settings. Pure, no Android.
 *
 * The file format is the one Fritter and Squawker share, checked against both
 * sources in September 2026 (lib/settings/_data.dart, lib/database/entities.dart):
 *
 * { "subscriptions": [ { "id": "...", "screen_name": "...", "name": "...",
 *   "profile_image_url_https": null, "verified": 0, "in_feed": 1,
 *   "created_at": "2026-09-11 10:12:00" } ],
 *   "subscriptionGroups": [ { "id": "...", "name": "...", "icon": "",
 *   "color": null, "created_at": "2026-09-11T10:12:00Z" } ],
 *   "subscriptionGroupMembers": [ { "group_id": "...", "profile_id": "..." } ],
 *   "settings": { "theme.mode": "dark" }, "tweets": [ { "id": "...",
 *   "user_id": "...", "content": "..." } ], "mtga": { "version": 1 } }
 *
 * Folders are those groups. Main is not written as one: an account in no
 * group is in Main, which is also how those apps read an ungrouped account.
 * They allow an account in several groups, MTGA files it in one, so an import
 * keeps the first group each account appears in.
 *
 * What those apps have no key for is under "mtga", which they skip.
 *
 * One honest gap: both apps key accounts by X's numeric user id, which MTGA
 * never learns. The export puts the handle in "id" and in "profile_id".
 * Fritter and Squawker read the file, but may need to look each account up
 * again.
 *
 * Import is forgiving: that JSON, from any of the three apps, or plain text
 * with handles, @handles or x.com links, one per line or separated by commas.
 *
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/accounts/SubscriptionCodec.kt
 * https://raw.githubusercontent.com/jonjomckay/fritter/master/lib/settings/settings_export_screen.dart#L118-L145
 * https://raw.githubusercontent.com/jonjomckay/fritter/master/lib/settings/_data.dart#L20-L62
 */
object SubscriptionCodec {

    /** One account read from a file, and the folder it was in, when the file says. */
    data class Entry(
        val handle: String,
        val folder: String? = null,
        val hideReposts: Boolean = false,
        val hideReplies: Boolean = false
    )

    /** All a file holds, checked. [subscriptionGroups] are the folders, empty ones too. */
    data class SettingsData(
        val settings: JsonObject = JsonObject(emptyMap()),
        val userSubscriptions: List<Entry> = emptyList(),
        val subscriptionGroups: List<String> = emptyList(),
        val tweets: Marks = Marks(),
        val mutedWords: List<MutedWord> = emptyList()
    )

    /** The most a file may weigh, in bytes. */
    const val MAX_BYTES = 32L * 1024 * 1024
    private const val VERSION = 1
    private const val MAX_ACCOUNTS = 5_000
    private const val MAX_FOLDERS = 200
    private const val MAX_FOLDER_LENGTH = 100
    private const val MAX_TWEETS = 10_000

    // Fritter's own names for the choices both apps have.
    // https://raw.githubusercontent.com/jonjomckay/fritter/master/lib/constants.dart#L10-L35
    private const val optionThemeMode = "theme.mode"
    private const val optionThemeTrueBlack = "theme.true_black"
    private const val optionMediaDefaultMute = "media.mute"

    /**
     * The settings a backup carries, by their name in [Settings]. Everything else is left out: what this phone
     * granted or measured (notifications, background checks, updates, places on the screen, what was read or
     * searched) and the days posts are kept, which would delete some.
     */
    private val OPTIONS = setOf(
        "useXcomDirect", "useFxTwitter", "useNitter", "olderFromArchives", "useDuckDuckGo", "launchRefresh",
        "themeMode", "pureBlack", "glass", "showCounts", "textScale", "compactPosts", "leftHanded", "squareAvatars",
        "startMuted", "autoplayVideos", "mediaOnWifiOnly", "autoDownloadMedia", "startTab", "shareAsNitter", "keepPlace"
    )
    private val FRITTER_OPTIONS = mapOf(
        "themeMode" to optionThemeMode,
        "pureBlack" to optionThemeTrueBlack,
        "startMuted" to optionMediaDefaultMute
    )
    private val TEXT_SCALE = 0.8f..2f

    private val json = Json { ignoreUnknownKeys = true }
    private val prefs = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC)

    fun export(
        accounts: List<FollowedAccount>,
        folders: List<String>,
        nowMillis: Long = System.currentTimeMillis(),
        marks: Marks = Marks(),
        mutedWords: List<MutedWord> = emptyList(),
        settings: Settings = Settings()
    ): String {
        val groups = folders.filter { it != FollowedAccount.MAIN }
        val options = toMap(settings)
        val root = buildJsonObject {
            put("exported_by", "MTGA")
            put("settings", JsonObject(options.filterKeys { it in FRITTER_OPTIONS.values }))
            put(
                "subscriptions",
                buildJsonArray {
                    accounts.forEach { account ->
                        add(
                            buildJsonObject {
                                put("id", account.handle)
                                put("screen_name", account.handle)
                                put("name", account.displayName ?: account.handle)
                                put("profile_image_url_https", null as String?)
                                put("verified", 0)
                                put("in_feed", 1)
                                put("created_at", DATE.format(Instant.ofEpochMilli(account.addedAtMillis.coerceAtLeast(0))))
                            }
                        )
                    }
                }
            )
            put(
                "subscriptionGroups",
                buildJsonArray {
                    groups.forEach { name ->
                        add(
                            buildJsonObject {
                                put("id", groupId(name))
                                put("name", name)
                                // Blank asks both apps for their default icon.
                                put("icon", "")
                                put("color", null as Int?)
                                put("created_at", Instant.ofEpochMilli(nowMillis).toString())
                            }
                        )
                    }
                }
            )
            put(
                "subscriptionGroupMembers",
                buildJsonArray {
                    accounts.filter { it.folder != FollowedAccount.MAIN && it.folder in groups }.forEach { account ->
                        add(
                            buildJsonObject {
                                put("group_id", groupId(account.folder))
                                put("profile_id", account.handle)
                            }
                        )
                    }
                }
            )
            put("tweets", JsonArray(marks.liked.map(SavedTweet::toMap)))
            put(
                "mtga",
                buildJsonObject {
                    put("version", VERSION)
                    put(
                        "accounts",
                        buildJsonObject {
                            accounts.filter { it.hideReposts || it.hideReplies }.forEach { account ->
                                put(
                                    account.handle,
                                    buildJsonObject {
                                        put("hideReposts", account.hideReposts)
                                        put("hideReplies", account.hideReplies)
                                    }
                                )
                            }
                        }
                    )
                    put("liked", JsonArray(marks.liked.map { json.encodeToJsonElement(Post.serializer(), it) }))
                    put("archived", JsonArray(marks.archived.map { json.encodeToJsonElement(Post.serializer(), it) }))
                    put("mutedWords", JsonArray(mutedWords.map { json.encodeToJsonElement(MutedWord.serializer(), it) }))
                    put("settings", JsonObject(options.filterKeys { it in OPTIONS }))
                }
            )
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    /**
     * Accounts found in [text], valid, deduplicated ignoring case, in file
     * order, each with its folder when the file has one.
     */
    fun import(text: String): List<Entry> = importFromFile(text).userSubscriptions

    /**
     * All of [text] this app knows, each field checked: a wrong type, an unknown key or a value out of bounds is left
     * out, the rest of the file is kept. A file of another app, or a broken one, gives an empty [SettingsData].
     * Fritter's SettingsData.fromJson, which a wrong type stops whole. Its searchSubscriptions have no place here.
     * https://raw.githubusercontent.com/jonjomckay/fritter/master/lib/settings/_data.dart#L36-L53
     */
    fun importFromFile(text: String): SettingsData {
        val content = text.removePrefix("\uFEFF").trim()
        if (!content.startsWith("{") && !content.startsWith("[")) return SettingsData(userSubscriptions = checked(fromText(content)))
        val data = runCatching { json.parseToJsonElement(content) }.getOrNull() ?: return SettingsData()
        val subscriptions = checked(fromJson(data))
        val root = data as? JsonObject ?: return SettingsData(userSubscriptions = subscriptions)
        val mtga = root["mtga"] as? JsonObject
        val hidden = (mtga?.get("accounts") as? JsonObject).orEmpty().entries
            .associate { (handle, choices) -> handle.lowercase() to choices as? JsonObject }
        val liked = mtga?.tweets("liked") { json.decodeFromJsonElement(Post.serializer(), it) }
        return SettingsData(
            settings = settings(root),
            userSubscriptions = subscriptions.map { entry ->
                val choices = hidden[entry.handle.lowercase()] ?: return@map entry
                entry.copy(hideReposts = choices.flag("hideReposts"), hideReplies = choices.flag("hideReplies"))
            },
            subscriptionGroups = root.objects("subscriptionGroups").mapNotNull { folderName(it.text("name")) }
                .distinctBy { it.lowercase() }.take(MAX_FOLDERS),
            tweets = Marks(
                // Fritter's saved tweets, and the liked ones QuaX keeps apart under its own key.
                liked = liked ?: listOf("likedTweets", "tweets").flatMap { root.tweets(it, SavedTweet::fromMap).orEmpty() }.distinctBy { it.id },
                archived = mtga?.tweets("archived") { json.decodeFromJsonElement(Post.serializer(), it) }.orEmpty()
            ),
            mutedWords = mtga?.objects("mutedWords").orEmpty().take(MutedWordStore.MAX_WORDS).mapNotNull(::mutedWord)
        )
    }

    /** The choices of a file put over [current]; a value of the wrong type or unknown to this version is left out. */
    fun fromMap(current: Settings, settings: JsonObject): Settings {
        val restored = settings.entries.filter { it.key in OPTIONS }.fold(current) { kept, (key, value) ->
            val map = prefs.encodeToJsonElement(Settings.serializer(), kept) as JsonObject
            if ((map[key] as? JsonPrimitive)?.isString != (value as? JsonPrimitive)?.isString) return@fold kept
            runCatching { prefs.decodeFromJsonElement(Settings.serializer(), JsonObject(map + (key to value))) }
                .getOrNull()?.takeIf { it.textScale in TEXT_SCALE } ?: kept
        }
        // Chosen by a file as by hand (SettingsViewModel.setAutoDownloadMedia).
        return if (restored.autoDownloadMedia == current.autoDownloadMedia) restored else restored.copy(autoDownloadedUntilMillis = 0)
    }

    /** The settings a file carries, Fritter's names beside ours. */
    private fun toMap(settings: Settings): Map<String, JsonElement> {
        val map = prefs.encodeToJsonElement(Settings.serializer(), settings) as JsonObject
        return map.filterKeys { it in OPTIONS } + mapOf(
            optionThemeMode to JsonPrimitive(settings.themeMode.name.lowercase()),
            optionThemeTrueBlack to JsonPrimitive(settings.pureBlack),
            optionMediaDefaultMute to JsonPrimitive(settings.startMuted)
        )
    }

    /** Fritter's three first, ours over them. */
    private fun settings(root: JsonObject): JsonObject {
        val settings = (root["settings"] as? JsonObject).orEmpty()
        val shared = FRITTER_OPTIONS.mapNotNull { (key, option) -> settings[option]?.let { key to it } }.toMap()
        val themeMode = (shared["themeMode"] as? JsonPrimitive)?.contentOrNull
            ?.let { mode -> ThemeMode.entries.firstOrNull { it.name.equals(mode, ignoreCase = true) } }
        val own = ((root["mtga"] as? JsonObject)?.get("settings") as? JsonObject).orEmpty().filterKeys { it in OPTIONS }
        val theme = if (themeMode == null) emptyMap() else mapOf("themeMode" to JsonPrimitive(themeMode.name))
        return JsonObject(shared - "themeMode" + theme + own)
    }

    private fun checked(found: List<Entry>): List<Entry> =
        found.asSequence().mapNotNull { entry -> FollowedAccount.normalise(entry.handle)?.let { entry.copy(handle = it) } }
            .distinctBy { it.handle.lowercase() }.take(MAX_ACCOUNTS).toList()

    /** A folder's name on one line, null when there is none. */
    private fun folderName(name: String?): String? =
        name?.filterNot(Char::isISOControl)?.trim()?.take(MAX_FOLDER_LENGTH)?.ifEmpty { null }

    private fun mutedWord(item: JsonObject): MutedWord? =
        runCatching { json.decodeFromJsonElement(MutedWord.serializer(), item) }.getOrNull()
            ?.let { word -> word.copy(targets = word.targets.filter { it == "tag" || it == "content" }.distinct()) }
            ?.takeIf { word -> word.targets.isNotEmpty() && word.value.isNotBlank() && word.value.length <= MutedWordStore.MAX_LENGTH }

    private fun JsonObject.tweets(key: String, fromMap: (JsonObject) -> Post?): List<Post>? {
        if (this[key] !is JsonArray) return null
        return objects(key).asSequence().take(MAX_TWEETS)
            .mapNotNull { runCatching { fromMap(it) }.getOrNull()?.let(SavedTweet::checked) }
            .distinctBy { it.id }.toList()
    }

    /**
     * Stable for a given name, so two exports of the same folders agree and
     * a file read back matches its members to its groups.
     */
    private fun groupId(name: String): String = UUID.nameUUIDFromBytes("mtga-folder:$name".toByteArray()).toString()

    private fun fromJson(root: JsonElement): List<Entry> {
        val list = when (root) {
            is JsonObject -> root["subscriptions"] as? JsonArray
            is JsonArray -> root
            else -> null
        } ?: return emptyList()

        // Group names by id, then each account's first group, by the account's
        // id in the file. Fritter's ids are numeric user ids, MTGA's are
        // handles, and the member list refers to whichever the file used.
        val groupNames = (root as? JsonObject)?.objects("subscriptionGroups").orEmpty().take(MAX_FOLDERS)
            .mapNotNull { group -> group.text("id")?.let { id -> folderName(group.text("name"))?.let { id to it } } }
            .toMap()
        val folderOfProfile = LinkedHashMap<String, String>()
        (root as? JsonObject)?.objects("subscriptionGroupMembers").orEmpty()
            .forEach { member ->
                val profile = member.text("profile_id") ?: return@forEach
                val name = member.text("group_id")?.let(groupNames::get) ?: return@forEach
                folderOfProfile.putIfAbsent(profile, name)
            }

        return list.mapNotNull { element ->
            when (element) {
                is JsonObject -> {
                    val handle = element.text("screen_name") ?: element.text("screenName") ?: element.text("handle")
                    handle?.let { Entry(it, folderOfProfile[element.text("id") ?: it]) }
                }
                is JsonPrimitive -> element.contentOrNull?.let { Entry(it) }
                else -> null
            }
        }
    }

    private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true

    private fun fromText(text: String): List<Entry> =
        text.split('\n', ',', ';', ' ', '\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { token ->
                when (val link = XLink.parse(token)) {
                    is XLink.Profile -> Entry(link.handle)
                    is XLink.Post -> link.handle?.let { Entry(it) }
                    null -> if (token.contains("://")) null else Entry(token)
                }
            }
}
