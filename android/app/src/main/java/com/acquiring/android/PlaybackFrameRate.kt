package com.acquiring.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Display
import android.view.Window
import android.view.WindowManager

internal data class RefreshMode(
    val width: Int,
    val height: Int,
    val refreshRate: Float
)

/** Highest refresh rate at the current resolution. A faster mode at another size is ignored. */
internal fun maximumRefreshRate(
    modes: List<RefreshMode>,
    currentWidth: Int,
    currentHeight: Int,
    currentRefreshRate: Float
): Float {
    val sameSize = modes.filter { it.width == currentWidth && it.height == currentHeight }
    val pool = if (sameSize.isNotEmpty()) sameSize else modes
    val peak = pool.maxOfOrNull { it.refreshRate } ?: currentRefreshRate
    return if (peak >= 1f) peak else currentRefreshRate.coerceAtLeast(0f)
}

internal object PlaybackFrameRate {
    private const val PREFS = "display_preferences"
    private const val RETIRED_KEY = "timelineFrameRate"

    /**
     * Tracks whether the timeline is currently moving. Steady timeline scrolling runs smoothly
     * at the system's default 60 Hz cadence without forcing an LTPO panel to 120 Hz; touch and
     * fling scrubbing still raise the rate automatically via platform touch-boost when
     * `preferredRefreshRate` is left at `0f`.
     */
    @Volatile private var timelineAnimating = false

    fun setTimelineAnimating(context: Context, animating: Boolean) {
        if (timelineAnimating == animating) return
        timelineAnimating = animating
        apply(context)
    }

    fun initialize(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(RETIRED_KEY)) {
            prefs.edit().remove(RETIRED_KEY).apply()
        }
        apply(context)
    }

    fun apply(context: Context) {
        windowOf(context)?.let(::apply)
    }

    fun apply(window: Window) {
        val params = window.attributes
        // Zero means no explicit window vote: lets LTPO panels stay at 60 Hz during steady
        // playback (saving ~15-25% display/DPU battery) while still allowing touch-boost on
        // scrub/fling, and never pins preferredDisplayModeId (which could change resolution).
        val fps = 0f
        if (params.preferredRefreshRate == fps && params.preferredDisplayModeId == 0) return
        params.preferredRefreshRate = fps
        params.preferredDisplayModeId = 0
        window.attributes = params
    }

    fun maximumRefreshRate(display: Display?): Float {
        if (display == null) return 60f
        val current = display.mode
        return maximumRefreshRate(
            display.supportedModes.map {
                RefreshMode(it.physicalWidth, it.physicalHeight, it.refreshRate)
            },
            current.physicalWidth,
            current.physicalHeight,
            current.refreshRate
        )
    }

    private fun windowOf(context: Context): Window? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current.window
            current = current.baseContext
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun displayOf(context: Context): Display? =
        (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
}
