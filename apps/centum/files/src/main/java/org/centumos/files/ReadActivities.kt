package org.centumos.files

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.Formatter
import android.util.Log
import android.util.LruCache
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.OverScroller
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.heading
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

private fun Activity.title(name: String) = heading(name).apply { textSize = 20f; maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE; setPadding(dp(56), 0, dp(56), 0) }

/** The name of what another app shows here. */
private fun Activity.nameOf(uri: Uri): String = if (uri.scheme == "file") uri.lastPathSegment.orEmpty() else
    runCatching { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: uri.lastPathSegment.orEmpty()

private fun Activity.say(text: CharSequence) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

/** Looks into an archive without unpacking it. One file opens with a tap. */
class PackActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var file: File? = null
    private var all: List<Work.Entry> = emptyList()
    private var shown: List<Work.Entry> = emptyList()
    private var here = ""
    private lateinit var title: TextView
    private lateinit var note: TextView
    private lateinit var unpack: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        here = state?.getString("here").orEmpty()
        val uri = intent.data ?: return finish()
        val root = column()
        title = title(nameOf(uri))
        root.addView(title, wide())
        note = text(getString(R.string.looking), 14f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(dp(24), 0, dp(24), dp(8)) }
        root.addView(note, wide())
        root.addView(ListView(this).apply { divider = null; selector = getDrawable(android.R.color.transparent); setPadding(dp(8), 0, dp(8), 0); clipToPadding = false; adapter = entries }, wide(0).apply { weight = 1f })
        unpack = button(R.string.unpack_here) { unpack() }.apply { isEnabled = false; alpha = 0.4f }
        root.addView(unpack, wide().apply { setMargins(dp(16), dp(8), dp(16), dp(12)) })
        show(root)
        worker.execute {
            val found = runCatching {
                file = if (uri.scheme == "file") File(uri.path!!) else File(cacheDir, "archive").also { to -> contentResolver.openInputStream(uri)!!.use { from -> to.outputStream().use { from.copyTo(it) } } }
                Work.list(file!!)
            }.onFailure { Log.w("CentumFiles", "This archive does not open", it) }.getOrNull()
            main.post {
                if (found == null) { note.setText(R.string.bad_archive); return@post }
                all = found
                unpack.isEnabled = true
                unpack.alpha = 1f
                fill()
            }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("here", here)
    }

    private fun fill() {
        // Many archives name their files only, and the folders have to be guessed.
        val inside = all.filter { it.path.startsWith(here) && it.path != here }
        shown = inside.groupBy { it.path.removePrefix(here).substringBefore('/') }.filterKeys { it.isNotEmpty() }.map { (name, list) ->
            val whole = list.singleOrNull { it.path == here + name }
            whole?.takeIf { !it.folder } ?: Work.Entry("$here$name/", true, list.sumOf { it.size }, 0)
        }.sortedWith(compareByDescending<Work.Entry> { it.folder }.then { a, b -> Sort.names(a.name, b.name) })
        note.text = listOf(here.trimEnd('/'), inside.count { !it.folder }.let { resources.getQuantityString(R.plurals.files_inside, it, it) }, Formatter.formatShortFileSize(this, inside.sumOf { it.size })).filter { it.isNotEmpty() }.joinToString("  ·  ")
        entries.notifyDataSetChanged()
    }

    private val entries = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = old as? LinearLayout ?: line().apply {
                setPadding(dp(8), dp(6), dp(12), dp(6))
                background = pressable(Color.TRANSPARENT, 16)
                accessibilityDelegate = ButtonRole
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER; background = shape(getColor(R.color.card), 12); imageTintList = getColorStateList(R.color.muted) }, LinearLayout.LayoutParams(dp(46), dp(46)))
                addView(text("", 16f).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE }, share(dp(14)))
                addView(text("", 13f, R.color.muted).apply { setPadding(dp(8), 0, 0, 0) })
            }
            val one = shown[i]
            (row.getChildAt(0) as ImageView).setImageResource(if (one.folder) R.drawable.ic_folder else R.drawable.ic_file)
            (row.getChildAt(1) as TextView).text = one.name
            (row.getChildAt(2) as TextView).text = Formatter.formatShortFileSize(this@PackActivity, one.size)
            row.setOnClickListener { if (one.folder) { here = one.path; fill() } else look(one) }
            return row
        }
    }

    private fun look(one: Work.Entry) {
        val to = File(cacheDir, "look").apply { deleteRecursively(); mkdirs() }
        worker.execute {
            val out = runCatching { Work.unpack(file!!, to) { it == one.path }.single() }.getOrNull()
            main.post {
                if (out == null) return@post say(getString(R.string.did_not_work))
                try {
                    startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Lend.uri(this, out), Lend.type(out.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                } catch (_: ActivityNotFoundException) {
                    say(getString(R.string.no_app))
                }
            }
        }
    }

    private fun unpack() {
        val from = file ?: return
        val home = intent.data!!.takeIf { it.scheme == "file" }?.let { File(it.path!!).parentFile } ?: android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        val to = Work.free(home, title.text.toString().replace(Regex("""(\.tar)?\.[^.]+$"""), "").ifEmpty { "archive" })
        Jobs.start(this, R.string.unpacking, { progress -> if (!to.mkdir()) throw IOException(getString(R.string.closed)); Work.unpack(from, to, progress); listOf(to) }) { problem ->
            say(problem ?: getString(R.string.unpacked, to.name))
            if (problem == null && !isDestroyed) finish()
        }
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        if (here.isEmpty()) {
            @Suppress("DEPRECATION")
            return super.onBackPressed()
        }
        here = here.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        fill()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}

/** Reads a text, and writes it when asked. Old Russian letters are recognised. */
class TextActivity : Activity() {
    private lateinit var field: EditText
    private lateinit var save: View
    private var letters = Charsets.UTF_8
    private var before = ""
    private var whole = true
    private val worker = Executors.newSingleThreadExecutor()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val uri = intent.data ?: return finish()
        val root = column()
        val head = FrameLayout(this)
        head.addView(title(nameOf(uri)), FrameLayout.LayoutParams(-1, dp(56)))
        save = icon(R.drawable.ic_check, R.string.save) { save() }.apply { visibility = View.GONE }
        head.addView(save, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(6) })
        root.addView(head, wide())
        field = EditText(this).apply {
            background = null
            setTextColor(getColor(R.color.text))
            textSize = 16f
            setLineSpacing(0f, 1.2f)
            gravity = Gravity.TOP
            setPadding(dp(20), dp(8), dp(20), dp(24))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSaveEnabled = false
        }
        root.addView(ScrollView(this).apply { isFillViewport = true; addView(field) }, wide(0).apply { weight = 1f })
        show(root)
        worker.execute {
            val read = runCatching {
                contentResolver.openInputStream(uri)!!.use { it.readNBytes(MOST + 1) }.let { bytes ->
                    whole = bytes.size <= MOST
                    val part = if (whole) bytes else bytes.copyOf(MOST)
                    letters = Letters.of(part)
                    String(part, letters).removePrefix("\uFEFF")
                }
            }.onFailure { Log.w("CentumFiles", "This text does not open", it) }.getOrNull()
            runOnUiThread {
                if (read == null) { say(getString(R.string.did_not_work)); return@runOnUiThread finish() }
                // Android keeps lines with one sign. The two of Windows come back when the text is saved.
                before = read
                field.setText(state?.getString("text") ?: read.replace("\r\n", "\n"))
                if (!whole) { field.keyListener = null; say(getString(R.string.long_text)) }
                field.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(text: Editable) { save.visibility = View.VISIBLE }
                })
                if (state?.containsKey("text") == true) save.visibility = View.VISIBLE
            }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        // A very long text does not fit into the memory of Android for closed pages.
        if (save.visibility == View.VISIBLE && field.length() < 100_000) out.putString("text", field.text.toString())
    }

    private fun save() {
        val text = field.text.toString().let { if (before.contains("\r\n")) it.replace("\n", "\r\n") else it }
        // Letters that the old table does not know would be lost.
        if (!letters.newEncoder().canEncode(text)) letters = Charsets.UTF_8
        try {
            val uri = intent.data!!
            val bytes = (if (letters == Charsets.UTF_16LE || letters == Charsets.UTF_16BE) "\uFEFF" else "").toByteArray(letters) + text.toByteArray(letters)
            if (uri.scheme == "file") {
                // The old text stays until the new one is complete.
                val file = File(uri.path!!)
                val new = Work.free(file.parentFile!!, "." + file.name + ".new")
                new.writeBytes(bytes)
                if (!new.renameTo(file)) { new.delete(); throw IOException("${file.name} cannot be written") }
            } else contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
            before = text
            save.visibility = View.GONE
            say(getString(R.string.saved))
        } catch (e: Exception) {
            Log.w("CentumFiles", "The text was not saved", e)
            say(getString(R.string.not_saved))
        }
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        if (save.visibility != View.VISIBLE) {
            @Suppress("DEPRECATION")
            return super.onBackPressed()
        }
        AlertDialog.Builder(this).setMessage(R.string.save_question).setPositiveButton(R.string.save) { _, _ -> save(); if (save.visibility != View.VISIBLE) finish() }.setNegativeButton(R.string.leave) { _, _ -> finish() }.show()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private companion object { const val MOST = 1_500_000 }
}

