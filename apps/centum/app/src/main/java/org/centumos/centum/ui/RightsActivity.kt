package org.centumos.centum.ui

import android.app.Activity
import android.os.Bundle
import org.centumos.centum.R
import org.centumos.kit.wide

/** The rights that go beyond the usual ones. Android keeps them in many places, here they are on one page. */
class RightsActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        page(getString(R.string.l_rights)).addView(card(*Places.beside("rights").filter { it.exists(this) }.map { place -> link(place.icon, getString(place.title)) { open(place) }.view }.toTypedArray()), wide())
    }
}
