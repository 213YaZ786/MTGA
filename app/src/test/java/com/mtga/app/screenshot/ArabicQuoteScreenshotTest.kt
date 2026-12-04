package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import com.mtga.app.core.model.PostStats
import com.mtga.app.core.model.QuotedPost
import com.mtga.app.di.appModule
import com.mtga.app.ui.component.PostCard
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Test protocol: Roborazzi (https://github.com/takahirom/roborazzi) on Robolectric, as Now in Android's
// core/screenshot-testing and this app's ScreenshotBase; the cards drawn as SensitiveScreenshotTest's Cards, the
// right-to-left layout as Yid's RealScreensScreenshotTest postCardArabicRtl (its point 55) provides LocalLayoutDirection.
/**
 * Point 81: quotes whose author's name is Arabic, drawn by the real PostCard over fixed data, in a left-to-right layout
 * (post_card_arabic_quote) and in a right-to-left one, an Arabic phone (post_card_arabic_quote_rtl): an Arabic post
 * quoting an Arabic name, a Latin post quoting a long Arabic name with a long handle (the name stops at 70 % of the row,
 * the handle is cut first), and a Latin post quoting an account with no name (its handle alone). Every "@handle" reads
 * from the left in both layouts. Each on a phone and a tablet by day and by night, then at 200 % text and on a 360 dp
 * phone.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class ArabicQuoteScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    private fun post(id: String, handle: String, name: String, text: String, hoursAgo: Int, quoted: QuotedPost) = Post(
        id = id,
        authorHandle = handle,
        authorName = name,
        text = text,
        publishedAtMillis = FIXED_NOW - hoursAgo * 60 * 60 * 1000L,
        permalink = "https://x.com/$handle/status/$id",
        kind = PostKind.QUOTE,
        sensitive = false,
        quoted = quoted,
        stats = PostStats(replies = 18, reposts = 4, likes = 640)
    )

    private val arabicQuotingArabic = post(
        "1850000000000000201", "aljazeera", "الجزيرة",
        "افتتاح مكتبة جديدة في وسط المدينة. تفتح المكتبة أبوابها يوم السبت، مع قاعة للقراءة مفتوحة للجميع.", 2,
        QuotedPost(
            handle = "layla_h",
            name = "ليلى الحسيني",
            text = "شكرا على الخبر، سأكون هناك يوم السبت.",
            permalink = "https://x.com/layla_h/status/1850000000000000200"
        )
    )

    private val latinQuotingLongArabic = post(
        "1850000000000000202", "NASA", "NASA",
        "Our partners share the first pictures from the new observatory.", 3,
        QuotedPost(
            handle = "maroc_espace_ar",
            name = "الوكالة المغربية لعلوم الفضاء والأبحاث الفلكية",
            text = "الصور الأولى من المرصد الجديد في جبال الأطلس.",
            permalink = "https://x.com/maroc_espace_ar/status/1850000000000000199"
        )
    )

    private val latinQuotingNoName = post(
        "1850000000000000203", "marie_k", "Marie K",
        "Read this before the weekend.", 5,
        QuotedPost(
            handle = "noura_writes",
            name = "",
            text = "قراءة ممتعة لنهاية الأسبوع.",
            permalink = "https://x.com/noura_writes/status/1850000000000000198"
        )
    )

    @Composable
    private fun Cards() {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(arabicQuotingArabic, latinQuotingLongArabic, latinQuotingNoName).forEach {
                PostCard(post = it, onClick = {}, onOpenLink = {}, onDownload = {})
            }
        }
    }

    @Composable
    private fun RightToLeft(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { content() }
    }

    @Test
    fun arabicQuote() = capture("post_card_arabic_quote") { Cards() }

    @Test
    fun arabicQuoteEdge() = captureEdge("post_card_arabic_quote") { Cards() }

    @Test
    fun arabicQuoteRtl() = capture("post_card_arabic_quote_rtl") { RightToLeft { Cards() } }

    @Test
    fun arabicQuoteRtlEdge() = captureEdge("post_card_arabic_quote_rtl") { RightToLeft { Cards() } }
}
