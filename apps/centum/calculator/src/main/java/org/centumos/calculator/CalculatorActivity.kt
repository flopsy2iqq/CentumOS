package org.centumos.calculator

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.Tabs
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.math.BigDecimal
import java.text.DecimalFormatSymbols

class CalculatorActivity : Activity() {
    private val settings by lazy { getSharedPreferences("calculator", MODE_PRIVATE) }
    private val point by lazy { DecimalFormatSymbols.getInstance(resources.configuration.locales[0]).decimalSeparator }
    private lateinit var tabs: Tabs
    private lateinit var field: EditText
    private lateinit var result: TextView
    private lateinit var past: LinearLayout
    private lateinit var pastScroll: ScrollView
    private lateinit var angle: TextView
    private lateinit var more: LinearLayout
    private var degrees = true
    private var answer = BigDecimal.ZERO

    /** The line was worked out, and the next digit begins a new one. */
    private var done = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        degrees = settings.getBoolean("degrees", true)
        answer = settings.getString("answer", null)?.toBigDecimalOrNull() ?: BigDecimal.ZERO
        tabs = Tabs(this, listOf(Tabs.Page(R.string.sums, R.drawable.ic_sum, ::sums), Tabs.Page(R.string.units, R.drawable.ic_units) { UnitsPage(this, settings, point).build() }))
        show(tabs.root)
        tabs.go(state?.getInt("tab") ?: 0)
        state?.getString("line")?.let { type(it, replace = true) }
        done = state?.getBoolean("done") == true
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tabs.now)
        if (::field.isInitialized) out.putString("line", field.text.toString())
        out.putBoolean("done", done)
    }

    private val lying get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun sums(): View {
        val page = if (lying) line() else column()
        val top = column().apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }
        past = column()
        pastScroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(column().apply { gravity = Gravity.BOTTOM; addView(past, wide()) })
        }
        top.addView(pastScroll, wide(0).apply { weight = 1f })
        field = EditText(this).apply {
            background = null
            gravity = Gravity.END
            setTextColor(getColor(R.color.text))
            textSize = 44f
            isSingleLine = true
            fontFeatureSettings = "tnum"
            setPadding(0, dp(8), 0, 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            // The own keys write here. The cursor stays, so that a mistake in the middle can be mended.
            showSoftInputOnFocus = false
            contentDescription = getString(R.string.line)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(text: android.text.Editable) = preview()
            })
        }
        top.addView(field, wide())
        result = text("", 24f, R.color.muted).apply {
            gravity = Gravity.END
            fontFeatureSettings = "tnum"
            minHeight = dp(40)
            setOnLongClickListener { copy(this.text.toString().removePrefix("= ")); true }
        }
        top.addView(result, wide())
        page.addView(top, if (lying) LinearLayout.LayoutParams(0, MATCH_PARENT, 1f) else wide(0).apply { weight = 1f })
        page.addView(keys(), if (lying) LinearLayout.LayoutParams(0, MATCH_PARENT, 1.2f) else wide())
        showPast()
        field.requestFocus()
        return page
    }

    private fun keys(): View {
        val all = column().apply { setPadding(dp(12), 0, dp(12), dp(4)) }
        more = line()
        for ((i, word) in listOf("sin", "cos", "tan", "ln", "log", "π", "e", "!", "²").withIndex()) more.addView(key(word, 15f, null, dp(40)) { type(if (word.length > 1) "$word(" else word) }, share(if (i == 0) 0 else dp(4)))
        angle = key("", 13f, null, dp(40)) {
            degrees = !degrees
            settings.edit().putBoolean("degrees", degrees).apply()
            bindAngle()
            preview()
        }
        more.addView(angle, share(dp(4)))
        all.addView(more, wide().apply { bottomMargin = dp(8) })
        bindAngle()
        val rows = listOf("C ( ) ÷", "7 8 9 ×", "4 5 6 −", "1 2 3 +", "0 $point % =", "√ ^ ans ⌫")
        // The order of a phone: digits in the middle, and the thumb reaches "=" and the rubber without a stretch.
        for (row in listOf(rows[5]) + rows.take(5)) {
            val view = line()
            for ((i, sign) in row.split(' ').withIndex()) {
                val kind = when {
                    sign == "=" -> R.color.text
                    sign[0].isDigit() || sign[0] == point -> R.color.card
                    else -> R.color.track
                }
                val high = if (lying) 40 else if (row == rows[5]) 48 else 64
                view.addView(key(sign, if (sign.length > 1) 17f else 26f, kind, dp(high)) { press(sign) }.apply {
                    when (sign) {
                        "⌫" -> { contentDescription = getString(R.string.rubber); setOnLongClickListener { clear(); true } }
                        "C" -> contentDescription = getString(R.string.clear)
                        "=" -> setTextColor(getColor(R.color.page))
                    }
                }, share(if (i == 0) 0 else dp(8)))
            }
            all.addView(view, wide().apply { bottomMargin = dp(8) })
        }
        return all
    }

    private fun key(sign: String, size: Float, color: Int?, high: Int, tap: () -> Unit) = text(sign, size).apply {
        gravity = Gravity.CENTER
        height = high
        setPadding(0, 0, 0, 0)
        background = pressable(if (color == null) Color.TRANSPARENT else getColor(color), 20)
        accessibilityDelegate = ButtonRole
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            tap()
        }
    }

    private fun bindAngle() {
        angle.text = if (degrees) "deg" else "rad"
        angle.contentDescription = getString(if (degrees) R.string.degrees else R.string.radians)
    }

    private fun clear() {
        field.setText("")
        done = false
    }

    private fun press(sign: String) {
        when (sign) {
            "C" -> clear()
            "⌫" -> {
                done = false
                val (from, to) = field.selectionStart to field.selectionEnd
                if (from != to) field.text.delete(from, to)
                else if (from > 0) {
                    // A whole word goes at once.
                    val word = Regex("""(asin|acos|atan|sin|cos|tan|ln|log|ans)\(?$""").find(field.text.subSequence(0, from))?.value?.length ?: 1
                    field.text.delete(from - word, from)
                }
            }
            "=" -> equals()
            else -> type(sign)
        }
    }

    private fun type(sign: String, replace: Boolean = false) {
        if (!::field.isInitialized) return
        if (replace) field.setText(sign).also { field.setSelection(field.length()) }
        else {
            // After a result a digit begins anew, and a sign goes on with the result.
            if (done && (sign[0].isDigit() || sign[0] == point || sign[0].isLetter() || sign[0] in "(√π")) field.setText("")
            val at = field.selectionStart.coerceAtLeast(0)
            val before = field.text.getOrNull(at - 1)
            val signs = "+−×÷^"
            if (sign[0] in signs && before != null && before in signs && !(sign == "−" && before in "×÷^")) field.text.replace(at - 1, field.selectionEnd, sign)
            else field.text.replace(at, field.selectionEnd.coerceAtLeast(at), sign)
        }
        done = false
    }

    private fun preview() {
        val soon = Sum.soon(field.text.toString(), degrees, answer)
        result.text = if (soon == null) "" else "= " + Sum.show(soon, point = point)
        result.setTextColor(getColor(R.color.muted))
        // Long lines get smaller before they have to slide.
        field.textSize = when (field.length()) { in 0..13 -> 44f; in 14..18 -> 34f; else -> 26f }
    }

    private fun equals() {
        val line = field.text.toString()
        if (line.isBlank() || done) return
        try {
            val value = Sum.of(line, degrees, answer)
            answer = value
            val shown = Sum.show(value, point = point)
            settings.edit().putString("answer", value.toString()).putString("past", (listOf("$line\t$shown") + history()).take(100).joinToString("\n")).apply()
            showPast()
            field.setText(shown.replace("\u00A0", ""))
            field.setSelection(field.length())
            val fraction = Sum.fraction(value)
            result.text = if (fraction == null) "" else "= ${fraction.first.toString().replace('-', '−')}/${fraction.second}"
            done = true
        } catch (e: Sum.Wrong) {
            result.text = getString(
                when (e.why) {
                    Sum.Why.SYNTAX -> R.string.wrong_line
                    Sum.Why.BY_ZERO -> R.string.by_zero
                    Sum.Why.NOT_REAL -> R.string.not_real
                    Sum.Why.TOO_LARGE -> R.string.too_large
                },
            )
            result.setTextColor(getColor(R.color.warning))
        }
    }

    // What was worked out before

    private fun history() = settings.getString("past", "")!!.split('\n').filter { '\t' in it }

    private fun showPast() {
        past.removeAllViews()
        for (one in history().take(40).asReversed()) {
            val (line, value) = one.split('\t')
            past.addView(column().apply {
                setPadding(dp(8), dp(6), dp(8), dp(6))
                background = pressable(Color.TRANSPARENT, 14)
                accessibilityDelegate = ButtonRole
                addView(text(line, 15f, R.color.muted).apply { gravity = Gravity.END }, wide())
                addView(text(value, 20f).apply { gravity = Gravity.END; fontFeatureSettings = "tnum" }, wide())
                setOnClickListener { type(value.replace("\u00A0", "")) }
                setOnLongClickListener { options(line, value); true }
            }, wide())
        }
        pastScroll.post { pastScroll.fullScroll(View.FOCUS_DOWN); field.requestFocus() }
    }

    private fun options(line: String, value: String) {
        AlertDialog.Builder(this).setItems(arrayOf(getString(R.string.copy), getString(R.string.again), getString(R.string.clear_past))) { _, i ->
            when (i) {
                0 -> copy(value)
                1 -> type(line, replace = true)
                else -> {
                    settings.edit().remove("past").apply()
                    showPast()
                }
            }
        }.show()
    }

    private fun copy(value: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, value.replace("\u00A0", "")))
    }
}

