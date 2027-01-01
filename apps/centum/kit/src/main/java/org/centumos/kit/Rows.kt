package org.centumos.kit

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.Switch

/** Cards with rows for the settings of an app. The values live in [store]. */
class Rows(private val activity: Activity, private val store: SharedPreferences, private val changed: () -> Unit = {}) {
    private val page = activity.column()

    fun into(parent: LinearLayout) = parent.addView(page, wide())

    fun card(title: Int? = null, build: Card.() -> Unit) {
        if (title != null) page.addView(activity.text(activity.getString(title), 13f, R.color.muted, bold = true).apply {
            setPadding(activity.dp(16), activity.dp(16), activity.dp(16), activity.dp(8))
            isAccessibilityHeading = true
        })
        page.addView(Card().apply(build).view, wide(top = if (title == null) activity.dp(12) else 0))
    }

    inner class Card {
        val view = activity.column().apply { background = activity.shape(activity.getColor(R.color.card), 20) }

        private fun row(title: CharSequence, note: CharSequence?): Pair<LinearLayout, LinearLayout> {
            if (view.childCount > 0) view.addView(View(activity).apply {
                setBackgroundColor(activity.getColor(R.color.divider))
            }, wide(activity.dp(1)).apply { marginStart = activity.dp(16); marginEnd = activity.dp(16) })
            val row = activity.column().apply {
                setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(12))
                minimumHeight = activity.dp(54)
                gravity = Gravity.CENTER_VERTICAL
            }
            val head = activity.line()
            val words = activity.column()
            words.addView(activity.text(title, 16f))
            if (note != null) words.addView(activity.text(note, 13f, R.color.muted))
            head.addView(words, share())
            row.addView(head, wide())
            view.addView(row, wide())
            return row to head
        }

        fun toggle(key: String, default: Boolean, title: Int, note: Int? = null) {
            val (row, head) = row(activity.getString(title), note?.let(activity::getString))
            val switch = Switch(activity).apply {
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                isChecked = store.getBoolean(key, default)
            }
            head.addView(switch, LinearLayout.LayoutParams(WRAP_CONTENT, activity.dp(32)))
            row.background = activity.pressable(Color.TRANSPARENT, 20)
            row.accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.Switch"
                    info.isCheckable = true
                    info.isChecked = switch.isChecked
                }
            }
            row.setOnClickListener {
                switch.isChecked = !switch.isChecked
                store.edit().putBoolean(key, switch.isChecked).apply()
                changed()
            }
        }

        /** Up to four short options stand side by side, more open a list. */
        fun choice(key: String, default: Int, title: Int, options: List<Pair<Int, String>>, note: Int? = null) {
            if (options.none { it.first == default }) return
            val (row, head) = row(activity.getString(title), note?.let(activity::getString))
            fun now() = store.getInt(key, default).let { value -> options.indexOfFirst { it.first == value } }.coerceAtLeast(0)
            fun set(i: Int) {
                store.edit().putInt(key, options[i].first).apply()
                changed()
            }
            if (options.size > 4) {
                val value = activity.text(options[now()].second, 14f, R.color.accent).apply { setPadding(activity.dp(12), 0, 0, 0) }
                head.addView(value, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                row.background = activity.pressable(Color.TRANSPARENT, 20)
                row.accessibilityDelegate = ButtonRole
                row.setOnClickListener {
                    AlertDialog.Builder(activity).setTitle(title)
                        .setSingleChoiceItems(options.map { it.second }.toTypedArray(), now()) { dialog, i ->
                            dialog.dismiss()
                            set(i)
                            value.text = options[i].second
                        }.show()
                }
                return
            }
            val bar = activity.line().apply { background = activity.shape(activity.getColor(R.color.track), 12) }
            val cells = options.map { (_, name) ->
                activity.text(name, 14f).apply {
                    gravity = Gravity.CENTER
                    minHeight = activity.dp(44)
                    setPadding(activity.dp(4), 0, activity.dp(4), 0)
                    accessibilityDelegate = ButtonRole
                    bar.addView(this, share())
                }
            }
            fun paint() = cells.forEachIndexed { i, cell ->
                val selected = i == now()
                cell.isSelected = selected
                cell.background = activity.pressable(if (selected) activity.getColor(R.color.accent) else Color.TRANSPARENT, 12)
                cell.setTextColor(activity.getColor(if (selected) R.color.on_accent else R.color.text))
            }
            cells.forEachIndexed { i, cell -> cell.setOnClickListener { set(i); paint() } }
            paint()
            row.addView(bar, wide(top = activity.dp(8)))
        }

        fun action(title: CharSequence, note: CharSequence? = null, onClick: () -> Unit) {
            val (row, _) = row(title, note)
            row.background = activity.pressable(Color.TRANSPARENT, 20)
            row.accessibilityDelegate = ButtonRole
            row.setOnClickListener { onClick() }
        }
    }
}
