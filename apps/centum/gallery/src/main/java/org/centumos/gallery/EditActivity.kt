package org.centumos.gallery

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.centumos.kit.Chips
import org.centumos.kit.Dial
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.hypot

/** A line that a finger drew. The points are parts of the picture from 0 to 1, so they fit every size. */
class Stroke(val hides: Boolean, val color: Int, /** A part of the width. */ val width: Float) {
    val points = ArrayList<Float>()
}

/** Everything that was done to a picture. The file itself never changes: the result is a new one. */
data class Edit(val cut: Cut = Cut(), val tone: Tone = Tone(), val strokes: List<Stroke> = emptyList()) {
    val nothing get() = cut.nothing && tone.nothing && strokes.isEmpty()

    /** From the points of the file to the points of the result. */
    fun matrix(w: Int, h: Int): Matrix {
        val (wide, high) = cut.sides(w, h)
        val matrix = Matrix()
        matrix.postTranslate(-w / 2f, -h / 2f)
        // The mirror works on what the person sees, so it comes after the turns.
        matrix.postRotate(cut.turns * 90f)
        if (cut.mirror) matrix.postScale(-1f, 1f)
        matrix.postTranslate(wide / 2f, high / 2f)
        val (x, y) = (cut.left + cut.right) / 2 * wide to (cut.top + cut.bottom) / 2 * high
        matrix.postRotate(cut.angle, x, y)
        cut.scale(wide.toFloat(), high.toFloat()).let { matrix.postScale(it, it, x, y) }
        return matrix
    }

