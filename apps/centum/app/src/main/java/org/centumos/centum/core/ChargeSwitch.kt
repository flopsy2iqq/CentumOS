package org.centumos.centum.core

/** The kernel files that stop and start charging. All commands run as root. */
object ChargeSwitch {
    private const val DIR = "/sys/class/power_supply"

    /** Added by the CentumOS kernel: the battery rests and the phone runs from the cable. */
    private const val CHARGING = "$DIR/battery/charging_enabled"

    /** In every Qualcomm kernel: cuts the cable off, so the phone runs from the battery. */
    private const val SUSPEND = "$DIR/battery/input_suspend"

    val paths = listOf(CHARGING, SUSPEND)

    class State(val plugged: Boolean, val paused: Boolean)

    fun read(): State? {
        val output = RootShell.run(listOf(
            "cat $DIR/usb/present",
            "if [ -e $CHARGING ]; then cat $CHARGING; else [ \"\$(cat $SUSPEND)\" = 1 ] && echo 0 || echo 1; fi",
        ))
        val lines = output.text.trim().lines()
        return if (output.ok && lines.size == 2) State(lines[0] == "1", lines[1] == "0") else null
    }

    fun set(paused: Boolean): Boolean {
        val charge = if (paused) 0 else 1
        val suspend = if (paused) 1 else 0
        return RootShell.run(listOf("if [ -e $CHARGING ]; then echo $charge > $CHARGING; else echo $suspend > $SUSPEND; fi")).ok
    }
}
