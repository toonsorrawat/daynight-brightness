package com.sorrawat.daynight

/** Shared, process-wide state between MonitorService, IdleService and the UI. */
object MonitorState {
    /** KSW "ill" status: 1 = headlights on, 0 = off, -1 = not read yet. */
    @Volatile var ill: Int = -1
    /** KSW "ccd" status: 1 = reversing. */
    @Volatile var ccd: Int = 0
    /** Last time anything showed the screen is being used. */
    @Volatile var lastActivity: Long = System.currentTimeMillis()
    /** True after we turned the screen off, until the next activity. */
    @Volatile var screenOffSent: Boolean = false

    fun touch() {
        lastActivity = System.currentTimeMillis()
        screenOffSent = false
    }

    fun headlightsOn(): Boolean {
        if (ill < 0) {
            ill = WitsBridge.statusInt("ill").toIntOrNull() ?: 0
        }
        return ill == 1
    }
}
