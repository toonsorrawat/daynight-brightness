package com.sorrawat.daynight

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Watches for touches / key presses. When nothing happens for the time set
 * for the current period, it presses the head unit's own screen-off button
 * (the [x] in the KSW status bar), so the backlight goes off without the
 * "No Signal" screen that Android's own screen timeout causes.
 */
class IdleService : AccessibilityService() {

    data class Candidate(val key: String, val label: String, val x: Int, val y: Int)

    companion object {
        @Volatile var instance: IdleService? = null
        private val KEYWORDS = listOf("close", "screen", "off", "black", "lcd", "backlight", "dark")
    }

    private val handler = Handler(Looper.getMainLooper())
    private val fire = Runnable { onIdle() }
    private var lastFire = 0L

    override fun onServiceConnected() {
        instance = this
        reschedule()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        handler.removeCallbacks(fire)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacks(fire)
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // ignore the burst of events caused by our own button press
        if (System.currentTimeMillis() - lastFire < 3000) return
        reschedule()
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        reschedule()
        return false
    }

    override fun onInterrupt() {}

    /** Restart the idle countdown using the current period's setting. */
    fun reschedule() {
        handler.removeCallbacks(fire)
        val ms = currentTimeoutMs() ?: return
        handler.postDelayed(fire, ms.toLong())
    }

    private fun currentTimeoutMs(): Int? {
        val c = Config(this)
        val night = Engine.isNight(this)
        val on = if (night) c.nightTimeoutOn else c.dayTimeoutOn
        if (!on || c.screenOffKey.isEmpty()) return null
        return if (night) c.nightTimeoutMs else c.dayTimeoutMs
    }

    private fun onIdle() {
        if (currentTimeoutMs() == null) return
        lastFire = System.currentTimeMillis()
        pressScreenOff()
    }

    /** Presses the saved screen-off button. Returns true if something was pressed. */
    fun pressScreenOff(): Boolean {
        val c = Config(this)
        lastFire = System.currentTimeMillis()
        if (click(c.screenOffKey)) return true
        if (c.screenOffX >= 0 && c.screenOffY >= 0) {
            tap(c.screenOffX, c.screenOffY)
            return true
        }
        return false
    }

    /** Clickable things in the top strip of the screen, likeliest first. */
    fun findCandidates(): List<Candidate> {
        val dm = resources.displayMetrics
        val maxTop = (dm.heightPixels * 0.18).toInt()
        val maxW = (dm.widthPixels * 0.15).toInt()
        val out = mutableListOf<Pair<Int, Candidate>>()
        val seen = HashSet<String>()
        for (root in roots()) {
            walk(root) { n ->
                if (!n.isClickable && !n.isLongClickable) return@walk
                val r = Rect()
                n.getBoundsInScreen(r)
                if (r.isEmpty || r.top > maxTop || r.width() > maxW) return@walk
                val id = n.viewIdResourceName
                val desc = n.contentDescription?.toString()
                val txt = n.text?.toString()
                val key = when {
                    !id.isNullOrEmpty() -> "id:$id"
                    !desc.isNullOrEmpty() -> "desc:$desc"
                    else -> "xy:${r.centerX()},${r.centerY()}"
                }
                if (!seen.add(key + r.centerX())) return@walk
                val name = (id?.substringAfter(":id/") ?: desc ?: txt ?: n.className?.toString()?.substringAfterLast('.') ?: "button")
                val blob = listOfNotNull(id, desc, txt).joinToString(" ").lowercase()
                val score = KEYWORDS.count { blob.contains(it) }
                out.add(score to Candidate(key, "$name  (${r.centerX()}, ${r.centerY()})", r.centerX(), r.centerY()))
            }
        }
        return out.sortedWith(compareByDescending<Pair<Int, Candidate>> { it.first }.thenByDescending { it.second.x })
            .map { it.second }
    }

    private fun roots(): List<AccessibilityNodeInfo> {
        val list = mutableListOf<AccessibilityNodeInfo>()
        try {
            for (w in windows) w.root?.let { list.add(it) }
        } catch (_: Exception) {}
        rootInActiveWindow?.let { list.add(it) }
        return list
    }

    private fun walk(n: AccessibilityNodeInfo, f: (AccessibilityNodeInfo) -> Unit) {
        f(n)
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            walk(c, f)
        }
    }

    private fun click(key: String): Boolean {
        if (key.isEmpty()) return false
        if (key.startsWith("xy:")) {
            val p = key.removePrefix("xy:").split(",")
            val x = p.getOrNull(0)?.toIntOrNull() ?: return false
            val y = p.getOrNull(1)?.toIntOrNull() ?: return false
            tap(x, y)
            return true
        }
        for (root in roots()) {
            var target: AccessibilityNodeInfo? = null
            walk(root) { n ->
                if (target != null) return@walk
                val match = when {
                    key.startsWith("id:") -> n.viewIdResourceName == key.removePrefix("id:")
                    key.startsWith("desc:") -> n.contentDescription?.toString() == key.removePrefix("desc:")
                    else -> false
                }
                if (match) target = n
            }
            var node = target
            while (node != null) {
                if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                node = node.parent
            }
        }
        return false
    }

    private fun tap(x: Int, y: Int) {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }
}
