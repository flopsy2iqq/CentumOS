package org.centumos.centum.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.centumos.centum.R
import org.centumos.kit.ButtonRole
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide

/** A row that leads somewhere or tells a number. [note] is the small line below its name. */
class Link(val view: LinearLayout, val name: TextView, val note: TextView, val end: TextView) {
    fun tell(value: String) { note.text = value; note.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE }
}

fun Activity.link(icon: Int, title: CharSequence, note: String = "", end: String = "", act: (() -> Unit)? = null): Link {
    val row = line().apply { minimumHeight = dp(58); setPadding(dp(16), dp(8), dp(16), dp(8)) }
    if (icon != 0) row.addView(ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(getColor(R.color.muted))
        scaleType = ImageView.ScaleType.FIT_CENTER
    }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) })
    val name = text(title, 16f)
    val small = text("", 13f, R.color.muted).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    row.addView(column().apply { addView(name); addView(small) }, share())
    val value = text(end, 14f, R.color.muted).apply { gravity = Gravity.END; setPadding(dp(12), 0, 0, 0) }
    row.addView(value, LinearLayout.LayoutParams(-2, -2))
    if (act != null) {
        row.background = pressable(Color.TRANSPARENT, 20)
        row.accessibilityDelegate = ButtonRole
        row.setOnClickListener { act() }
    }
    return Link(row, name, small, value).apply { tell(note) }
}

fun Activity.card(vararg rows: View) = column().apply {
    background = shape(getColor(R.color.card), 20)
    rows.forEach { addView(it, wide()) }
}

fun Activity.small(title: Int) = text(getString(title), 13f, R.color.muted, bold = true).apply {
    setPadding(dp(16), dp(16), 0, dp(8))
    isAccessibilityHeading = true
}

fun Activity.open(place: Place) = open(place.intent(this))

fun Activity.open(intent: Intent) = try {
    startActivity(intent)
} catch (_: ActivityNotFoundException) {
    Toast.makeText(this, R.string.no_page, Toast.LENGTH_SHORT).show()
} catch (_: SecurityException) {
    Toast.makeText(this, R.string.no_page, Toast.LENGTH_SHORT).show()
}

/** A page with its name on top and its buttons at the bottom, where a thumb reaches them. */
fun Activity.page(title: CharSequence, vararg buttons: View): LinearLayout {
    val root = column()
    val page = column().apply { setPadding(dp(16), 0, dp(16), dp(16)) }
    page.addView(text(title, 24f, bold = true).apply { gravity = Gravity.CENTER; minHeight = dp(64); isAccessibilityHeading = true }, wide())
    root.addView(ScrollView(this).apply { id = R.id.page; addView(page); isVerticalScrollBarEnabled = false }, wide(0).apply { weight = 1f })
    val bottom = line().apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
    bottom.addView(button(R.string.back, ::finish), share())
    buttons.forEach { bottom.addView(it, share(dp(12))) }
    root.addView(bottom, wide())
    show(root)
    return page
}

/** Room for something that appears later. */
fun Activity.slot() = FrameLayout(this)
