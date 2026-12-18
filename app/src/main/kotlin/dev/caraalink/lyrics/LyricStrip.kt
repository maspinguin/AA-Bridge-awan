package dev.caraalink.lyrics

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.caraalink.settings.AppSettings

/**
 * How the lyrics look on the car screen; [CarLyrics] decides what they say.
 * Covers the whole screen but takes no touch, so every tap goes through to
 * Android Auto underneath, the parts under the text included.
 *
 * Sizes come from the car screen's own height, not dp: head units from
 * 1280x720 to 1920x720 report densities that have little to do with how big
 * text looks from the driver's seat.
 */
class LyricStrip(context: Context) : FrameLayout(context) {

    enum class Position { BOTTOM, TOP }
    enum class Size(val ofHeight: Float) { SMALL(0.032f), MEDIUM(0.042f), LARGE(0.054f) }
    enum class Style { PILL, BAND, TEXT }

    private val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
    private val current = line()
    private val next = line()
    private var showNext = false
    private var night = false

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        box.addView(current)
        box.addView(next)
        addView(box)
        box.visibility = View.INVISIBLE
        applySettings()
    }

    private fun line() = TextView(context).apply {
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        isClickable = false
        isFocusable = false
    }

    /** Reads position, size, style and the next-line switch from Settings again. */
    fun applySettings() {
        val screenH = resources.displayMetrics.heightPixels
        val screenW = resources.displayMetrics.widthPixels
        val style = AppSettings.carLyricsStyle(context)
        val textPx = screenH * AppSettings.carLyricsSize(context).ofHeight
        showNext = AppSettings.carLyricsNextLine(context)
        current.setTextSize(TypedValue.COMPLEX_UNIT_PX, textPx)
        next.setTextSize(TypedValue.COMPLEX_UNIT_PX, textPx * 0.75f)
        next.visibility = if (showNext) View.VISIBLE else View.GONE

        val padV = (textPx * 0.35f).toInt()
        val padH = (textPx * 0.9f).toInt()
        box.setPadding(padH, padV, padH, padV)
        // Over the map without a background, text needs an outline to read.
        val shadow = if (style == Style.TEXT) textPx * 0.12f else 0f
        for (t in listOf(current, next)) {
            t.setShadowLayer(shadow, 0f, 0f, Color.BLACK)
            // A pill or bare text stays narrow, so Android Auto's corner buttons stay clear.
            t.maxWidth = if (style == Style.BAND) Int.MAX_VALUE else (screenW * 0.6f).toInt()
        }
        box.background = when (style) {
            Style.TEXT -> null
            else -> GradientDrawable().apply {
                setColor(0x99000000.toInt())
                cornerRadius = if (style == Style.PILL) textPx else 0f
            }
        }
        val bottom = AppSettings.carLyricsPosition(context) == Position.BOTTOM
        val margin = if (style == Style.BAND) 0 else (screenH * 0.025f).toInt()
        box.layoutParams = LayoutParams(
            if (style == Style.BAND) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            (if (bottom) Gravity.BOTTOM else Gravity.TOP) or Gravity.CENTER_HORIZONTAL,
        ).apply { setMargins(margin, margin, margin, margin) }
        applyNight()
    }

    /** Dimmer at night, so white text doesn't glare in a dark cabin. */
    fun setNight(isNight: Boolean) {
        if (night == isNight) return
        night = isNight
        applyNight()
    }

    private fun applyNight() {
        val dim = night && AppSettings.carLyricsNightDim(context)
        box.alpha = if (dim) 0.7f else 1f
    }

    /** [line] fades in over the old one; [following] is the dim line under it, if that's on. */
    fun show(line: String, following: String?) {
        current.text = line
        next.text = following.orEmpty()
        box.visibility = View.VISIBLE
        current.alpha = 0f
        current.animate().alpha(1f).setDuration(FADE_MS).start()
        if (showNext) next.alpha = 0.6f
    }

    fun hide() {
        current.animate().cancel()
        box.visibility = View.INVISIBLE
    }

    private companion object {
        const val FADE_MS = 150L
    }
}
