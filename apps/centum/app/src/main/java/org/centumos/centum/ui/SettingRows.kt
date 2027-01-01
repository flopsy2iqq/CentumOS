package org.centumos.centum.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Choice
import org.centumos.centum.core.ColorPick
import org.centumos.centum.core.Cost
import org.centumos.centum.core.Engine
import org.centumos.centum.core.Item
import org.centumos.centum.core.ItemState
import org.centumos.centum.core.Slider
import org.centumos.centum.core.Toggle
import org.centumos.kit.ButtonRole
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.text
import org.centumos.kit.wide

/** Builds rows for settings and keeps them in step with the system. */
class SettingRows(private val activity: Activity) {
    private val app = activity.centum
    private val rows = ArrayList<Pair<Item, (ItemState) -> Unit>>()

    fun clear() = rows.clear()

    fun card(items: List<Item>): View = activity.column().apply {
        background = activity.shape(activity.getColor(R.color.card), 20)
        items.forEachIndexed { i, item ->
            if (i > 0) addView(divider())
            addView(row(item))
        }
    }

    /** Shows the last known values. Call after the snapshot changes. */
    fun bind() {
        val snapshot = app.snapshot ?: return
        rows.forEach { (item, show) -> show(app.engine.state(item, snapshot)) }
    }

    private fun divider() = View(activity).apply {
        setBackgroundColor(activity.getColor(R.color.divider))
        layoutParams = wide(activity.dp(1)).apply { marginStart = activity.dp(16); marginEnd = activity.dp(16) }
    }

    private fun row(item: Item): View {
        val row = activity.column()
        row.setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(12))
        val head = activity.line()
        val words = activity.column()
        words.addView(activity.text(activity.getString(item.title), 16f))
        val note = activity.text("", 13f, R.color.muted)
        words.addView(note)
        head.addView(words, share())
        row.addView(head, wide())

        val undo = activity.text(activity.getString(R.string.undo), 13f, R.color.accent, bold = true).apply {
            minHeight = activity.dp(48)
            gravity = Gravity.CENTER
            setPadding(activity.dp(12), 0, activity.dp(12), 0)
            contentDescription = activity.getString(R.string.undo) + ": " + activity.getString(item.title)
            accessibilityDelegate = ButtonRole
            setOnClickListener { change { it.reset(item) } }
        }
        head.addView(undo, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

        val showValue = when (item) {
            is Toggle -> toggle(item, row, head)
            is Choice -> if (item.options.size <= 3) segments(item, row) else list(item, row, head)
            is Slider -> slider(item, row, head)
            is ColorPick -> colors(item, row)
        }
        rows += item to { state ->
            val lines = listOfNotNull(
                item.summary?.let(activity::getString),
                activity.getString(R.string.cost_small).takeIf { item.cost == Cost.SMALL },
                activity.getString(R.string.missing).takeIf { !state.available },
            )
            note.text = lines.joinToString("\n")
            note.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
            undo.visibility = if (state.changed) View.VISIBLE else View.GONE
            row.alpha = if (state.available) 1f else 0.45f
            showValue(state)
        }
        return row
    }

    private fun apply(item: Item, value: String) = change { it.apply(item, value) }

    private fun change(work: (Engine) -> String?) = app.change(work) { error ->
        if (error != null) {
            Toast.makeText(activity, activity.getString(R.string.failed, error), Toast.LENGTH_LONG).show()
        }
        bind()
    }

