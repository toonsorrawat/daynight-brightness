package com.sorrawat.daynight

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** iDrive 8.5 (M Setup) look: colours and Barlow type. */
object IDrive {
    lateinit var REGULAR: Typeface
    lateinit var MEDIUM: Typeface
    lateinit var SEMIBOLD: Typeface
    lateinit var BOLD: Typeface

    fun init(ctx: Context) {
        if (::REGULAR.isInitialized) return
        val r = ctx.resources
        REGULAR = runCatching { r.getFont(R.font.barlow_regular) }.getOrDefault(Typeface.DEFAULT)
        MEDIUM = runCatching { r.getFont(R.font.barlow_medium) }.getOrDefault(Typeface.DEFAULT)
        SEMIBOLD = runCatching { r.getFont(R.font.barlow_semibold) }.getOrDefault(Typeface.DEFAULT_BOLD)
        BOLD = runCatching { r.getFont(R.font.barlow_bold) }.getOrDefault(Typeface.DEFAULT_BOLD)
    }

    val BG_TOP = Color.parseColor("#121A2B")
    val BG_BOTTOM = Color.parseColor("#070B14")
    val TEXT = Color.parseColor("#F2F4F8")
    val SUB = Color.parseColor("#D6DBE4")
    val MUTED = Color.parseColor("#9AA5B8")
    val ICON = Color.parseColor("#D6DBE4")
    val BLUE = Color.parseColor("#2F6FD6")
    val BLUE_LIGHT = Color.parseColor("#4AA3FF")
    val RED = Color.parseColor("#FF4B4B")
    val TRACK = Color.parseColor("#6B768A")
}

/** Thin line icons drawn on a 24-unit grid. */
class LineIcon(ctx: Context, var kind: Kind) : View(ctx) {
    enum class Kind { SUN, MOON, GEAR, BULB, BULB_OFF, CLOCK, SCREEN_OFF, EYE, SUNSET, PIN, SHIELD, DOWNLOAD, TOUCH, HOME }

    var color: Int = IDrive.ICON
        set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onDraw(c: Canvas) {
        val s = min(width, height) / 24f
        c.save()
        c.translate((width - 24 * s) / 2, (height - 24 * s) / 2)
        c.scale(s, s)
        p.color = color
        p.strokeWidth = 1.8f
        p.style = Paint.Style.STROKE
        path.reset()
        when (kind) {
            Kind.SUN -> {
                c.drawCircle(12f, 12f, 4f, p)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    c.drawLine(
                        12 + 6.8f * cos(a).toFloat(), 12 + 6.8f * sin(a).toFloat(),
                        12 + 9.2f * cos(a).toFloat(), 12 + 9.2f * sin(a).toFloat(), p
                    )
                }
            }
            Kind.MOON -> {
                val outer = Path().apply { addCircle(11f, 13f, 8.5f, Path.Direction.CW) }
                val inner = Path().apply { addCircle(16f, 8.5f, 7.5f, Path.Direction.CW) }
                outer.op(inner, Path.Op.DIFFERENCE)
                c.drawPath(outer, p)
            }
            Kind.GEAR -> {
                c.drawCircle(12f, 12f, 3f, p)
                c.drawCircle(12f, 12f, 6.6f, p)
                p.strokeWidth = 3f
                p.strokeCap = Paint.Cap.BUTT
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0 + 22.5)
                    c.drawLine(
                        12 + 7.2f * cos(a).toFloat(), 12 + 7.2f * sin(a).toFloat(),
                        12 + 9.6f * cos(a).toFloat(), 12 + 9.6f * sin(a).toFloat(), p
                    )
                }
                p.strokeCap = Paint.Cap.ROUND
            }
            Kind.BULB, Kind.BULB_OFF -> {
                // dashboard low-beam headlamp symbol
                path.moveTo(13f, 6f)
                path.cubicTo(19f, 6f, 21f, 9f, 21f, 12f)
                path.cubicTo(21f, 15f, 19f, 18f, 13f, 18f)
                path.close()
                c.drawPath(path, p)
                c.drawLine(10f, 7f, 3f, 9f, p)
                c.drawLine(10f, 11f, 3f, 13f, p)
                c.drawLine(10f, 15f, 3f, 17f, p)
                if (kind == Kind.BULB_OFF) c.drawLine(3f, 3f, 21f, 21f, p)
            }
            Kind.SCREEN_OFF -> {
                // F30 screen shape (wider at the bottom) with an X
                path.moveTo(6.5f, 6f)
                path.lineTo(17.5f, 6f)
                path.quadTo(19f, 6f, 19.3f, 7.4f)
                path.lineTo(20.8f, 15.6f)
                path.quadTo(21.2f, 17.5f, 19.4f, 17.5f)
                path.lineTo(4.6f, 17.5f)
                path.quadTo(2.8f, 17.5f, 3.2f, 15.6f)
                path.lineTo(4.7f, 7.4f)
                path.quadTo(5f, 6f, 6.5f, 6f)
                path.close()
                c.drawPath(path, p)
                c.drawLine(10f, 9.5f, 14f, 13.5f, p)
                c.drawLine(14f, 9.5f, 10f, 13.5f, p)
            }
            Kind.CLOCK -> {
                c.drawCircle(12f, 12f, 8.5f, p)
                c.drawLine(12f, 12f, 12f, 7.5f, p)
                c.drawLine(12f, 12f, 15.2f, 14f, p)
            }
            Kind.EYE -> {
                path.moveTo(2.5f, 12f)
                path.quadTo(12f, 3f, 21.5f, 12f)
                path.quadTo(12f, 21f, 2.5f, 12f)
                c.drawPath(path, p)
                c.drawCircle(12f, 12f, 3f, p)
            }
            Kind.SUNSET -> {
                c.drawLine(3f, 18f, 21f, 18f, p)
                path.addArc(RectF(7f, 13f, 17f, 23f), 180f, 180f)
                c.drawPath(path, p)
                c.drawLine(12f, 9.5f, 12f, 7f, p)
                c.drawLine(5.8f, 12.3f, 4.2f, 10.7f, p)
                c.drawLine(18.2f, 12.3f, 19.8f, 10.7f, p)
            }
            Kind.PIN -> {
                path.addArc(RectF(6f, 3f, 18f, 15f), 150f, 240f)
                path.lineTo(12f, 21f)
                path.close()
                c.drawPath(path, p)
                c.drawCircle(12f, 9f, 2.2f, p)
            }
            Kind.SHIELD -> {
                path.moveTo(12f, 3f)
                path.lineTo(19f, 6f)
                path.lineTo(19f, 11f)
                path.quadTo(19f, 17.5f, 12f, 21f)
                path.quadTo(5f, 17.5f, 5f, 11f)
                path.lineTo(5f, 6f)
                path.close()
                c.drawPath(path, p)
                path.reset()
                path.moveTo(9f, 12f); path.lineTo(11f, 14f); path.lineTo(15f, 10f)
                c.drawPath(path, p)
            }
            Kind.DOWNLOAD -> {
                c.drawLine(12f, 4f, 12f, 15f, p)
                path.moveTo(8f, 11f); path.lineTo(12f, 15f); path.lineTo(16f, 11f)
                path.moveTo(4f, 17f); path.lineTo(4f, 20f); path.lineTo(20f, 20f); path.lineTo(20f, 17f)
                c.drawPath(path, p)
            }
            Kind.HOME -> {
                path.moveTo(3.5f, 11.5f)
                path.lineTo(12f, 4f)
                path.lineTo(20.5f, 11.5f)
                path.moveTo(6f, 9.5f)
                path.lineTo(6f, 20f)
                path.lineTo(18f, 20f)
                path.lineTo(18f, 9.5f)
                path.moveTo(10f, 20f)
                path.lineTo(10f, 14.5f)
                path.lineTo(14f, 14.5f)
                path.lineTo(14f, 20f)
                c.drawPath(path, p)
            }
            Kind.TOUCH -> {
                c.drawCircle(12f, 12f, 3f, p)
                c.drawCircle(12f, 12f, 7.5f, p)
            }
        }
        c.restore()
    }
}

