package com.sorrawat.daynight

import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Records changes of the KSW status values for a few minutes (test / discovery only). */
object StatusRecorder {
    @Volatile var running = false
        private set
    private val lines = mutableListOf<String>()
    private val fmt = DateTimeFormatter.ofPattern("HH:mm:ss")

    fun lines(): List<String> = synchronized(lines) { lines.toList() }

    private fun add(s: String) = synchronized(lines) { lines.add(s) }

    fun start(durationMs: Long = 180_000) {
        if (running) return
        running = true
        synchronized(lines) { lines.clear() }
        Thread {
            var last = WitsBridge.snapshot()
            add("${LocalTime.now().format(fmt)} START " + last.entries.joinToString("  ") { "${it.key}=${it.value}" })
            val end = System.currentTimeMillis() + durationMs
            while (System.currentTimeMillis() < end) {
                try { Thread.sleep(400) } catch (_: InterruptedException) { break }
                val now = WitsBridge.snapshot()
                for ((k, v) in now) {
                    if (last[k] != v) add("${LocalTime.now().format(fmt)}  $k: ${last[k]} → $v")
                }
                last = now
            }
            add("${LocalTime.now().format(fmt)} STOP")
            running = false
        }.start()
    }
}
