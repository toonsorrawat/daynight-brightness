package com.sorrawat.daynight

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Runs on boot, app update, clock changes and at every scheduled day/night switch. */
class BrightnessReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Engine.run(context)
        MonitorService.start(context)
    }
}
