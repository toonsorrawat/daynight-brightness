package com.sorrawat.daynight

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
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
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : Activity() {

    private enum class Page { DAY, NIGHT, SETTINGS }

    private lateinit var cfg: Config
    private val handler = Handler(Looper.getMainLooper())
    private val revert = Runnable { changed() }

    private var page = Page.DAY
    private val menuLines = mutableMapOf<Page, View>()
    private val menuTitles = mutableMapOf<Page, TextView>()
    private lateinit var daySub: TextView
    private lateinit var nightSub: TextView
    private lateinit var settingsSub: TextView
    private lateinit var detailBox: FrameLayout

    // preview countdown
    private var previewLeft = 0
    private var previewBtn: TextView? = null
    private val previewTick = object : Runnable {
        override fun run() {
            previewLeft -= 1
            if (previewLeft <= 0) {
                previewBtn?.text = "◉  Preview 5 s"
                changed()
            } else {
                previewBtn?.text = "◷  Previewing $previewLeft…"
                handler.postDelayed(this, 1000)
            }
        }
    }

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
        page = if (Engine.isNight(this)) Page.NIGHT else Page.DAY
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
        content.addView(rail, LinearLayout.LayoutParams(dp(64), -1))

        content.addView(buildMenu(), LinearLayout.LayoutParams(0, -1, 0.32f))
        detailBox = FrameLayout(this).apply { setPadding(dp(32), 0, 0, 0) }
        content.addView(detailBox, LinearLayout.LayoutParams(0, -1, 0.68f))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (Engine.canWrite(this)) Engine.run(this)
        select(page)
        if (!checkedThisSession) {
            checkedThisSession = true
            checkUpdate(silent = true)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacksAndMessages(null)
        previewLeft = 0
        if (Engine.canWrite(this)) Engine.run(this)
    }

    // ================= left menu =================

    private fun buildMenu(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(IDrive.PANEL)
                cornerRadius = dpf(4f)
                setStroke(dp(1), IDrive.PANEL_EDGE)
            }
            setPadding(0, dp(12), 0, dp(12))
        }
        panel.addView(TextView(this).apply {
            text = "DISPLAY"
            textSize = 14f
            typeface = IDrive.MEDIUM
            letterSpacing = 0.06f
            setTextColor(IDrive.VALUE)
            setPadding(dp(24), dp(4), dp(24), dp(8))
        })
        daySub = sub()
        panel.addView(menuRow("Day", daySub, Page.DAY))
        nightSub = sub()
        panel.addView(menuRow("Night", nightSub, Page.NIGHT))
        settingsSub = sub()
        panel.addView(menuRow("Settings", settingsSub, Page.SETTINGS))

        panel.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        panel.addView(TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            textSize = 36f
            typeface = IDrive.LIGHT
            setTextColor(IDrive.TITLE)
            setPadding(dp(24), 0, dp(24), 0)
        })
        panel.addView(TextView(this).apply {
            text = "DayNight v${Updater.currentName(this@MainActivity)}"
            textSize = 13f
            setTextColor(IDrive.MUTED)
            setPadding(dp(24), dp(2), dp(24), 0)
        })
        return panel
    }

    private fun menuRow(t: String, subView: TextView, p: Page): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(12), dp(16), dp(12))
            minimumHeight = dp(80)
            background = rowBackground()
            isClickable = true
            setOnClickListener { select(p) }
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val titleView = title(t)
        menuTitles[p] = titleView
        texts.addView(titleView)
        texts.addView(subView)
        line.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(chevron())
        menuLines[p] = line
        wrap.addView(line)
        wrap.addView(divider())
        return wrap
    }

    private fun select(p: Page) {
        page = p
        for ((key, v) in menuLines) v.isSelected = key == p
        for ((key, tv) in menuTitles) tv.typeface = if (key == p) IDrive.MEDIUM else IDrive.REGULAR
        refreshMenu()
        showPage()
    }

    private fun refreshMenu() {
        daySub.text = "${cfg.dayPct}% · ${timeoutShort(cfg.dayTimeoutOn, cfg.dayTimeoutMs)}"
        nightSub.text = "${cfg.nightPct}% · ${timeoutShort(cfg.nightTimeoutOn, cfg.nightTimeoutMs)}"
        val l = latest
        settingsSub.text = when {
            !Engine.canWrite(this) -> "Permission needed"
            l != null && l.code > Updater.currentCode(this) -> "Update available"
            cfg.autoSun -> "Follow sun"
            else -> "Fixed times"
        }
    }

    private fun timeoutShort(on: Boolean, ms: Int) = if (on) Engine.timeoutLabel(ms) else "Screen on"

    private fun showPage() {
        val keepScroll = (detailBox.getChildAt(0) as? ScrollView)?.scrollY ?: 0
        detailBox.removeAllViews()
        previewBtn = null
        val v = when (page) {
            Page.DAY -> periodPage(day = true)
            Page.NIGHT -> periodPage(day = false)
            Page.SETTINGS -> settingsPage()
        }
        val scroll = ScrollView(this).apply { addView(v) }
        detailBox.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        scroll.post { scroll.scrollTo(0, keepScroll) }
    }

    // ================= Day / Night page =================

    private fun periodPage(day: Boolean): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // header: label + preview button
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(ModeIcon(this).apply { night = !day }, LinearLayout.LayoutParams(dp(56), dp(56)))
        head.addView(TextView(this).apply {
            text = if (day) "Day brightness" else "Night brightness"
            textSize = 22f
            typeface = IDrive.MEDIUM
            setTextColor(IDrive.TITLE)
            setPadding(dp(12), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val pv = pill(if (previewLeft > 0) "◷  Previewing $previewLeft…" else "◉  Preview 5 s") {
            startPreview(if (day) cfg.dayPct else cfg.nightPct)
        }
        previewBtn = pv
        head.addView(pv)
        box.addView(head)

        val value = TextView(this).apply {
            text = "${if (day) cfg.dayPct else cfg.nightPct}%"
            textSize = 64f
            typeface = IDrive.LIGHT
            setTextColor(IDrive.TITLE)
            gravity = Gravity.CENTER
        }
        box.addView(value, LinearLayout.LayoutParams(-1, -2))

        val seek = slider(if (day) cfg.dayPct else cfg.nightPct)
        fun applyLevel(p: Int) {
            val v = p.coerceIn(0, 100)
            if (day) cfg.dayPct = v else cfg.nightPct = v
            value.text = "$v%"
            refreshMenu()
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
            setPadding(0, dp(4), 0, dp(16))
        }
        line.addView(roundButton("−", 64) {
            seek.progress = (seek.progress - 5).coerceIn(0, 100); applyLevel(seek.progress)
        }, LinearLayout.LayoutParams(dp(64), dp(64)))
        line.addView(seek, LinearLayout.LayoutParams(0, dp(56), 1f).apply {
            leftMargin = dp(12); rightMargin = dp(12)
        })
        line.addView(roundButton("+", 64) {
            seek.progress = (seek.progress + 5).coerceIn(0, 100); applyLevel(seek.progress)
        }, LinearLayout.LayoutParams(dp(64), dp(64)))
        box.addView(line, LinearLayout.LayoutParams(-1, -2))
        box.addView(divider(0))

        // screen timeout
        val on = if (day) cfg.dayTimeoutOn else cfg.nightTimeoutOn
        val toggle = IToggle(this).apply { checked = on }
        box.addView(row("Screen timeout", if (on) "Turns the screen off when not touched" else "Off · screen stays on", toggle) {
            if (day) cfg.dayTimeoutOn = !cfg.dayTimeoutOn else cfg.nightTimeoutOn = !cfg.nightTimeoutOn
            changed()
        })
        if (on) {
            val ms = if (day) cfg.dayTimeoutMs else cfg.nightTimeoutMs
            box.addView(row("Turn screen off after", Engine.timeoutLabel(ms), stepper(
                minus = {
                    if (day) cfg.dayTimeoutMs = Engine.stepTimeout(cfg.dayTimeoutMs, -1)
                    else cfg.nightTimeoutMs = Engine.stepTimeout(cfg.nightTimeoutMs, -1)
                    changed()
                },
                plus = {
                    if (day) cfg.dayTimeoutMs = Engine.stepTimeout(cfg.dayTimeoutMs, 1)
                    else cfg.nightTimeoutMs = Engine.stepTimeout(cfg.nightTimeoutMs, 1)
                    changed()
                }
            ), null))
            if (IdleService.instance == null) {
                box.addView(row("Screen-off helper", "Off · tap to turn on in Accessibility", chevron()) {
                    openAccessibility()
                })
            } else if (cfg.screenOffKey.isEmpty()) {
                box.addView(row("Screen-off button", "Not set · tap to find", chevron()) { findButton() })
            }
        }
        return box
    }

    // ================= Settings page =================

    private fun settingsPage(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TextView(this).apply {
            text = "Settings"
            textSize = 22f
            typeface = IDrive.MEDIUM
            setTextColor(IDrive.TITLE)
            setPadding(0, dp(8), 0, dp(8))
        })

        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val rise = Sun.minutes(today, cfg.lat, cfg.lon, true, zone)
        val set = Sun.minutes(today, cfg.lat, cfg.lon, false, zone)
        val sunText = if (rise != null && set != null) "${Engine.fmt(rise)} / ${Engine.fmt(set)} today" else "On"

        box.addView(row(
            "Follow sunrise / sunset",
            if (cfg.autoSun) sunText else "Off · fixed times",
            IToggle(this).apply { checked = cfg.autoSun }
        ) {
            cfg.autoSun = !cfg.autoSun
            changed()
        })

        if (cfg.autoSun) {
            val off = cfg.sunOffsetMin
            val offText = when {
                off == 0 -> "At sunset"
                off > 0 -> "$off min after sunset"
                else -> "${-off} min before sunset"
            }
            box.addView(row("Switch-to-night delay", offText, stepper(
                minus = { cfg.sunOffsetMin = (cfg.sunOffsetMin - 5).coerceIn(-120, 120); changed() },
                plus = { cfg.sunOffsetMin = (cfg.sunOffsetMin + 5).coerceIn(-120, 120); changed() }
            ), null))
            box.addView(row("Location", cfg.province, chevron()) { pickProvince() })
        } else {
            box.addView(row("Day starts", Engine.fmt(cfg.dayStartMin), chevron()) {
                pickTime(cfg.dayStartMin) { cfg.dayStartMin = it }
            })
            box.addView(row("Night starts", Engine.fmt(cfg.nightStartMin), chevron()) {
                pickTime(cfg.nightStartMin) { cfg.nightStartMin = it }
            })
        }

        val ok = Engine.canWrite(this)
        box.addView(row("Permission", if (ok) "Allowed" else "Tap to allow (required)", chevron()) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        })

        box.addView(row(
            "Screen-off helper",
            if (IdleService.instance != null) "On" else "Off · tap to turn on in Accessibility",
            chevron()
        ) { openAccessibility() })
        box.addView(row(
            "Screen-off button",
            cfg.screenOffLabel.ifEmpty { "Not set · tap to find" },
            chevron()
        ) { findButton() })

        val l = latest
        val hasNew = l != null && l.code > Updater.currentCode(this)
        val updText = when {
            busy || updateStatus.isNotEmpty() && !hasNew -> updateStatus.ifEmpty { "v${Updater.currentName(this)}" }
            hasNew -> "v${l!!.name} available · tap to install"
            else -> "v${Updater.currentName(this)} · tap to check"
        }
        box.addView(row("Software update", updText, chevron()) {
            val r = latest
            if (r != null && r.code > Updater.currentCode(this)) installUpdate(r) else checkUpdate(silent = false)
        })
        return box
    }

    // ================= behaviour =================

    private fun changed() {
        if (Engine.canWrite(this)) Engine.run(this)
        refreshMenu()
        showPage()
    }

    private fun startPreview(pct: Int) {
        if (!Engine.setBrightness(this, pct)) {
            toast("Allow Permission in Settings first")
            return
        }
        handler.removeCallbacks(revert)
        handler.removeCallbacks(previewTick)
        previewLeft = 5
        previewBtn?.text = "◷  Previewing 5…"
        handler.postDelayed(previewTick, 1000)
    }

    private fun checkUpdate(silent: Boolean) {
        if (busy) return
        busy = true
        updateStatus = "Checking…"
        if (page == Page.SETTINGS) showPage()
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
                    updateStatus = if (r.code > Updater.currentCode(this)) "" else
                        "v${Updater.currentName(this)} · up to date"
                } else {
                    updateStatus = if (silent) "" else "Could not check: $err"
                }
                refreshMenu()
                if (page == Page.SETTINGS) showPage()
            }
        }.start()
    }

    private fun installUpdate(r: Updater.Release) {
        if (busy) return
        if (!packageManager.canRequestPackageInstalls()) {
            toast("Allow this app to install updates, then tap again")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        busy = true
        updateStatus = "Downloading…"
        showPage()
        Thread {
            var err: String? = null
            try {
                Updater.install(this, r) { pct ->
                    runOnUiThread {
                        updateStatus = "Downloading… $pct%"
                        if (page == Page.SETTINGS) showPage()
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: e.toString()
            }
            runOnUiThread {
                busy = false
                updateStatus = if (err == null) "Confirm the install on screen" else "Update failed: $err"
                if (page == Page.SETTINGS) showPage()
            }
        }.start()
    }

    private fun openAccessibility() {
        toast("Turn on \"DayNight screen-off helper\"")
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun findButton() {
        val svc = IdleService.instance
        if (svc == null) {
            openAccessibility()
            return
        }
        val found = svc.findCandidates()
        if (found.isEmpty()) {
            toast("No buttons found at the top of the screen")
            return
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Which one is the screen-off [x] button?")
            .setItems(found.map { it.label }.toTypedArray()) { _, which ->
                val c = found[which]
                cfg.screenOffKey = c.key
                cfg.screenOffLabel = c.label.substringBefore("  (")
                cfg.screenOffX = c.x
                cfg.screenOffY = c.y
                changed()
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Test it now?")
                    .setMessage("The screen should turn off. Touch the screen to wake it. If something else happens, tap Screen-off button again and pick another one.")
                    .setPositiveButton("Test") { _, _ ->
                        handler.postDelayed({ svc.pressScreenOff() }, 800)
                    }
                    .setNegativeButton("Later", null)
                    .show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickProvince() {
        val list = Provinces.ALL
        val names = list.map { it.name }.toTypedArray()
        val current = list.indexOfFirst { it.name == cfg.province }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Location")
            .setSingleChoiceItems(names, current) { dialog, which ->
                val p = list[which]
                cfg.province = p.name
                cfg.lat = p.lat
                cfg.lon = p.lon
                dialog.dismiss()
                changed()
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
        typeface = IDrive.REGULAR
        setTextColor(IDrive.TITLE)
    }

    private fun sub() = TextView(this).apply {
        textSize = 15f
        typeface = IDrive.REGULAR
        setTextColor(IDrive.VALUE)
        setPadding(0, dp(2), 0, 0)
    }

    private fun chevron() = TextView(this).apply {
        text = "›"
        textSize = 30f
        setTextColor(IDrive.MUTED)
    }

    private fun divider(inset: Int = 24) = View(this).apply {
        setBackgroundColor(IDrive.DIVIDER)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
            leftMargin = dp(inset); rightMargin = dp(inset)
        }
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

    /** A right-panel row: title, orange value, optional trailing control. */
    private fun row(t: String, value: String, trailing: View?, onClick: (() -> Unit)?): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            minimumHeight = dp(76)
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(title(t))
        texts.addView(sub().apply { text = value })
        line.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (trailing != null) line.addView(trailing)
        if (onClick != null) {
            line.background = rowBackground()
            line.isClickable = true
            line.setOnClickListener { onClick() }
        }
        wrap.addView(line)
        wrap.addView(divider(0))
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

    private fun roundButton(label: String, sizeDp: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = if (sizeDp >= 60) 32f else 26f
        typeface = IDrive.LIGHT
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

    private fun stepper(minus: () -> Unit, plus: () -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        box.addView(roundButton("−", 52, minus), LinearLayout.LayoutParams(dp(52), dp(52)))
        box.addView(View(this), LinearLayout.LayoutParams(dp(14), 1))
        box.addView(roundButton("+", 52, plus), LinearLayout.LayoutParams(dp(52), dp(52)))
        return box
    }

    private fun pill(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        typeface = IDrive.MEDIUM
        letterSpacing = 0.02f
        setTextColor(IDrive.TITLE)
        gravity = Gravity.CENTER
        setPadding(dp(20), dp(12), dp(20), dp(12))
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(IDrive.ACCENT_BLUE, IDrive.ACCENT)
            ).apply { cornerRadius = dpf(4f) })
            addState(intArrayOf(), GradientDrawable().apply {
                setColor(Color.parseColor("#661B2A4F"))
                setStroke(dp(1), IDrive.CHEVRON)
                cornerRadius = dpf(4f)
            })
        }
        setOnClickListener { onClick() }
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
