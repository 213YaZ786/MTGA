package com.mtga.app.core.media

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import android.app.Activity
import org.robolectric.Robolectric
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/**
 * Point 93, a media handed to the share sheet: its type read from its bytes whatever its name says, a page or a script
 * refused, one file at a time in the shared folder, the grant on it alone. The types are the headers of Glide's own test
 * https://github.com/bumptech/glide/blob/master/library/test/src/test/java/com/bumptech/glide/load/resource/bitmap/DefaultImageHeaderParserTest.java
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ShareMediaTest {

    @get:Rule val folder = TemporaryFolder()

    // An activity, as the viewer's own context: a start from the application alone asks for a task of its own.
    private val context: Activity by lazy { Robolectric.buildActivity(Activity::class.java).get() }

    private fun bytes(vararg head: Int) = ByteArray(200) { i -> head.getOrElse(i) { 0 }.toByte() }
    private val jpeg = bytes(0xFF, 0xD8, 0xFF, 0xE0)
    private val png = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val mp4 = bytes(0, 0, 0, 0x18, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6F, 0x6D)

    private fun file(name: String, content: ByteArray): File = folder.newFile(name).apply { writeBytes(content) }

    @Test
    fun `the type is read from the bytes, never from the name`() {
        val (path, mime) = ShareMedia.moveToPermanentPath(png.inputStream(), folder.root)!!
        assertEquals("image/png", mime)
        assertEquals("media.png", path.name)
        assertArrayEquals(png, path.readBytes())
        assertEquals("image/jpeg", ShareMedia.moveToPermanentPath(jpeg.inputStream(), folder.root)!!.second)
        assertEquals("video/mp4", ShareMedia.moveToPermanentPath(mp4.inputStream(), folder.root)!!.second)
    }

    @Test
    fun `a page, a script or nothing is no media`() {
        listOf("<html><script>alert(1)</script></html>", "#!/bin/sh\necho", "").forEach {
            assertNull(ShareMedia.moveToPermanentPath(it.byteInputStream(), folder.root))
        }
    }

    @Test
    fun `a saved picture goes to the share sheet with a grant on it alone`() = runBlocking {
        ReflectionHelpers.getStaticField<MutableMap<*, *>>(FileProvider::class.java, "sCache").clear()
        assertTrue(ShareMedia.shareImageModal(context, file("holiday.gif", jpeg).path))
        val chooser = shadowOf(context.application).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val target = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, target.action)
        assertEquals("image/jpeg", target.type)
        val uri = IntentCompat.getParcelableExtra(target, Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals("content", uri.scheme)
        assertEquals(context.packageName + ".shared", uri.authority)
        assertEquals("media.jpg", uri.lastPathSegment)
        assertEquals(uri, target.clipData!!.getItemAt(0).uri)
        assertTrue(target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, target.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        // The next share takes the last one's place.
        assertTrue(ShareMedia.shareImageModal(context, file("b.jpg", png).path))
        assertEquals(listOf("media.png"), File(context.cacheDir, "shared").list()!!.toList())
    }

    @Test
    fun `a file that is no media, or that is gone, is never sent`() = runBlocking {
        // FileProvider keeps the first test's cache folder: any share after it would fail, whatever the file.
        ReflectionHelpers.getStaticField<MutableMap<*, *>>(FileProvider::class.java, "sCache").clear()
        assertFalse(ShareMedia.shareImageModal(context, file("photo.jpg", "<html>".toByteArray()).path))
        assertFalse(ShareMedia.shareImageModal(context, File(folder.root, "gone.jpg").path))
        assertNull(shadowOf(context.application).nextStartedActivity)
    }
}
