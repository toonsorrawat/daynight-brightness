package com.sorrawat.daynight

import android.app.Activity
import android.content.ContentValues
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Hidden page (long-press the clock 3 s): shows the light sensor and every KSW status value live,
 * highlights what changes, and can record the changes to Download/DisplayLight.
 */
class DiagnosticsActivity : Activity(), SensorEventListener {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var worker: HandlerThread
    private lateinit var bg: Handler

    private lateinit var sensors: SensorManager
    private var light: Sensor? = null
    @Volatile private var lux: Float? = null

    private lateinit var list: LinearLayout
    private lateinit var recBtn: TextView
    private lateinit var sensorText: TextView

    private val values = LinkedHashMap<String, String>()
    private val rows = HashMap<String, Triple<LinearLayout, TextView, TextView>>()
    private val log = StringBuilder()
    private var recording = false
    private var recStart = 0L
    private val tf = DateTimeFormatter.ofPattern("HH:mm:ss")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        IDrive.init(this)
        sensors = getSystemService(SENSOR_SERVICE) as SensorManager
        light = sensors.getDefaultSensor(Sensor.TYPE_LIGHT)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(IDrive.BG_TOP, IDrive.BG_BOTTOM, IDrive.BG_BOTTOM)
            )
            setPadding(dp(12), dp(12), dp(28), dp(12))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // big back button
        top.addView(txt(40f, IDrive.REGULAR, IDrive.TEXT).apply {
            text = "‹"
            gravity = Gravity.CENTER
            includeFontPadding = false
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(80), dp(64)))
        top.addView(txt(18f, IDrive.SEMIBOLD, IDrive.MUTED).apply {
            text = "DIAGNOSTICS"
            letterSpacing = 0.08f
            setPadding(dp(8), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        // big REC button with an outline
        recBtn = txt(20f, IDrive.SEMIBOLD, IDrive.RED).apply {
            text = "● REC"
            letterSpacing = 0.06f
            gravity = Gravity.CENTER
            setPadding(dp(28), 0, dp(28), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setStroke(dp(2), IDrive.RED)
            }
            setOnClickListener { toggleRec() }
        }
        top.addView(txt(18f, IDrive.SEMIBOLD, IDrive.BLUE_LIGHT).apply {
            text = "BACKLIGHT TEST"
            letterSpacing = 0.06f
            gravity = Gravity.CENTER
            setPadding(dp(22), 0, dp(22), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setStroke(dp(2), IDrive.BLUE_LIGHT)
            }
            setOnClickListener {
                startActivity(android.content.Intent(this@DiagnosticsActivity, BacklightTestActivity::class.java))
            }
        }, LinearLayout.LayoutParams(-2, dp(60)).apply { rightMargin = dp(14) })
        top.addView(recBtn, LinearLayout.LayoutParams(-2, dp(60)).apply { rightMargin = dp(4) })
        root.addView(top)

        root.addView(section("LIGHT SENSOR (ANDROID)"))
        sensorText = txt(18f, IDrive.MEDIUM, IDrive.TEXT).apply { setPadding(dp(6), dp(4), 0, dp(4)) }
        sensorText.text = if (light == null) "None found on this unit" else "${light!!.name} · waiting…"
        root.addView(sensorText)

        root.addView(section("KSW STATUS + SYSTEM SETTINGS (LIVE)"))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        worker = HandlerThread("diag").apply { start() }
        bg = Handler(worker.looper)
    }

    override fun onResume() {
        super.onResume()
        light?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        bg.post(poll)
    }

    override fun onPause() {
        super.onPause()
        // keep recording while you switch to the iDrive screen; stop polling only when not recording
        if (!recording) {
            sensors.unregisterListener(this)
            bg.removeCallbacks(poll)
        }
    }

    @Volatile private var lastKey = ""
    private var keyCount = 0
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean {
        if (e.action == android.view.KeyEvent.ACTION_DOWN) {
            keyCount++
            lastKey = android.view.KeyEvent.keyCodeToString(e.keyCode) + " #" + keyCount
        }
        if (e.keyCode == android.view.KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e)
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        if (recording) saveLog()
        worker.quitSafely()
    }

    override fun onSensorChanged(e: SensorEvent) { lux = e.values.firstOrNull() }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    // ---------- polling ----------

    private val poll = object : Runnable {
        override fun run() {
            val snap = collect()
            ui.post { show(snap) }
            bg.postDelayed(this, 1000)
        }
    }

    private fun collect(): LinkedHashMap<String, String> {
        val m = LinkedHashMap<String, String>()
        lux?.let { m["android.lux"] = "%.1f".format(it) }
        if (lastKey.isNotEmpty()) m["android.key"] = lastKey
        try {
            val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
            m["android.interactive"] = pm.isInteractive.toString()
            val dm = getSystemService(DISPLAY_SERVICE) as android.hardware.display.DisplayManager
            m["android.displayState"] = when (dm.getDisplay(0)?.state) { 1 -> "OFF"; 2 -> "ON"; 3 -> "DOZE"; 4 -> "DOZE_SUSPEND"; null -> "?"; else -> "other" }
        } catch (_: Throwable) {}
        m["app.screenOffAt"] = if (MonitorState.lastOffAt == 0L) "-" else
            java.time.Instant.ofEpochMilli(MonitorState.lastOffAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0).toString()
        for (k in listOf("acc", "ill", "ccd", "epb", "rlight", "llight", "lastMode", "screenSwitch",
            "systemMode", "carDoor", "mcu_volume_level", "callStatus", "screenStatus", "backLight",
            "screenOff", "lcdStatus", "bkLight", "videoStatus", "carplayStatus")) {
            m[k] = WitsBridge.statusInt(k)
        }
        m["dormant"] = WitsBridge.statusBool("dormant")
        for (k in listOf("topApp", "topClass", "mcuVerison")) m[k] = WitsBridge.statusString(k)
        for (k in listOf("carData", "acData", "benzData", "mcuJson")) {
            flatten(k, WitsBridge.statusString(k), m)
        }
        try {
            contentResolver.query(Settings.System.CONTENT_URI, arrayOf("name", "value"), null, null, null)?.use { c ->
                while (c.moveToNext()) m["sys." + c.getString(0)] = c.getString(1) ?: "null"
            }
        } catch (_: Throwable) {
            for (k in listOf("screen_brightness", "screen_brightness_mode", "dim_screen", "Backlight_auto_set")) {
                m["sys.$k"] = try { Settings.System.getString(contentResolver, k) ?: "null" } catch (t: Throwable) { "n/a" }
            }
        }
        return m
    }

    private fun flatten(prefix: String, raw: String, out: MutableMap<String, String>) {
        val s = raw.trim()
        try {
            when {
                s.startsWith("{") -> {
                    val o = JSONObject(s)
                    for (k in o.keys()) flattenAny("$prefix.$k", o.get(k), out)
                }
                s.startsWith("[") -> flattenAny(prefix, JSONArray(s), out)
                else -> out[prefix] = raw
            }
        } catch (_: Throwable) {
            out[prefix] = raw
        }
    }

    private fun flattenAny(key: String, v: Any?, out: MutableMap<String, String>) {
        when (v) {
            is JSONObject -> for (k in v.keys()) flattenAny("$key.$k", v.get(k), out)
            is JSONArray -> for (i in 0 until v.length()) flattenAny("$key[$i]", v.get(i), out)
            is String -> if (v.trim().startsWith("{") || v.trim().startsWith("[")) flatten(key, v, out) else out[key] = v
            else -> out[key] = v.toString()
        }
    }

    // ---------- display ----------

    private fun show(snap: Map<String, String>) {
        lux?.let { sensorText.text = "${light?.name ?: "Light"} · ${"%.1f".format(it)} lux" }
        val now = LocalTime.now().format(tf)
        for ((k, v) in snap) {
            val old = values[k]
            values[k] = v
            val r = rows[k] ?: addRow(k).also { rows[k] = it }
            if (old == null) {
                r.second.text = v
            } else if (old != v) {
                r.second.text = "$old → $v"
                r.third.text = now
                r.first.background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(IDrive.BLUE, IDrive.BLUE, android.graphics.Color.TRANSPARENT)
                )
                if (recording) log.append(now).append("  ").append(k).append(": ").append(old).append(" -> ").append(v).append('\n')
            }
        }
        if (recording) {
            val s = (System.currentTimeMillis() - recStart) / 1000
            recBtn.text = "■ STOP  %02d:%02d".format(s / 60, s % 60)
        }
    }

    private fun addRow(key: String): Triple<LinearLayout, TextView, TextView> {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(5), dp(6), dp(5))
        }
        line.addView(txt(15f, IDrive.MEDIUM, IDrive.SUB).apply {
            text = key
            maxLines = 1
        }, LinearLayout.LayoutParams(dp(300), -2))
        val v = txt(15f, IDrive.MEDIUM, IDrive.TEXT)
        line.addView(v, LinearLayout.LayoutParams(0, -2, 1f))
        val t = txt(13f, IDrive.REGULAR, IDrive.MUTED).apply { gravity = Gravity.END }
        line.addView(t, LinearLayout.LayoutParams(dp(80), -2))
        list.addView(line)
        return Triple(line, v, t)
    }

    // ---------- recording ----------

    private fun toggleRec() {
        if (!recording) {
            recording = true
            recStart = System.currentTimeMillis()
            log.setLength(0)
            log.append("Display Light diagnostics ").append(LocalDateTime.now()).append('\n')
            log.append("light sensor: ").append(light?.name ?: "none").append("\n\n--- start values ---\n")
            for ((k, v) in values) log.append(k).append(" = ").append(v).append('\n')
            log.append("\n--- changes ---\n")
            recBtn.text = "■ STOP  00:00"
        } else {
            recording = false
            recBtn.text = "● REC"
            saveLog()
        }
    }

    private fun saveLog() {
        val name = "diag_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".txt"
        try {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DisplayLight")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                ?: throw IllegalStateException("cannot create file")
            contentResolver.openOutputStream(uri)?.use { it.write(log.toString().toByteArray()) }
            Toast.makeText(this, "Saved Download/DisplayLight/$name", Toast.LENGTH_LONG).show()
        } catch (t: Throwable) {
            Toast.makeText(this, "Save failed: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ---------- helpers ----------

    private fun section(t: String) = txt(14f, IDrive.SEMIBOLD, IDrive.MUTED).apply {
        text = t
        letterSpacing = 0.08f
        setPadding(dp(6), dp(14), 0, dp(4))
    }

    private fun txt(sp: Float, tf: android.graphics.Typeface, color: Int) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = tf
        setTextColor(color)
    }
}
