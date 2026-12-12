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
import java.time.format.DateTimeFormatter

class MainActivity : Activity() {

    private lateinit var cfg: Config
    private val handler = Handler(Looper.getMainLooper())

    // dynamic views
    private lateinit var autoToggle: IToggle
    private lateinit var autoSub: TextView
    private lateinit var daySub: TextView
    private lateinit var nightSub: TextView
    private lateinit var daySeek: SeekBar
    private lateinit var nightSeek: SeekBar
    private lateinit var sunSub: TextView
    private lateinit var offsetSub: TextView
    private lateinit var locSub: TextView
    private lateinit var dayStartSub: TextView
    private lateinit var nightStartSub: TextView
    private lateinit var permSub: TextView
    private lateinit var permRow: View
    private lateinit var autoRows: LinearLayout
    private lateinit var manualRows: LinearLayout
    private lateinit var modeIcon: ModeIcon
    private lateinit var modeTitle: TextView
    private lateinit var modeSub: TextView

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

        // left rail with back chevron
        val rail = FrameLayout(this)
        rail.addView(TextView(this).apply {
            text = "‹"
            textSize = 44f
            setTextColor(IDrive.CHEVRON)
            gravity = Gravity.CENTER
            setOnClickListener { finish() }
        }, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        content.addView(rail, LinearLayout.LayoutParams(dp(72), -1))

        content.addView(buildListPanel(), LinearLayout.LayoutParams(0, -1, 0.5f))
        content.addView(buildRightPanel(), LinearLayout.LayoutParams(0, -1, 0.5f))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (Engine.canWrite(this)) Engine.run(this)
        refresh()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacksAndMessages(null)
    }

