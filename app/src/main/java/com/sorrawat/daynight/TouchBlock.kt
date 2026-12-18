package com.sorrawat.daynight

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager

/**
 * "Touch screen OFF": a transparent full-screen overlay that swallows every touch.
 * It is not focusable, so the iDrive controller (key events) still reaches the app underneath.
 * Touch comes back on by itself at every start of the car (boot or ACC on).
 */
object TouchBlock {
    private var view: View? = null
    private val main = Handler(Looper.getMainLooper())

    fun allowed(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun apply(ctx: Context) {
        val app = ctx.applicationContext
        main.post { sync(app) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun sync(ctx: Context) {
        val want = Config(ctx).touchOff && allowed(ctx)
        val wm = ctx.getSystemService(WindowManager::class.java)
        if (want && view == null) {
            val v = View(ctx).apply {
                setOnTouchListener { _, _ -> MonitorState.touch(); true }   // eat it, but count as activity
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            try { wm.addView(v, lp); view = v } catch (_: Throwable) {}
        } else if (!want && view != null) {
            try { wm.removeView(view) } catch (_: Throwable) {}
            view = null
        }
    }
}
