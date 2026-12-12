package com.sorrawat.daynight

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : Activity() {

    private enum class Detail { OVERVIEW, DAY_BRI, NIGHT_BRI, DAY_TIMEOUT, NIGHT_TIMEOUT, UPDATE }

    private lateinit var cfg: Config
    private val handler = Handler(Looper.getMainLooper())
    private val revert = Runnable { changed() }

    private var detail = Detail.OVERVIEW
    private val rowLines = mutableMapOf<Detail, View>()
    private lateinit var detailBox: FrameLayout

    // left list values
    private lateinit var daySub: TextView
    private lateinit var nightSub: TextView
    private lateinit var dayToSub: TextView
    private lateinit var nightToSub: TextView
    private lateinit var autoToggle: IToggle
    private lateinit var autoSub: TextView
    private lateinit var sunSub: TextView
    private lateinit var offsetSub: TextView
    private lateinit var locSub: TextView
    private lateinit var dayStartSub: TextView
    private lateinit var nightStartSub: TextView
    private lateinit var permSub: TextView
    private lateinit var updateSub: TextView
    private lateinit var autoRows: LinearLayout
    private lateinit var manualRows: LinearLayout

    // update state
    private var latest: Updater.Release? = null
    private var updateStatus = ""
    private var checkedThisSession = false
    private var busy = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = Config(this)
        window.statusBarColor = IDrive.BG_TOP
        window.navigationBarColor = IDrive.BG_TOP

        val root = FrameLayout(this).apply { background = backgroundDrawable() }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16), dp(24), dp(16))
        }
        root.addView(content, FrameLayout.LayoutParams(-1, -1))

        val rail = FrameLayout(this)
        rail.addView(TextView(this).apply {
            text = "‹"
            textSize = 44f
            setTextColor(IDrive.CHEVRON)
            gravity = Gravity.CENTER
            setOnClickListener { finish() }
        }, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        content.addView(rail, LinearLayout.LayoutParams(dp(72), -1))

        content.addView(buildListPanel(), LinearLayout.LayoutParams(0, -1, 0.48f))
        content.addView(buildRightPanel(), LinearLayout.LayoutParams(0, -1, 0.52f))

        setContentView(root)
        refresh()
        select(Detail.OVERVIEW)
    }

    override fun onResume() {
        super.onResume()
        if (Engine.canWrite(this)) Engine.run(this)
        refresh()
        showDetail()
        if (!checkedThisSession) {
            checkedThisSession = true
            checkUpdate(silent = true)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(revert)
        if (Engine.canWrite(this)) Engine.run(this)
    }

    // ================= left menu =================

    private fun buildListPanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(IDrive.PANEL)
                cornerRadius = dpf(4f)
                setStroke(dp(1), IDrive.PANEL_EDGE)
            }
            setPadding(0, dp(12), 0, dp(4))
        }
        panel.addView(TextView(this).apply {
            text = "DISPLAY"
            textSize = 15f
            letterSpacing = 0.06f
            setTextColor(IDrive.VALUE)
            setPadding(dp(24), dp(4), dp(24), dp(8))
        })

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        daySub = sub()
        list.addView(row("Day brightness", daySub, chevron(), Detail.DAY_BRI) { select(Detail.DAY_BRI) })
        nightSub = sub()
        list.addView(row("Night brightness", nightSub, chevron(), Detail.NIGHT_BRI) { select(Detail.NIGHT_BRI) })
        dayToSub = sub()
        list.addView(row("Day screen timeout", dayToSub, chevron(), Detail.DAY_TIMEOUT) { select(Detail.DAY_TIMEOUT) })
        nightToSub = sub()
        list.addView(row("Night screen timeout", nightToSub, chevron(), Detail.NIGHT_TIMEOUT) { select(Detail.NIGHT_TIMEOUT) })

        autoToggle = IToggle(this)
        autoSub = sub()
        list.addView(row("Follow sunrise / sunset", autoSub, autoToggle, null) {
            cfg.autoSun = !cfg.autoSun
            changed()
            select(Detail.OVERVIEW)
        })

        autoRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sunSub = sub()
        autoRows.addView(row("Sunrise / sunset today", sunSub, null, null) { select(Detail.OVERVIEW) })
        offsetSub = sub()
        autoRows.addView(row("Switch to night", offsetSub, stepper(), null, null))
        locSub = sub()
        autoRows.addView(row("Location", locSub, chevron(), null) { editLocation() })
        list.addView(autoRows)

        manualRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dayStartSub = sub()
        manualRows.addView(row("Day starts", dayStartSub, chevron(), null) {
            pickTime(cfg.dayStartMin) { cfg.dayStartMin = it }
        })
        nightStartSub = sub()
        manualRows.addView(row("Night starts", nightStartSub, chevron(), null) {
            pickTime(cfg.nightStartMin) { cfg.nightStartMin = it }
        })
        list.addView(manualRows)

        permSub = sub()
        list.addView(row("Display settings permission", permSub, chevron(), null) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        })

        updateSub = sub()
        list.addView(row("Software update", updateSub, chevron(), Detail.UPDATE) { select(Detail.UPDATE) })

        panel.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        return panel
    }

    // ================= right panel =================

    private fun buildRightPanel(): View {
        val right = FrameLayout(this)
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = "DayNight"
            textSize = 16f
            setTextColor(IDrive.MUTED)
            setPadding(0, 0, dp(16), 0)
        })
        top.addView(TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            textSize = 20f
            setTextColor(IDrive.TITLE)
        })
        right.addView(top, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))

        detailBox = FrameLayout(this)
        right.addView(detailBox, FrameLayout.LayoutParams(-1, -1).apply {
            topMargin = dp(40); leftMargin = dp(32)
        })
        return right
    }

    private fun select(d: Detail) {
        detail = d
        for ((key, v) in rowLines) v.isSelected = key == d
        showDetail()
    }

    private fun showDetail() {
        detailBox.removeAllViews()
        val v = when (detail) {
            Detail.OVERVIEW -> overviewView()
            Detail.DAY_BRI -> brightnessView(day = true)
            Detail.NIGHT_BRI -> brightnessView(day = false)
            Detail.DAY_TIMEOUT -> timeoutView(day = true)
            Detail.NIGHT_TIMEOUT -> timeoutView(day = false)
            Detail.UPDATE -> updateView()
        }
        detailBox.addView(v, FrameLayout.LayoutParams(-1, -1))
    }

    private fun overviewView(): View {
        val box = FrameLayout(this)
        val centre = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val isNightNow = Engine.isNight(this)
        centre.addView(ModeIcon(this).apply { night = isNightNow }, LinearLayout.LayoutParams(dp(200), dp(200)))
        centre.addView(TextView(this).apply {
            text = if (isNightNow) "Night · ${cfg.nightPct}%" else "Day · ${cfg.dayPct}%"
            textSize = 26f
            setTextColor(IDrive.TITLE)
            gravity = Gravity.CENTER
        })
        val next = Engine.nextSwitch(this).format(DateTimeFormatter.ofPattern("HH:mm"))
        val allowed = Engine.canWrite(this)
        centre.addView(TextView(this).apply {
            text = if (allowed) "Switches to ${if (isNightNow) "day" else "night"} at $next"
            else "Permission needed to change brightness"
            textSize = 16f
            setTextColor(IDrive.MUTED)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        })
        box.addView(centre, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottom.addView(pill("Preview day") { preview(cfg.dayPct) })
        bottom.addView(View(this), LinearLayout.LayoutParams(dp(24), 1))
        bottom.addView(pill("Preview night") { preview(cfg.nightPct) })
        box.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        return box
    }

    private fun brightnessView(day: Boolean): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), 0)
        }
        box.addView(ModeIcon(this).apply { night = !day }, LinearLayout.LayoutParams(dp(110), dp(110)))
        box.addView(TextView(this).apply {
            text = if (day) "Day brightness" else "Night brightness"
            textSize = 20f
            setTextColor(IDrive.MUTED)
            gravity = Gravity.CENTER
        })
        val value = TextView(this).apply {
            text = "${if (day) cfg.dayPct else cfg.nightPct}%"
            textSize = 60f
            setTextColor(IDrive.TITLE)
            gravity = Gravity.CENTER
        }
        box.addView(value)

        val seek = slider(if (day) cfg.dayPct else cfg.nightPct)
        fun applyLevel(p: Int) {
            val v = p.coerceIn(0, 100)
            if (day) cfg.dayPct = v else cfg.nightPct = v
            value.text = "$v%"
            daySub.text = "${cfg.dayPct}%"
            nightSub.text = "${cfg.nightPct}%"
            Engine.setBrightness(this, v)
            handler.removeCallbacks(revert)
            handler.postDelayed(revert, 2000)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) applyLevel(p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, dp(8))
        }
        line.addView(roundButton("−") {
            seek.progress = (seek.progress - 5).coerceIn(0, 100)
            applyLevel(seek.progress)
        }, LinearLayout.LayoutParams(dp(64), dp(64)))
        line.addView(seek, LinearLayout.LayoutParams(0, dp(56), 1f).apply {
            leftMargin = dp(12); rightMargin = dp(12)
        })
        line.addView(roundButton("+") {
            seek.progress = (seek.progress + 5).coerceIn(0, 100)
            applyLevel(seek.progress)
        }, LinearLayout.LayoutParams(dp(64), dp(64)))
        box.addView(line, LinearLayout.LayoutParams(-1, -2))

        box.addView(TextView(this).apply {
            text = "The screen shows the new level while you adjust it"
            textSize = 14f
            setTextColor(IDrive.MUTED)
            gravity = Gravity.CENTER
        })
        return box
    }

    private fun timeoutView(day: Boolean): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
        }
        box.addView(TextView(this).apply {
            text = if (day) "Day screen timeout" else "Night screen timeout"
            textSize = 22f
            setTextColor(IDrive.TITLE)
        })
        box.addView(TextView(this).apply {
            text = "Turn the screen off after no touch for…"
            textSize = 15f
            setTextColor(IDrive.MUTED)
            setPadding(0, dp(2), 0, dp(8))
        })
        val current = if (day) cfg.dayTimeoutMs else cfg.nightTimeoutMs
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val opts = Engine.TIMEOUT_OPTIONS
        var i = 0
        while (i < opts.size) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0..1) {
                if (i + j >= opts.size) break
                val ms = opts[i + j]
                r.addView(option(Engine.timeoutLabel(ms), ms == current) {
                    if (day) cfg.dayTimeoutMs = ms else cfg.nightTimeoutMs = ms
                    changed()
                    showDetail()
                }, LinearLayout.LayoutParams(0, dp(60), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            grid.addView(r)
            i += 2
        }
        box.addView(grid)
        box.addView(TextView(this).apply {
            text = "Test a short time while parked first, to make sure a touch or the iDrive knob wakes the screen."
            textSize = 13f
            setTextColor(IDrive.MUTED)
            setPadding(0, dp(8), 0, 0)
        })
        return ScrollView(this).apply { addView(box) }
    }

    private fun updateView(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), 0)
        }
        box.addView(TextView(this).apply {
            text = "Software update"
            textSize = 24f
            setTextColor(IDrive.TITLE)
            gravity = Gravity.CENTER
        })
        val installed = Updater.currentName(this)
        box.addView(TextView(this).apply {
            text = "Installed: v$installed"
            textSize = 17f
            setTextColor(IDrive.MUTED)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        })
        box.addView(TextView(this).apply {
            text = updateStatus
            textSize = 18f
            setTextColor(IDrive.VALUE)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(20))
        })
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        buttons.addView(pill("Check for updates") { checkUpdate(silent = false) })
        val l = latest
        if (l != null && l.code > Updater.currentCode(this)) {
            buttons.addView(View(this), LinearLayout.LayoutParams(dp(24), 1))
            buttons.addView(pill("Install v${l.name}") { installUpdate(l) })
        }
        box.addView(buttons)
        return box
    }

    // ================= behaviour =================

    private fun changed() {
        if (Engine.canWrite(this)) Engine.run(this)
        refresh()
    }

    private fun preview(pct: Int) {
        if (!Engine.setBrightness(this, pct)) {
            toast("Allow \"Display settings permission\" first")
            return
        }
        handler.removeCallbacks(revert)
        handler.postDelayed(revert, 5000)
        toast("Previewing for 5 seconds")
    }

    private fun refresh() {
        val ok = Engine.canWrite(this)
        daySub.text = "${cfg.dayPct}%"
        nightSub.text = "${cfg.nightPct}%"
        dayToSub.text = Engine.timeoutLabel(cfg.dayTimeoutMs)
        nightToSub.text = Engine.timeoutLabel(cfg.nightTimeoutMs)
        autoToggle.checked = cfg.autoSun
        autoSub.text = if (cfg.autoSun) "On · calculated offline" else "Off · fixed times"
        autoRows.visibility = if (cfg.autoSun) View.VISIBLE else View.GONE
        manualRows.visibility = if (cfg.autoSun) View.GONE else View.VISIBLE

        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val rise = Sun.minutes(today, cfg.lat, cfg.lon, true, zone)
        val set = Sun.minutes(today, cfg.lat, cfg.lon, false, zone)
        sunSub.text = if (rise != null && set != null) "${Engine.fmt(rise)}  /  ${Engine.fmt(set)}" else "-"
        val off = cfg.sunOffsetMin
        offsetSub.text = when {
            off == 0 -> "At sunset"
            off > 0 -> "$off min after sunset"
            else -> "${-off} min before sunset"
        }
        locSub.text = String.format("%.4f, %.4f", cfg.lat, cfg.lon)
        dayStartSub.text = Engine.fmt(cfg.dayStartMin)
        nightStartSub.text = Engine.fmt(cfg.nightStartMin)
        permSub.text = if (ok) "Allowed" else "Tap to allow (required)"
        val l = latest
        updateSub.text = if (l != null && l.code > Updater.currentCode(this))
            "v${l.name} available" else "v${Updater.currentName(this)}"
        if (::detailBox.isInitialized && detail == Detail.OVERVIEW) showDetail()
    }

    private fun checkUpdate(silent: Boolean) {
        if (busy) return
        busy = true
        updateStatus = "Checking…"
        if (detail == Detail.UPDATE) showDetail()
        Thread {
            var result: Updater.Release? = null
            var err: String? = null
            try {
                result = Updater.fetchLatest()
            } catch (e: Exception) {
                err = e.message ?: e.toString()
            }
            runOnUiThread {
                busy = false
                val r = result
                if (r != null) {
                    latest = r
                    updateStatus = if (r.code > Updater.currentCode(this))
                        "New version v${r.name} is available" else "You have the latest version"
                } else {
                    updateStatus = if (silent) "" else "Could not check: $err"
                }
                refresh()
                if (detail == Detail.UPDATE) showDetail()
            }
        }.start()
    }

    private fun installUpdate(r: Updater.Release) {
        if (busy) return
        if (!packageManager.canRequestPackageInstalls()) {
            toast("Allow this app to install updates, then tap Install again")
            startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
            )
            return
        }
        busy = true
        updateStatus = "Downloading…"
        showDetail()
        Thread {
            var err: String? = null
            try {
                Updater.install(this, r) { pct ->
                    runOnUiThread {
                        updateStatus = "Downloading… $pct%"
                        if (detail == Detail.UPDATE) showDetail()
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: e.toString()
            }
            runOnUiThread {
                busy = false
                updateStatus = if (err == null) "Confirm the install on screen" else "Update failed: $err"
                if (detail == Detail.UPDATE) showDetail()
            }
        }.start()
    }

    private fun editLocation() {
        val lat = edit(cfg.lat.toString())
        val lon = edit(cfg.lon.toString())
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(TextView(context).apply { text = "Latitude" })
            addView(lat)
            addView(TextView(context).apply { text = "Longitude" })
            addView(lon)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Location for sunrise / sunset")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val a = lat.text.toString().toDoubleOrNull()
                val b = lon.text.toString().toDoubleOrNull()
                if (a == null || b == null || a !in -66.0..66.0 || b !in -180.0..180.0) {
                    toast("Invalid location")
                } else {
                    cfg.lat = a; cfg.lon = b; changed()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickTime(current: Int, set: (Int) -> Unit) {
        TimePickerDialog(
            this, android.R.style.Theme_DeviceDefault_Dialog_Alert,
            { _, h, m -> set(h * 60 + m); changed() },
            current / 60, current % 60, true
        ).show()
    }

    // ================= view builders =================

    private fun title(t: String) = TextView(this).apply {
        text = t
        textSize = 20f
        setTextColor(IDrive.TITLE)
    }

    private fun sub() = TextView(this).apply {
        textSize = 16f
        setTextColor(IDrive.VALUE)
        setPadding(0, dp(2), 0, 0)
    }

    private fun chevron() = TextView(this).apply {
        text = "›"
        textSize = 30f
        setTextColor(IDrive.MUTED)
    }

    private fun highlight() = GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT,
        intArrayOf(IDrive.ACCENT, Color.parseColor("#B04A3C8A"), Color.parseColor("#403C7DFF"))
    )

    private fun rowBackground(): Drawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), highlight())
        addState(intArrayOf(android.R.attr.state_selected), highlight())
        addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
    }

    private fun row(t: String, subView: TextView, trailing: View?, key: Detail?, onClick: (() -> Unit)?): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(12), dp(20), dp(12))
            minimumHeight = dp(76)
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(title(t))
        texts.addView(subView)
        line.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (trailing != null) line.addView(trailing)
        if (onClick != null) {
            line.background = rowBackground()
            line.isClickable = true
            line.setOnClickListener { onClick() }
        }
        if (key != null) rowLines[key] = line
        wrap.addView(line)
        wrap.addView(View(this).apply {
            setBackgroundColor(IDrive.DIVIDER)
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
                leftMargin = dp(24); rightMargin = dp(24)
            }
        })
        return wrap
    }

    private fun slider(initial: Int): SeekBar {
        val track = GradientDrawable().apply { setColor(IDrive.TRACK); cornerRadius = dpf(3f) }
        val fill = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(IDrive.ACCENT_BLUE, IDrive.ACCENT)
        ).apply { cornerRadius = dpf(3f) }
        val layers = LayerDrawable(
            arrayOf(track, ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL))
        ).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
            for (i in 0..1) {
                setLayerHeight(i, dp(6))
                setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
            }
        }
        val knob = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setSize(dp(28), dp(28))
        }
        return SeekBar(this).apply {
            max = 100
            progress = initial
            progressDrawable = layers
            thumb = knob
            splitTrack = false
            setPadding(dp(14), 0, dp(14), 0)
        }
    }

    private fun roundButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 30f
        setTextColor(IDrive.TITLE)
        gravity = Gravity.CENTER
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(IDrive.ACCENT)
            })
            addState(intArrayOf(), GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setStroke(dp(2), IDrive.MUTED)
            })
        }
        setOnClickListener { onClick() }
    }

    private fun option(label: String, chosen: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 18f
        gravity = Gravity.CENTER
        setTextColor(if (chosen) Color.WHITE else IDrive.TITLE)
        val normal: Drawable = if (chosen) highlight().apply { cornerRadius = dpf(4f) }
        else GradientDrawable().apply {
            setColor(Color.parseColor("#661B2A4F"))
            setStroke(dp(1), IDrive.PANEL_EDGE)
            cornerRadius = dpf(4f)
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), highlight().apply { cornerRadius = dpf(4f) })
            addState(intArrayOf(), normal)
        }
        setOnClickListener { onClick() }
    }

    private fun stepper(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val minus = roundButton("−") {
            cfg.sunOffsetMin = (cfg.sunOffsetMin - 5).coerceIn(-120, 120)
            changed()
        }
        val plus = roundButton("+") {
            cfg.sunOffsetMin = (cfg.sunOffsetMin + 5).coerceIn(-120, 120)
            changed()
        }
        minus.textSize = 24f
        plus.textSize = 24f
        box.addView(minus, LinearLayout.LayoutParams(dp(48), dp(48)))
        box.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
        box.addView(plus, LinearLayout.LayoutParams(dp(48), dp(48)))
        return box
    }

    private fun pill(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 17f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(IDrive.TITLE)
        gravity = Gravity.CENTER
        setPadding(dp(28), dp(14), dp(28), dp(14))
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(IDrive.ACCENT_BLUE, IDrive.ACCENT)
            ).apply { cornerRadius = dpf(4f) })
            addState(intArrayOf(), GradientDrawable().apply {
                setColor(Color.parseColor("#661B2A4F"))
                setStroke(dp(1), IDrive.PANEL_EDGE)
                cornerRadius = dpf(4f)
            })
        }
        setOnClickListener { onClick() }
    }

    private fun edit(value: String) = EditText(this).apply {
        setText(value)
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or
            InputType.TYPE_NUMBER_FLAG_SIGNED
    }

    private fun backgroundDrawable(): Drawable {
        val base = GradientDrawable(
            GradientDrawable.Orientation.TL_BR, intArrayOf(IDrive.BG_TOP, IDrive.BG_BOTTOM)
        )
        val glow = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            colors = intArrayOf(IDrive.GLOW, Color.TRANSPARENT)
            gradientRadius = dpf(520f)
            setGradientCenter(0.78f, 1.05f)
        }
        return LayerDrawable(arrayOf(base, glow))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
