package com.sorrawat.daynight

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder

/**
 * Runs in the background while the head unit is on:
 *  - follows the headlights (KSW "ill") and applies the matching brightness;
 *  - after the screen has not been used for the period's timeout, sends the KSW
 *    SCREEN_OFF command (same as the [x] button). Never while reversing.
 */
class MonitorService : Service() {

    companion object {
        private const val CHANNEL = "monitor"
        fun start(ctx: Context) {
            try {
                ctx.startForegroundService(Intent(ctx, MonitorService::class.java))
            } catch (_: Exception) {}
        }
    }

    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private var lastTop: String? = null
    private var lastSw: Int? = null
    private var lastAcc: Int? = null

    private val tick = object : Runnable {
        override fun run() {
            try { poll() } catch (_: Throwable) {}
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Display Light running", NotificationManager.IMPORTANCE_MIN)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_day)
            .setContentTitle("Display Light")
            .setContentText("Following headlights and screen timeout")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        startForeground(1, n)
        MonitorState.touch()
        thread = HandlerThread("monitor").also { it.start() }
        handler = Handler(thread.looper)
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TouchBlock.apply(this)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        thread.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun poll() {
        val ill = WitsBridge.statusInt("ill").toIntOrNull()
        val ccd = WitsBridge.statusInt("ccd").toIntOrNull() ?: 0
        val top = WitsBridge.statusString("topApp")
        // screenSwitch = real backlight state (1 on / 0 off). 0 -> 1 means the screen was woken
        // (iDrive button, touch, KSW): restart the countdown from that moment.
        val sw = WitsBridge.statusInt("screenSwitch").toIntOrNull()
        // ACC off -> on (car started again without a reboot): touch screen back on
        val acc = WitsBridge.statusInt("acc").toIntOrNull()
        if (acc == 1 && lastAcc == 0) { Config(this).touchOff = false; TouchBlock.apply(this) }
        if (acc != null) lastAcc = acc
        if (sw == 1 && lastSw == 0) MonitorState.touch()
        if (sw != null) lastSw = sw

        if (ill != null && ill != MonitorState.ill) {
            MonitorState.ill = ill
            MonitorState.touch()
            if (Engine.canWrite(this)) Engine.run(this)
        }
        if (ccd != MonitorState.ccd) {
            MonitorState.ccd = ccd
            MonitorState.touch()
        }
        if (lastTop != null && top != lastTop) MonitorState.touch()
        lastTop = top

        // screen timeout — never while reversing
        if (ccd == 1) return
        val c = Config(this)
        val night = Engine.isNight(this)
        val on = if (night) c.nightTimeoutOn else c.dayTimeoutOn
        if (!on) return
        if (sw == 0) return            // already dark, nothing to do
        val ms = if (night) c.nightTimeoutMs else c.dayTimeoutMs
        val now = System.currentTimeMillis()
        if (now - MonitorState.lastActivity >= ms) {
            // Send SCREEN_OFF and restart the countdown (the wake is caught via screenSwitch).
            MonitorState.lastOffError = WitsBridge.screenOff()
            MonitorState.lastOffAt = now
            MonitorState.lastActivity = now
        }
    }
}
