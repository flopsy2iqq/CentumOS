package org.centumos.kit

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout

fun EditText.onText(tell: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
    override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
    override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
    override fun afterTextChanged(text: Editable) = tell(text.toString())
})

fun Context.searchField(title: Int, tell: (String) -> Unit) = EditText(this).apply {
    hint = getString(title)
    setHintTextColor(getColor(R.color.muted))
    setTextColor(getColor(R.color.text))
    textSize = 16f
    isSingleLine = true
    background = shape(getColor(R.color.card), 26)
    setPadding(dp(20), 0, dp(20), 0)
    minHeight = dp(52)
    onText(tell)
}

/** A row of words that slides sideways. One of them can be chosen. */
class Chips(private val context: Context, private val onPick: (Int) -> Unit) {
    private val line = context.line().apply { setPadding(context.dp(16), 0, context.dp(16), 0) }
    val view = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(line)
    }

    fun show(words: List<String>, chosen: Int) {
        line.removeAllViews()
        words.forEachIndexed { i, word ->
            val on = i == chosen
            line.addView(context.text(word, 14f, if (on) R.color.page else R.color.text).apply {
                gravity = Gravity.CENTER
                minHeight = context.dp(40)
                setPadding(context.dp(14), 0, context.dp(14), 0)
                background = context.pressable(context.getColor(if (on) R.color.text else R.color.card), 20)
                accessibilityDelegate = ButtonRole
                isSelected = on
                setOnClickListener { onPick(i) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = context.dp(8) })
        }
    }
}