    private fun toggle(item: Toggle, row: View, head: LinearLayout): (ItemState) -> Unit {
        val switch = Switch(activity).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        head.addView(switch, LinearLayout.LayoutParams(WRAP_CONTENT, activity.dp(32)))
        row.background = activity.pressable(Color.TRANSPARENT, 20)
        row.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Switch"
                info.isCheckable = true
                info.isChecked = switch.isChecked
            }
        }
        row.setOnClickListener {
            switch.isChecked = !switch.isChecked
            apply(item, if (switch.isChecked) item.on else item.off)
        }
        return { state ->
            switch.isChecked = state.value == item.on
            row.isEnabled = state.available
            switch.isEnabled = state.available
        }
    }

    private fun segments(item: Choice, row: LinearLayout): (ItemState) -> Unit {
        val bar = activity.line().apply { background = activity.shape(activity.getColor(R.color.track), 12) }
        val cells = item.options.map { option ->
            activity.text(activity.getString(option.title), 14f).apply {
                gravity = Gravity.CENTER
                minHeight = activity.dp(44)
                setPadding(activity.dp(4), 0, activity.dp(4), 0)
                accessibilityDelegate = ButtonRole
                setOnClickListener { apply(item, option.value) }
                bar.addView(this, share())
            }
        }
        row.addView(bar, wide(top = activity.dp(8)))
        return { state ->
            cells.forEachIndexed { i, cell ->
                val selected = item.options[i].value == state.value
                cell.isSelected = selected
                cell.isEnabled = state.available
                cell.background = activity.pressable(if (selected) activity.getColor(R.color.accent) else Color.TRANSPARENT, 12)
                cell.setTextColor(activity.getColor(if (selected) R.color.on_accent else R.color.text))
            }
        }
    }

    private fun list(item: Choice, row: LinearLayout, head: LinearLayout): (ItemState) -> Unit {
        val value = activity.text("", 14f, R.color.accent).apply {
            gravity = Gravity.END
            maxWidth = activity.dp(150)
            setPadding(activity.dp(12), 0, 0, 0)
        }
        head.addView(value, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        row.background = activity.pressable(Color.TRANSPARENT, 20)
        row.accessibilityDelegate = ButtonRole
        var current = item.default
        row.setOnClickListener {
            val names = item.options.map { activity.getString(it.title) }.toTypedArray()
            AlertDialog.Builder(activity).setTitle(item.title)
                .setSingleChoiceItems(names, item.options.indexOfFirst { it.value == current }) { dialog, i ->
                    dialog.dismiss()
                    apply(item, item.options[i].value)
                }.show()
        }
        return { state ->
            current = state.value
            row.isEnabled = state.available
            value.text = item.options.find { it.value == state.value }?.let { activity.getString(it.title) } ?: state.value
        }
    }

    private fun slider(item: Slider, row: LinearLayout, head: LinearLayout): (ItemState) -> Unit {
        val value: TextView = activity.text("", 14f, R.color.accent).apply { setPadding(activity.dp(12), 0, 0, 0) }
        head.addView(value, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        fun position(progress: Int) = item.range.first + progress * item.step
        val seek = SeekBar(activity).apply {
            max = (item.range.last - item.range.first) / item.step
            contentDescription = activity.getString(item.title)
            setPadding(activity.dp(12), 0, activity.dp(12), 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, byUser: Boolean) {
                    value.text = activity.getString(item.unit, position(progress))
                    // Keyboard and screen reader steps come without a touch, so nothing would report their end.
                    if (byUser && !bar.isPressed) apply(item, item.stored(position(progress)))
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = apply(item, item.stored(position(bar.progress)))
            })
        }
        row.addView(seek, wide(activity.dp(44), activity.dp(4)))
        return { state ->
            val now = item.position(state.value)
            seek.progress = (now - item.range.first) / item.step
            seek.isEnabled = state.available
            value.text = activity.getString(item.unit, now)
        }
    }

    private fun colors(item: ColorPick, row: LinearLayout): (ItemState) -> Unit {
        val line = activity.line()
        val dots = item.palette.map { option ->
            View(activity).apply {
                contentDescription = activity.getString(option.title)
                accessibilityDelegate = ButtonRole
                setOnClickListener { apply(item, option.value) }
                val cell = activity.line().apply { gravity = Gravity.CENTER }
                cell.addView(this, LinearLayout.LayoutParams(activity.dp(32), activity.dp(32)))
                line.addView(cell, LinearLayout.LayoutParams(0, activity.dp(48), 1f))
            }
        }
        row.addView(line, wide(top = activity.dp(8)))
        return { state ->
            dots.forEachIndexed { i, dot ->
                val option = item.palette[i]
                dot.isEnabled = state.available
                dot.isSelected = option.value.equals(state.value, ignoreCase = true)
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    color = ColorStateList.valueOf(Color.parseColor("#" + option.value))
                    if (dot.isSelected) setStroke(activity.dp(3), activity.getColor(R.color.text))
                }
            }
        }
    }
}
