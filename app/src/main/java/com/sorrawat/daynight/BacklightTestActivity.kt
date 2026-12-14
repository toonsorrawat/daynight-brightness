package com.sorrawat.daynight

import android.app.Activity
import android.content.ContentValues
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Steps through every backlight % KSW can reach from Android (71 values) on a grey test patch,
 * so we can find where the real backlight actually changes — by eye (✓ mark) or by filming AUTO.
 */
class BacklightTestActivity : Activity() {

    /** (screen_brightness value, KSW %) — lowest setting value for each distinct KSW %. */
    private val steps: List<Pair<Int, Int>> = run {
        val seen = LinkedHashMap<Int, Int>()
        seen[0] = 1
        for (v in 11..255) {
            val k = KswScale.kswPercent(v)
            if (k !in seen) seen[k] = v
        }
        seen.entries.sortedBy { it.key }.map { it.value to it.key }
    }

    private var idx = 0
    private val marks = mutableListOf<Int>()
    private var auto = false
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var big: TextView
    private lateinit var small: TextView
    private lateinit var pos: TextView
    private lateinit var list: TextView
    private lateinit var autoBtn: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        IDrive.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B111D"))
            setPadding(dp(12), dp(10), dp(24), dp(14))
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(txt(40f, IDrive.REGULAR, IDrive.TEXT).apply {
            text = "‹"
            gravity = Gravity.CENTER
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(80), dp(64)))
        top.addView(txt(18f, IDrive.SEMIBOLD, IDrive.MUTED).apply {
            text = "BACKLIGHT TEST"
            letterSpacing = 0.08f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        autoBtn = button("AUTO  2 s / step", IDrive.BLUE_LIGHT) { toggleAuto() }
        top.addView(autoBtn, LinearLayout.LayoutParams(-2, dp(60)).apply { rightMargin = dp(14) })
        top.addView(button("SAVE RESULT", IDrive.SUB) { save() }, LinearLayout.LayoutParams(-2, dp(60)))
        root.addView(top)

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        // grey test patch with the current value
        val patch = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.rgb(48, 48, 48))
                cornerRadius = dp(8).toFloat()
            }
        }
        big = txt(120f, IDrive.BOLD, Color.rgb(170, 170, 170)).apply { gravity = Gravity.CENTER }
        small = txt(20f, IDrive.MEDIUM, Color.rgb(150, 150, 150)).apply { gravity = Gravity.CENTER }
        patch.addView(big)
        patch.addView(small)
        body.addView(patch, LinearLayout.LayoutParams(0, -1, 1.4f).apply { topMargin = dp(12) })

        // controls
        val ctl = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), 0, 0)
        }
        val stepRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        stepRow.addView(txt(48f, IDrive.SEMIBOLD, IDrive.TEXT).apply {
            text = "−"
            gravity = Gravity.CENTER
            setOnClickListener { stopAuto(); go(idx - 1) }
        }, LinearLayout.LayoutParams(dp(90), dp(80)))
        pos = txt(19f, IDrive.MEDIUM, IDrive.SUB).apply { gravity = Gravity.CENTER }
        stepRow.addView(pos, LinearLayout.LayoutParams(0, -2, 1f))
        stepRow.addView(txt(48f, IDrive.SEMIBOLD, IDrive.TEXT).apply {
            text = "+"
            gravity = Gravity.CENTER
            setOnClickListener { stopAuto(); go(idx + 1) }
        }, LinearLayout.LayoutParams(dp(90), dp(80)))
        ctl.addView(stepRow)

        ctl.addView(txt(24f, IDrive.BOLD, IDrive.TEXT).apply {
            text = "✓  CHANGED"
            letterSpacing = 0.06f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(IDrive.BLUE)
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener { mark() }
        }, LinearLayout.LayoutParams(-1, dp(80)).apply { topMargin = dp(12) })

        val undoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        list = txt(18f, IDrive.MEDIUM, IDrive.SUB)
        undoRow.addView(list, LinearLayout.LayoutParams(0, -2, 1f))
        undoRow.addView(button("UNDO", IDrive.SUB) {
            if (marks.isNotEmpty()) marks.removeAt(marks.size - 1)
            paint()
        }, LinearLayout.LayoutParams(-2, dp(56)))
        ctl.addView(undoRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        ctl.addView(txt(15f, IDrive.REGULAR, IDrive.MUTED).apply {
            text = "Press ✓ when the screen looked brighter than the step before. " +
                "Or tap AUTO and film the screen with exposure locked."
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        body.addView(ctl, LinearLayout.LayoutParams(0, -1, 1f))

        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        MonitorState.touch()
    }

    override fun onResume() {
        super.onResume()
        if (!Settings.System.canWrite(this)) {
            Toast.makeText(this, "Allow Permission in Settings first", Toast.LENGTH_LONG).show()
        }
        go(idx)
    }

    override fun onPause() {
        super.onPause()
        stopAuto()
        if (Engine.canWrite(this)) Engine.run(this)   // back to the normal level
    }

    private fun go(i: Int) {
        idx = i.coerceIn(0, steps.size - 1)
        val (v, _) = steps[idx]
        if (Settings.System.canWrite(this)) {
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
        }
        MonitorState.touch()   // keep the screen-off timer from firing during the test
        paint()
    }

    private fun paint() {
        val (v, k) = steps[idx]
        big.text = "$k"
        small.text = "KSW backlight %  ·  screen_brightness $v"
        val prev = if (idx > 0) steps[idx - 1].second.toString() else "–"
        val next = if (idx < steps.size - 1) steps[idx + 1].second.toString() else "–"
        pos.text = "Step ${idx + 1} / ${steps.size}\nprev $prev · next $next"
        list.text = if (marks.isEmpty()) "Changed at: –" else "Changed at: " + marks.joinToString(" · ")
    }

    private fun mark() {
        val k = steps[idx].second
        if (k !in marks) marks.add(k)
        marks.sort()
        paint()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!auto) return
            if (idx >= steps.size - 1) { stopAuto(); return }
            go(idx + 1)
            ui.postDelayed(this, 2000)
        }
    }

    private fun toggleAuto() {
        if (auto) { stopAuto(); return }
        auto = true
        autoBtn.text = "■ STOP"
        go(0)
        ui.postDelayed(tick, 3000)   // a little longer on 0 so filming can start
    }

    private fun stopAuto() {
        auto = false
        ui.removeCallbacks(tick)
        if (::autoBtn.isInitialized) autoBtn.text = "AUTO  2 s / step"
    }

    private fun save() {
        val sb = StringBuilder()
        sb.append("Display Light backlight test ").append(LocalDateTime.now()).append('\n')
        sb.append("changed at (KSW %): ").append(marks.joinToString(", ")).append("\n\n")
        sb.append("step, KSW %, screen_brightness\n")
        steps.forEachIndexed { i, (v, k) -> sb.append(i + 1).append(", ").append(k).append(", ").append(v).append('\n') }
        val name = "backlight_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".txt"
        try {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DisplayLight")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                ?: throw IllegalStateException("cannot create file")
            contentResolver.openOutputStream(uri)?.use { it.write(sb.toString().toByteArray()) }
            Toast.makeText(this, "Saved Download/DisplayLight/$name", Toast.LENGTH_LONG).show()
        } catch (t: Throwable) {
            Toast.makeText(this, "Save failed: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun button(label: String, color: Int, onClick: () -> Unit) = txt(18f, IDrive.SEMIBOLD, color).apply {
        text = label
        letterSpacing = 0.06f
        gravity = Gravity.CENTER
        setPadding(dp(22), 0, dp(22), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(6).toFloat()
            setStroke(dp(2), color)
        }
        setOnClickListener { onClick() }
    }

    private fun txt(sp: Float, tf: android.graphics.Typeface, color: Int) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = tf
        setTextColor(color)
        includeFontPadding = false
    }
}