/** One value in all units of a quantity at once. */
class UnitsPage(private val home: Activity, private val settings: android.content.SharedPreferences, private val point: Char) {
    private var quantity = Quantity.entries.getOrElse(settings.getInt("quantity", 0)) { Quantity.LENGTH }
    private var from = quantity.units[1]
    private lateinit var field: EditText
    private lateinit var unit: TextView
    private lateinit var list: LinearLayout
    private lateinit var kinds: LinearLayout
    private val values = ArrayList<Pair<Measure, TextView>>()

    fun build(): View = home.run {
        val page = column()
        kinds = line().apply { setPadding(dp(16), dp(12), dp(16), dp(8)) }
        page.addView(android.widget.HorizontalScrollView(home).apply { isHorizontalScrollBarEnabled = false; addView(kinds) }, wide())
        val head = line().apply { background = shape(getColor(R.color.card), 22); setPadding(dp(20), dp(8), dp(20), dp(8)) }
        field = EditText(home).apply {
            background = null
            textSize = 36f
            setTextColor(getColor(R.color.text))
            fontFeatureSettings = "tnum"
            inputType = InputType.TYPE_CLASS_PHONE
            isSingleLine = true
            setText("1")
            contentDescription = getString(R.string.value)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(text: android.text.Editable) = write()
            })
        }
        head.addView(field, share())
        unit = text("", 17f, R.color.muted)
        head.addView(unit)
        page.addView(head, wide().apply { setMargins(dp(16), 0, dp(16), dp(10)) })
        list = column().apply { setPadding(dp(16), 0, dp(16), dp(12)) }
        page.addView(ScrollView(home).apply { addView(list); isVerticalScrollBarEnabled = false }, wide(0).apply { weight = 1f })
        pick(quantity)
        page
    }

    private fun pick(new: Quantity): Unit = home.run {
        quantity = new
        from = new.units[if (new == Quantity.HEAT || new == Quantity.FUEL) 0 else 1]
        settings.edit().putInt("quantity", new.ordinal).apply()
        kinds.removeAllViews()
        for (one in Quantity.entries) kinds.addView(text(getString(one.title), 14f, if (one == new) R.color.page else R.color.text).apply {
            gravity = Gravity.CENTER
            minHeight = dp(40)
            setPadding(dp(14), 0, dp(14), 0)
            background = pressable(getColor(if (one == new) R.color.text else R.color.card), 20)
            accessibilityDelegate = ButtonRole
            isSelected = one == new
            setOnClickListener { pick(one) }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        rows()
    }

    private fun rows(): Unit = home.run {
        list.removeAllViews()
        values.clear()
        unit.text = getString(from.name)
        for (measure in quantity.units) if (measure !== from) {
            val row = line().apply {
                minimumHeight = dp(56)
                setPadding(dp(20), 0, dp(20), 0)
                background = pressable(Color.TRANSPARENT, 18)
                accessibilityDelegate = ButtonRole
            }
            row.addView(text(getString(measure.name), 16f, R.color.muted), share())
            val value = text("", 20f).apply { fontFeatureSettings = "tnum"; gravity = Gravity.END }
            row.addView(value)
            values += measure to value
            // A tap turns the sum around: this one is what the person has now.
            row.setOnClickListener {
                val now = value.text.toString().replace("\u00A0", "")
                from = measure
                rows()
                if (now.isNotEmpty()) field.setText(now)
            }
            row.setOnLongClickListener {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, value.text.toString().replace("\u00A0", "")))
                Toast.makeText(home, R.string.copied, Toast.LENGTH_SHORT).show()
                true
            }
            list.addView(row, wide())
        }
        write()
    }

    private fun write() {
        // A sum works here too: 2*3.5
        val value = try { Sum.of(field.text.toString()) } catch (_: Sum.Wrong) { null }
        for ((measure, view) in values) view.text = value?.let { Units.convert(it, from, measure) }?.let { Sum.show(it, 8, point) }.orEmpty()
    }
}
