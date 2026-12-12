package com.sorrawat.daynight

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

object IDrive {
    val LIGHT: android.graphics.Typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
    val REGULAR: android.graphics.Typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    val MEDIUM: android.graphics.Typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    val BG_TOP = Color.parseColor("#05080F")
    val BG_BOTTOM = Color.parseColor("#0C1A3C")
    val GLOW = Color.parseColor("#803B7BFF")
    val PANEL = Color.parseColor("#E00E1528")
    val PANEL_EDGE = Color.parseColor("#55FFFFFF")
    val DIVIDER = Color.parseColor("#33FFFFFF")
    val TITLE = Color.parseColor("#F2F4F8")
    val VALUE = Color.parseColor("#F26A45")
    val ACCENT = Color.parseColor("#E8573A")
    val ACCENT_BLUE = Color.parseColor("#3C7DFF")
    val CHEVRON = Color.parseColor("#4FC3F7")
    val MUTED = Color.parseColor("#8B93A7")
    val ICON = Color.parseColor("#D3D7DF")
    val TRACK = Color.parseColor("#3A4560")
}

/** Small iDrive-style on/off toggle (display only; the row handles taps). */
class IToggle(ctx: Context) : View(ctx) {
    var checked = false
        set(v) { field = v; invalidate() }
    private val d = ctx.resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2 * d; color = IDrive.MUTED
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension((48 * d).toInt(), (26 * d).toInt())

    override fun onDraw(c: Canvas) {
        val inset = 2 * d
        val r = RectF(inset, inset, width - inset, height - inset)
        val rad = r.height() / 2
        if (checked) {
            fill.color = IDrive.ACCENT
            c.drawRoundRect(r, rad, rad, fill)
            fill.color = Color.WHITE
            c.drawCircle(r.right - rad, r.centerY(), rad - 3 * d, fill)
        } else {
            c.drawRoundRect(r, rad, rad, stroke)
            fill.color = IDrive.MUTED
            c.drawCircle(r.left + rad, r.centerY(), rad - 5 * d, fill)
        }
    }
}

/** Large outline sun / moon, drawn like iDrive's big line icons. */
class ModeIcon(ctx: Context) : View(ctx) {
    var night = false
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = IDrive.ICON
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        p.strokeWidth = s * 0.035f
        if (!night) {
            val r = s * 0.17f
            c.drawCircle(cx, cy, r, p)
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                val r1 = r * 1.5f
                val r2 = r * 2.15f
                c.drawLine(
                    cx + (r1 * cos(a)).toFloat(), cy + (r1 * sin(a)).toFloat(),
                    cx + (r2 * cos(a)).toFloat(), cy + (r2 * sin(a)).toFloat(), p
                )
            }
        } else {
            val r = s * 0.30f
            val outer = Path().apply { addCircle(cx - s * 0.04f, cy, r, Path.Direction.CW) }
            val inner = Path().apply { addCircle(cx + s * 0.12f, cy - s * 0.10f, r * 0.85f, Path.Direction.CW) }
            outer.op(inner, Path.Op.DIFFERENCE)
            c.drawPath(outer, p)
            p.strokeWidth = s * 0.022f
            star(c, cx + s * 0.26f, cy + s * 0.12f, s * 0.045f)
            star(c, cx + s * 0.16f, cy + s * 0.30f, s * 0.03f)
        }
    }

    private fun star(c: Canvas, x: Float, y: Float, r: Float) {
        c.drawLine(x - r, y, x + r, y, p)
        c.drawLine(x, y - r, x, y + r, p)
    }
}
