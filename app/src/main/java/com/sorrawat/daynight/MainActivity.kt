package com.sorrawat.daynight

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : Activity() {

    private enum class Page { DAY, NIGHT, SETTINGS }

    private lateinit var cfg: Config
    private val handler = Handler(Looper.getMainLooper())
    private val revert = Runnable { if (Engine.canWrite(this)) Engine.run(this) }

    private var page = Page.DAY
    // blue label highlight: only on the row being adjusted, fades out shortly after
    private var activeKey: String? = null
    private val clearActive = Runnable {
        val v = activeKey?.let { labels[it] }
        activeKey = null
        val bg = v?.background as? GradientDrawable
        if (v == null || bg == null) { paintSelection(); return@Runnable }
        android.animation.ValueAnimator.ofInt(255, 0).apply {
            duration = 350
            addUpdateListener { bg.alpha = it.animatedValue as Int }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { paintSelection() }
            })
            start()
        }
    }
    private val rail = mutableMapOf<Page, Pair<LineIcon, TextView>>()
    private val railBoxes = mutableMapOf<Page, View>()

    // iDrive controller: rotate = move between rows (or adjust while editing), press = edit / open
    private class RowCtl(val adjust: ((Int) -> Unit)?, val press: (() -> Unit)?)
    private val ctls = LinkedHashMap<String, RowCtl>()
    /** per row: paint its value blue (being adjusted) or normal */
    private val activeSetters = HashMap<String, (Boolean) -> Unit>()
    private var knobKey: String? = null
    private var editing = false
    private val labels = mutableMapOf<String, View>()
    private lateinit var header: TextView
    private lateinit var range: TextView
    private lateinit var scroll: ScrollView

    // software update
    private var latest: Updater.Release? = null
    private var updateStatus = ""
    private var checkedThisSession = false
    private var busy = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        IDrive.init(this)
        cfg = Config(this)
        page = if (Engine.isNight(this)) Page.NIGHT else Page.DAY
        window.statusBarColor = IDrive.BG_BOTTOM
        window.navigationBarColor = IDrive.BG_BOTTOM

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(IDrive.BG_TOP, IDrive.BG_BOTTOM, IDrive.BG_BOTTOM)
            )
            setPadding(dp(8), dp(20), dp(28), dp(16))
        }

        // left: icon rail + clock
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        left.addView(View(this), LinearLayout.LayoutParams(1, dp(56)))
        left.addView(railItem(Page.DAY, LineIcon.Kind.SUN, "Day"))
        left.addView(railItem(Page.NIGHT, LineIcon.Kind.MOON, "Night"))
        left.addView(railItem(Page.SETTINGS, LineIcon.Kind.GEAR, "Settings"))
        root.addView(left, LinearLayout.LayoutParams(dp(146), -1))

        // right: header + rows
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, 0, 0)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, 0, dp(18))
        }
        header = text(18f, IDrive.SEMIBOLD, IDrive.MUTED).apply { letterSpacing = 0.08f }
        top.addView(header)
        range = text(19f, IDrive.MEDIUM, IDrive.SUB).apply { setPadding(dp(20), 0, 0, 0) }
        top.addView(range, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            typeface = IDrive.MEDIUM
            setTextColor(IDrive.TEXT)
            includeFontPadding = false
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(10) })
        top.addView(FrameLayout(this).apply {
            isClickable = true
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            addView(LineIcon(this@MainActivity, LineIcon.Kind.HOME),
                FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(64), dp(56)))
        right.addView(top)
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        right.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(right, LinearLayout.LayoutParams(0, -1, 1f))

        root.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS   // we draw our own focus
        setContentView(root)
    }

    // ================= iDrive controller =================

    /*
     * iDrive controller, 3 levels:
     *   1 rail (Day/Night/Settings)  move = switch page now · press/right = into rows · left = – · BACK = leave app
     *   2 rows of the page            move = next row (stays in page) · press/right = edit / open · left/BACK = rail
     *   3 editing a value             move = adjust · press/left/BACK = back to rows · right = –
     * "move" = rotate, push up/down, scroll wheel.
     */
    private fun railKey(p: Page = page) = "rail:${p.name}"

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        val move = when (code) {
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_NAVIGATE_NEXT -> 1
            KeyEvent.KEYCODE_TAB -> if (e.isShiftPressed) -1 else 1
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_NAVIGATE_PREVIOUS -> -1
            else -> 0
        }
        val press = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
            code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A
        val right = code == KeyEvent.KEYCODE_DPAD_RIGHT
        val left = code == KeyEvent.KEYCODE_DPAD_LEFT
        val back = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE
        val k = knobKey
        val onRail = k != null && k.startsWith("rail:")
        // BACK on the rail (or with no controller focus) leaves the app as usual
        if (back && (k == null || onRail)) return super.dispatchKeyEvent(e)
        if (move == 0 && !press && !right && !left && !back) return super.dispatchKeyEvent(e)
        if (e.action != KeyEvent.ACTION_DOWN) return true
        MonitorState.touch()
        when {
            move != 0 -> knobMove(move)
            press -> knobPress()
            right -> if (!editing) knobPress()
            left || back -> knobBack()
        }
        return true
    }

    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_SCROLL) {
            val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (v != 0f) { MonitorState.touch(); knobMove(if (v > 0) -1 else 1); return true }
        }
        return super.dispatchGenericMotionEvent(e)
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN && knobKey != null) {
            knobKey = null; editing = false; paintSelection()
        }
        return super.dispatchTouchEvent(e)
    }

    private fun knobMove(dir: Int) {
        val k = knobKey
        when {
            k == null -> knobKey = railKey()                       // first touch of the controller
            k.startsWith("rail:") -> {                             // level 1: switch page right away
                val pages = Page.values()
                val p = pages[(pages.indexOf(page) + dir).coerceIn(0, pages.size - 1)]
                knobKey = railKey(p)
                if (p != page) { show(p); return }
            }
            editing -> { ctls[k]?.adjust?.invoke(dir); paintSelection(); return }   // level 3
            else -> {                                              // level 2: rows of this page only
                val keys = ctls.keys.toList()
                if (keys.isEmpty()) return
                knobKey = keys[(keys.indexOf(k).coerceAtLeast(0) + dir).coerceIn(0, keys.size - 1)]
            }
        }
        paintSelection()
        scrollToKnob()
    }

    private fun knobPress() {
        val k = knobKey ?: run { knobKey = railKey(); paintSelection(); return }
        if (k.startsWith("rail:")) {                               // level 1 -> 2
            knobKey = ctls.keys.firstOrNull() ?: return
            paintSelection(); scrollToKnob(); return
        }
        val c = ctls[k] ?: return
        when {
            c.adjust != null -> { editing = !editing; paintSelection() }   // 2 <-> 3
            c.press != null -> c.press.invoke()
        }
    }

    private fun knobBack() {
        val k = knobKey ?: return
        if (editing) editing = false                               // 3 -> 2
        else if (!k.startsWith("rail:")) knobKey = railKey()       // 2 -> 1
        paintSelection()
    }

    private fun scrollToKnob() {
        val k = knobKey ?: return
        if (k.startsWith("rail:")) return
        labels[k]?.let { v -> (v.parent as? View)?.let { row -> scroll.smoothScrollTo(0, (row.top - dp(40)).coerceAtLeast(0)) } }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        MonitorState.touch()
    }

    override fun onResume() {
        super.onResume()
        MonitorService.start(this)
        if (Engine.canWrite(this)) Engine.run(this)
        show(page)
        if (!checkedThisSession) {
            checkedThisSession = true
            checkUpdate(silent = true)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacksAndMessages(null)
        if (Engine.canWrite(this)) Engine.run(this)
    }

    // ================= navigation =================

    private fun railItem(p: Page, kind: LineIcon.Kind, label: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(10), dp(12), dp(10), dp(12))
            isClickable = true
            setOnClickListener { show(p) }
        }
        val icon = LineIcon(this, kind)
        box.addView(icon, LinearLayout.LayoutParams(dp(56), dp(56)))
        val t = text(16f, IDrive.SEMIBOLD, IDrive.SUB).apply { text = label; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) }
        box.addView(t)
        rail[p] = icon to t
        railBoxes[p] = box
        return box.also {
            it.layoutParams = LinearLayout.LayoutParams(dp(130), -2).apply { bottomMargin = dp(14) }
        }
    }

    private fun show(p: Page) {
        page = p
        for ((key, v) in rail) {
            val c = if (key == p) IDrive.BLUE_LIGHT else IDrive.SUB
            v.first.color = c
            v.second.setTextColor(c)
        }
        rebuild()
    }

    private fun rebuild() {
        val keep = scroll.scrollY
        labels.clear()
        ctls.clear()
        activeSetters.clear()
        header.text = page.name
        val (ds, ns) = Engine.bounds(this, LocalDate.now())
        range.text = when (page) {
            Page.DAY -> "${Engine.fmt(ds)} – ${Engine.fmt(ns)}"
            Page.NIGHT -> "${Engine.fmt(ns)} – ${Engine.fmt(ds)}"
            Page.SETTINGS -> ""
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        when (page) {
            Page.DAY -> periodRows(list, day = true)
            Page.NIGHT -> periodRows(list, day = false)
            Page.SETTINGS -> settingsRows(list)
        }
        scroll.removeAllViews()
        scroll.addView(list)
        scroll.post { scroll.scrollTo(0, keep) }
        knobKey?.let { k -> if (!k.startsWith("rail:") && k !in ctls) { knobKey = null; editing = false } }
        paintSelection()
    }

    private fun select(key: String) {
        activeKey = key
        handler.removeCallbacks(clearActive)
        paintSelection()
        handler.postDelayed(clearActive, 1500)
    }

    private fun paintSelection() {
        for ((key, v) in labels) {
            val lit = key == knobKey || key == activeKey
            v.background = if (lit) GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(IDrive.BLUE, IDrive.BLUE, Color.TRANSPARENT)
            ) else null
        }
        for ((key, f) in activeSetters) f((key == knobKey && editing) || key == activeKey)
        for ((p, box) in railBoxes) {
            val current = p == page
            // same look for touch and controller: faint blue tile on the current page, no outline
            box.background = if (current) GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.argb(31, 74, 163, 255))
            } else null
        }
    }

    // ================= Day / Night =================

    private fun periodRows(list: LinearLayout, day: Boolean) {
        list.addView(levelRow("off", LineIcon.Kind.BULB_OFF, "Headlights off",
            get = { if (day) cfg.dayPct else cfg.nightPct },
            set = { if (day) cfg.dayPct = it else cfg.nightPct = it }))
        list.addView(levelRow("on", LineIcon.Kind.BULB, "Headlights on",
            get = { if (day) cfg.dayHlPct else cfg.nightHlPct },
            set = { if (day) cfg.dayHlPct = it else cfg.nightHlPct = it }))

        fun timeoutText(): String {
            val on = if (day) cfg.dayTimeoutOn else cfg.nightTimeoutOn
            val ms = if (day) cfg.dayTimeoutMs else cfg.nightTimeoutMs
            return if (!on) "OFF" else if (ms < 60_000) "${ms / 1000} s" else "${ms / 60_000} min"
        }
        fun stepTimeout(dir: Int) {
            var on = if (day) cfg.dayTimeoutOn else cfg.nightTimeoutOn
            var ms = if (day) cfg.dayTimeoutMs else cfg.nightTimeoutMs
            val first = Engine.TIMEOUT_STEPS.first()
            if (dir < 0) {
                if (on && ms <= first) on = false else if (on) ms = Engine.stepTimeout(ms, -1)
            } else {
                if (!on) { on = true; ms = first } else ms = Engine.stepTimeout(ms, 1)
            }
            if (day) { cfg.dayTimeoutOn = on; cfg.dayTimeoutMs = ms } else { cfg.nightTimeoutOn = on; cfg.nightTimeoutMs = ms }
            MonitorState.touch()
        }
        list.addView(stepperRow("timeout", LineIcon.Kind.SCREEN_OFF, "Screen off",
            label = ::timeoutText, step = ::stepTimeout, plusAtEdge = true))

    }

    private fun levelRow(key: String, icon: LineIcon.Kind, label: String, get: () -> Int, set: (Int) -> Unit): View {
        val value = text(23f, IDrive.SEMIBOLD, IDrive.TEXT).apply { text = "${get()}%" }
        val bar = SegmentBar(this).apply { this.value = get() }
        fun setLevel(v: Int) {
            val nv = v.coerceIn(0, 100)
            set(nv)
            bar.value = nv
            value.text = "$nv%"
            select(key)
            Engine.setBrightness(this, nv)
            handler.removeCallbacks(revert)
            handler.postDelayed(revert, 2000)
        }
        bar.onChange = { setLevel(it) }
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // tap = ±5 %; hold = snap to a full block, then ±10 % per step
        fun held(dir: Int): Int {
            val v = get()
            return if (v % 10 != 0) (if (dir > 0) (v / 10 + 1) * 10 else v / 10 * 10) else v + dir * 10
        }
        mid.addView(pmButton("−", { setLevel(held(-1)) }) { setLevel(get() - 5) })
        mid.addView(bar, LinearLayout.LayoutParams(0, dp(48), 1f))
        val plus = pmButton("+", { setLevel(held(1)) }) { setLevel(get() + 5) }
        val edge = FrameLayout(this).apply {
            addView(plus, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.END or Gravity.CENTER_VERTICAL))
        }
        // − and + get the same 56 dp box right next to the bar, so the bar sits exactly between them
        return row(key, icon, label, mid, edge, labelExtra = value, onClick = null, trailWidth = 56).also {
            ctls[key] = RowCtl({ d -> setLevel(get() + 5 * d) }, null)
            activeSetters[key] = { on -> bar.active = on }
        }
    }

    // ================= Settings =================

    private fun settingsRows(list: LinearLayout) {
        list.addView(row("sun", LineIcon.Kind.SUNSET, "Sunrise / sunset", options(
            listOf("OFF", "ON"), if (cfg.autoSun) 1 else 0, "sun"
        ) {
            cfg.autoSun = it == 1
            select("sun")
            changed()
        }, null, null))
        ctls["sun"] = RowCtl({ d ->
            val want = d > 0              // rotate right = ON, left = OFF
            if (cfg.autoSun != want) { cfg.autoSun = want; changed() }
        }, null)

        if (cfg.autoSun) {
            val loc = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            loc.addView(text(21f, IDrive.MEDIUM, IDrive.SUB).apply {
                text = cfg.province
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            run {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now()
                val rise = Sun.minutes(today, cfg.lat, cfg.lon, true, zone)
                val set = Sun.minutes(today, cfg.lat, cfg.lon, false, zone)
                for ((kind, m) in listOf(LineIcon.Kind.SUN to rise, LineIcon.Kind.MOON to set)) {
                    if (m == null) continue
                    loc.addView(LineIcon(this, kind).apply { color = IDrive.MUTED },
                        LinearLayout.LayoutParams(dp(20), dp(20)).apply { leftMargin = dp(18) })
                    loc.addView(text(21f, IDrive.REGULAR, IDrive.MUTED).apply {
                        text = Engine.fmt(m)
                        setPadding(dp(5), 0, 0, 0)
                    })
                }
            }
            list.addView(row("location", LineIcon.Kind.PIN, "Location", loc, chevron()) { pickProvince() })

            val nightAt = text(21f, IDrive.REGULAR, IDrive.MUTED)
            fun refreshNightAt() {
                val zone = ZoneId.systemDefault()
                val set = Sun.minutes(LocalDate.now(), cfg.lat, cfg.lon, false, zone)
                nightAt.text = if (set == null) "" else Engine.fmt(Math.floorMod(set + cfg.sunOffsetMin, 24 * 60))
                nightAt.visibility = if (cfg.sunOffsetMin == 0) View.GONE else View.VISIBLE
            }
            refreshNightAt()
            list.addView(stepperRow("delay", LineIcon.Kind.CLOCK, "Night delay",
                label = {
                    val o = cfg.sunOffsetMin
                    when {
                        o > 0 -> "+$o min"
                        o < 0 -> "−${-o} min"
                        else -> "OFF"
                    }
                },
                step = { dir ->
                    cfg.sunOffsetMin = (cfg.sunOffsetMin + dir * 5).coerceIn(-30, 30)
                    refreshNightAt()
                    if (Engine.canWrite(this)) Engine.run(this)
                },
                extra = nightAt, plusAtEdge = true))
        } else {
            list.addView(timeRow("dayStart", LineIcon.Kind.SUN, "Day starts",
                { cfg.dayStartMin }, { cfg.dayStartMin = it }))
            list.addView(timeRow("nightStart", LineIcon.Kind.MOON, "Night starts",
                { cfg.nightStartMin }, { cfg.nightStartMin = it }))
        }

        if (!IdleService.connected && (cfg.dayTimeoutOn || cfg.nightTimeoutOn)) {
            list.addView(row("touch", LineIcon.Kind.TOUCH, "Touch detection",
                text(21f, IDrive.MEDIUM, IDrive.SUB).apply { text = "Turn on" }, chevron()) {
                toast("Turn on \"${getString(R.string.acc_label)}\"")
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
        }

        // Touch screen ON/OFF — OFF puts a touch-eating layer over everything; the iDrive controller still works
        fun setTouch(on: Boolean) {
            if (!on && !TouchBlock.allowed(this)) {
                toast("Allow \"Display over other apps\" for Display Light, then switch Touch off again")
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                return
            }
            if (cfg.touchOff == !on) return
            cfg.touchOff = !on
            TouchBlock.apply(this)
            if (!on) toast("Touch off — use the iDrive controller. Comes back on at the next car start.")
            changed()
        }
        list.addView(row("touchscr", LineIcon.Kind.TOUCH, "Touch screen", options(
            listOf("OFF", "ON"), if (cfg.touchOff) 0 else 1, "touchscr"
        ) { setTouch(it == 1) }, null, null))
        ctls["touchscr"] = RowCtl({ d -> setTouch(d > 0) }, null)

        val l = latest
        val hasNew = l != null && l.code > Updater.currentCode(this)
        val cur = "v${Updater.currentName(this)}"
        val updText = when {
            busy -> updateStatus
            hasNew -> "v${l!!.name} available"
            updateStatus.isNotEmpty() -> updateStatus
            else -> cur
        }
        list.addView(row("update", LineIcon.Kind.DOWNLOAD, "Software update",
            text(21f, IDrive.MEDIUM, if (hasNew) IDrive.RED else IDrive.SUB).apply {
                text = updText
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, chevron()) {
            val r = latest
            if (r != null && r.code > Updater.currentCode(this)) installUpdate(r) else checkUpdate(silent = false)
        })

        // Permission only shows while it still has to be granted
        if (!Engine.canWrite(this)) {
            list.addView(row("permission", LineIcon.Kind.SHIELD, "Permission",
                text(21f, IDrive.MEDIUM, IDrive.RED).apply { text = "Allow (required)" }, chevron()) {
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
            })
        }

        list.addView(row("diag", LineIcon.Kind.EYE, "Diagnostics",
            text(21f, IDrive.MEDIUM, IDrive.SUB).apply { text = "Light sensor · KSW status" }, chevron()) {
            startActivity(Intent(this, DiagnosticsActivity::class.java))
        })
    }

    private fun timeRow(key: String, icon: LineIcon.Kind, label: String, get: () -> Int, set: (Int) -> Unit): View {
        lateinit var center: TextView
        val v = stepperRow(key, icon, label,
            label = { Engine.fmt(get()) },
            step = { dir ->
                val cur = get()
                val next = if (cur % 30 == 0) cur + dir * 30
                else if (dir > 0) (cur / 30 + 1) * 30 else (cur / 30) * 30
                set(Math.floorMod(next, 24 * 60))
                if (Engine.canWrite(this)) Engine.run(this)
            },
            onCenter = { tv -> center = tv }, plusAtEdge = true)
        center.setOnClickListener {
            select(key)
            TimePickerDialog(
                this, android.R.style.Theme_DeviceDefault_Dialog_Alert,
                { _, h, m -> set(h * 60 + m); changed() },
                get() / 60, get() % 60, true
            ).show()
        }
        return v
    }

    // ================= behaviour =================

    private fun changed() {
        if (Engine.canWrite(this)) Engine.run(this)
        rebuild()
    }

    private fun checkUpdate(silent: Boolean) {
        if (busy) return
        busy = true
        updateStatus = "Checking…"
        if (page == Page.SETTINGS) rebuild()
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
                if (page == Page.SETTINGS) rebuild()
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
        rebuild()
        Thread {
            var err: String? = null
            try {
                Updater.install(this, r) { pct ->
                    runOnUiThread {
                        updateStatus = "Downloading… $pct%"
                        if (page == Page.SETTINGS) rebuild()
                    }
                }
            } catch (e: Exception) {
                err = e.message ?: e.toString()
            }
            runOnUiThread {
                busy = false
                updateStatus = if (err == null) "Confirm the install on screen" else "Update failed: $err"
                if (page == Page.SETTINGS) rebuild()
            }
        }.start()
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

    // ================= view builders =================

    /** All UI text is 7 sp larger than the base sizes used below (big glyphs like › excluded). */
    private fun text(sp: Float, tf: android.graphics.Typeface, color: Int) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (sp < 28f) sp + 7f else sp)
        typeface = tf
        setTextColor(color)
        includeFontPadding = false
    }

    private fun chevron() = text(30f, IDrive.REGULAR, IDrive.MUTED).apply {
        text = "›"
        gravity = Gravity.END
    }

    /**
     * One list row: [icon + label (blue fade when selected)] [middle] [trailing].
     * Tapping the label selects the row and runs [onClick].
     */
    private fun row(key: String, icon: LineIcon.Kind, label: String, middle: View?, trailing: View?,
                    labelExtra: View? = null, trailWidth: Int = 88, onClick: (() -> Unit)? = null): View {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(82)
        }
        val lab = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            if (onClick != null) {
                isClickable = true
                setOnClickListener { select(key); onClick() }
            }
        }
        lab.addView(LineIcon(this, icon), LinearLayout.LayoutParams(dp(38), dp(38)))
        lab.addView(text(21f, IDrive.MEDIUM, IDrive.TEXT).apply {
            text = label
            maxLines = 1
            setPadding(dp(22), 0, 0, 0)
        })
        if (labelExtra != null) {
            // value sits in its own right-aligned column at the end of the label area,
            // so "off" / "on" and the % never run together and all % line up
            lab.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            lab.addView(labelExtra, LinearLayout.LayoutParams(dp(100), -2).apply { leftMargin = dp(16) })
            (labelExtra as? TextView)?.gravity = Gravity.END
        }
        labels[key] = lab
        ctls[key] = RowCtl(null, onClick)
        line.addView(lab, LinearLayout.LayoutParams(dp(470), -2))

        val midBox = FrameLayout(this).apply {
            if (onClick != null) {
                isClickable = true
                setOnClickListener { select(key); onClick() }
            }
        }
        if (middle != null) midBox.addView(middle, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
        line.addView(midBox, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(16) })

        val trail = FrameLayout(this).apply {
            if (onClick != null) {
                isClickable = true
                setOnClickListener { select(key); onClick() }
            }
        }
        if (trailing != null) trail.addView(trailing, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
        line.addView(trail, LinearLayout.LayoutParams(dp(trailWidth), -2).apply { if (trailWidth == 88) leftMargin = dp(8) })
        return line
    }

    /** Row with [−] value [+]; [label] gives the text, [step] changes the setting (dir = -1/+1). */
    private fun stepperRow(
        key: String, icon: LineIcon.Kind, title: String,
        label: () -> String, step: (Int) -> Unit,
        trailing: View? = null, onCenter: ((TextView) -> Unit)? = null,
        extra: View? = null, plusAtEdge: Boolean = false
    ): View {
        val center = text(21f, IDrive.MEDIUM, IDrive.TEXT).apply {
            text = label()
            gravity = Gravity.CENTER
        }
        onCenter?.invoke(center)
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        group.addView(center)
        if (extra != null) group.addView(extra, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(18) })
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        mid.addView(pmButton("−") { step(-1); center.text = label(); select(key) })
        mid.addView(group, LinearLayout.LayoutParams(0, -2, 1f))
        val plus = pmButton("+") { step(1); center.text = label(); select(key) }
        val v = if (plusAtEdge) {
            // + sits in the trailing column, lined up with the › of the other rows
            val edge = FrameLayout(this).apply { addView(plus, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.END or Gravity.CENTER_VERTICAL)) }
            row(key, icon, title, mid, edge, null)
        } else {
            mid.addView(plus)
            row(key, icon, title, mid, trailing, null)
        }
        ctls[key] = RowCtl({ d -> step(d); center.text = label() }, null)
        activeSetters[key] = { on -> center.setTextColor(if (on) IDrive.BLUE_LIGHT else IDrive.TEXT) }
        return v
    }

    /** Frameless − / + that repeats (and speeds up) while held. */
    private fun pmButton(sym: String, repeatAction: (() -> Unit)? = null, action: () -> Unit): TextView {
        val again = repeatAction ?: action
        val tv = text(38f, IDrive.SEMIBOLD, IDrive.TEXT).apply {
            text = sym
            gravity = Gravity.CENTER
        }
        var delay = 0L
        val repeat = object : Runnable {
            override fun run() {
                again()
                delay = (delay * 0.8).toLong().coerceAtLeast(60L)
                handler.postDelayed(this, delay)
            }
        }
        tv.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    v.alpha = 0.5f
                    action()
                    delay = 220L
                    handler.postDelayed(repeat, 450L)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.alpha = 1f
                    handler.removeCallbacks(repeat)
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            true
        }
        tv.layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        return tv
    }

    /** Text options spread across the row; the chosen one is red (iDrive drive-mode style). */
    private fun options(items: List<String>, chosen: Int, key: String, onPick: (Int) -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val views = items.mapIndexed { i, s ->
            text(21f, IDrive.REGULAR, IDrive.TRACK).apply {
                text = s
                letterSpacing = 0.06f
                gravity = Gravity.CENTER
                setPadding(0, dp(16), 0, dp(16))
                setOnClickListener { select(key); if (i != chosen) onPick(i) }
            }.also { box.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }
        // chosen = white bold, other = grey; blue while being adjusted
        activeSetters[key] = { on ->
            views.forEachIndexed { i, tv ->
                if (i == chosen) {
                    tv.typeface = IDrive.BOLD
                    tv.setTextColor(if (on) IDrive.BLUE_LIGHT else IDrive.TEXT)
                } else {
                    tv.typeface = IDrive.REGULAR
                    tv.setTextColor(IDrive.TRACK)
                }
            }
        }
        activeSetters[key]?.invoke(false)
        return box
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
