package com.mtga.app.ui.theme

import androidx.compose.material3.Typography
import com.mtga.app.data.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Point 77 (4): the text scales are 1, 1.15 and 1.3, and a 0.9 ("Small") stored by an older version reads as the
 * default: its label, the Settings dialog's choice and the typography. The stored file is written as an older version
 * left it and read through a new SettingsStore built on Robolectric's application. The steps are Frontr's without its
 * "Small" (https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/theme/Display.kt#TEXT_SCALES).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36])
class TextScaleTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    @Test
    fun `no step under 1`() = assertEquals(listOf(1f, 1.15f, 1.3f), TEXT_SCALES)

    @Test
    fun `a stored 0_9 reads as the default`() {
        context.filesDir.resolve("settings.json").writeText("""{ "textScale": 0.9 }""")
        val stored = SettingsStore(context).current.textScale
        assertEquals(0.9f, stored)
        assertEquals(1f, textScaleOf(stored))
        assertEquals("Default", textScaleLabel(stored))
        assertEquals(Typography(), Typography().scaled(stored))
    }

    @Test
    fun `every offered step is kept as it is`() {
        TEXT_SCALES.forEach { assertEquals(it, textScaleOf(it)) }
        assertEquals(listOf("Default", "Large", "Largest"), TEXT_SCALES.map(::textScaleLabel))
        assertEquals(Typography().bodyMedium.fontSize * 1.3f, Typography().scaled(1.3f).bodyMedium.fontSize)
    }
}
