package com.mtga.app.data.repository

import com.mtga.app.core.model.Post
import com.mtga.app.core.model.QuotedPost
import com.mtga.app.core.network.HostThrottle
import com.mtga.app.data.fxtwitter.FxTwitterParser
import com.mtga.app.data.xcom.SyndicationSource
import com.mtga.app.data.xcom.XPagePayload
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Test protocol: JUnit 4 (https://github.com/junit-team/junit4). Each answer is a reduced shape of the sources' real
// answers, written by hand with neutral words: FxTwitter's status (FxEmbed's APIStatus.possibly_sensitive, absent on an
// old post), X's embed tweet-result (react-tweet's Tweet.possibly_sensitive?), and x.com's page in the shape of
// XPagePollTest (legacy's key under details, legacy or the tweet itself; the saved pages carry none).
/** Each source's possibly_sensitive read into Post.sensitive: true, false, or null when absent; and the merge rule. */
class SensitiveMarkParsingTest {

    private val client = HttpClient(OkHttp)
    private val syndication = SyndicationSource(client, HostThrottle())

    @After
    fun close() = client.close()

    private fun fxStatus(id: String, mark: String, quote: String = "") =
        """{"id":"$id","url":"https://x.com/example/status/$id","text":"A plain post","created_timestamp":1790000000,
        "author":{"screen_name":"example","name":"Example"},$quote
        "media":{"all":[{"type":"photo","url":"https://pbs.twimg.com/media/a.jpg","width":10,"height":10}]}$mark}"""

    private fun fxTimeline(vararg statuses: String) = """{"code":200,"results":[${statuses.joinToString(",")}],"cursor":{"bottom":null}}"""

    @Test
    fun `FxTwitter reads the key true, false and absent`() {
        val posts = FxTwitterParser.timeline(
            fxTimeline(
                fxStatus("11", ""","possibly_sensitive":true"""),
                fxStatus("12", ""","possibly_sensitive":false"""),
                fxStatus("13", "")
            )
        )!!.posts

        assertEquals(listOf(true, false, null), posts.map { it.sensitive })
    }

    @Test
    fun `FxTwitter reads a quote's own mark`() {
        val quote = """"quote":{"id":"21","url":"https://x.com/other/status/21","text":"Quoted","author":{"screen_name":"other","name":"Other"},"possibly_sensitive":true},"""
        val post = FxTwitterParser.timeline(fxTimeline(fxStatus("14", ""","possibly_sensitive":false""", quote)))!!.posts.single()

        assertEquals(false, post.sensitive)
        assertEquals(true, post.quoted!!.sensitive)
    }

    private fun embed(mark: String): JsonObject = Json.parseToJsonElement(
        """{"__typename":"Tweet","id_str":"2116926409788580202","text":"A plain post",
        "user":{"screen_name":"example","name":"Example"},
        "mediaDetails":[{"type":"photo","media_url_https":"https://pbs.twimg.com/media/b.jpg"}]$mark}"""
    ) as JsonObject

    @Test
    fun `X's embed reads the key true, false and absent`() {
        assertEquals(true, syndication.toPost(embed(""","possibly_sensitive":true"""))!!.sensitive)
        assertEquals(false, syndication.toPost(embed(""","possibly_sensitive":false"""))!!.sensitive)
        assertNull(syndication.toPost(embed(""))!!.sensitive)
    }

    private val user = """"core":{"user_results":{"result":{"core":{"name":"A","screen_name":"a"}}}}"""

    private fun xPage(tweetExtra: String, details: String = ""): String {
        val tweet = """{"__typename":"Tweet","rest_id":"1",$user,"details":{"created_at_ms":1790000000000,"full_text":"Plain"$details}$tweetExtra}"""
        val answer = """{"data":{"items":[{"__typename":"TimelineTweet","tweet_results":{"result":$tweet}}]}}"""
        return "<script>(\$R=>\$R[1]={kind:\"Result.Ok\",value:" + JsonPrimitive(answer) + "})</script>"
    }

    @Test
    fun `the x_com page reads the key where X's legacy object puts it, else no mark`() {
        assertEquals(true, XPagePayload.posts(xPage(""","legacy":{"possibly_sensitive":true}""")).single().sensitive)
        assertEquals(false, XPagePayload.posts(xPage("", details = ""","possibly_sensitive":false""")).single().sensitive)
        assertEquals(true, XPagePayload.posts(xPage(""","possibly_sensitive":true""")).single().sensitive)
        assertNull(XPagePayload.posts(xPage("")).single().sensitive)
    }

    private fun post(mark: Boolean?, quoteMark: Boolean? = null) = Post(
        id = "31", authorHandle = "example", authorName = "Example", text = "A plain post", publishedAtMillis = 1L,
        permalink = "https://x.com/example/status/31", sensitive = mark,
        quoted = QuotedPost("other", "Other", "Quoted", "https://x.com/other/status/32", sensitive = quoteMark)
    )

    @Test
    fun `two sources merge a known mark over none, and true over false`() {
        assertEquals(false, post(null).mergedWith(post(false)).sensitive)
        assertEquals(false, post(false).mergedWith(post(null)).sensitive)
        assertEquals(true, post(false).mergedWith(post(true)).sensitive)
        assertEquals(true, post(true).mergedWith(post(false)).sensitive)
        assertNull(post(null).mergedWith(post(null)).sensitive)
        assertEquals(true, post(false, quoteMark = null).mergedWith(post(false, quoteMark = true)).quoted!!.sensitive)
        assertEquals(false, post(false, quoteMark = false).mergedWith(post(false, quoteMark = null)).quoted!!.sensitive)
    }
}
