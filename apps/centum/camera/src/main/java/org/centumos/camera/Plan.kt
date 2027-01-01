package org.centumos.camera

/** How to take a series of pictures that become one. */
data class Plan(val frames: Int, val iso: Int, val time: Long, val minGain: Float, val maxGain: Float) {
    companion object {
        private const val MS = 1_000_000L

        /** One picture as it is. */
        val SINGLE = Plan(1, 0, 0, 1f, 1f)

        /**
         * For daylight and rooms. Every picture is darker than usual, so that the sky keeps its colour, and the sum gets
         * the missing brightness back in the shadows only.
         */
        fun clean(iso: Int, time: Long, isoRange: IntRange, times: LongRange): Plan {
            val darker = 0.62
            val wanted = iso * darker
            // The exposure time stays when it can: it already fits the flicker of the lamps.
            val newIso = wanted.toInt().coerceIn(isoRange.first, isoRange.last)
            val newTime = (time * (wanted / newIso).coerceAtMost(1.0)).toLong().coerceIn(times.first, times.last)
            val frames = when {
                newIso <= 150 -> 4
                newIso <= 400 -> 6
                newIso <= 800 -> 8
                else -> 10
            }
            val gain = (iso.toDouble() * time / (newIso.toDouble() * newTime)).toFloat().coerceIn(1f, 2f)
            return Plan(frames, newIso, newTime, gain, gain)
        }

        /**
         * For the dark. A tenth of a second holds whole waves of lamps at 50 and at 60 Hz, and a hand keeps still that long.
         */
        fun night(iso: Int, time: Long, isoRange: IntRange, times: LongRange): Plan {
            val light = iso.toDouble() * time
            val newTime = (100 * MS).coerceIn(times.first, times.last)
            // Beyond this the sensor only makes the noise louder, and the sum does that better.
            val loud = (isoRange.first * 32).coerceIn(isoRange.first, isoRange.last)
            val newIso = (light / newTime).toInt().coerceIn(isoRange.first, loud)
            val frames = if (newIso <= isoRange.first * 4) 8 else 13
            val missing = (light / (newIso.toDouble() * newTime)).toFloat().coerceIn(1f, 3f)
            return Plan(frames, newIso, newTime, missing, missing * 4)
        }
    }
}