/**
 * M-Setup style bar: 10 slanted blocks of 10 %; a 5 % remainder shows as a half block,
 * unreached blocks are base lines. Tap/drag: left half of a block = x5 %, right half = full block,
 * the strip left of the first block = 0 %.
 */
class SegmentBar(ctx: Context) : View(ctx) {
    var value = 0
        set(v) { field = (v.coerceIn(0, 100) / 5) * 5; invalidate() }
    var onChange: ((Int) -> Unit)? = null
    /** true while this value is being adjusted: blocks turn blue. */
    var active = false
        set(v) { field = v; fill.color = if (v) IDrive.BLUE_LIGHT else IDrive.TEXT; invalidate() }

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = IDrive.TEXT }
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = IDrive.TRACK }
    private val path = Path()
    private val count = 10
    private val zero = 14 * d                     // tap strip for 0 %

    private fun geom(): FloatArray {
        val h = 18 * d
        val k = h * 0.466f                        // skew of -25°
        val gap = 5 * d
        val w = (width - zero - k - gap * (count - 1)) / count
        val bottom = height / 2f + h / 2
        return floatArrayOf(h, k, gap, w, bottom)
    }

    private fun block(c: Canvas, x: Float, w: Float, h: Float, k: Float, bottom: Float) {
        path.reset()
        path.moveTo(x, bottom)
        path.lineTo(x + w, bottom)
        path.lineTo(x + w + k, bottom - h)
        path.lineTo(x + k, bottom - h)
        path.close()
        c.drawPath(path, fill)
    }

    override fun onDraw(c: Canvas) {
        val (h, k, gap, w, bottom) = geom()
        val full = value / 10
        val half = value % 10 != 0
        for (i in 0 until count) {
            val x = zero + i * (w + gap)
            when {
                i < full -> block(c, x, w, h, k, bottom)
                i == full && half -> {
                    block(c, x, w / 2, h, k, bottom)
                    c.drawRect(x + w / 2, bottom - 2 * d, x + w, bottom, empty)
                }
                else -> c.drawRect(x, bottom - 2 * d, x + w, bottom, empty)
            }
        }
    }

    private fun valueAt(px: Float): Int {
        val (_, k, gap, w, _) = geom()
        val x = px - zero - k / 2
        if (x < 0) return 0
        val i = (x / (w + gap)).toInt()
        if (i >= count) return 100
        val inBlock = x - i * (w + gap)
        return i * 10 + if (inBlock < w / 2) 5 else 10
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val v = valueAt(e.x)
                if (v != value || e.actionMasked == MotionEvent.ACTION_DOWN) {
                    value = v
                    onChange?.invoke(v)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