    // ---------------- left list panel ----------------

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
            text = "SCREEN BRIGHTNESS"
            textSize = 15f
            letterSpacing = 0.06f
            setTextColor(IDrive.VALUE)
            setPadding(dp(24), dp(4), dp(24), dp(8))
        })

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // auto sun toggle
        autoToggle = IToggle(this)
        autoSub = sub()
        list.addView(row("เปลี่ยนตามพระอาทิตย์ขึ้น / ตก", autoSub, autoToggle) {
            cfg.autoSun = !cfg.autoSun
            changed()
        })

        // day brightness
        daySub = sub()
        daySeek = slider(cfg.dayPct) { cfg.dayPct = it }
        list.addView(sliderRow("ความสว่างกลางวัน", daySub, daySeek))

        // night brightness
        nightSub = sub()
        nightSeek = slider(cfg.nightPct) { cfg.nightPct = it }
        list.addView(sliderRow("ความสว่างกลางคืน", nightSub, nightSeek))

        // auto-mode rows
        autoRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sunSub = sub()
        autoRows.addView(row("พระอาทิตย์ขึ้น / ตก วันนี้", sunSub, null, null))
        offsetSub = sub()
        autoRows.addView(row("เปลี่ยนเป็นกลางคืน", offsetSub, stepper(), null))
        locSub = sub()
        autoRows.addView(row("ตำแหน่งที่ใช้คำนวณ", locSub, chevron()) { editLocation() })
        list.addView(autoRows)

        // manual-mode rows
        manualRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dayStartSub = sub()
        manualRows.addView(row("เริ่มกลางวัน", dayStartSub, chevron()) {
            pickTime(cfg.dayStartMin) { cfg.dayStartMin = it }
        })
        nightStartSub = sub()
        manualRows.addView(row("เริ่มกลางคืน", nightStartSub, chevron()) {
            pickTime(cfg.nightStartMin) { cfg.nightStartMin = it }
        })
        list.addView(manualRows)

        // permission
        permSub = sub()
        permRow = row("สิทธิ์ปรับความสว่างหน้าจอ", permSub, chevron()) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }
        list.addView(permRow)

        panel.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            addView(list)
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        return panel
    }

    // ---------------- right panel ----------------

    private fun buildRightPanel(): View {
        val right = FrameLayout(this)

        // top-right status: app name + clock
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

        // centre: big icon + mode text
        val centre = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        modeIcon = ModeIcon(this)
        centre.addView(modeIcon, LinearLayout.LayoutParams(dp(220), dp(220)))
        modeTitle = TextView(this).apply {
            textSize = 26f
            setTextColor(IDrive.TITLE)
            gravity = Gravity.CENTER
        }
        centre.addView(modeTitle)
        modeSub = TextView(this).apply {
            textSize = 16f
            setTextColor(IDrive.MUTED)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        centre.addView(modeSub)
        right.addView(centre, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        // bottom: preview buttons (iDrive climate-bar look)
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottom.addView(pill("ดูตัวอย่างกลางวัน") { preview(cfg.dayPct) })
        bottom.addView(View(this), LinearLayout.LayoutParams(dp(24), 1))
        bottom.addView(pill("ดูตัวอย่างกลางคืน") { preview(cfg.nightPct) })
        right.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        return right
    }

    // ---------------- behaviour ----------------

    private fun changed() {
        if (Engine.canWrite(this)) Engine.run(this)
        refresh()
    }

    private fun preview(pct: Int) {
        if (!Engine.setBrightness(this, pct)) {
            toast("ยังไม่ได้อนุญาต แตะ \"สิทธิ์ปรับความสว่างหน้าจอ\" ก่อน")
            return
        }
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ Engine.run(this) }, 5000)
        toast("แสดงตัวอย่าง 5 วินาที")
    }

    private fun refresh() {
        val ok = Engine.canWrite(this)
        autoToggle.checked = cfg.autoSun
        autoSub.text = if (cfg.autoSun) "เปิด · คำนวณในเครื่อง ไม่ต้องใช้เน็ต" else "ปิด · ใช้เวลาที่ตั้งเอง"
        daySub.text = "${cfg.dayPct}%"
        nightSub.text = "${cfg.nightPct}%"
        autoRows.visibility = if (cfg.autoSun) View.VISIBLE else View.GONE
        manualRows.visibility = if (cfg.autoSun) View.GONE else View.VISIBLE

        val today = LocalDate.now()
        val zone = java.time.ZoneId.systemDefault()
        val rise = Sun.minutes(today, cfg.lat, cfg.lon, true, zone)
        val set = Sun.minutes(today, cfg.lat, cfg.lon, false, zone)
        sunSub.text = if (rise != null && set != null) "${Engine.fmt(rise)}  /  ${Engine.fmt(set)}" else "-"
        val off = cfg.sunOffsetMin
        offsetSub.text = when {
            off == 0 -> "ตอนพระอาทิตย์ตก"
            off > 0 -> "หลังพระอาทิตย์ตก $off นาที"
            else -> "ก่อนพระอาทิตย์ตก ${-off} นาที"
        }
        locSub.text = String.format("%.4f, %.4f", cfg.lat, cfg.lon)
        dayStartSub.text = Engine.fmt(cfg.dayStartMin)
        nightStartSub.text = Engine.fmt(cfg.nightStartMin)
        permSub.text = if (ok) "อนุญาตแล้ว" else "แตะเพื่ออนุญาต (จำเป็น)"

        val night = Engine.isNight(this)
        modeIcon.night = night
        val next = Engine.nextSwitch(this).format(DateTimeFormatter.ofPattern("HH:mm"))
        modeTitle.text = if (night) "กลางคืน · ${cfg.nightPct}%" else "กลางวัน · ${cfg.dayPct}%"
        modeSub.text = if (ok) "เปลี่ยนเป็น${if (night) "กลางวัน" else "กลางคืน"} $next น."
        else "ยังไม่ได้รับสิทธิ์ปรับความสว่าง"
    }

    private fun editLocation() {
        val lat = edit(cfg.lat.toString())
        val lon = edit(cfg.lon.toString())
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(TextView(context).apply { text = "ละติจูด" })
            addView(lat)
            addView(TextView(context).apply { text = "ลองจิจูด" })
            addView(lon)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("ตำแหน่งที่ใช้คำนวณ")
            .setView(box)
            .setPositiveButton("บันทึก") { _, _ ->
                val a = lat.text.toString().toDoubleOrNull()
                val b = lon.text.toString().toDoubleOrNull()
                if (a == null || b == null || a !in -66.0..66.0 || b !in -180.0..180.0) {
                    toast("ตำแหน่งไม่ถูกต้อง")
                } else {
                    cfg.lat = a; cfg.lon = b; changed()
                }
            }
            .setNegativeButton("ยกเลิก", null)
            .show()
    }

    private fun pickTime(current: Int, set: (Int) -> Unit) {
        TimePickerDialog(
            this, android.R.style.Theme_DeviceDefault_Dialog_Alert,
            { _, h, m -> set(h * 60 + m); changed() },
            current / 60, current % 60, true
        ).show()
    }

    // ---------------- view builders ----------------

    private fun title(text: String) = TextView(this).apply {
        this.text = text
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

    private fun rowBackground(): Drawable {
        val pressed = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(IDrive.ACCENT, Color.parseColor("#B04A3C8A"), Color.parseColor("#403C7DFF"))
        )
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
    }

    private fun row(t: String, subView: TextView, trailing: View?, onClick: (() -> Unit)?): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(14), dp(20), dp(14))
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
        wrap.addView(line)
        wrap.addView(divider())
        return wrap
    }

    private fun sliderRow(t: String, subView: TextView, seek: SeekBar): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(14), dp(20), dp(6))
        }
        wrap.addView(title(t))
        wrap.addView(subView)
        wrap.addView(seek, LinearLayout.LayoutParams(-1, dp(44)))
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        outer.addView(wrap)
        outer.addView(divider())
        return outer
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(IDrive.DIVIDER)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
            leftMargin = dp(24); rightMargin = dp(24)
        }
    }

    private fun slider(initial: Int, store: (Int) -> Unit): SeekBar {
        val track = GradientDrawable().apply {
            setColor(IDrive.TRACK); cornerRadius = dpf(2f)
        }
        val fill = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(IDrive.ACCENT_BLUE, IDrive.ACCENT)
        ).apply { cornerRadius = dpf(2f) }
        val layers = LayerDrawable(
            arrayOf(track, ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL))
        ).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
            for (i in 0..1) {
                setLayerHeight(i, dp(4))
                setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
            }
        }
        val knob = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setSize(dp(20), dp(20))
        }
        return SeekBar(this).apply {
            max = 100
            this.progress = initial
            progressDrawable = layers
            this.thumb = knob
            splitTrack = false
            setPadding(dp(10), 0, dp(10), 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    store(p)
                    daySub.text = "${cfg.dayPct}%"
                    nightSub.text = "${cfg.nightPct}%"
                    // live preview while dragging
                    Engine.setBrightness(this@MainActivity, p)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {
                    handler.removeCallbacksAndMessages(null)
                    handler.postDelayed({ changed() }, 1500)
                }
            })
        }
    }

    private fun stepper(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun btn(label: String, delta: Int) = TextView(this).apply {
            text = label
            textSize = 24f
            setTextColor(IDrive.TITLE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), IDrive.MUTED)
            }
            setOnClickListener {
                cfg.sunOffsetMin = (cfg.sunOffsetMin + delta).coerceIn(-120, 120)
                changed()
            }
        }
        box.addView(btn("−", -5), LinearLayout.LayoutParams(dp(48), dp(48)))
        box.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
        box.addView(btn("+", 5), LinearLayout.LayoutParams(dp(48), dp(48)))
        return box
    }

    private fun pill(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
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
