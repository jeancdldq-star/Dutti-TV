package com.shieldstream.tv.player

import android.app.Activity
import android.os.Build
import android.util.Log
import android.view.Display
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.max

internal data class DisplayModeSpec(
    val modeId: Int,
    val width: Int,
    val height: Int,
    val refreshRate: Float,
)

internal fun selectMatchingDisplayMode(
    modes: List<DisplayModeSpec>,
    width: Int,
    height: Int,
    frameRate: Float,
): DisplayModeSpec? {
    if (frameRate <= 0f) return null
    val sameSize = modes.filter { it.width == width && it.height == height }
    val closest = sameSize.minByOrNull { abs(it.refreshRate - frameRate) } ?: return null
    return closest.takeIf { refreshRatesMatch(it.refreshRate, frameRate) }
}

private fun refreshRatesMatch(refreshRate: Float, frameRate: Float): Boolean =
    abs(refreshRate - frameRate) <= max(MIN_REFRESH_TOLERANCE_HZ, frameRate * RELATIVE_REFRESH_TOLERANCE)

/**
 * Asks for a display mode through the window's preferredDisplayModeId. Unlike Surface.setFrameRate
 * (Android 12+), this works from Android 6, which covers Fire OS 6/7 devices such as the Fire TV Cube.
 *
 * One instance per player: the early probe and the in-playback detection share it, so the original
 * mode is remembered once and restored once, whatever order the callers finish in.
 */
internal class WindowDisplayModeSwitcher(private val activity: Activity) {
    private var originalModeId: Int? = null

    /** Requests the mode matching [frameRate] at the current resolution; null when none fits. */
    @MainThread
    fun request(frameRate: Float): DisplayModeSpec? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val window = activity.window
        val display = window.decorView.display ?: return null
        val active = display.mode
        val selected = selectMatchingDisplayMode(
            modes = display.supportedModes.map { it.toSpec() },
            width = active.physicalWidth,
            height = active.physicalHeight,
            frameRate = frameRate,
        ) ?: return null
        if (originalModeId == null) originalModeId = active.modeId
        if (selected.modeId != active.modeId && window.attributes.preferredDisplayModeId != selected.modeId) {
            window.attributes = window.attributes.apply { preferredDisplayModeId = selected.modeId }
        }
        Log.i(TAG, "WINDOW_MODE target=$frameRate selected=${selected.refreshRate} mode=${selected.modeId}")
        return selected
    }

    @MainThread
    fun currentRefreshRate(): Float? =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) null else activity.window.decorView.display?.mode?.refreshRate

    @MainThread
    fun restore() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val original = originalModeId ?: return
        originalModeId = null
        val window = activity.window
        window.attributes = window.attributes.apply { preferredDisplayModeId = original }
        Log.i(TAG, "WINDOW_MODE restored mode=$original")
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private fun Display.Mode.toSpec() = DisplayModeSpec(modeId, physicalWidth, physicalHeight, refreshRate)

    private companion object {
        const val TAG = "FrameRate"
    }
}

/** Selects the display mode before ExoPlayer starts decoding, then waits for it to stabilize. */
internal class EarlyDisplayModeRequest(
    private val switcher: WindowDisplayModeSwitcher,
    private val frameRate: Float,
) {
    suspend fun applyAndWait() {
        val target = withContext(Dispatchers.Main) { switcher.request(frameRate) } ?: return

        var stablePolls = 0
        val settled = withTimeoutOrNull(SWITCH_TIMEOUT_MS) {
            while (stablePolls < REQUIRED_STABLE_POLLS) {
                val current = withContext(Dispatchers.Main) { switcher.currentRefreshRate() }
                if (current != null && refreshRatesMatch(current, target.refreshRate)) {
                    stablePolls++
                } else {
                    stablePolls = 0
                }
                if (stablePolls < REQUIRED_STABLE_POLLS) delay(POLL_INTERVAL_MS)
            }
        } != null
        Log.i(TAG, "WINDOW_MODE ${if (settled) "settled" else "timeout"} target=${target.refreshRate}")
    }

    private companion object {
        const val TAG = "FrameRate"
        const val SWITCH_TIMEOUT_MS = 4_000L
        const val POLL_INTERVAL_MS = 60L
        const val REQUIRED_STABLE_POLLS = 2
    }
}

private const val MIN_REFRESH_TOLERANCE_HZ = 0.08f
private const val RELATIVE_REFRESH_TOLERANCE = 0.003f
