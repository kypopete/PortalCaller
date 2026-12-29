package com.kypopete.common

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.widget.TextView

/** Shared look. Sizes are in units of 1/960 of the screen width, so every Portal gets the same layout. */
object Ui {
    val INK = Color.parseColor("#120F1E")
    val PAPER = Color.parseColor("#FBF6EC")
    val MUTED = Color.parseColor("#B9B2CC")
    val GOLD = Color.parseColor("#FFC857")

    fun u(context: Context, units: Float): Float = context.resources.displayMetrics.widthPixels / 960f * units
    fun ui(context: Context, units: Int): Int = Math.round(u(context, units.toFloat()))

    fun bold(context: Context): Typeface = context.resources.getFont(R.font.bricolage_bold)
    fun regular(context: Context): Typeface = context.resources.getFont(R.font.bricolage_regular)

    fun text(context: Context, size: Float, colour: Int, bold: Boolean = false) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(context, size))
        setTextColor(colour)
        typeface = if (bold) bold(context) else regular(context)
        includeFontPadding = false
    }

    /** Makes [view] work from the remote, and with a single tap on touchscreen Portals. */
    @SuppressLint("ClickableViewAccessibility") // Taps still go through the view's ordinary click.
    fun pressable(view: View) {
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.isClickable = true
        // Without this, the first tap only moves the focus and a second one is needed to press.
        view.setOnTouchListener { touched, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) touched.requestFocus()
            false
        }
    }

    fun mix(a: Int, b: Int, t: Float): Int {
        fun part(shift: Int) = ((a shr shift and 255) * (1 - t) + (b shr shift and 255) * t).toInt()
        return Color.rgb(part(16), part(8), part(0))
    }
}

/** Night-sky backdrop whose glow drifts to the colour of whatever is focused. */
class Backdrop(context: Context) : View(context) {
    private val glow = Paint(Paint.DITHER_FLAG)
    private var current = Color.parseColor("#6C5CE7")
    private var animator: ValueAnimator? = null

    fun glowTo(colour: Int) {
        animator?.cancel()
        animator = ValueAnimator.ofArgb(current, colour).apply {
            duration = 350
            addUpdateListener { paintGlow(it.animatedValue as Int) }
            start()
        }
    }

    private fun paintGlow(colour: Int) {
        current = colour
        if (width == 0) return
        glow.shader = RadialGradient(
            width * .82f, height * .05f, width * .72f,
            intArrayOf(Ui.mix(colour, Ui.INK, .25f), Ui.mix(colour, Ui.INK, .72f), Ui.INK),
            floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP,
        )
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) = paintGlow(current)
    override fun onDraw(canvas: Canvas) = canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glow)
}
