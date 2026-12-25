package com.mtga.app.core.link

import android.app.Activity
import android.content.Context
import org.robolectric.Robolectric
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.link.SignedPackages.OTHER
import com.mtga.app.core.link.SignedPackages.OURS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Point 92, the intent "Translate" sends and who receives it, on Robolectric's package manager: Language signed with our
 * certificate, with another, its activity closed to us, Language missing with Store there and without it. The intent is
 * the one Android's selection menu builds:
 * https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/widget/Editor.java#ProcessTextIntentActionsHandler
 * The cases as Frontr's OurReadersCheckTest writes them:
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/test/java/com/frontr/app/core/link/OurReadersCheckTest.kt#OurReadersCheckTest
 */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36], shadows = [SigningPackageManager::class])
class ProcessTextTest {

    // An activity, as the card's own context: a start from the application alone asks for a task of its own.
    private val context: Context by lazy { Robolectric.buildActivity(Activity::class.java).get() }

    // Language as the kit holds it, with the digest of the test's own signer in place of the real one.
    private val language = OurReaders.Reader("Language", "com.yaz.language", emptySet(), SignedPackages.digest(OURS))

    private fun handler(debug: Boolean = false) = ProcessTextIntentActionsHandler(context, language, debug)

    private fun sent(): Intent? = shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity

    @Test
    fun `the post's text goes to Language's activity, read only`() {
        SignedPackages.install("com.yaz.language", OURS)
        val component = SignedPackages.addProcessText("com.yaz.language")
        assertTrue(handler().canProcessText)
        assertTrue(handler().performAction("Décollage !"))
        val intent = sent()!!
        assertEquals(Intent.ACTION_PROCESS_TEXT, intent.action)
        assertEquals("text/plain", intent.type)
        assertEquals(component, intent.component)
        assertEquals("Décollage !", intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT).toString())
        assertTrue(intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false))
        assertEquals(2, intent.extras!!.size())
    }

    @Test
    fun `a package of the right name signed by another is never asked`() {
        SignedPackages.install("com.yaz.language", OTHER)
        SignedPackages.addProcessText("com.yaz.language")
        assertFalse(handler().canProcessText)
        assertFalse(handler().performAction("text"))
        assertNull(sent())
        // The certificate the kit holds refuses the test's signer too.
        SignedPackages.install("com.yaz.language", OURS)
        SignedPackages.addProcessText("com.yaz.language")
        assertFalse(ProcessTextIntentActionsHandler(context, debug = false).canProcessText)
    }

    @Test
    fun `another app's translator is never chosen in its place`() {
        SignedPackages.install("com.other.translate", OTHER)
        SignedPackages.addProcessText("com.other.translate")
        assertFalse(handler().canProcessText)
    }

    @Test
    fun `an activity closed to other apps is no way in`() {
        SignedPackages.install("com.yaz.language", OURS)
        SignedPackages.addProcessText("com.yaz.language", exported = false)
        assertFalse(handler().canProcessText)
    }

    @Test
    fun `an activity behind a permission we do not hold is no way in`() {
        SignedPackages.install("com.yaz.language", OURS)
        SignedPackages.addProcessText("com.yaz.language", permission = "com.yaz.language.permission.PRIVATE")
        assertFalse(handler().canProcessText)
    }

    @Test
    fun `Language missing, its page in Store opens`() {
        SignedPackages.signThisApp(context, OTHER)
        SignedPackages.install("com.yaz.store.debug", OTHER)
        SignedPackages.grantDoor("com.yaz.store.debug")
        assertTrue(handler().canProcessText)
        assertTrue(handler().performAction("text"))
        val intent = sent()!!
        assertEquals(Intent.ACTION_SHOW_APP_INFO, intent.action)
        assertEquals("com.yaz.store.debug", intent.`package`)
        assertEquals("com.yaz.language", intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME))
        // The post's words stay here.
        assertFalse(intent.hasExtra(Intent.EXTRA_PROCESS_TEXT))
    }

    @Test
    fun `Language and Store missing, nothing to open`() {
        assertFalse(handler().canProcessText)
        assertFalse(handler().performAction("text"))
    }

    // https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/text/TextUtils.java#trimToSize
    @Test
    fun `a text past 50 000 characters is cut, never through a pair`() {
        SignedPackages.install("com.yaz.language", OURS)
        SignedPackages.addProcessText("com.yaz.language")
        handler().performAction("a".repeat(60_000))
        assertEquals(50_000, sent()!!.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)!!.length)
        assertEquals("aaa", ProcessTextIntentActionsHandler.trimToSize("aaa\uD83D\uDE80", 4))
        assertEquals("aaa\uD83D\uDE80", ProcessTextIntentActionsHandler.trimToSize("aaa\uD83D\uDE80", 5))
    }
}
