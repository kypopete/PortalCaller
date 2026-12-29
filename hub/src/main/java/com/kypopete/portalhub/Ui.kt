package com.kypopete.portalhub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.TextView
import java.io.File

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

    fun mix(a: Int, b: Int, t: Float): Int {
        fun part(shift: Int) = ((a shr shift and 255) * (1 - t) + (b shr shift and 255) * t).toInt()
        return Color.rgb(part(16), part(8), part(0))
    }
}

/** A 16:9 tile: artwork, or a coloured panel with an icon. Grows and gets a bright ring when focused. */
class CardView(
    context: Context,
    private val label: String,
    colour: Int,
    art: File?,
    private val icon: Drawable?,
    private val badge: String?,
) : View(context) {

    private val u = Ui.u(context, 1f)
    private val bitmap: Bitmap? = art?.let { BitmapFactory.decodeFile(it.path) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val panel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint()
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * u
        color = Ui.PAPER
    }
    private val name = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Ui.bold(context)
        textSize = 14 * u
        color = Ui.PAPER
    }
    private val chip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.GOLD }
    private val chipText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Ui.bold(context)
        textSize = 10 * u
        color = Ui.INK
    }
    private val tint = colour
    private val radius = 12 * u

    init {
        isFocusable = true
        isClickable = true
        contentDescription = label
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
        setMeasuredDimension(Math.round(WIDTH * u), Math.round(HEIGHT * u))

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        panel.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            Ui.mix(tint, Color.WHITE, .12f), Ui.mix(tint, Ui.INK, .45f), Shader.TileMode.CLAMP,
        )
        shade.shader = LinearGradient(
            0f, h * .45f, 0f, h.toFloat(), Color.TRANSPARENT, 0xCC120F1E.toInt(), Shader.TileMode.CLAMP,
        )
    }

    override fun onFocusChanged(gained: Boolean, direction: Int, previous: android.graphics.Rect?) {
        super.onFocusChanged(gained, direction, previous)
        val scale = if (gained) 1.09f else 1f
        animate().scaleX(scale).scaleY(scale).translationZ(if (gained) 14 * u else 0f).setDuration(140).start()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, panel)
        if (bitmap != null) {
            canvas.drawBitmap(bitmap, null, RectF(0f, 0f, w, h), paint)
            canvas.drawRect(0f, 0f, w, h, shade)
        } else {
            icon?.let {
                val size = (40 * u).toInt()
                val left = ((w - size) / 2).toInt()
                val y = (h * .4f - size / 2).toInt()
                it.setBounds(left, y, left + size, y + size)
                it.draw(canvas)
            }
        }
        canvas.drawText(label, 11 * u, h - 11 * u, name)
        badge?.let {
            val textWidth = chipText.measureText(it)
            val box = RectF(w - textWidth - 22 * u, 8 * u, w - 8 * u, 25 * u)
            canvas.drawRoundRect(box, 9 * u, 9 * u, chip)
            canvas.drawText(it, box.left + 7 * u, box.top + 12.2f * u, chipText)
        }
        if (isFocused) {
            val inset = ring.strokeWidth / 2
            canvas.drawRoundRect(RectF(inset, inset, w - inset, h - inset), radius - inset, radius - inset, ring)
        }
    }

    companion object {
        const val WIDTH = 176
        const val HEIGHT = 99
    }
}

/** Night-sky backdrop whose glow drifts to the colour of whatever is focused. */
class Backdrop(context: Context) : View(context) {
    private val glow = Paint(Paint.DITHER_FLAG)
    private var current = Color.parseColor("#6C5CE7")
    private var animator: android.animation.ValueAnimator? = null

    fun glowTo(colour: Int) {
        animator?.cancel()
        animator = android.animation.ValueAnimator.ofArgb(current, colour).apply {
            duration = 350
            addUpdateListener { paintGlow(it.animatedValue as Int) }
            start()
        }
    }

    private fun paintGlow(colour: Int) {
        current = colour
        if (width == 0) return
        glow.shader = android.graphics.RadialGradient(
            width * .82f, height * .05f, width * .72f,
            intArrayOf(Ui.mix(colour, Ui.INK, .25f), Ui.mix(colour, Ui.INK, .72f), Ui.INK),
            floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP,
        )
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) = paintGlow(current)
    override fun onDraw(canvas: Canvas) = canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glow)
}
