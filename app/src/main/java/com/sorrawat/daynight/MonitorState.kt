package com.sorrawat.daynight

/** Shared, process-wide state between MonitorService, IdleService and the UI. */
object MonitorState {
    /** KSW "ill" status: 1 = headlights on, 0 = off, -1 = not read yet. */
    @Volatile var ill: Int = -1
    /** KSW "ccd" status: 1 = reversing. */
    @Volatile var ccd: Int = 0
    /** Last time anything showed the screen is being used. */
    @Volatile var lastActivity: Long = System.currentTimeMillis()
    /** Time and result of the last automatic screen-off (for the UI). */
    @Volatile var lastOffAt: Long = 0
    @Volatile var lastOffError: String? = null

    fun touch() {
        lastActivity = System.currentTimeMillis()
    }

    fun headlightsOn(): Boolean {
        if (ill < 0) {
            ill = WitsBridge.statusInt("ill").toIntOrNull() ?: 0
        }
        return ill == 1
    }
}
