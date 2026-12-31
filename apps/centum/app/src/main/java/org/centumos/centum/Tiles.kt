package org.centumos.centum

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.centumos.centum.core.Catalog
import org.centumos.centum.core.Choice
import org.centumos.centum.core.Engine
import org.centumos.centum.core.RootShell

/** A shade tile for one setting. Android starts it only while the shade is open. */
abstract class SettingTile(private val id: String) : TileService() {
    private val item get() = Catalog.item(id)

    /** The value after a tap, or null to go back to the original one. */
    abstract fun next(value: String): String?

    override fun onStartListening() = centum.background({ value(it) }, ::show)

    override fun onClick() = centum.background({ engine ->
        val next = next(value(engine))
        if (next == null) engine.reset(item) else engine.apply(item, next)
        value(engine)
    }, ::show)

    private fun value(engine: Engine) = engine.state(item, engine.snapshot()).value

    private fun show(value: String) {
        val tile = qsTile ?: return
        tile.state = if (value == item.default) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        (item as? Choice)?.options?.find { it.value == value }?.let { tile.subtitle = getString(it.title) }
        tile.updateTile()
    }
}

class ModeTile : SettingTile("mode") {
    override fun next(value: String) = when (value) {
        "eco" -> "balance"
        "balance" -> "max"
        else -> "eco"
    }
}

class AdBlockTile : SettingTile("dns") {
    override fun next(value: String) = if (value == ADGUARD) null else ADGUARD

    private companion object {
        const val ADGUARD = "dns.adguard-dns.com"
    }
}

class MonoTile : SettingTile("mono") {
    override fun next(value: String) = if (value == "1") "0" else "1"
}

/** Moves mobile data to the other SIM card. */
class SimTile : TileService() {
    override fun onStartListening() = centum.background({ run("show") }, ::show)

    override fun onClick() = centum.background({ run("next") }, ::show)

    private fun run(command: String): String {
        val output = RootShell.run(RootShell.tool("SimTool", command))
        return if (output.ok) output.text.trim() else ""
    }

    private fun show(answer: String) {
        val tile = qsTile ?: return
        val cards = answer.substringBefore(' ').toIntOrNull() ?: 0
        tile.state = if (cards > 1) Tile.STATE_ACTIVE else Tile.STATE_UNAVAILABLE
        tile.subtitle = answer.substringAfter(' ', "")
        tile.updateTile()
    }
}
