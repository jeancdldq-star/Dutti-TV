package com.shieldstream.tv.player

import android.app.Activity
import android.view.Display
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Android 9 / Fire OS 7: Surface.setFrameRate does not exist, so the window's preferred mode is used. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WindowDisplayModeSwitcherTest {
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val display: Display = activity.window.decorView.display
    private val activeId = display.mode.modeId

    init {
        // Same shape as the Fire TV Cube 3: 4K at 59.94 Hz, with 24 Hz at 4K and 23.976 Hz only at 1080p.
        ShadowDisplayManager.setSupportedModes(
            display.displayId,
            mode(activeId, 3840, 2160, 59.94006f),
            mode(activeId + 18, 3840, 2160, 24f),
            mode(activeId + 12, 1920, 1080, 23.976025f),
            mode(activeId + 11, 1920, 1080, 24f),
        )
    }

    @Test
    fun `film content asks for 24 Hz at the current 4K resolution`() {
        val switcher = WindowDisplayModeSwitcher(activity)

        val selected = switcher.request(23.976025f)

        assertEquals(activeId + 18, selected?.modeId)
        assertEquals(activeId + 18, activity.window.attributes.preferredDisplayModeId)
    }

    @Test
    fun `restore returns to the mode that was active before the first request`() {
        val switcher = WindowDisplayModeSwitcher(activity)
        switcher.request(24f)

        switcher.restore()

        assertEquals(activeId, activity.window.attributes.preferredDisplayModeId)
    }

    @Test
    fun `rates without a matching mode leave the window alone`() {
        val switcher = WindowDisplayModeSwitcher(activity)

        assertNull(switcher.request(25f))
        assertEquals(0, activity.window.attributes.preferredDisplayModeId)
        switcher.restore()
        assertEquals(0, activity.window.attributes.preferredDisplayModeId)
    }

    private fun mode(id: Int, width: Int, height: Int, refreshRate: Float): Display.Mode =
        ReflectionHelpers.callConstructor(
            Display.Mode::class.java,
            ClassParameter.from(Int::class.javaPrimitiveType, id),
            ClassParameter.from(Int::class.javaPrimitiveType, width),
            ClassParameter.from(Int::class.javaPrimitiveType, height),
            ClassParameter.from(Float::class.javaPrimitiveType, refreshRate),
        )
}
