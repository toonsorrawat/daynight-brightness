package com.sorrawat.daynight

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/** Saved settings. */
class Config(ctx: Context) {
    /** Brightness is set in 5 % steps; older saved values snap to the nearest step. */
    private fun r10(v: Int) = ((v.coerceIn(0, 100) + 2) / 5 * 5).coerceAtMost(100)

    private val p: SharedPreferences =
        ctx.getSharedPreferences("config", Context.MODE_PRIVATE)

    init {
        // v2 scale: % now means the KSW backlight %, not linear 0-255.
        // Convert saved values once so the screen looks about the same as before.
        if (!p.getBoolean("scaleV2", false)) {
            val e = p.edit()
            for (k in listOf("dayPct", "nightPct", "dayHlPct", "nightHlPct")) {
                if (p.contains(k)) {
                    val old = p.getInt(k, 0).coerceIn(0, 100)
                    val ksw = KswScale.kswPercent(((old * 255 + 50) / 100).coerceIn(1, 255))
                    e.putInt(k, KswScale.appStepFor(ksw))
                }
            }
            e.putBoolean("scaleV2", true).apply()
        }
    }

    var dayPct: Int
        get() = r10(p.getInt("dayPct", 80))
        set(v) = p.edit().putInt("dayPct", v).apply()
    var nightPct: Int
        get() = r10(p.getInt("nightPct", 10))
        set(v) = p.edit().putInt("nightPct", v).apply()
    var autoSun: Boolean
        get() = p.getBoolean("autoSun", true)
        set(v) = p.edit().putBoolean("autoSun", v).apply()
    /** Default: Bangkok. */
    var lat: Double
        get() = p.getFloat("lat", 13.7563f).toDouble()
        set(v) = p.edit().putFloat("lat", v.toFloat()).apply()
    var lon: Double
        get() = p.getFloat("lon", 100.5018f).toDouble()
        set(v) = p.edit().putFloat("lon", v.toFloat()).apply()
    /** Saved KSW screen-off button (id:/desc:/xy: key) and its label. */
    var screenOffKey: String
        get() = p.getString("soKey", "") ?: ""
        set(v) = p.edit().putString("soKey", v).apply()
    var screenOffLabel: String
        get() = p.getString("soLabel", "") ?: ""
        set(v) = p.edit().putString("soLabel", v).apply()
    var screenOffX: Int
        get() = p.getInt("soX", -1)
        set(v) = p.edit().putInt("soX", v).apply()
    var screenOffY: Int
        get() = p.getInt("soY", -1)
        set(v) = p.edit().putInt("soY", v).apply()
    var province: String
        get() = p.getString("province", "Bangkok") ?: "Bangkok"
        set(v) = p.edit().putString("province", v).apply()
    /** Minutes after sunset to switch to night (negative = before sunset). */
    var sunOffsetMin: Int
        get() = (p.getInt("sunOffset", 0) / 5 * 5).coerceIn(-30, 30)
        set(v) = p.edit().putInt("sunOffset", v).apply()
    /** Manual mode: minutes since midnight. */
    var dayStartMin: Int
        get() = p.getInt("dayStart", 6 * 60)
        set(v) = p.edit().putInt("dayStart", v).apply()
    var nightStartMin: Int
        get() = p.getInt("nightStart", 18 * 60 + 30)
        set(v) = p.edit().putInt("nightStart", v).apply()
    /** Screen-off timeout in ms (Int.MAX_VALUE = never). */
    /** Touch screen switched off (overlay); reset to false at every car start. */
    var touchOff: Boolean
        get() = p.getBoolean("touchOff", false)
        set(v) = p.edit().putBoolean("touchOff", v).apply()

    var dayTimeoutMs: Int
        get() = Engine.snapTimeout(p.getInt("dayTimeoutV2", 5 * 60_000))
        set(v) = p.edit().putInt("dayTimeoutV2", v).apply()
    var nightTimeoutMs: Int
        get() = Engine.snapTimeout(p.getInt("nightTimeoutV2", 5 * 60_000))
        set(v) = p.edit().putInt("nightTimeoutV2", v).apply()
    /** Brightness while the headlights are on. */
    var dayHlPct: Int
        get() = r10(p.getInt("dayHlPct", 60))
        set(v) = p.edit().putInt("dayHlPct", v).apply()
    var nightHlPct: Int
        get() = r10(p.getInt("nightHlPct", 0))
        set(v) = p.edit().putInt("nightHlPct", v).apply()
    var dayTimeoutOn: Boolean
        get() = p.getBoolean("dayTimeoutOn", false)
        set(v) = p.edit().putBoolean("dayTimeoutOn", v).apply()
    var nightTimeoutOn: Boolean
        get() = p.getBoolean("nightTimeoutOn", false)
        set(v) = p.edit().putBoolean("nightTimeoutOn", v).apply()
}

