package com.mtga.app.data.accounts

import com.mtga.app.core.model.FollowedAccount
import com.mtga.app.core.model.FollowedAccount.Companion.MAIN
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.QuotedPost
import com.mtga.app.core.model.VerifiedType
import com.mtga.app.core.update.UpdateMode
import com.mtga.app.data.marks.Marks
import com.mtga.app.data.mute.MutedWord
import com.mtga.app.data.settings.Settings
import com.mtga.app.data.settings.StartTab
import com.mtga.app.data.settings.ThemeMode
import com.mtga.app.ui.component.SyncFrequency
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionCodecTest {

    @Test
    fun `folders survive an export and an import`() {
        val accounts = listOf(
            FollowedAccount("nasa", folder = "Science"),
            FollowedAccount("esa", folder = "Science"),
            FollowedAccount("nytimes", folder = "News"),
            FollowedAccount("someone")
        )
        val file = SubscriptionCodec.export(accounts, listOf(MAIN, "News", "Science", "Empty"), nowMillis = 0)

        val read = SubscriptionCodec.import(file)

        assertEquals(
            listOf(
                SubscriptionCodec.Entry("nasa", "Science"),
                SubscriptionCodec.Entry("esa", "Science"),
                SubscriptionCodec.Entry("nytimes", "News"),
                SubscriptionCodec.Entry("someone", null)
            ),
            read
        )
        // Main is never a group, an empty folder still is.
        assertTrue("\"name\":\"Empty\"" in file)
        assertTrue("\"name\":\"Main\"" !in file)
    }

    /** Fritter keys accounts by numeric user id, and members refer to those. */
    @Test
    fun `reads groups from a Fritter file keyed by numeric ids`() {
        val file = """
            {"subscriptions":[
              {"id":"11348282","screen_name":"NASA","name":"NASA"},
              {"id":"807095","screen_name":"nytimes","name":"The New York Times"}],
             "subscriptionGroups":[
              {"id":"g1","name":"Space","icon":"rocket","color":null,"created_at":"2024-01-01T00:00:00.000"},
              {"id":"g2","name":"Other","icon":"","color":null,"created_at":"2024-01-01T00:00:00.000"}],
             "subscriptionGroupMembers":[
              {"group_id":"g1","profile_id":"11348282"},
              {"group_id":"g2","profile_id":"11348282"}]}
        """.trimIndent()

        assertEquals(
            listOf(SubscriptionCodec.Entry("NASA", "Space"), SubscriptionCodec.Entry("nytimes", null)),
            SubscriptionCodec.import(file)
        )
    }

    @Test
    fun `a post link in plain text gives its author, never the post id`() {
        assertEquals(
            listOf(SubscriptionCodec.Entry("nasa"), SubscriptionCodec.Entry("esa")),
            SubscriptionCodec.import("https://x.com/nasa/status/2104470073905713351\n@esa")
        )
    }

    // Point 95, the whole backup. The protocol is QuaX's own test of its backup: every section written comes back, an
    // older file is still read, a file of the other shape too.
    // https://raw.githubusercontent.com/Teskann/QuaX/master/test/settings/settings_data_test.dart

    private fun post(id: String) = Post(
        id = id, authorHandle = "NASA", authorName = "NASA", text = "Liftoff \uD83D\uDE80", publishedAtMillis = 1_750_000_000_000,
        permalink = "https://x.com/NASA/status/$id", avatarUrl = "https://pbs.twimg.com/a.jpg",
        media = listOf(MediaItem("https://pbs.twimg.com/b", "https://pbs.twimg.com/b?name=orig", MediaType.PHOTO, altText = "A rocket")),
        quoted = QuotedPost("esa", "ESA", "Ready", "https://x.com/esa/status/77"), sensitive = false
    )

    private val accounts = listOf(
        FollowedAccount("nasa", folder = "Science", hideReposts = true),
        FollowedAccount("esa", hideReplies = true),
        FollowedAccount("someone")
    )
    private val marks = Marks(liked = listOf(post("2"), post("1")), archived = listOf(post("3")))
    private val words = listOf(MutedWord("election", expiresAt = 1_999_000_000_000), MutedWord("vote", targets = listOf("tag")))
    private val chosen = Settings(
        themeMode = ThemeMode.DARK, startMuted = true, useNitter = false, textScale = 1.3f, startTab = StartTab.ACCOUNTS,
        launchRefresh = SyncFrequency.NEVER, leftHanded = true,
        // Of the phone, never in the file.
        backgroundSync = true, notifyNewPosts = true, recentSearches = listOf("private search"), homeFolder = "Science",
        keepPostsDays = 7, updates = UpdateMode.OFF
    )
    private val full = SubscriptionCodec.export(accounts, listOf(MAIN, "Empty", "Science"), 0, marks, words, chosen)

    @Test
    fun `every section written comes back`() {
        val data = SubscriptionCodec.importFromFile(full)
        assertEquals(
            listOf(
                SubscriptionCodec.Entry("nasa", "Science", hideReposts = true),
                SubscriptionCodec.Entry("esa", hideReplies = true),
                SubscriptionCodec.Entry("someone")
            ),
            data.userSubscriptions
        )
        assertEquals(listOf("Empty", "Science"), data.subscriptionGroups)
        assertEquals(marks, data.tweets)
        assertEquals(words, data.mutedWords)
        assertEquals(
            chosen.copy(
                backgroundSync = false, notifyNewPosts = false, recentSearches = emptyList(), homeFolder = null,
                keepPostsDays = 0, updates = Settings().updates
            ),
            SubscriptionCodec.fromMap(Settings(), data.settings)
        )
        assertTrue("\"version\":1" in full)
    }

    @Test
    fun `the phone's own state is never written`() {
        listOf("private search", "backgroundSync", "notify", "recentSearches", "homeFolder", "welcomeSeen", "Millis\":0", "/data/")
            .forEach { assertTrue(it, it !in full) }
    }

    // What Fritter's SettingsData.fromJson reads, key by key: a likes row is its SavedTweet, content a JSON text.
    @Test
    fun `Fritter reads its own keys`() {
        val root = Json.parseToJsonElement(full).jsonObject
        assertEquals("dark", root["settings"]!!.jsonObject["theme.mode"]!!.jsonPrimitive.content)
        assertEquals(setOf("theme.mode", "theme.true_black", "media.mute"), root["settings"]!!.jsonObject.keys)
        val tweet = root["tweets"]!!.jsonArray.first().jsonObject
        assertEquals(setOf("id", "user_id", "content"), tweet.keys)
        val content = Json.parseToJsonElement(tweet["content"]!!.jsonPrimitive.content).jsonObject
        assertEquals("Liftoff \uD83D\uDE80", content["full_text"]!!.jsonPrimitive.content)
        assertEquals("[0,9]", content["display_text_range"].toString())
        assertEquals("NASA", content["user"]!!.jsonObject["screen_name"]!!.jsonPrimitive.content)
    }

    @Test
    fun `an accounts file of an older version is read, nothing else in it`() {
        val old = """{"exported_by":"MTGA","subscriptions":[{"id":"nasa","screen_name":"nasa","name":"nasa",
            "profile_image_url_https":null,"verified":0,"in_feed":1,"created_at":"2026-09-11 10:12:00"}],
            "subscriptionGroups":[],"subscriptionGroupMembers":[]}"""
        assertEquals(SubscriptionCodec.SettingsData(userSubscriptions = listOf(SubscriptionCodec.Entry("nasa"))), SubscriptionCodec.importFromFile(old))
    }

    // A saved tweet as Fritter writes it: X's own fields, the link to its picture past the text shown.
    @Test
    fun `a Fritter file gives its likes and the three choices both apps have`() {
        val content = """{"created_at":"Fri Sep 11 10:12:00 +0000 2026","id_str":"42","full_text":"Hello \uD83D\uDE80 https://t.co/x",
            "display_text_range":[0,7],"possibly_sensitive":false,"user":{"screen_name":"NASA","name":"NASA","verified":true},
            "extended_entities":{"media":[{"type":"photo","media_url_https":"https://pbs.twimg.com/p.jpg"},{"type":"video"}]}}"""
        val file = buildJsonObject {
            put("settings", buildJsonObject { put("theme.mode", "dark"); put("theme.true_black", true); put("media.mute", "yes"); put("locale", "fr") })
            putJsonArray("tweets") {
                add(buildJsonObject { put("id", "42"); put("user_id", "1"); put("content", content) })
                add(buildJsonObject { put("id", "43"); put("user_id", "1"); put("content", "not json") })
                add(buildJsonObject { put("id", "44"); put("user_id", "1"); put("content", null as String?) })
            }
        }.toString()
        val data = SubscriptionCodec.importFromFile(file)
        val like = data.tweets.liked.single()
        assertEquals("Hello \uD83D\uDE80", like.text)
        assertEquals("https://x.com/NASA/status/42", like.permalink)
        assertEquals(Instant.parse("2026-09-11T10:12:00Z").toEpochMilli(), like.publishedAtMillis)
        assertEquals(listOf("https://pbs.twimg.com/p.jpg"), like.media.map { it.previewUrl })
        assertEquals(VerifiedType.BLUE, like.verified)
        assertEquals(Settings(themeMode = ThemeMode.DARK, pureBlack = true), SubscriptionCodec.fromMap(Settings(), data.settings))
    }

    @Test
    fun `a broken file, a deep one and another app's give nothing`() {
        listOf(
            full.dropLast(40), "{", "[", "{}", "[]", "null", "[".repeat(200_000), """{"mtga":[],"tweets":{},"subscriptions":"x"}""",
            """{"version":3,"tasks":[{"title":"Milk"}]}"""
        ).forEach { assertEquals(it.take(20), SubscriptionCodec.SettingsData(), SubscriptionCodec.importFromFile(it).let { data -> if (it == "null") data.copy(userSubscriptions = emptyList()) else data }) }
    }

    @Test
    fun `a wrong type or a value out of bounds is left out, the rest is kept`() {
        val file = """{"subscriptions":[{"screen_name":"../../evil"},{"screen_name":7},{"screen_name":["a"]},{"screen_name":"nasa","id":"1"}],
            "subscriptionGroups":[{"id":"g","name":"${"x".repeat(5_000)}\u0000\n"},{"id":"h"},4],
            "subscriptionGroupMembers":[{"group_id":"g","profile_id":"1"}],
            "mtga":{"version":"99","accounts":{"nasa":{"hideReposts":"true","hideReplies":true},"esa":3},
            "liked":[{"id":"1"},7,${good("5")},${good("../5")},${good("6").replace("https://pbs.twimg.com/b", "file:///data/data/com.mtga.app/files/settings.json")},
              ${good("7").replace("\"sensitive\":false", "\"sensitive\":true")}],
            "archived":{"a":1},
            "mutedWords":[{"value":7},{"value":"${"w".repeat(101)}"},{"value":"ok","targets":["content","evil"]},{"value":"none","targets":["evil"]}],
            "settings":{"glass":"false","textScale":90.0,"startTab":"NOWHERE","themeMode":3,"compactPosts":true,
              "backgroundSync":true,"updates":"OFF","recentSearches":["x"],"keepPostsDays":1}}}"""
        val data = SubscriptionCodec.importFromFile(file)
        assertEquals(listOf(SubscriptionCodec.Entry("nasa", "x".repeat(100), hideReplies = true)), data.userSubscriptions.filter { it.handle == "nasa" })
        assertTrue(data.userSubscriptions.none { "." in it.handle || "/" in it.handle })
        assertEquals(listOf("x".repeat(100)), data.subscriptionGroups)
        // The picture kept in a file of the phone is out, its post stays.
        assertEquals(listOf("5" to 1, "6" to 0), data.tweets.liked.map { it.id to it.media.size })
        assertEquals(emptyList<Post>(), data.tweets.archived)
        assertEquals(listOf(MutedWord("ok", listOf("content"))), data.mutedWords)
        assertEquals(Settings(compactPosts = true), SubscriptionCodec.fromMap(Settings(), data.settings))
    }

    @Test
    fun `counts are bounded`() {
        val handles = (1..6_000).joinToString(",") { "{\"screen_name\":\"a$it\"}" }
        val groups = (1..300).joinToString(",") { "{\"id\":\"$it\",\"name\":\"f$it\"}" }
        val data = SubscriptionCodec.importFromFile("""{"subscriptions":[$handles],"subscriptionGroups":[$groups]}""")
        assertEquals(5_000 to 200, data.userSubscriptions.size to data.subscriptionGroups.size)
    }

    // A post as the file holds it, found in a backup of that one post.
    private fun good(id: String): String =
        Json.parseToJsonElement(SubscriptionCodec.export(emptyList(), emptyList(), 0, Marks(archived = listOf(post(id)))))
            .jsonObject["mtga"]!!.jsonObject["archived"]!!.jsonArray.single().toString()
}
