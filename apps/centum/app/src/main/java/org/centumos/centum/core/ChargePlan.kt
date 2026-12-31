package org.centumos.centum.core

/** Decides whether to charge. The gaps stop the charger from switching on and off around one value. */
object ChargePlan {
    private const val LEVEL_GAP = 5
    private const val HOT = 430
    private const val COOL = 390

    /** [heat] is in tenths of a degree Celsius, as Android reports it. [limit] of 100 means no limit. */
    fun pause(plugged: Boolean, level: Int, heat: Int, limit: Int, cool: Boolean, paused: Boolean): Boolean {
        if (!plugged) return false
        val full = limit < 100 && (level >= limit || (paused && level > limit - LEVEL_GAP))
        val hot = cool && (heat >= HOT || (paused && heat > COOL))
        return full || hot
    }
}
