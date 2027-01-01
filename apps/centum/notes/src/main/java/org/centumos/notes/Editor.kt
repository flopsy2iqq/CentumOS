package org.centumos.notes

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.Editable
import android.text.InputType
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan
import android.text.style.RelativeSizeSpan
import android.text.style.ReplacementSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.EditText
import org.centumos.kit.dp

/** A field for text that draws the signs of [Marks] as boxes and points. */
class Editor(context: Context) : EditText(context) {
    var onText: () -> Unit = {}
    private val muted = context.getColor(R.color.muted)
    private val ink = context.getColor(R.color.text)
    private val indent = context.dp(28)
    private var busy = false
    private var from = 0
    private var added = 0
    private var removed = 0

    private class Mine(val spans: List<Any>)

    init {
        background = null
        textSize = 17f
        setTextColor(ink)
        setHintTextColor(muted)
        setLineSpacing(0f, 1.22f)
        gravity = android.view.Gravity.TOP
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) {
                from = start
                added = count
                removed = before
            }

            override fun afterTextChanged(text: Editable) {
                if (busy) return
                val (start, count) = from to added
                if (isFocused && removed == 0 && count == 1) {
                    val change = if (text[start] == '\n') Marks.next(text, start + 1) else if (text[start] == ' ') Marks.typed(text, start + 1) else null
                    if (change != null) write(change)
                } else if (isFocused && removed == 1 && count == 0) {
                    // Without its space a sign means nothing, so both go together.
                    val line = Marks.start(text, start)
                    val sign = text.getOrNull(line)
                    if (start == line + 1 && (sign == Marks.OPEN || sign == Marks.DONE || sign == Marks.DOT) && Marks.sign(text, line) == null) write(Marks.Change(line, start, ""))
                }
                paint(text, start, start + count)
                onText()
            }
        })
    }

    private fun write(change: Marks.Change) {
        busy = true
        text.replace(change.from, change.to, change.with)
        busy = false
        // The first line may have changed, or the lines around.
        paint(text, change.from, change.from + change.with.length)
    }

    fun press(sign: Char) {
        val end = selectionEnd
        val length = text.length
        val change = Marks.press(text, selectionStart.coerceAtLeast(0), end.coerceAtLeast(0), sign)
        write(change)
        setSelection((end + text.length - length).coerceIn(change.from, text.length))
        onText()
    }

    fun fill(new: String) {
        busy = true
        setText(new)
        busy = false
        paint(text, 0, text.length)
    }

    /** Dresses only the lines that changed, so that a long note stays fast. */
    private fun paint(text: Editable, from: Int, to: Int) {
        var start = Marks.start(text, from.coerceAtMost(text.length))
        val last = Marks.end(text, to.coerceAtMost(text.length))
        for (old in text.getSpans(start, last, Mine::class.java)) {
            old.spans.forEach(text::removeSpan)
            text.removeSpan(old)
        }
        while (true) {
            val end = Marks.end(text, start)
            dress(text, start, end)
            if (end >= last) break
            start = end + 1
        }
    }

    private fun dress(text: Editable, start: Int, end: Int) {
        if (start == end) return
        val spans = ArrayList<Any>()
        fun set(span: Any, a: Int = start, b: Int = end) {
            if (a < b) {
                text.setSpan(span, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                spans += span
            }
        }
        val sign = Marks.sign(text, start)
        if (start == 0 && sign == null) {
            set(RelativeSizeSpan(1.45f))
            set(StyleSpan(android.graphics.Typeface.BOLD))
        } else if (text.startsWith("# ", start)) {
            set(RelativeSizeSpan(1.18f))
            set(StyleSpan(android.graphics.Typeface.BOLD))
            set(ForegroundColorSpan(muted), start, start + 1)
        }
        if (sign != null) {
            set(SignSpan(sign, indent, if (sign == Marks.OPEN) ink else muted, context.getColor(R.color.page), resources.displayMetrics.density), start, start + 2)
            set(LeadingMarginSpan.Standard(0, indent))
            // Boxes need room, or a finger ticks the neighbour.
            if (sign != Marks.DOT) set(LineHeightSpan.Standard(context.dp(34)))
        }
        if (sign == Marks.DONE) {
            set(StrikethroughSpan(), start + 2)
            set(ForegroundColorSpan(muted), start + 2)
        }
        if (spans.isNotEmpty()) text.setSpan(Mine(spans), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private var box = -1

    /** The start of the task whose box lies under the finger. */
    private fun boxAt(event: MotionEvent): Int {
        if (event.x > totalPaddingLeft + indent * 1.3f || layout == null) return -1
        val y = event.y - totalPaddingTop + scrollY
        if (y < 0 || y > layout.height) return -1
        val start = Marks.start(text, layout.getLineStart(layout.getLineForVertical(y.toInt())))
        return if (Marks.sign(text, start).let { it == Marks.OPEN || it == Marks.DONE }) start else -1
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) box = boxAt(event)
        if (box >= 0) {
            if (event.actionMasked == MotionEvent.ACTION_UP && boxAt(event) == box) {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                Marks.tick(text, box)?.let(::write)
                onText()
            }
            return true
        }
        return super.onTouchEvent(event)
    }

    /** Takes the place of the sign and the space after it. */
    private class SignSpan(private val sign: Char, private val wide: Int, color: Int, private val paper: Int, private val density: Float) : ReplacementSpan() {
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 1.5f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val hook = Path()

        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, metrics: Paint.FontMetricsInt?) = wide

        override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val middle = y + (paint.ascent() + paint.descent()) / 2
            val centre = x + 9 * density
            if (sign == Marks.DOT) {
                pen.style = Paint.Style.FILL
                canvas.drawCircle(centre, middle, 2.5f * density, pen)
                return
            }
            val done = sign == Marks.DONE
            pen.style = if (done) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
            canvas.drawCircle(centre, middle, 8 * density, pen)
            if (!done) return
            val color = pen.color
            pen.style = Paint.Style.STROKE
            pen.color = paper
            hook.rewind()
            hook.moveTo(centre - 3.6f * density, middle + 0.2f * density)
            hook.lineTo(centre - 1 * density, middle + 2.8f * density)
            hook.lineTo(centre + 3.8f * density, middle - 2.8f * density)
            canvas.drawPath(hook, pen)
            pen.color = color
        }
    }
}
