package com.sorrawat.daynight

import android.os.Build
import android.os.IBinder
import android.os.Parcel
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Talks to the KSW system service "wits_pms" (com.wits.pms.IPowerManagerAppService),
 * the same service the head unit's own [x] button uses.
 *
 * sendCommand(String json) is transaction 1. Commands are WitsCommand JSON:
 *   {"command":1,"subCommand":113,"jsonArg":""}  -> SCREEN_OFF (MCU backlight off, touch wakes)
 *   {"command":1,"subCommand":112,"jsonArg":""}  -> SCREEN_ON
 */
object WitsBridge {
    private const val DESCRIPTOR = "com.wits.pms.IPowerManagerAppService"
    private const val TRANSACTION_SEND_COMMAND = 1
    const val SCREEN_ON = 112
    const val SCREEN_OFF = 113

    private fun service(): IBinder? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try { HiddenApiBypass.addHiddenApiExemptions("Landroid/os/ServiceManager;") } catch (_: Throwable) {}
        }
        val sm = Class.forName("android.os.ServiceManager")
        return sm.getMethod("getService", String::class.java).invoke(null, "wits_pms") as IBinder?
    }

    /** Returns null on success, or a short error message. */
    fun sendSystemCommand(sub: Int): String? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            val b = service() ?: return "KSW service not found"
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeString("{\"command\":1,\"subCommand\":$sub,\"jsonArg\":\"\"}")
            b.transact(TRANSACTION_SEND_COMMAND, data, reply, 0)
            reply.readException()
            null
        } catch (t: Throwable) {
            (t.cause ?: t).let { "${it.javaClass.simpleName}: ${it.message}" }
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    fun screenOff(): String? = sendSystemCommand(SCREEN_OFF)
}