object Sun {
    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
    private fun norm(v: Double, m: Double): Double {
        var x = v % m
        if (x < 0) x += m
        return x
    }

    /**
     * NOAA sunrise/sunset algorithm. Returns minutes since local midnight,
     * or null when the sun never rises/sets that day.
     */
    fun minutes(date: LocalDate, lat: Double, lon: Double, rising: Boolean, zone: ZoneId): Int? {
        val n = date.dayOfYear
        val lngHour = lon / 15.0
        val t = n + ((if (rising) 6.0 else 18.0) - lngHour) / 24.0
        val m = 0.9856 * t - 3.289
        val l = norm(m + 1.916 * sin(rad(m)) + 0.020 * sin(rad(2 * m)) + 282.634, 360.0)
        var ra = norm(deg(atan(0.91764 * tan(rad(l)))), 360.0)
        val lQuadrant = floor(l / 90.0) * 90.0
        val raQuadrant = floor(ra / 90.0) * 90.0
        ra = (ra + (lQuadrant - raQuadrant)) / 15.0
        val sinDec = 0.39782 * sin(rad(l))
        val cosDec = cos(asin(sinDec))
        val zenith = 90.833
        val cosH = (cos(rad(zenith)) - sinDec * sin(rad(lat))) / (cosDec * cos(rad(lat)))
        if (cosH > 1 || cosH < -1) return null
        val h = (if (rising) 360.0 - deg(acos(cosH)) else deg(acos(cosH))) / 15.0
        val localMean = h + ra - 0.06571 * t - 6.622
        val ut = norm(localMean - lngHour, 24.0)
        val offsetHours = zone.rules.getOffset(date.atTime(12, 0)).totalSeconds / 3600.0
        val local = norm(ut + offsetHours, 24.0)
        return (local * 60.0).toInt()
    }
}

object Engine {
    const val ACTION_TICK = "com.sorrawat.daynight.TICK"
    const val NEVER = Int.MAX_VALUE

    /** 30 s, 1–10 min (step 1), 15–60 min (step 5). */
    /** OFF (separate flag) · 30 s · 1 · 2 · 3 · 5 · 10 · 15 · 30 min */
    val TIMEOUT_STEPS: IntArray = intArrayOf(30_000, 60_000, 120_000, 180_000, 300_000, 600_000, 900_000, 1_800_000)

    /** Older saved values (e.g. 4 or 45 min) snap to the nearest step. */
    fun snapTimeout(ms: Int): Int = TIMEOUT_STEPS.minByOrNull { Math.abs(it - ms) } ?: 300_000

    fun stepTimeout(current: Int, dir: Int): Int {
        val steps = TIMEOUT_STEPS
        var idx = steps.indexOfFirst { it >= current }
        if (idx < 0) idx = steps.size - 1
        if (steps[idx] == current) idx += dir
        else if (dir < 0) idx -= 1
        return steps[idx.coerceIn(0, steps.size - 1)]
    }

    fun timeoutLabel(ms: Int): String = when {
        ms == NEVER || ms <= 0 -> "Never"
        ms < 60_000 -> "${ms / 1000} sec"
        else -> "${ms / 60_000} min"
    }

