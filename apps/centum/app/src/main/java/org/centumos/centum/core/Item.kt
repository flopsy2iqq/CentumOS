package org.centumos.centum.core

import java.math.BigDecimal

/** What a setting costs while it is on. Everything is [NONE] unless there is a reason. */
enum class Cost { NONE, SMALL }

data class Option(val value: String, val title: Int)

/** One setting on the screen. [default] is what the system does when nothing is set. */
sealed class Item {
    abstract val id: String
    abstract val title: Int
    abstract val summary: Int?
    abstract val store: Store
    abstract val default: String
    abstract val cost: Cost

    /** Only values that pass this check ever reach the root shell. */
    abstract fun accepts(value: String): Boolean
}

data class Toggle(
    override val id: String,
    override val title: Int,
    override val store: Store,
    val defaultOn: Boolean,
    override val summary: Int? = null,
    val on: String = "1",
    val off: String = "0",
    override val cost: Cost = Cost.NONE,
) : Item() {
    override val default get() = if (defaultOn) on else off
    override fun accepts(value: String) = value == on || value == off
}

data class Choice(
    override val id: String,
    override val title: Int,
    override val store: Store,
    override val default: String,
    val options: List<Option>,
    override val summary: Int? = null,
    override val cost: Cost = Cost.NONE,
) : Item() {
    override fun accepts(value: String) = options.any { it.value == value }
}

/** Whole steps on the slider. [scale] turns a step into the stored number: 85 with scale 100 is 0.85. */
data class Slider(
    override val id: String,
    override val title: Int,
    override val store: Store,
    val start: Int,
    val range: IntRange,
    val unit: Int,
    val step: Int = 1,
    val scale: Int = 1,
    override val summary: Int? = null,
    override val cost: Cost = Cost.NONE,
) : Item() {
    override val default get() = stored(start)

    fun stored(position: Int): String =
        if (scale == 1) position.toString() else BigDecimal(position).divide(BigDecimal(scale)).toPlainString()

    fun position(value: String): Int = steps(value)?.toInt()?.coerceIn(range) ?: start

    override fun accepts(value: String): Boolean {
        val steps = steps(value) ?: return false
        return steps.signum() >= 0 && steps.stripTrailingZeros().scale() <= 0 && steps.toInt() in range
    }

    private fun steps(value: String) = value.toBigDecimalOrNull()?.multiply(BigDecimal(scale))
}

data class ColorPick(
    override val id: String,
    override val title: Int,
    override val store: Store,
    val palette: List<Option>,
    override val summary: Int? = null,
    override val cost: Cost = Cost.NONE,
) : Item() {
    override val default get() = ""
    override fun accepts(value: String) = HEX.matches(value)

    private companion object {
        val HEX = Regex("[0-9A-Fa-f]{6}")
    }
}

data class Group(val title: Int, val items: List<Item>)

data class Section(val id: String, val title: Int, val summary: Int, val groups: List<Group>) {
    val items: List<Item> get() = groups.flatMap { it.items }
}