/** Shows the pages of a PDF below each other. At night they can be dark. */
class PdfActivity : Activity() {
    private lateinit var pages: Pages
    private lateinit var count: TextView
    private val store by lazy { getSharedPreferences("files", MODE_PRIVATE)!! }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val uri = intent.data ?: return finish()
        val root = column()
        val head = FrameLayout(this)
        head.addView(title(nameOf(uri)), FrameLayout.LayoutParams(-1, dp(56)))
        head.addView(icon(R.drawable.ic_moon, R.string.dark_pages) { pages.dark = !pages.dark; store.edit().putBoolean("dark", pages.dark).apply() }, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(6) })
        root.addView(head, wide())
        val key = "page." + nameOf(uri)
        val renderer = try {
            val source = if (uri.scheme == "file") ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY) else contentResolver.openFileDescriptor(uri, "r")!!
            // Some apps lend a pipe, and a PDF has to be read from everywhere.
            PdfRenderer(if (source.statSize >= 0) source else File(cacheDir, "pdf").also { to -> ParcelFileDescriptor.AutoCloseInputStream(source).use { from -> to.outputStream().use { from.copyTo(it) } } }.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) })
        } catch (e: SecurityException) {
            say(getString(R.string.has_password))
            return finish()
        } catch (e: Exception) {
            Log.w("CentumFiles", "This PDF does not open", e)
            say(getString(R.string.did_not_work))
            return finish()
        }
        pages = Pages(this, renderer) { page, all -> count.text = getString(R.string.page_of, page + 1, all); store.edit().putInt(key, page).apply() }
        val frame = FrameLayout(this)
        frame.addView(pages)
        count = text("", 13f).apply { background = shape(getColor(R.color.card), 16); setPadding(dp(12), dp(6), dp(12), dp(6)) }
        frame.addView(count, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(14) })
        root.addView(frame, wide(0).apply { weight = 1f })
        show(root)
        pages.dark = store.getBoolean("dark", false)
        pages.start(store.getInt(key, 0))
    }

    override fun onDestroy() {
        if (::pages.isInitialized) pages.close()
        super.onDestroy()
    }
}