    fun setTimeout(ctx: Context, ms: Int): Boolean {
        if (!canWrite(ctx)) return false
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms)
        return true
    }

    /** Returns (dayStart, nightStart) in minutes since midnight for the given date. */
    fun bounds(ctx: Context, date: LocalDate): Pair<Int, Int> {
        val c = Config(ctx)
        if (c.autoSun) {
            val zone = ZoneId.systemDefault()
            val rise = Sun.minutes(date, c.lat, c.lon, true, zone)
            val set = Sun.minutes(date, c.lat, c.lon, false, zone)
            if (rise != null && set != null) {
                return Pair(rise, (set + c.sunOffsetMin).coerceIn(rise + 1, 24 * 60 - 1))
            }
        }
        return Pair(c.dayStartMin, c.nightStartMin)
    }

    fun isNight(ctx: Context, now: LocalDateTime = LocalDateTime.now()): Boolean {
        val (ds, ns) = bounds(ctx, now.toLocalDate())
        val m = now.hour * 60 + now.minute
        return if (ds < ns) (m < ds || m >= ns) else (m >= ns && m < ds)
    }

    fun canWrite(ctx: Context): Boolean = Settings.System.canWrite(ctx)

    /** Sets brightness for the given percent. Returns false if permission is missing. */
    fun setBrightness(ctx: Context, pct: Int): Boolean {
        if (!canWrite(ctx)) return false
        val cr = ctx.contentResolver
        Settings.System.putInt(
            cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        // pct is on the KSW backlight scale (what KSW shows as "Brightness")
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, KswScale.toSetting(pct))
        return true
    }

    /** Apply the brightness for the current period and schedule the next switch. */
    /** Brightness for the current period and headlight state. */
    fun targetPct(ctx: Context, night: Boolean = isNight(ctx), headlights: Boolean = MonitorState.headlightsOn()): Int {
        val c = Config(ctx)
        return when {
            night && headlights -> c.nightHlPct
            night -> c.nightPct
            headlights -> c.dayHlPct
            else -> c.dayPct
        }
    }

    /** Apply the brightness for the current period/headlights and schedule the next switch. */
    fun run(ctx: Context) {
        setBrightness(ctx, targetPct(ctx))
        // Android's own screen timeout makes the KSW screen show "No Signal",
        // so keep it at "never"; MonitorService handles screen-off via the KSW command.
        setTimeout(ctx, NEVER)
        scheduleNext(ctx)
    }

    fun nextSwitch(ctx: Context, now: LocalDateTime = LocalDateTime.now()): LocalDateTime {
        val candidates = mutableListOf<LocalDateTime>()
        for (d in 0..2) {
            val date = now.toLocalDate().plusDays(d.toLong())
            val (ds, ns) = bounds(ctx, date)
            candidates.add(date.atStartOfDay().plusMinutes(ds.toLong()))
            candidates.add(date.atStartOfDay().plusMinutes(ns.toLong()))
        }
        return candidates.filter { it.isAfter(now) }.minOrNull() ?: now.plusHours(12)
    }

    private fun pending(ctx: Context): PendingIntent {
        val i = Intent(ctx, BrightnessReceiver::class.java).setAction(ACTION_TICK)
        return PendingIntent.getBroadcast(
            ctx, 1, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun scheduleNext(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val whenMs = nextSwitch(ctx).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() + 5_000
        val pi = pending(ctx)
        // RTC (non-wakeup): if the head unit is asleep at that moment,
        // the alarm is delivered as soon as it wakes up again.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC, whenMs, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC, whenMs, pi)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC, whenMs, pi)
        }
    }

    fun fmt(min: Int): String = String.format("%02d:%02d", min / 60, min % 60)

    fun parse(text: String): Int? {
        val parts = text.trim().split(":", ".")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }
}


/**
 * KSW turns Settings.System.screen_brightness (0-255) into the backlight % it sends to the MCU with
 * Android's gamma curve (BrightnessUtils.convertLinearToGamma(v, 10, 255) -> % of 1023).
 * Only 71 % values are reachable; below 25 % the app steps map to the nearest reachable ones:
 * app 0/5/10/15/20/25 -> KSW 0/11/16/19/22/25, from 30 % up app % = KSW %.
 */
object KswScale {
    private const val A = 0.17883277
    private const val B = 0.28466892
    private const val C = 0.55991073

    fun kswPercent(v: Int): Int {
        val x = (v - 10) / 245.0 * 12.0
        if (x < 0) return 0
        val r = if (x <= 1) Math.sqrt(x) * 0.5 else A * Math.log(x - B) + C
        val gamma = Math.round(r * 1023).toDouble()
        return Math.round(gamma / 1023.0 * 100).toInt()
    }

    private val LOW = mapOf(0 to 0, 5 to 11, 10 to 16, 15 to 19, 20 to 22, 25 to 25)

    /** Backlight % (KSW) that an app step gives. */
    fun target(appPct: Int): Int = LOW[appPct] ?: appPct

    /** screen_brightness value (1..255) whose KSW % is closest to the step's target. */
    fun toSetting(appPct: Int): Int {
        val t = target(appPct.coerceIn(0, 100))
        if (t == 0) return 1
        var best = 255
        var bestD = Int.MAX_VALUE
        for (v in 11..255) {
            val d = Math.abs(kswPercent(v) - t)
            if (d < bestD) { bestD = d; best = v }
        }
        return best
    }

    /** Nearest app step (multiple of 5) for a KSW %. */
    fun appStepFor(ksw: Int): Int {
        var best = 0
        var bestD = Int.MAX_VALUE
        for (step in 0..100 step 5) {
            val d = Math.abs(target(step) - ksw)
            if (d < bestD) { bestD = d; best = step }
        }
        return best
    }
}
