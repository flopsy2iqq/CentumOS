package org.centumos.calculator

import java.math.BigDecimal
import java.math.MathContext

/** Quantities without the internet. Money is missing for that reason: a rate that is not from today is a wrong rate. */
enum class Quantity(val title: Int, val units: List<Measure>) {
    LENGTH(R.string.length, listOf(
        Measure(R.string.mm, "0.001"), Measure(R.string.cm, "0.01"), Measure(R.string.metre, "1"), Measure(R.string.km, "1000"), Measure(R.string.inch, "0.0254"),
        Measure(R.string.foot, "0.3048"), Measure(R.string.yard, "0.9144"), Measure(R.string.mile, "1609.344"), Measure(R.string.sea_mile, "1852"),
    )),
    MASS(R.string.mass, listOf(
        Measure(R.string.mg, "0.000001"), Measure(R.string.gram, "0.001"), Measure(R.string.kg, "1"), Measure(R.string.tonne, "1000"), Measure(R.string.ounce, "0.028349523125"),
        Measure(R.string.pound, "0.45359237"), Measure(R.string.carat, "0.0002"),
    )),
    HEAT(R.string.temperature, listOf(
        Measure(R.string.celsius, "1", "273.15"), Measure(R.string.fahrenheit, "5/9", "459.67*5/9"), Measure(R.string.kelvin, "1"),
    )),
    AREA(R.string.area, listOf(
        Measure(R.string.cm2, "0.0001"), Measure(R.string.m2, "1"), Measure(R.string.are, "100"), Measure(R.string.hectare, "10000"), Measure(R.string.km2, "1000000"),
        Measure(R.string.foot2, "0.09290304"), Measure(R.string.acre, "4046.8564224"),
    )),
    VOLUME(R.string.volume, listOf(
        Measure(R.string.ml, "0.001"), Measure(R.string.litre, "1"), Measure(R.string.m3, "1000"), Measure(R.string.teaspoon, "0.005"), Measure(R.string.tablespoon, "0.015"),
        Measure(R.string.glass, "0.25"), Measure(R.string.gallon, "3.785411784"), Measure(R.string.pint, "0.473176473"),
    )),
    SPEED(R.string.speed, listOf(Measure(R.string.kmh, "1/3.6"), Measure(R.string.ms, "1"), Measure(R.string.mph, "0.44704"), Measure(R.string.knot, "1.852/3.6"))),
    TIME(R.string.time, listOf(
        Measure(R.string.second, "1"), Measure(R.string.minute, "60"), Measure(R.string.hour, "3600"), Measure(R.string.day, "86400"), Measure(R.string.week, "604800"), Measure(R.string.year, "31557600"),
    )),
    DATA(R.string.data, listOf(
        Measure(R.string.kb, "1000"), Measure(R.string.mb, "1000000"), Measure(R.string.gb, "1000000000"), Measure(R.string.tb, "1000000000000"),
        Measure(R.string.kib, "1024"), Measure(R.string.mib, "1048576"), Measure(R.string.gib, "1073741824"), Measure(R.string.mbit, "125000"),
    )),
    PRESSURE(R.string.pressure, listOf(
        Measure(R.string.pascal, "1"), Measure(R.string.hpa, "100"), Measure(R.string.bar, "100000"), Measure(R.string.atm, "101325"), Measure(R.string.mmhg, "133.322387415"), Measure(R.string.psi, "6894.757293168"),
    )),
    ENERGY(R.string.energy, listOf(
        Measure(R.string.joule, "1"), Measure(R.string.kj, "1000"), Measure(R.string.cal, "4.184"), Measure(R.string.kcal, "4184"), Measure(R.string.kwh, "3600000"),
    )),
    POWER(R.string.power, listOf(Measure(R.string.watt, "1"), Measure(R.string.kw, "1000"), Measure(R.string.hp, "735.49875"))),
    FUEL(R.string.fuel, listOf(Measure(R.string.l100, "0"), Measure(R.string.kml, "1"), Measure(R.string.mpg, "0.425143707430272"))),
}

/** How many basic units one of this is, and how far its zero lies from the basic zero. Both are written as sums, so they stay exact. */
class Measure(val name: Int, factor: String, zero: String = "0") {
    val factor: BigDecimal by lazy { Sum.of(factor) }
    val zero: BigDecimal by lazy { Sum.of(zero) }
}

object Units {
    private val context = MathContext(34)

    fun convert(value: BigDecimal, from: Measure, to: Measure): BigDecimal? {
        val basic = if (from.factor.signum() == 0) turn(value) ?: return null else value.multiply(from.factor, context).add(from.zero).round(MathContext(30))
        return if (to.factor.signum() == 0) turn(basic) else basic.subtract(to.zero).divide(to.factor, context)
    }

    /** Litres for 100 km and kilometres for a litre are each other's opposite. */
    private fun turn(value: BigDecimal) = if (value.signum() == 0) null else BigDecimal(100).divide(value, context)
}
