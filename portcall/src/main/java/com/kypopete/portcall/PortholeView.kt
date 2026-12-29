package com.kypopete.portcall

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import com.kypopete.common.Ui
import kotlin.math.sin

/**
 * A round window. People who are online have a sea moving behind their initial; when they're away the
 * water is still and grey. The focused porthole swells and its rim turns gold.
 */
class PortholeView(
    context: Context,
    private val label: String,
    private val initial: String?,
    private val icon: Drawable?,
    private val colour: Int,
    private val lively: Boolean,
) : View(context) {

    private val u = Ui.u(context, 1f)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7 * u }
    private val rivet = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66120F1E }
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Ui.bold(context); textAlign = Paint.Align.CENTER; color = Ui.PAPER; textSize = 50 * u
    }
    private val name = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Ui.bold(context); textAlign = Paint.Align.CENTER; textSize = 16 * u
    }
    private val sea = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glass = Path()
    private val water = Path()
    private val middle = WIDTH / 2f * u
    private val radius = 54 * u

    init {
        Ui.pressable(this)
        contentDescription = label
        glass.addCircle(middle, middle, radius, Path.Direction.CW)
        val tint = if (lively || icon != null) colour else Color.parseColor("#4B4660")
        fill.shader = LinearGradient(0f, middle - radius, 0f, middle + radius, Ui.mix(tint, Color.WHITE, .16f), Ui.mix(tint, Ui.INK, .35f), Shader.TileMode.CLAMP)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
        setMeasuredDimension(Math.round(WIDTH * u), Math.round(HEIGHT * u))

    override fun onFocusChanged(gained: Boolean, direction: Int, previous: Rect?) {
        super.onFocusChanged(gained, direction, previous)
        val scale = if (gained) 1.12f else 1f
        pivotX = middle
        pivotY = middle
        animate().scaleX(scale).scaleY(scale).setDuration(160).start()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(middle, middle, radius, fill)
        if (icon == null) {
            canvas.save()
            canvas.clipPath(glass)
            wave(canvas, middle + 22 * u, 5f, 0x40FFFFFF, .0011f)
            wave(canvas, middle + 32 * u, 4f, 0x4D120F1E, -.0008f)
            canvas.restore()
        }
        initial?.let { canvas.drawText(it, middle, middle + 17 * u, letters) }
        icon?.let {
            val half = (21 * u).toInt()
            it.setBounds(middle.toInt() - half, middle.toInt() - half, middle.toInt() + half, middle.toInt() + half)
            it.draw(canvas)
        }
        rim.color = if (isFocused) Ui.GOLD else Ui.mix(colour, Ui.PAPER, if (lively) .35f else .12f)
        canvas.drawCircle(middle, middle, radius, rim)
        for (i in 0 until 6) {
            canvas.save()
            canvas.rotate(30f + i * 60f, middle, middle)
            canvas.drawCircle(middle, middle - radius, 1.8f * u, rivet)
            canvas.restore()
        }
        name.color = if (isFocused) Ui.PAPER else Ui.MUTED
        canvas.drawText(fitted(label), middle, middle + radius + 28 * u, name)
        if (lively) postInvalidateDelayed(50)
    }

    private fun wave(canvas: Canvas, level: Float, height: Float, colour: Int, speed: Float) {
        val time = if (lively) SystemClock.uptimeMillis() * speed else 0f
        water.rewind()
        water.moveTo(0f, middle * 2)
        var x = 0f
        while (x <= middle * 2) {
            water.lineTo(x, level + sin(x / (17 * u) + time * 2) * height * u)
            x += 4 * u
        }
        water.lineTo(middle * 2, middle * 2)
        water.close()
        sea.color = colour
        canvas.drawPath(water, sea)
    }

    private fun fitted(text: String): String {
        val room = WIDTH * u
        if (name.measureText(text) <= room) return text
        return text.take(name.breakText(text, true, room - name.measureText("…"), null)).trimEnd() + "…"
    }

    companion object {
        private const val WIDTH = 132
        private const val HEIGHT = 164
        private val COLOURS = listOf("#C4476B", "#2A9D8F", "#4C6FBF", "#D9772B", "#7B5CC9", "#3E8E4F").map(Color::parseColor)

        fun colourFor(key: String) = COLOURS[Math.floorMod(key.hashCode(), COLOURS.size)]
    }
}
