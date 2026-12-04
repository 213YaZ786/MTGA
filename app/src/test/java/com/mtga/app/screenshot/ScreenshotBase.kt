package com.mtga.app.screenshot

import android.view.View
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.mtga.app.navigation.ReadableScroll
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.glassGround
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.theme.MtgaTheme
import android.os.SystemClock
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.TimeZone

// The one instant every screenshot test draws at: 2026-11-08T12:00:00Z, the day the pictures were first recorded.
const val FIXED_NOW = 1_794_139_200_000L

/**
 * What every screenshot test of this app shares: a screen drawn on a phone and a tablet, by day and by night, and
 * compared with the pictures kept in src/test/screenshots. Ported from LinkedOut's ScreenshotBase
 * https://github.com/213YaZ786/LinkedOut/blob/main/app/src/test/java/com/linkedout/app/screenshot/ScreenshotBase.kt#ScreenshotBase
 * which takes it from Now in Android's captureForDevice
 * (https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt):
 * the screen's size set through Robolectric's qualifiers, inspection mode on, one picture each; and written as SMS's
 * PersonPageScreenshotTest (this family's model)
 * https://github.com/213YaZ786/SMS/blob/main/app/src/test/java/com/yaz/sms/feature/thread/PersonPageScreenshotTest.kt
 * The frame around the screen is MainActivity's (the theme, glass look and ground), which needs an activity's window
 * bars and the Challenge views, so it is rebuilt here without them. Koin is left to each test: only the ones that
 * draw a PostCard need it.
 * Changed from LinkedOut's: [window] takes the picture with Roborazzi's captureScreenRoboImage, which draws a dialog's
 * window too (WindowCaptureTest.composeDialog), for the picture of a dialog as it is today.
 * https://github.com/takahirom/roborazzi/blob/main/sample-android/src/test/java/com/github/takahirom/roborazzi/sample/WindowCaptureTest.kt#WindowCaptureTest
 */
// The clock, ported from Robolectric: ShadowSystem#currentTimeMillis answers SystemClock.uptimeMillis() in the
// classes it instruments (com.mtga.app here, so relativeTime and the other reads in the app answer FIXED_NOW), and the
// paused looper's clock is moved by SystemClock.setCurrentTimeMillis (ShadowPausedSystemClock#setCurrentTimeMillis).
// https://github.com/robolectric/robolectric/blob/master/shadows/framework/src/main/java/org/robolectric/shadows/ShadowSystem.java#currentTimeMillis
// https://github.com/robolectric/robolectric/blob/master/shadows/framework/src/main/java/org/robolectric/shadows/ShadowPausedSystemClock.java#setCurrentTimeMillis
// Not intercepted: java.time's now() (getShortTime's default `ZonedDateTime.now()` in PostCard.kt) reads the JDK's own
// clock, which Robolectric does not instrument.
@OptIn(ExperimentalRoborazziApi::class)
@Config(instrumentedPackages = ["com.mtga.app"])
abstract class ScreenshotBase {

