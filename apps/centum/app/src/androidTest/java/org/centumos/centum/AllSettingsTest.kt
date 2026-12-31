package org.centumos.centum

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.centumos.centum.core.Catalog
import org.centumos.centum.core.Choice
import org.centumos.centum.core.ColorPick
import org.centumos.centum.core.Item
import org.centumos.centum.core.Overlay
import org.centumos.centum.core.ResourceUnit
import org.centumos.centum.core.RootShell
import org.centumos.centum.core.Slider
import org.centumos.centum.core.Toggle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Changes every setting on a real Android system, reads it back and undoes it. */
class AllSettingsTest {
    private val engine = InstrumentationRegistry.getInstrumentation().targetContext.centum.engine

    @Test
    fun everySettingAppliesAndReturns() {
        assertTrue("No root shell", engine.snapshot().root)
        val failures = ArrayList<String>()
        var passed = 0
        val missing = ArrayList<String>()
        for (item in Catalog.items) {
            val before = engine.snapshot()
            if (!before.available(item.store)) {
                missing += item.id
                continue
            }
            val original = item.store.original(before.raw(item.store))
            val shown = engine.state(item, before).value
            val value = other(item, shown)
            val problem = engine.apply(item, value)
                ?: overlayProblem(item, value)
                ?: engine.reset(item)
                ?: leftover(item, original, shown)
            if (problem == null) passed++ else {
                failures += "${item.id}=$value: $problem"
                Log.e("CentumTest", failures.last())
            }
        }
        Log.i("CentumTest", "passed $passed, not on this system ${missing.size}: $missing")
        assertEquals(failures.joinToString("\n"), 0, failures.size)
    }

    /** Some changes reach the setting a moment later. "cmd uimode night" writes the default instead of clearing it. */
    private fun leftover(item: Item, original: List<String?>, shown: String): String? {
        var now: List<String?> = emptyList()
        repeat(12) {
            val after = engine.snapshot()
            now = item.store.original(after.raw(item.store))
            if (now == original || engine.state(item, after).value == shown) return null
            Thread.sleep(250)
        }
        return "left $now instead of $original"
    }

    private fun other(item: Item, now: String): String = when (item) {
        is Toggle -> if (now == item.on) item.off else item.on
        is Choice -> item.options.first { it.value != now }.value
        is Slider -> item.stored(if (item.position(now) == item.range.last) item.range.first else item.range.last)
        is ColorPick -> item.palette.last().value
    }

    /** Asks Android which value the resource has with the overlay on. */
    private fun overlayProblem(item: Item, value: String): String? {
        val store = item.store as? Overlay ?: return null
        val suffix = when (store.unit) {
            ResourceUnit.DP -> ".0dip"
            ResourceUnit.SP -> ".0sp"
            ResourceUnit.INTEGER -> ""
        }
        return store.resources.firstNotNullOfOrNull { name ->
            val seen = RootShell.run(listOf("cmd overlay lookup ${store.target} ${store.target}:${store.unit.kind}/$name")).text.trim()
            if (seen == value + suffix || seen == value) null else "$name is $seen"
        }
    }
}
