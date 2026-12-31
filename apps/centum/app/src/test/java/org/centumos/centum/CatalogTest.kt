package org.centumos.centum

import org.centumos.centum.core.Catalog
import org.centumos.centum.core.Choice
import org.centumos.centum.core.ColorPick
import org.centumos.centum.core.Overlay
import org.centumos.centum.core.Slider
import org.centumos.centum.core.Source
import org.centumos.centum.core.Toggle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    @Test
    fun idsAreUnique() {
        val ids = Catalog.items.map { it.id }
        assertEquals(emptyList<String>(), ids - ids.toSet() + ids.groupBy { it }.filter { it.value.size > 1 }.keys)
    }

    @Test
    fun defaultsAreAccepted() = Catalog.items.filter { it !is ColorPick }.forEach {
        assertTrue(it.id, it.accepts(it.default))
    }

    @Test
    fun storesUseTheIdOfTheirItem() = Catalog.items.forEach { item ->
        item.store.sources.filterIsInstance<Source.Own>().forEach { assertEquals(item.id, it.id) }
    }

    @Test
    fun noTwoSettingsReplaceTheSameResource() {
        val resources = Catalog.items.mapNotNull { it.store as? Overlay }.flatMap { it.resources }
        assertEquals(resources.toSet().size, resources.size)
    }

    @Test
    fun slidersReachBothEnds() = Catalog.items.filterIsInstance<Slider>().forEach {
        assertEquals(it.id, 0, (it.range.last - it.range.first) % it.step)
        assertTrue(it.id, it.start in it.range)
        assertEquals(it.id, it.range.last, it.position(it.stored(it.range.last)))
    }

    @Test
    fun shellCodeIsNeverAccepted() = Catalog.items.forEach { item ->
        listOf("1; reboot", "\$(reboot)", "'", "", "-5", "1e9", "NaN").forEach {
            assertFalse("${item.id} accepts $it", item.accepts(it))
        }
    }

    @Test
    fun choicesHaveDifferentValues() = Catalog.items.forEach {
        if (it is Choice) assertEquals(it.id, it.options.size, it.options.map { o -> o.value }.toSet().size)
        if (it is Toggle) assertFalse(it.id, it.on == it.off)
    }
}
