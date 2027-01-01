package org.centumos.calculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

class SumTest {
    private fun sum(line: String, degrees: Boolean = true) = Sum.show(Sum.of(line, degrees), gap = " ")

    private fun wrong(line: String, why: Sum.Why) = try {
        Sum.of(line)
        fail("$line must be wrong")
    } catch (e: Sum.Wrong) {
        assertEquals(line, why, e.why)
    }

    @Test fun theUsualOrder() {
        assertEquals("14", sum("2+3×4"))
        assertEquals("20", sum("(2+3)×4"))
        assertEquals("−4", sum("−2^2"))
        assertEquals("512", sum("2^3^2"))
        assertEquals("0,5", sum("2^−1"))
        assertEquals("−6", sum("2×−3"))
        assertEquals("1", sum("10−4−5"))
        assertEquals("2", sum("16÷4÷2"))
    }

    @Test fun exactWhereDoublesAreNot() {
        assertEquals("0,3", sum("0,1+0,2"))
        assertEquals("1", sum("1÷3×3"))
        assertEquals("2", sum("√2×√2"))
        assertEquals("0", sum("1000000000000000+0,1−1000000000000000−0,1"))
    }

    @Test fun percentLikeInAShop() {
        assertEquals("220", sum("200+10%"))
        assertEquals("180", sum("200−10%"))
        assertEquals("20", sum("200×10%"))
        assertEquals("2000", sum("200÷10%"))
        assertEquals("121", sum("100+10%+10%"))
        assertEquals("0,1", sum("10%"))
    }

    @Test fun signsThatPeopleLeaveOut() {
        assertEquals("6,28318530718", sum("2π"))
        assertEquals("21", sum("(1+2)(3+4)"))
        assertEquals("27", sum("3(4+5"))
        assertEquals("2,5", sum("5sin(30)"))
        assertEquals("6", sum("2√9"))
    }

    @Test fun functions() {
        assertEquals("0", sum("sin(180)"))
        assertEquals("0,5", sum("cos(60)"))
        assertEquals("1", sum("tan(45)"))
        assertEquals("45", sum("atan(1)"))
        assertEquals("1", sum("sin(π÷2)", degrees = false))
        assertEquals("1", sum("ln(e)"))
        assertEquals("3", sum("log(1000)"))
        assertEquals("−20", sum("log(10^−20)"))
        assertEquals("120", sum("5!"))
        assertEquals("49", sum("7²"))
        assertEquals("3", sum("27^(1÷3)"))
    }

    @Test fun mistakesHaveNames() {
        wrong("5÷0", Sum.Why.BY_ZERO)
        wrong("√(−4)", Sum.Why.NOT_REAL)
        wrong("tan(90)", Sum.Why.NOT_REAL)
        wrong("ln(0)", Sum.Why.NOT_REAL)
        wrong("9^9^9^9", Sum.Why.TOO_LARGE)
        wrong("99999!", Sum.Why.TOO_LARGE)
        wrong("2+", Sum.Why.SYNTAX)
        wrong("1.2.3", Sum.Why.SYNTAX)
        wrong("2)", Sum.Why.SYNTAX)
        wrong("cat(2)", Sum.Why.SYNTAX)
        wrong("(".repeat(5000), Sum.Why.TOO_LARGE)
    }

    @Test fun whatTheScreenShows() {
        assertEquals("1 234 567,89", sum("1234567,89"))
        assertEquals("1234", sum("1234"))
        assertEquals("123 456 789 012 345", sum("123456789012345"))
        assertEquals("1,23E20", sum("1,23×10^20"))
        assertEquals("1,5E−9", sum("1,5÷10^9"))
        assertEquals("0,333333333333", sum("1÷3"))
        // What it shows it can read again.
        assertEquals("1,5E−9", sum("1,5E−9"))
    }

    @Test fun theResultAppearsWhileTyping() {
        val zero = BigDecimal.ZERO
        assertEquals("5", Sum.show(Sum.soon("2+3×", true, zero)!!))
        assertNull(Sum.soon("25", true, zero))
        assertNull(Sum.soon("", true, zero))
        assertNull(Sum.soon("5÷0", true, zero))
        assertEquals("15", Sum.show(Sum.soon("ans+5", true, BigDecimal.TEN)!!))
    }

    @Test fun fractions() {
        fun of(line: String) = Sum.fraction(Sum.of(line))
        assertEquals(BigInteger("3") to BigInteger("8"), of("0,375"))
        assertEquals(BigInteger("-1") to BigInteger("3"), of("−1÷3"))
        assertNull(of("5"))
        assertNull(of("π"))
    }

    @Test fun unitsAreExact() {
        fun convert(value: String, quantity: Quantity, from: Int, to: Int) = Sum.show(Units.convert(Sum.of(value), quantity.units[from], quantity.units[to])!!, 8, gap = " ")
        assertEquals("2,54", convert("1", Quantity.LENGTH, 4, 1))
        assertEquals("0", convert("32", Quantity.HEAT, 1, 0))
        assertEquals("212", convert("100", Quantity.HEAT, 0, 1))
        assertEquals("−40", convert("−40", Quantity.HEAT, 0, 1))
        assertEquals("27,777778", convert("100", Quantity.SPEED, 0, 1))
        // Eight litres for 100 km are 12.5 kilometres for a litre, and back.
        assertEquals("12,5", convert("8", Quantity.FUEL, 0, 1))
        assertEquals("8", convert("12,5", Quantity.FUEL, 1, 0))
        for (quantity in Quantity.entries) for (a in quantity.units) for (b in quantity.units) {
            val there = Units.convert(BigDecimal(7), a, b)!!
            assertTrue("${quantity.name}", Units.convert(there, b, a)!!.subtract(BigDecimal(7)).abs() < BigDecimal("1E-20"))
        }
    }
}
