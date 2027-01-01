package org.centumos.camera

import android.content.Context
import kotlin.math.abs

/** One value that the scale under the picture can set. */
class Knob(
    val kind: Kind,
    val count: Int,
    val major: Int,
    val label: (Int) -> String,
    /** The position of the value that is in force now. */
    val now: (Controls, Reading?) -> Int,
    val set: (Controls, Int) -> Controls,
    val free: (Controls) -> Controls,
    val isSet: (Controls) -> Boolean,
) {
    enum class Kind(val title: Int) {
        ZOOM(R.string.knob_zoom),
        LIGHT(R.string.knob_light),
        ISO(R.string.knob_iso),
        TIME(R.string.knob_time),
        FOCUS(R.string.knob_focus),
        WHITE(R.string.knob_white),
    }

    companion object {
        private const val SECOND = 1_000_000_000L

        /** Only what this lens really can do. */
        fun all(context: Context, lens: Lens, filming: Boolean): List<Knob> = buildList {
            val zooms = Scales.zoom(lens.minZoom, lens.maxZoom)
            add(Knob(Kind.ZOOM, zooms.size, 10, { "%.1f×".format(zooms[it]) }, { c, _ -> Scales.nearest(zooms, c.zoom) },
                { c, i -> c.copy(zoom = zooms[i]) }, { it.copy(zoom = 1f) }, { it.zoom != 1f }))
            if (lens.evRange.last > lens.evRange.first) {
                val perStop = if (lens.evStep > 0) Math.round(1 / lens.evStep).coerceAtLeast(1) else 1
                add(Knob(Kind.LIGHT, lens.evRange.count(), perStop, { i ->
                    val value = (lens.evRange.first + i) * lens.evStep
                    if (abs(value) < 0.05f) "0" else "%+.1f".format(value)
                }, { c, _ -> c.ev - lens.evRange.first }, { c, i -> c.copy(ev = lens.evRange.first + i) }, { it.copy(ev = 0) }, { it.ev != 0 }))
            }
            if (lens.manual) {
                val isos = Scales.iso(lens.iso!!.first, lens.iso.last)
                add(Knob(Kind.ISO, isos.size, 3, { isos[it].toString() }, { c, r -> Scales.nearest(isos, c.iso ?: r?.iso ?: isos[0], true) },
                    { c, i -> c.copy(iso = isos[i]) }, { it.copy(iso = null) }, { it.iso != null }))
                val times = Scales.shutter(lens.times!!.first, if (filming) SECOND / 30 else lens.times.last)
                add(Knob(Kind.TIME, times.size, 3, { Scales.shutterName(times[it]) }, { c, r -> Scales.nearest(times, c.time ?: r?.time ?: times[0], true) },
                    { c, i -> c.copy(time = times[i]) }, { it.copy(time = null) }, { it.time != null }))
            }
            if (lens.near > 0) {
                val steps = Scales.focus(lens.near)
                add(Knob(Kind.FOCUS, steps.size, 10, { i ->
                    val metres = 1 / steps[i].coerceAtLeast(1e-4f)
                    when {
                        metres > 20 -> "∞"
                        metres >= 1 -> context.getString(R.string.metres, "%.1f".format(metres))
                        else -> context.getString(R.string.centimetres, Math.round(metres * 100))
                    }
                }, { c, r -> Scales.nearest(steps, c.focus ?: r?.focus ?: 0f) },
                    { c, i -> c.copy(focus = steps[i]) }, { it.copy(focus = null) }, { it.focus != null }))
            }
            if (lens.colours) {
                add(Knob(Kind.WHITE, Scales.kelvin.size, 10, { "${Scales.kelvin[it]} K" }, { c, _ -> Scales.nearest(Scales.kelvin, c.kelvin ?: 5200) },
                    { c, i -> c.copy(kelvin = Scales.kelvin[i]) }, { it.copy(kelvin = null) }, { it.kelvin != null }))
            }
        }
    }
}
