package com.turbovoice.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The thin light-gray strip over the notification bar that says what voice typing is doing.
 * Sized from the screen's real pixels, not dp: Kyoceras report a density that makes 14sp only
 * about 10 pixels high.
 *
 * [level] gives the loudest sound since it was last asked (0 to 32767), for the moving bars.
 */
@SuppressLint("ViewConstructor") // only ever made in code
class StatusStrip(context: Context, private val level: () -> Int) : View(context) {

    enum class Mode { LISTENING, WORKING, NOTE, WARNING }

    private var mode = Mode.NOTE
    private var message = ""
    private var frame = 0
    private var loudness = 0f

    private val unit: Float
    /** The strip's height in pixels: the phone's notification bar, or 20/240 of the screen. */
    val stripHeight: Int

    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val stand = Path()

    init {
        val metrics = resources.displayMetrics
        unit = min(metrics.widthPixels, metrics.heightPixels) / 240f
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        val bar = if (id > 0) resources.getDimensionPixelSize(id) else 0
        stripHeight = max(bar, (20 * unit).toInt())
    }

    fun show(mode: Mode, message: String) {
        this.mode = mode
        this.message = message
        contentDescription = message
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), stripHeight)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        shape.style = Paint.Style.FILL
        shape.color = EDGE
        canvas.drawRect(0f, height - max(1f, unit), width.toFloat(), height.toFloat(), shape)

        val gap = 7 * unit
        val before = if (mode == Mode.LISTENING) 11 * unit else 0f
        val after = when (mode) {
            Mode.LISTENING -> BARS.size * 5 * unit - 2 * unit
            Mode.WORKING -> 26 * unit
            else -> 0f
        }
        var room = width - 12 * unit
        if (before > 0) room -= before + gap
        if (after > 0) room -= after + gap

        // A long message shrinks a little to fit; past that its middle or start is cut.
        text.color = if (mode == Mode.WARNING) WARNING_TEXT else TEXT
        text.textSize = 13 * unit
        val wide = text.measureText(message)
        if (wide > room) text.textSize = 13 * unit * max(0.75f, room / wide)
        val end = if (mode == Mode.LISTENING) TextUtils.TruncateAt.START else TextUtils.TruncateAt.MIDDLE
        val line = TextUtils.ellipsize(message, text, room, end).toString()
        val lineWidth = text.measureText(line)

        var total = lineWidth
        if (before > 0) total += before + gap
        if (after > 0) total += after + gap
        var x = (width - total) / 2
        val middle = height / 2f
        if (before > 0) {
            drawMic(canvas, x, middle)
            x += before + gap
        }
        canvas.drawText(line, x, middle - (text.ascent() + text.descent()) / 2, text)
        x += lineWidth + gap
        when (mode) {
            Mode.LISTENING -> drawBars(canvas, x, middle)
            Mode.WORKING -> drawDots(canvas, x, middle)
            else -> return
        }
        frame++
        postInvalidateDelayed(if (mode == Mode.LISTENING) 130L else 450L)
    }

    private fun drawMic(canvas: Canvas, x: Float, middle: Float) {
        val cx = x + 5.5f * unit
        shape.color = TEXT
        rect.set(cx - 2 * unit, middle - 6.5f * unit, cx + 2 * unit, middle + 1.5f * unit)
        canvas.drawRoundRect(rect, 2 * unit, 2 * unit, shape)
        shape.style = Paint.Style.STROKE
        shape.strokeWidth = 1.3f * unit
        stand.reset()
        rect.set(cx - 4.2f * unit, middle - 4.5f * unit, cx + 4.2f * unit, middle + 3.7f * unit)
        stand.addArc(rect, 0f, 180f)
        stand.moveTo(cx, middle + 3.7f * unit)
        stand.lineTo(cx, middle + 6.5f * unit)
        canvas.drawPath(stand, shape)
        shape.style = Paint.Style.FILL
    }

    /** Flat when it's quiet, taller the louder you talk. */
    private fun drawBars(canvas: Canvas, x: Float, middle: Float) {
        val now = loudnessOf(level())
        // Up at once, down gently.
        loudness = if (now > loudness) now else loudness * 0.6f + now * 0.4f
        shape.color = BAR
        for ((i, weight) in BARS.withIndex()) {
            val wobble = 0.7f + 0.3f * sin(frame * 1.4f + i * 2f)
            val tall = (3 + 13 * weight * loudness * wobble) * unit
            val left = x + i * 5 * unit
            rect.set(left, middle - tall / 2, left + 3 * unit, middle + tall / 2)
            canvas.drawRoundRect(rect, 1.5f * unit, 1.5f * unit, shape)
        }
    }

    private fun drawDots(canvas: Canvas, x: Float, middle: Float) {
        for (i in 0..2) {
            shape.color = if (frame % 3 == i) TEXT else DIM
            canvas.drawCircle(x + (3 + i * 10) * unit, middle, 3 * unit, shape)
        }
    }

    companion object {
        private val BACKGROUND = 0xFFCFCFCF.toInt()
        private val EDGE = 0xFF8E8E8E.toInt()
        private val TEXT = 0xFF1C1C1C.toInt()
        private val WARNING_TEXT = 0xFFB00000.toInt()
        private val BAR = 0xFF4A4A4A.toInt()
        private val DIM = 0xFF9A9A9A.toInt()
        private val BARS = floatArrayOf(.4f, .7f, 1f, .6f, .9f, .55f, .35f)

        /** 0 for a quiet room, 1 for loud speech, even steps in decibels between. */
        fun loudnessOf(level: Int): Float {
            if (level <= 0) return 0f
            val decibels = 20 * log10(level / 32767f)
            return ((decibels + 36f) / 28f).coerceIn(0f, 1f)
        }
    }
}
