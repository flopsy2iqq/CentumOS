package org.centumos.sound

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class SoundTile : TileService() {
    override fun onStartListening() = show()

    override fun onClick() {
        Store(this).run { on = !on }
        SoundService.update(this)
        show()
    }

    private fun show() {
        qsTile?.apply {
            state = if (Store(this@SoundTile).on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }
}
