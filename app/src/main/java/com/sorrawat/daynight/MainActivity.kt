package com.sorrawat.daynight

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : Activity() {

    private lateinit var cfg: Config
    private lateinit var status: TextView
    private lateinit var permBtn: Button
    private lateinit var dayLabel: TextView
    private lateinit var nightLabel: TextView
    private lateinit var daySeek: SeekBar
    private lateinit var nightSeek: SeekBar
    private lateinit var autoSw: Switch
    private lateinit var latEt: EditText
    private lateinit var lonEt: EditText
    private lateinit var offsetEt: EditText
    private lateinit var dayStartEt: EditText
    private lateinit var nightStartEt: EditText
    private lateinit var autoBox: LinearLayout
    private lateinit var manualBox: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = Config(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "DayNight Brightness"
            textSize = 24f
        })

        status = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(status)

        permBtn = Button(this).apply {
            text = "1) อนุญาตให้แอปปรับความสว่างหน้าจอ"
            setOnClickListener {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
        }
        root.addView(permBtn)

        // Brightness sliders
        dayLabel = label()
        daySeek = seek(cfg.dayPct) { dayLabel.text = "ความสว่างกลางวัน: $it%" }
        dayLabel.text = "ความสว่างกลางวัน: ${cfg.dayPct}%"
        root.addView(dayLabel)
        root.addView(daySeek)

        nightLabel = label()
        nightSeek = seek(cfg.nightPct) { nightLabel.text = "ความสว่างกลางคืน: $it%" }
        nightLabel.text = "ความสว่างกลางคืน: ${cfg.nightPct}%"
        root.addView(nightLabel)
        root.addView(nightSeek)

        root.addView(row(
            Button(this).apply {
                text = "ลองดูค่ากลางวัน"
                setOnClickListener { preview(daySeek.progress) }
            },
            Button(this).apply {
                text = "ลองดูค่ากลางคืน"
                setOnClickListener { preview(nightSeek.progress) }
            }
        ))

        // Day/night switching mode
        autoSw = Switch(this).apply {
            text = "เปลี่ยนตามเวลาพระอาทิตย์ขึ้น/ตก (คำนวณในเครื่อง ไม่ต้องใช้เน็ต)"
            textSize = 16f
            isChecked = cfg.autoSun
            setPadding(0, dp(16), 0, dp(8))
            setOnCheckedChangeListener { _, on -> updateModeVisibility(on) }
        }
        root.addView(autoSw)

        latEt = field(cfg.lat.toString(), decimal = true)
        lonEt = field(cfg.lon.toString(), decimal = true)
        offsetEt = field(cfg.sunOffsetMin.toString(), signed = true)
        autoBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        autoBox.addView(row(label("ละติจูด"), latEt, label("ลองจิจูด"), lonEt))
        autoBox.addView(row(label("เปลี่ยนเป็นกลางคืนหลังพระอาทิตย์ตก (นาที, ติดลบ = ก่อนตก)"), offsetEt))
        root.addView(autoBox)

        dayStartEt = field(Engine.fmt(cfg.dayStartMin))
        nightStartEt = field(Engine.fmt(cfg.nightStartMin))
        manualBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        manualBox.addView(row(label("เริ่มกลางวัน (HH:mm)"), dayStartEt, label("เริ่มกลางคืน (HH:mm)"), nightStartEt))
        root.addView(manualBox)
        updateModeVisibility(cfg.autoSun)

        root.addView(Button(this).apply {
            text = "2) บันทึกและใช้งานทันที"
            textSize = 18f
            setOnClickListener { save() }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun updateModeVisibility(auto: Boolean) {
        autoBox.visibility = if (auto) View.VISIBLE else View.GONE
        manualBox.visibility = if (auto) View.GONE else View.VISIBLE
    }

    private fun save() {
        cfg.dayPct = daySeek.progress
        cfg.nightPct = nightSeek.progress
        cfg.autoSun = autoSw.isChecked
        if (autoSw.isChecked) {
            val lat = latEt.text.toString().toDoubleOrNull()
            val lon = lonEt.text.toString().toDoubleOrNull()
            if (lat == null || lon == null || lat !in -66.0..66.0 || lon !in -180.0..180.0) {
                toast("ละติจูด/ลองจิจูดไม่ถูกต้อง")
                return
            }
            cfg.lat = lat
            cfg.lon = lon
            cfg.sunOffsetMin = offsetEt.text.toString().toIntOrNull()?.coerceIn(-180, 180) ?: 0
        } else {
            val ds = Engine.parse(dayStartEt.text.toString())
            val ns = Engine.parse(nightStartEt.text.toString())
            if (ds == null || ns == null || ds == ns) {
                toast("เวลาไม่ถูกต้อง ใช้รูปแบบ HH:mm เช่น 06:00")
                return
            }
            cfg.dayStartMin = ds
            cfg.nightStartMin = ns
        }
        if (!Engine.canWrite(this)) {
            toast("ยังไม่ได้อนุญาต กดปุ่มข้อ 1 ก่อน")
            refreshStatus()
            return
        }
        Engine.run(this)
        toast("บันทึกแล้ว")
        refreshStatus()
    }

    private fun preview(pct: Int) {
        if (!Engine.setBrightness(this, pct)) toast("ยังไม่ได้อนุญาต กดปุ่มข้อ 1 ก่อน")
    }

    private fun refreshStatus() {
        val ok = Engine.canWrite(this)
        permBtn.visibility = if (ok) View.GONE else View.VISIBLE
        val (ds, ns) = Engine.bounds(this, LocalDate.now())
        val next = Engine.nextSwitch(this).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))
        val night = Engine.isNight(this)
        status.text = buildString {
            append(if (ok) "✅ ได้รับสิทธิ์ปรับความสว่างแล้ว\n" else "⚠️ ยังไม่ได้รับสิทธิ์ปรับความสว่าง\n")
            append("วันนี้: กลางวันเริ่ม ${Engine.fmt(ds)} · กลางคืนเริ่ม ${Engine.fmt(ns)}\n")
            append("ตอนนี้: ${if (night) "กลางคืน" else "กลางวัน"} · เปลี่ยนครั้งถัดไป $next")
        }
    }

    // --- small UI helpers ---

    private fun label(text: String = ""): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setPadding(0, dp(8), dp(12), 0)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun seek(initial: Int, onChange: (Int) -> Unit): SeekBar = SeekBar(this).apply {
        max = 100
        progress = initial
        setPadding(dp(8), dp(12), dp(8), dp(12))
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = onChange(p)
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }

    private fun field(value: String, decimal: Boolean = false, signed: Boolean = false): EditText =
        EditText(this).apply {
            setText(value)
            textSize = 16f
            minWidth = dp(120)
            inputType = when {
                decimal -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
                signed -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
                else -> InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME
            }
        }

    private fun row(vararg views: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEach { addView(it) }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