    // Outer to the compose rule (order 0 runs first), so the clock and the zone are set before the activity starts.
    @get:Rule(order = 0)
    val fixedClock = object : ExternalResource() {
        private var zone: TimeZone? = null

        override fun before() {
            zone = TimeZone.getDefault()
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            SystemClock.setCurrentTimeMillis(FIXED_NOW)
        }

        override fun after() {
            TimeZone.setDefault(zone)
        }
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    // Now in Android's DefaultTestDevices, phone and tablet.
    private val devices = listOf(
        "phone" to "w411dp-h914dp-420dpi",
        "tablet" to "w1280dp-h800dp-320dpi"
    )

    private var pictures = 0

    private val options = RoborazziOptions(
        // Pixel-perfect, as Now in Android's DefaultRoborazziOptions: a word changed is a change.
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f),
        recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5)
    )

    // As captureForDevice: the qualifiers first, then the content set on the activity again; [interact] taps what the
    // picture should show opened, once the screen has settled.
    // [plain] is Settings' "Glass effects" off, as MainActivity passes settings.glass to rememberGlassLook: the look is
    // null and every screen is stock Material 3 (Suite U19), drawn on the phone only, as `<name>_plain_phone_*`.
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/ScreenshotBase.kt#capture
    protected fun capture(
        name: String,
        interact: () -> Unit = {},
        window: Boolean = false,
        plain: Boolean = false,
        /** The phone alone, by day and by night: a page scrolled under the status bar (point 78). */
        phoneOnly: Boolean = false,
        body: @Composable () -> Unit
    ) {
        (if (plain || phoneOnly) devices.take(1) else devices).forEach { (device, qualifiers) ->
            RuntimeEnvironment.setQualifiers(qualifiers)
            listOf(false, true).forEach { night ->
                // The activity keeps the saved state of the screen drawn before (a section opened, a scroll): a key per
                // picture gives each its own, so a tap in one does not decide the next.
                val picture = pictures++
                compose.activity.setContent {
                    CompositionLocalProvider(LocalInspectionMode provides true) {
                        MtgaTheme(darkTheme = night, dynamicColor = false) {
                            // The app's own look, quiet glass, as MainActivity sets it; none when [plain].
                            val look = rememberGlassLook(MaterialTheme.colorScheme, !plain, quiet = true)
                            CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                                key(picture) {
                                    Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) {
                                        // As MtgaApp wraps every route: the readable column on a wide window.
                                        ReadableScroll { body() }
                                    }
                                }
                            }
                        }
                    }
                }
                compose.waitForIdle()
                interact()
                val path = "src/test/screenshots/${name}${if (plain) "_plain" else ""}_${device}_${if (night) "dark" else "light"}.png"
                if (window) {
                    captureScreenRoboImage(path, roborazziOptions = options)
                } else {
                    compose.onRoot().captureRoboImage(path, roborazziOptions = options)
                }
            }
        }
    }

    // A page scrolled by a real swipe up under a phone's status bar, 48 dp, sent to the page before the swipe, so what
    // scrolls under it is seen (point 76 for the post page, point 78 for every page).
    // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#scrolled
    // (statusBarThenSwipe, sendInsets, dispatchApplyWindowInsets and swipe, here in the base so every page's test takes
    // them). not ported: Frontr's comments and its other pictures (each page draws its own).
    protected fun statusBarThenSwipe() {
        val top = statusBarPixels()
        sendInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, top, 0, 0))
        compose.waitForIdle()
        swipe()
    }

    // The 48 dp of the status bar statusBarThenSwipe sends, in the window's pixels.
    protected fun statusBarPixels(): Int = (48 * compose.activity.resources.displayMetrics.density).roundToInt()

    // Ported from https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation-layout/src/androidDeviceTest/kotlin/androidx/compose/foundation/layout/WindowInsetsPaddingTest.kt#sendInsets
    // not ported: the rest of WindowInsetsPaddingTest (InsetsView, its padding tests, setUseTestInsets: internal to
    // foundation-layout), only sendInsets and dispatchApplyWindowInsets; the insets go to the activity's content view.
    protected fun sendInsets(type: Int, sentInsets: Insets): WindowInsetsCompat {
        val insets = WindowInsetsCompat.Builder().setInsets(type, sentInsets).build()
        return dispatchApplyWindowInsets(insets)
    }

    private fun dispatchApplyWindowInsets(insets: WindowInsetsCompat): WindowInsetsCompat {
        return compose.runOnIdle {
            val windowInsets = insets.toWindowInsets()!!
            val view = compose.activity.findViewById<View>(android.R.id.content)
            val returnedInsets = view.dispatchApplyWindowInsets(windowInsets)
            WindowInsetsCompat.toWindowInsetsCompat(returnedInsets, view)
        }
    }

    // A real swipe up on the root, then idle, as the draft scrolls its page.
    // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#swipe
    protected fun swipe() {
        compose.onRoot().performTouchInput { swipeUp() }
        compose.waitForIdle()
    }

    // Edge pictures of a draft, phone and day only: the screen at 200 % text and on a 360 dp phone. The font scale is
    // set before the content and put back after, as captureRoboImage does with its fontScale
    // https://github.com/takahirom/roborazzi/blob/main/roborazzi-compose/src/main/java/com/github/takahirom/roborazzi/RoborazziCompose.kt#captureRoboImage
    // and the device by qualifiers, as captureMultiDevice
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureMultiDevice
    protected fun captureEdge(name: String, interact: () -> Unit = {}, body: @Composable () -> Unit) {
        val savedQualifiers = RuntimeEnvironment.getQualifiers()
        val savedFontScale = RuntimeEnvironment.getFontScale()
        try {
            listOf(
                Triple("font200", "w411dp-h914dp-420dpi", 2f),
                Triple("narrow", "w360dp-h760dp-xhdpi", 1f)
            ).forEach { (edge, qualifiers, fontScale) ->
                RuntimeEnvironment.setQualifiers(qualifiers)
                RuntimeEnvironment.setFontScale(fontScale)
                val picture = pictures++
                compose.activity.setContent {
                    CompositionLocalProvider(LocalInspectionMode provides true) {
                        MtgaTheme(darkTheme = false, dynamicColor = false) {
                            val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                            CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                                key(picture) {
                                    Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) {
                                        ReadableScroll { body() }
                                    }
                                }
                            }
                        }
                    }
                }
                compose.waitForIdle()
                interact()
                compose.onRoot().captureRoboImage("src/test/screenshots/${name}_edge_${edge}.png", roborazziOptions = options)
            }
        } finally {
            RuntimeEnvironment.setQualifiers(savedQualifiers)
            if (RuntimeEnvironment.getFontScale() != savedFontScale) RuntimeEnvironment.setFontScale(savedFontScale)
        }
    }
}