    fun draw(source: Bitmap): Bitmap {
        val drawn = if (strokes.isEmpty()) source else source.copy(Bitmap.Config.ARGB_8888, true).also { paint(Canvas(it), source) }
        val (wide, high) = cut.sides(source.width, source.height)
        val (w, h) = ((cut.right - cut.left) * wide).toInt().coerceAtLeast(1) to ((cut.bottom - cut.top) * high).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val matrix = matrix(source.width, source.height).apply { postTranslate(-cut.left * wide, -cut.top * high) }
        Canvas(out).drawBitmap(drawn, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        if (drawn !== source) drawn.recycle()
        toned(out)
        return out
    }

    private fun toned(picture: Bitmap) {
        if (tone.nothing) return
        val w = picture.width
        // Four hands, and never more than a strip of the large picture in the memory.
        val rows = 64
        val next = java.util.concurrent.atomic.AtomicInteger()
        List(4) {
            thread {
                val strip = IntArray(w * rows)
                while (true) {
                    val y = next.getAndAdd(rows)
                    if (y >= picture.height) break
                    val n = minOf(rows, picture.height - y)
                    picture.getPixels(strip, 0, w, 0, y, w, n)
                    tone.apply(strip, 0, w * n)
                    picture.setPixels(strip, 0, w, 0, y, w, n)
                }
            }
        }.forEach { it.join() }
    }

    private fun paint(canvas: Canvas, source: Bitmap) {
        val (w, h) = source.width.toFloat() to source.height.toFloat()
        val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        // Large squares, so that letters and faces cannot be guessed. Each square is the colour of a few points only.
        val squares by lazy {
            val n = 26
            val tiny = Bitmap.createScaledBitmap(source, n, (n * h / w).toInt().coerceAtLeast(1), true)
            BitmapShader(tiny, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_NEAREST; setLocalMatrix(Matrix().apply { setScale(w / tiny.width, h / tiny.height) }) }
        }
        for (one in strokes) {
            brush.shader = if (one.hides) squares else null
            brush.color = if (one.hides) -1 else one.color
            brush.strokeWidth = one.width * w
            val path = Path()
            for (i in one.points.indices step 2) if (i == 0) path.moveTo(one.points[0] * w, one.points[1] * h) else path.lineTo(one.points[i] * w, one.points[i + 1] * h)
            if (one.points.size == 2) path.lineTo(one.points[0] * w + 0.1f, one.points[1] * h)
            canvas.drawPath(path, brush)
        }
    }
}

/** Cuts and turns, changes light and colours, draws and hides. */
class EditActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val uri: Uri by lazy { intent.data!! }
    private val history = ArrayList<Edit>()
    private var edit = Edit()
    private var source: Bitmap? = null
    private lateinit var stage: Stage
    private lateinit var panel: FrameLayout
    private lateinit var tools: Chips
    private lateinit var save: TextView
    private lateinit var back: View
    private var mode = CUT
    private var knob = 0
    private var ratio = 0
    private var brush = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (intent.data == null) return finish()
        val root = column()
        stage = Stage()
        root.addView(stage, wide(0).apply { weight = 1f; setMargins(dp(12), dp(12), dp(12), dp(8)) })
        panel = FrameLayout(this)
        root.addView(panel, wide(dp(140)))
        tools = Chips(this) { mode = it; fill() }
        root.addView(tools.view, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(4) })
        val foot = line().apply { setPadding(dp(16), dp(10), dp(16), dp(12)) }
        foot.addView(button(R.string.cancel) { leave() }, share())
        back = icon(R.drawable.ic_undo, R.string.undo) { if (history.isNotEmpty()) { edit = history.removeAt(history.size - 1); fill() } }
        foot.addView(back, LinearLayout.LayoutParams(dp(56), dp(48)))
        save = button(R.string.save_copy) { save() }
        foot.addView(save, share())
        root.addView(foot, wide())
        show(root)
        fill()
        worker.execute {
            val picture = runCatching { Actions.decode(this, uri, 1400) }.onFailure { Log.w("CentumGallery", "A picture does not open", it) }.getOrNull()
            main.post {
                if (picture == null) { Actions(this, Library(this)).say(R.string.not_opened); finish() } else {
                    source = picture
                    fill()
                }
            }
        }
    }

    /** Remembers the state before a change, so that it can be taken back. */
    private fun before() {
        if (history.lastOrNull() !== edit) history += edit
    }

    private fun fill() {
        tools.show(listOf(R.string.cut, R.string.light, R.string.draw).map(::getString), mode)
        panel.removeAllViews()
        panel.addView(when (mode) { CUT -> cutPanel(); LIGHT -> lightPanel(); else -> drawPanel() })
        bind()
    }

    private fun bind() {
        back.isEnabled = history.isNotEmpty()
        back.alpha = if (back.isEnabled) 1f else 0.3f
        save.isEnabled = !edit.nothing && source != null
        save.alpha = if (save.isEnabled) 1f else 0.4f
        stage.render()
    }

    private val ratios = listOf(null, 1f, 4 / 3f, 3 / 4f, 16 / 9f, 9 / 16f)

    private fun cutPanel(): View {
        val page = column()
        val row = line().apply { setPadding(dp(8), 0, 0, 0) }
        row.addView(icon(R.drawable.ic_turn, R.string.turn) { before(); edit = edit.copy(cut = edit.cut.turned()); ratio = 0; fill() })
        row.addView(icon(R.drawable.ic_mirror, R.string.mirror) { before(); edit = edit.copy(cut = edit.cut.mirrored()); fill() })
        val shapes = Chips(this) { i ->
            val one = source ?: return@Chips
            before()
            ratio = i
            val (w, h) = edit.cut.sides(one.width, one.height)
            edit = edit.copy(cut = if (i == 0) edit.cut.copy(left = 0f, top = 0f, right = 1f, bottom = 1f) else edit.cut.shaped(ratios[i], w.toFloat(), h.toFloat()))
            fill()
        }
        shapes.show(listOf(getString(R.string.free), "1:1", "4:3", "3:4", "16:9", "9:16"), ratio)
        row.addView(shapes.view, share())
        page.addView(row, wide(dp(52)))
        page.addView(dial(-45f, 45f, 1f, edit.cut.angle, { "${Math.round(it)}°" }) { edit = edit.copy(cut = edit.cut.copy(angle = it)) }, wide(dp(84)))
        return page
    }

    private fun dial(from: Float, to: Float, step: Float, now: Float, name: (Float) -> String, change: (Float) -> Unit): View {
        var held = false
        return Dial(this, getColor(R.color.text)).apply {
            show(Math.round((to - from) / step) + 1, Math.round((now - from) / step), if (step == 1f) 5 else 10) { name(from + it * step) }
            onPick = { i ->
                if (!held) { before(); held = true }
                // The middle is nothing at all, and not almost nothing.
                change((from + i * step).let { if (abs(it) < step / 2) 0f else it })
                bind()
            }
            onRest = { held = false }
        }
    }

    private fun lightPanel(): View {
        val page = column()
        val names = listOf(R.string.auto, R.string.light, R.string.contrast, R.string.shadows, R.string.highlights, R.string.warmth, R.string.colour)
        val values = listOf<(Tone) -> Float>({ 0f }, Tone::light, Tone::contrast, Tone::shadows, Tone::highlights, Tone::warmth, Tone::colour)
        val chips = Chips(this) { i ->
            if (i == 0) {
                val one = source ?: return@Chips
                before()
                val small = Bitmap.createScaledBitmap(one, 160, 120, true)
                edit = edit.copy(tone = Tone.auto(IntArray(160 * 120).also { small.getPixels(it, 0, 160, 0, 0, 160, 120) }))
                if (knob == 0) knob = 1
            } else knob = i
            fill()
        }
        if (knob == 0) knob = 1
        chips.show(names.mapIndexed { i, name -> getString(name) + (values[i](edit.tone).let { if (it == 0f) "" else "  " + percent(it) }) }, knob)
        page.addView(chips.view, wide(dp(52)))
        page.addView(dial(-1f, 1f, 0.02f, values[knob](edit.tone), ::percent) { new ->
            edit = edit.copy(tone = edit.tone.run {
                when (knob) { 1 -> copy(light = new); 2 -> copy(contrast = new); 3 -> copy(shadows = new); 4 -> copy(highlights = new); 5 -> copy(warmth = new); else -> copy(colour = new) }
            })
        }, wide(dp(84)))
        return page
    }

    private fun percent(part: Float) = Math.round(part * 100).let { if (it > 0) "+$it" else "$it" }

    private val inks = listOf(0, 0xFFE0443A.toInt(), 0xFFFFD23F.toInt(), 0xFFFFFFFF.toInt(), 0xFF17181B.toInt())

    private fun drawPanel(): View {
        val page = column()
        val chips = Chips(this) { brush = it; fill() }
        chips.show(listOf(R.string.hide_it, R.string.red, R.string.yellow, R.string.white, R.string.black).map(::getString), brush)
        page.addView(chips.view, wide(dp(52)))
        page.addView(text(getString(if (brush == 0) R.string.hide_note else R.string.draw_note), 14f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(dp(24), dp(12), dp(24), 0) }, wide())
        return page
    }

    private fun leave() {
        if (edit.nothing) return finish()
        AlertDialog.Builder(this).setMessage(R.string.leave).setPositiveButton(R.string.leave_yes) { _, _ -> finish() }.setNegativeButton(R.string.stay, null).show()
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() = leave()

    private fun save() {
        val work = edit
        save.isEnabled = false
        save.setText(R.string.saving)
        worker.execute {
            val saved = runCatching {
                val full = Actions.decode(this, uri, 9000)
                val out = work.draw(full)
                full.recycle()
                save(this, out, intent.getStringExtra("name").orEmpty().substringBeforeLast('.').ifEmpty { "Picture" } + "-" + getString(R.string.edited), intent.getLongExtra("date", 0), uri)
            }.onFailure { Log.w("CentumGallery", "The picture was not saved", it) }
            main.post {
                val actions = Actions(this, Library(this))
                if (saved.isSuccess) { actions.say(R.string.copy_saved); finish() } else { actions.say(R.string.not_saved); save.setText(R.string.save_copy); save.isEnabled = true }
            }
        }
    }

    /** The picture, the frame around it and the finger on them. */
    inner class Stage : View(this) {
        private var shown: Bitmap? = null
        private val matrix = Matrix()
        private val back = Matrix()
        private val frame = RectF()
        private val whole = RectF()
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val dim = Paint()
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private var running = false
        private var again = false
        private var stroke: Stroke? = null
        private var grip = 0
        private var lastX = 0f
        private var lastY = 0f

        init { contentDescription = getString(R.string.picture) }

        /** While the person turns a dial, only the newest state is worked out. */
        fun render() {
            invalidate()
            val picture = source ?: return
            if (running) { again = true; return }
            running = true
            // The frame is moved over the whole picture, so that one sees what is cut away.
            val work = if (mode == CUT) edit.copy(cut = edit.cut.copy(left = 0f, top = 0f, right = 1f, bottom = 1f, angle = 0f)) else edit
            worker.execute {
                val new = runCatching { work.draw(picture) }.getOrNull()
                main.post {
                    running = false
                    shown = new ?: shown
                    invalidate()
                    if (again) { again = false; render() }
                }
            }
        }

        private fun place(w: Float, h: Float) {
            val side = dp(if (mode == CUT) 16 else 0)
            val part = minOf((width - 2 * side) / w, (height - 2 * side) / h)
            whole.set((width - w * part) / 2, (height - h * part) / 2, (width + w * part) / 2, (height + h * part) / 2)
        }

        override fun onDraw(canvas: Canvas) {
            val picture = shown ?: return
            place(picture.width.toFloat(), picture.height.toFloat())
            if (mode != CUT) {
                canvas.drawBitmap(picture, null, whole, paint)
                return
            }
            val cut = edit.cut
            frame.set(whole.left + cut.left * whole.width(), whole.top + cut.top * whole.height(), whole.left + cut.right * whole.width(), whole.top + cut.bottom * whole.height())
            val scale = cut.scale(whole.width(), whole.height())
            canvas.save()
            canvas.rotate(cut.angle, frame.centerX(), frame.centerY())
            canvas.scale(scale, scale, frame.centerX(), frame.centerY())
            canvas.drawBitmap(picture, null, whole, paint)
            canvas.restore()
            dim.color = getColor(R.color.page) and 0xFFFFFF or (0xC8 shl 24)
            canvas.save()
            canvas.clipOutRect(frame)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
            canvas.restore()
            val d = resources.displayMetrics.density
            ink.color = 0x66FFFFFF
            ink.strokeWidth = d
            for (k in 1..2) {
                canvas.drawLine(frame.left + frame.width() * k / 3, frame.top, frame.left + frame.width() * k / 3, frame.bottom, ink)
                canvas.drawLine(frame.left, frame.top + frame.height() * k / 3, frame.right, frame.top + frame.height() * k / 3, ink)
            }
            ink.color = getColor(R.color.text)
            ink.strokeWidth = d * 1.2f
            canvas.drawRect(frame, ink)
            ink.strokeWidth = d * 3.4f
            val long = dp(18).toFloat()
            for ((x, a) in listOf(frame.left to 1, frame.right to -1)) for ((y, b) in listOf(frame.top to 1, frame.bottom to -1)) {
                canvas.drawLine(x, y, x + a * long, y, ink)
                canvas.drawLine(x, y, x, y + b * long, ink)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (shown == null) return false
            parent?.requestDisallowInterceptTouchEvent(true)
            if (mode == CUT) frame(event) else if (mode == DRAW) draw(event)
            return true
        }

        /** Corners, sides, or the whole frame. */
        private fun frame(event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val near = dp(34)
                    grip = 0
                    if (abs(event.x - frame.left) < near && event.y > frame.top - near && event.y < frame.bottom + near) grip = grip or LEFT
                    else if (abs(event.x - frame.right) < near && event.y > frame.top - near && event.y < frame.bottom + near) grip = grip or RIGHT
                    if (abs(event.y - frame.top) < near && event.x > frame.left - near && event.x < frame.right + near) grip = grip or TOP
                    else if (abs(event.y - frame.bottom) < near && event.x > frame.left - near && event.x < frame.right + near) grip = grip or BOTTOM
                    if (grip == 0 && frame.contains(event.x, event.y)) grip = MOVE
                    if (grip != 0) before()
                    lastX = event.x
                    lastY = event.y
                }
                MotionEvent.ACTION_MOVE -> if (grip != 0) {
                    val (dx, dy) = (event.x - lastX) / whole.width() to (event.y - lastY) / whole.height()
                    lastX = event.x
                    lastY = event.y
                    edit = edit.copy(cut = moved(edit.cut, dx, dy))
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { grip = 0; bind() }
            }
        }

        private fun moved(cut: Cut, dx: Float, dy: Float): Cut {
            val least = 0.08f
            if (grip == MOVE) {
                val (x, y) = dx.coerceIn(-cut.left, 1 - cut.right) to dy.coerceIn(-cut.top, 1 - cut.bottom)
                return cut.copy(left = cut.left + x, right = cut.right + x, top = cut.top + y, bottom = cut.bottom + y)
            }
            var (l, t, r, b) = listOf(cut.left, cut.top, cut.right, cut.bottom)
            if (grip and LEFT != 0) l = (l + dx).coerceIn(0f, r - least)
            if (grip and RIGHT != 0) r = (r + dx).coerceIn(l + least, 1f)
            if (grip and TOP != 0) t = (t + dy).coerceIn(0f, b - least)
            if (grip and BOTTOM != 0) b = (b + dy).coerceIn(t + least, 1f)
            val shape = ratios[ratio] ?: return cut.copy(left = l, top = t, right = r, bottom = b)
            // The height follows the width, and the side across from the finger stays.
            val factor = whole.width() / whole.height() / shape
            if (grip and (LEFT or RIGHT) != 0) {
                val high = (r - l) * factor
                if (grip and TOP != 0) t = b - high else b = t + high
            } else {
                val wide = (b - t) / factor
                r = l + wide
            }
            return if (l < 0 || t < 0 || r > 1 || b > 1) cut else cut.copy(left = l, top = t, right = r, bottom = b)
        }

        private fun draw(event: MotionEvent) {
            val picture = source ?: return
            // From the screen back through all turns to the points of the file.
            val (wide, high) = edit.cut.sides(picture.width, picture.height)
            matrix.set(edit.matrix(picture.width, picture.height))
            matrix.postTranslate(-edit.cut.left * wide, -edit.cut.top * high)
            val part = whole.width() / ((edit.cut.right - edit.cut.left) * wide)
            matrix.postScale(part, part)
            matrix.postTranslate(whole.left, whole.top)
            matrix.invert(back)
            val at = floatArrayOf(event.x, event.y).also(back::mapPoints)
            val (x, y) = at[0] / picture.width to at[1] / picture.height
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    before()
                    val width = dp(if (brush == 0) 30 else 5) * back.mapRadius(1f) / picture.width
                    stroke = Stroke(brush == 0, inks[brush], width).apply { points += listOf(x, y) }
                    edit = edit.copy(strokes = edit.strokes + stroke!!)
                    render()
                }
                MotionEvent.ACTION_MOVE -> stroke?.let {
                    val (px, py) = it.points[it.points.size - 2] to it.points[it.points.size - 1]
                    if (hypot(x - px, y - py) < 0.004f) return
                    // The worker reads the list meanwhile, so it gets a new one.
                    val longer = Stroke(it.hides, it.color, it.width).apply { points += it.points; points += listOf(x, y) }
                    stroke = longer
                    edit = edit.copy(strokes = edit.strokes.dropLast(1) + longer)
                    render()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { stroke = null; bind() }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val CUT = 0
        private const val LIGHT = 1
        private const val DRAW = 2
        private const val LEFT = 1
        private const val RIGHT = 2
        private const val TOP = 4
        private const val BOTTOM = 8
        private const val MOVE = 16

        /** Writes a new file beside the others. What the camera wrote about the shot comes along from [from]. */
        fun save(context: Context, picture: Bitmap, name: String, date: Long, from: Uri?) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.jpg")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/" + context.getString(R.string.album) + "/")
                if (date > 0) put(MediaStore.MediaColumns.DATE_TAKEN, date)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw java.io.IOException("There is no place for the picture")
            try {
                resolver.openOutputStream(uri)!!.use { check(picture.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
                notes(context, from, uri, date)
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }

        /** Android takes the day of a picture from these notes and from nowhere else. */
        private fun notes(context: Context, from: Uri?, to: Uri, date: Long) = runCatching {
            val old = from?.let { runCatching { context.contentResolver.openInputStream(it)!!.use(::ExifInterface) }.getOrNull() }
            context.contentResolver.openFileDescriptor(to, "rw")!!.use { file ->
                val new = ExifInterface(file.fileDescriptor)
                for (tag in listOf(ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_ISO_SPEED_RATINGS, ExifInterface.TAG_FOCAL_LENGTH))
                    old?.getAttribute(tag)?.let { new.setAttribute(tag, it) }
                if (date > 0 && new.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) == null) {
                    val moment = Instant.ofEpochMilli(date).atZone(ZoneId.systemDefault())
                    new.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT).format(moment))
                    new.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, DateTimeFormatter.ofPattern("xxx", Locale.ROOT).format(moment))
                }
                new.saveAttributes()
            }
        }.onFailure { Log.i("CentumGallery", "The notes of the camera did not come along", it) }
    }
}