/** Draws only the pages that are on the screen, as sharp as the fingers want them. */
class Pages(activity: Activity, private val pdf: PdfRenderer, private val tell: (Int, Int) -> Unit) : View(activity) {
    private class Sheet(val w: Float, val h: Float, var top: Float)
    private val sheets: List<Sheet>
    private val worker = Executors.newSingleThreadExecutor()
    private val cache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }
    private val asked = HashSet<String>()
    private val density = resources.displayMetrics.density
    private val gap = 10 * density
    private val scroller = OverScroller(activity)
    private val paper = Paint().apply { color = -1 }
    private val inks = Paint(Paint.FILTER_BITMAP_FLAG)
    private var scale = 1f
    private var x = 0f
    private var y = 0f
    private var start = 0
    private var page = -1
    private var closed = false

    /** Dark paper and bright letters, with the colours as they are. */
    var dark = false
        set(value) {
            field = value
            paper.color = if (value) 0xFF1B1C1E.toInt() else -1
            inks.colorFilter = if (!value) null else android.graphics.ColorMatrixColorFilter(floatArrayOf(-0.87f, 0f, 0f, 0f, 250f, 0f, -0.87f, 0f, 0f, 250f, 0f, 0f, -0.87f, 0f, 250f, 0f, 0f, 0f, 1f, 0f))
            invalidate()
        }

    init {
        // The sizes of all pages are needed before the first one is drawn. They are read fast.
        sheets = List(pdf.pageCount) { i -> pdf.openPage(i).use { Sheet(it.width.toFloat(), it.height.toFloat(), 0f) } }
    }

    fun start(page: Int) { start = page.coerceIn(0, (sheets.size - 1).coerceAtLeast(0)) }

    private fun part(sheet: Sheet) = width / sheet.w
    private val whole get() = sheets.lastOrNull()?.let { it.top + it.h * part(it) } ?: 0f

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        var top = 0f
        for (sheet in sheets) { sheet.top = top; top += sheet.h * part(sheet) + gap }
        cache.evictAll()
        asked.clear()
        scale = 1f
        x = 0f
        y = sheets.getOrNull(if (page >= 0) page else start)?.top ?: 0f
        keep()
    }

    private fun keep() {
        x = x.coerceIn(0f, width * (scale - 1).coerceAtLeast(0f))
        y = y.coerceIn(0f, (whole * scale - height).coerceAtLeast(0f))
        val now = sheets.indexOfLast { it.top * scale <= y + height / 3f }.coerceAtLeast(0)
        if (now != page && sheets.isNotEmpty()) {
            page = now
            // The first time this runs in the middle of the layout, which would forget the new text.
            post { tell(now, sheets.size) }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (dark) canvas.drawColor(0xFF0E0F11.toInt())
        // Two steps of sharpness are enough: the whole page, and close to the eye.
        val sharp = if (scale > 1.4f) 2 else 1
        for ((i, sheet) in sheets.withIndex()) {
            val top = sheet.top * scale - y
            val (w, h) = width * scale to sheet.h * part(sheet) * scale
            if (top > height || top + h < 0) continue
            val target = android.graphics.RectF(-x, top, -x + w, top + h)
            canvas.drawRect(target, paper)
            val best = cache.get("$i/$sharp") ?: cache.get("$i/1")
            if (best != null) canvas.drawBitmap(best, null, target, inks)
            ask(i, 1)
            if (sharp > 1) ask(i, sharp)
        }
        // The next page is ready before it is needed.
        if (page + 2 < sheets.size) ask(page + 1, 1)
    }

    private fun ask(i: Int, sharp: Int) {
        val key = "$i/$sharp"
        if (cache.get(key) != null || !asked.add(key) || closed) return
        val sheet = sheets[i]
        val w = (width * sharp).coerceAtMost(2400)
        worker.execute {
            val picture = try {
                // Pages that were passed meanwhile are left out.
                if (closed || kotlin.math.abs(i - page) > 3) null else pdf.openPage(i).use { page ->
                    Bitmap.createBitmap(w, (w * sheet.h / sheet.w).toInt().coerceIn(1, 6000), Bitmap.Config.ARGB_8888).apply {
                        eraseColor(-1)
                        page.render(this, null, Matrix().apply { setScale(w / sheet.w, w / sheet.w) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            } catch (e: RuntimeException) {
                Log.w("CentumFiles", "Page $i is not drawn", e)
                null
            }
            post { asked.remove(key); if (picture != null) { cache.put(key, picture); invalidate() } }
        }
    }

    private val fingers = ScaleGestureDetector(activity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoom(scale * detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })

    private fun zoom(to: Float, atX: Float, atY: Float) {
        val new = to.coerceIn(1f, 6f)
        x = (x + atX) * new / scale - atX
        y = (y + atY) * new / scale - atY
        scale = new
        keep()
    }

    private val taps = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent): Boolean { scroller.forceFinished(true); return true }
        override fun onScroll(first: MotionEvent?, now: MotionEvent, dx: Float, dy: Float): Boolean { x += dx; y += dy; keep(); return true }
        override fun onDoubleTap(event: MotionEvent): Boolean { zoom(if (scale > 1.05f) 1f else 2.2f, event.x, event.y); return true }
        override fun onFling(first: MotionEvent?, now: MotionEvent, vx: Float, vy: Float): Boolean {
            scroller.fling(x.toInt(), y.toInt(), -vx.toInt(), -vy.toInt(), 0, (width * (scale - 1)).toInt(), 0, (whole * scale - height).toInt().coerceAtLeast(0))
            postInvalidateOnAnimation()
            return true
        }
    })

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        x = scroller.currX.toFloat()
        y = scroller.currY.toFloat()
        keep()
        postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        fingers.onTouchEvent(event)
        if (!fingers.isInProgress) taps.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
        return true
    }

    override fun performClick() = super.performClick()

    fun close() {
        closed = true
        worker.execute { runCatching { pdf.close() } }
        worker.shutdown()
        cache.evictAll()
    }
}
