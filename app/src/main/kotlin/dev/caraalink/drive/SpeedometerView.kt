package dev.caraalink.drive

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.preference.PreferenceManager
import dev.caraalink.settings.AppSettings
import kotlin.math.roundToInt

/**
 * GPS speed in a corner of the car screen, red past the owner's warning speed.
 * Takes no touch, so the Android Auto button under it still works. Its size is
 * fixed, so a new number each second only redraws it, no layout pass. Follows
 * its Settings live while on screen.
 */
class SpeedometerView(context: Context) : FrameLayout(context) {

    enum class Corner(val gravity: Int) {
        TOP_LEFT(Gravity.TOP or Gravity.START),
        TOP_RIGHT(Gravity.TOP or Gravity.END),
        BOTTOM_LEFT(Gravity.BOTTOM or Gravity.START),
        BOTTOM_RIGHT(Gravity.BOTTOM or Gravity.END),
    }

    private val badge = TextView(context).apply {
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        maxLines = 2
        includeFontPadding = false
        isClickable = false
        isFocusable = false
    }
    private val background = GradientDrawable()
    private var lastText: String? = null
    private var over = false

    private val prefs = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "speedometer" || key?.startsWith("speedometer_") == true) applySettings()
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        badge.background = background
        addView(badge)
        applySettings()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        PreferenceManager.getDefaultSharedPreferences(context).registerOnSharedPreferenceChangeListener(prefs)
        DriveMonitor.speedometer = this
    }

    override fun onDetachedFromWindow() {
        if (DriveMonitor.speedometer === this) DriveMonitor.speedometer = null
        PreferenceManager.getDefaultSharedPreferences(context).unregisterOnSharedPreferenceChangeListener(prefs)
        super.onDetachedFromWindow()
    }

    private fun applySettings() {
        val screenH = resources.displayMetrics.heightPixels
        val size = (screenH * 0.11f).toInt()
        val margin = (screenH * 0.025f).toInt()
        badge.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.36f)
        background.cornerRadius = size / 2f
        badge.layoutParams = LayoutParams((size * 1.5f).toInt(), size, AppSettings.speedometerCorner(context).gravity)
            .apply { setMargins(margin, margin, margin, margin) }
        visibility = if (AppSettings.speedometer(context)) View.VISIBLE else View.GONE
        lastText = null
        setSpeed(DriveMonitor.speedKmh)
    }

    /** Null: no GPS fix right now. */
    fun setSpeed(kmh: Float?) {
        if (visibility != View.VISIBLE) return
        val number = kmh?.roundToInt()?.toString() ?: "--"
        val warnAt = AppSettings.speedometerWarnKmh(context)
        val isOver = kmh != null && warnAt > 0 && kmh >= warnAt
        if (number == lastText && isOver == over) return
        lastText = number
        over = isOver
        badge.text = SpannableString("$number\nkm/h").apply {
            setSpan(RelativeSizeSpan(0.4f), number.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        background.setColor(if (isOver) 0xD9C62828.toInt() else 0x99000000.toInt())
    }
}
