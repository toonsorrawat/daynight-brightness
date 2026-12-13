package com.sorrawat.daynight

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/** Separate launcher icon "Screen Off": one tap turns the screen off, touch wakes it. */
class ScreenOffActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // short delay so the tap that opened us doesn't wake the screen again
        Handler(Looper.getMainLooper()).postDelayed({
            val err = WitsBridge.screenOff()
            if (err != null) Toast.makeText(this, "Screen off failed — $err", Toast.LENGTH_LONG).show()
            finish()
        }, 400)
    }
}
