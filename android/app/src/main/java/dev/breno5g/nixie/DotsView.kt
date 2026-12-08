package dev.breno5g.nixie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** The family's 5x7 dot-matrix glyphs (design-system/dots.js); only numerals and their separators. */
object Glyphs {
    val MAP = mapOf(
        '0' to listOf("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
        '1' to listOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to listOf("01110", "10001", "00001", "00010", "00100", "01000", "11111"),
        '3' to listOf("11111", "00010", "00100", "00010", "00001", "10001", "01110"),
        '4' to listOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '5' to listOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '6' to listOf("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
        '7' to listOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        '8' to listOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '9' to listOf("01110", "10001", "10001", "01111", "00001", "00010", "01100"),
        ':' to listOf("0", "0", "1", "0", "1", "0", "0"),
        '.' to listOf("0", "0", "0", "0", "0", "0", "1"),
        ',' to listOf("0", "0", "0", "0", "0", "1", "1"),
        '%' to listOf("11001", "11010", "00010", "00100", "01000", "01011", "10011"),
        '-' to listOf("000", "000", "000", "111", "000", "000", "000"),
    )

    /** Grid columns `text` takes: glyph widths plus one empty column between glyphs. */
    fun columns(text: String): Int {
        val widths = text.mapNotNull { MAP[it]?.first()?.length }
        return widths.sum() + maxOf(0, widths.size - 1)
    }
}

/**
 * Numbers as square dots, `sizePx` tall, on whole pixels so they stay sharp. Below 20 dp the dots grow and the unlit
 * ones hide (they'd fade at small sizes); from 20 dp the unlit ones show faintly, like an LED panel.
 */
class DotsView(context: Context, private val sizeDp: Int, private val lit: Int, private val unlit: Int) : View(context) {
    private val paint = Paint()
    private val density = context.resources.displayMetrics.density
    private val pitch = maxOf(1, (sizeDp * density / 7).toInt())
    private val square = if (pitch <= 2) pitch else maxOf(1, Math.round(pitch * if (sizeDp < 20) 0.94f else 0.82f))

    var text = ""
        set(value) {
            if (value == field) return
            val resize = Glyphs.columns(value) != Glyphs.columns(field)
            field = value
            contentDescription = value
            if (resize) requestLayout()
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(Glyphs.columns(text) * pitch, pitch * 7)

    override fun onDraw(canvas: Canvas) {
        val inset = (pitch - square) / 2
        var col = 0
        for (ch in text) {
            val glyph = Glyphs.MAP[ch] ?: continue
            glyph.forEachIndexed { y, row ->
                row.forEachIndexed { x, bit ->
                    if (bit == '1' || sizeDp >= 20) {
                        paint.color = if (bit == '1') lit else unlit
                        val left = ((col + x) * pitch + inset).toFloat()
                        val top = (y * pitch + inset).toFloat()
                        canvas.drawRect(left, top, left + square, top + square, paint)
                    }
                }
            }
            col += glyph.first().length + 1
        }
    }
}

/** Progress as a row of square dots, the lit share in the accent. */
class DotBarView(context: Context, private val count: Int, private val lit: Int, private val unlit: Int) : View(context) {
    private val paint = Paint()
    private val density = context.resources.displayMetrics.density
    private val dot = maxOf(1, Math.round(4 * density))
    private val gap = maxOf(1, Math.round(2 * density))

    var value = 0f
        set(v) {
            if (v == field) return
            field = v
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(count * dot + (count - 1) * gap, dot)

    override fun onDraw(canvas: Canvas) {
        val on = Math.round(value * count)
        for (i in 0 until count) {
            paint.color = if (i < on) lit else unlit
            val left = (i * (dot + gap)).toFloat()
            canvas.drawRect(left, 0f, left + dot, dot.toFloat(), paint)
        }
    }
}
