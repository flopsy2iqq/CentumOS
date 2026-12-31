package org.centumos.centum.core

/** Wear of the battery and the storage, as the hardware reports it. Null means there is no data. */
class Wear(val cycles: Int?, val capacity: Int?, val design: Int?, val heat: Int?, val storagePercent: Int?) {
    companion object {
        private const val BATTERY = "/sys/class/power_supply/battery"

        fun read(): Wear {
            val output = RootShell.run(listOf(
                "for f in cycle_count charge_full charge_full_design temp; do echo \$f=\$(cat $BATTERY/\$f 2>/dev/null); done",
                "for f in /sys/devices/platform/soc/*.ufshc/health_descriptor/life_time_estimation_*; do echo life=\$(cat \$f 2>/dev/null); done",
            ))
            return parse(output.text)
        }

        fun parse(text: String): Wear {
            val values = text.lines().filter { '=' in it }.groupBy({ it.substringBefore('=') }, { it.substringAfter('=').trim() })
            fun number(key: String) = values[key]?.firstOrNull()?.toIntOrNull()
            // The storage reports its life in steps of 10%. Step 11 means that the rated life is over.
            val life = values["life"].orEmpty().mapNotNull { it.removePrefix("0x").toIntOrNull(16) }.filter { it in 1..11 }.maxOrNull()
            return Wear(
                cycles = number("cycle_count")?.takeIf { it > 0 },
                capacity = number("charge_full")?.div(1000)?.takeIf { it > 0 },
                design = number("charge_full_design")?.div(1000)?.takeIf { it > 0 },
                heat = number("temp"),
                storagePercent = life?.times(10),
            )
        }
    }
}
