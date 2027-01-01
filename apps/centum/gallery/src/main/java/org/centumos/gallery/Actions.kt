package org.centumos.gallery

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.format.Formatter
import android.widget.EditText
import android.widget.Toast
import org.centumos.kit.Files
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.wide
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

/** What can be done with pictures. Changes of files go through the question that Android itself asks. */
class Actions(private val activity: Activity, private val library: Library) {
    private val after = ArrayDeque<() -> Unit>()
    private val waiting = ArrayDeque<android.app.PendingIntent>()

    private fun uris(items: Collection<Item>) = items.filter { it.other == null }.map { it.uri }

    /** Android takes only so many files in one request. */
    private fun ask(items: Collection<Item>, make: (List<Uri>) -> android.app.PendingIntent, done: () -> Unit = {}) {
        val all = uris(items)
        if (all.isEmpty()) return
        waiting += all.chunked(800).map(make)
        after.clear()
        after += done
        next()
    }

    private fun next() {
        val one = waiting.removeFirstOrNull() ?: return after.removeFirstOrNull()?.invoke() ?: Unit
        @Suppress("DEPRECATION")
        activity.startIntentSenderForResult(one.intentSender, CODE, null, 0, 0, 0)
    }

    /** Give every result of the activity here. */
    fun result(code: Int, result: Int) {
        if (code != CODE) return
        if (result == Activity.RESULT_OK) next() else { waiting.clear(); after.clear() }
    }

    fun trash(items: Collection<Item>, on: Boolean = true, done: () -> Unit = {}) = ask(items, { MediaStore.createTrashRequest(activity.contentResolver, it, on) }, done)
    fun erase(items: Collection<Item>, done: () -> Unit = {}) = ask(items, { MediaStore.createDeleteRequest(activity.contentResolver, it) }, done)
    fun love(items: Collection<Item>, on: Boolean, done: () -> Unit = {}) = ask(items, { MediaStore.createFavoriteRequest(activity.contentResolver, it, on) }, done)

    fun move(items: Collection<Item>, folder: String, done: () -> Unit) = ask(items, { MediaStore.createWriteRequest(activity.contentResolver, it) }) {
        thread(name = "move") {
            val failed = items.count { item -> runCatching { activity.contentResolver.update(item.uri, ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, folder) }, null, null) }.getOrDefault(0) < 1 }
            activity.runOnUiThread { if (failed > 0) say(R.string.not_moved); done() }
        }
    }

    fun chooseAlbum(albums: List<Album>, pick: (String) -> Unit) {
        // Android lets pictures lie in these folders only.
        val known = albums.filter { it.folder.startsWith("DCIM/") || it.folder.startsWith("Pictures/") || it.folder.startsWith("Movies/") }
        AlertDialog.Builder(activity).setTitle(R.string.move).setItems((listOf(activity.getString(R.string.new_album)) + known.map { it.name }).toTypedArray()) { _, i ->
            if (i > 0) return@setItems pick(known[i - 1].folder)
            val field = EditText(activity).apply { hint = activity.getString(R.string.name); isSingleLine = true }
            val frame = activity.column().apply { setPadding(activity.dp(20), activity.dp(8), activity.dp(20), 0); addView(field, wide()) }
            AlertDialog.Builder(activity).setTitle(R.string.new_album).setView(frame).setPositiveButton(R.string.save) { _, _ ->
                field.text.replace(Regex("[\\\\/:*?\"<>|]"), "").trim().trim('.').take(60).takeIf { it.isNotEmpty() }?.let { pick("Pictures/$it/") }
            }.show()
        }.show()
    }

    fun send(items: Collection<Item>) = sendUris(items.map { it.uri }, kind(items))

    private fun kind(items: Collection<Item>) = if (items.all { it.film }) "video/*" else if (items.none { it.film }) "image/*" else "*/*"

    private fun sendUris(uris: List<Uri>, type: String) {
        if (uris.isEmpty()) return
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = android.content.ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
        activity.startActivity(Intent.createChooser(intent, null))
    }

    /** Copies without the place, the phone and the time. The pictures themselves stay as they are. */
    fun sendBare(items: Collection<Item>) {
        thread(name = "bare") {
            val folder = File(activity.filesDir, "send").apply { deleteRecursively(); mkdirs() }
            val files = items.filter { !it.film }.mapIndexedNotNull { i, item -> runCatching { bare(item, File(folder, "${i + 1}.jpg")) }.getOrNull() }
            activity.runOnUiThread { if (files.size < items.size) say(R.string.not_all); sendUris(files.map { Files.uri(activity, it) }, "image/jpeg") }
        }
    }

    private fun bare(item: Item, file: File): File {
        if (item.type != "image/jpeg") {
            val picture = decode(item.uri, 4200)
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 94, it) }
            return file
        }
        activity.contentResolver.openInputStream(item.uri)!!.use { from -> file.outputStream().use { from.copyTo(it) } }
        val old = ExifInterface(file)
        val turn = old.getAttribute(ExifInterface.TAG_ORIENTATION)
        // Everything that stands before the picture is left out, and only the turn is written again.
        Bare.strip(file)
        if (turn != null && turn != "0") ExifInterface(file).apply { setAttribute(ExifInterface.TAG_ORIENTATION, turn); saveAttributes() }
        return file
    }

    fun decode(uri: Uri, most: Int): Bitmap = decode(activity, uri, most)

    /** One page for every picture, for papers that were photographed. */
    fun pdf(items: List<Item>) {
        say(R.string.pdf_works)
        thread(name = "pdf") {
            val name = "Scan " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss")) + ".pdf"
            val uri = runCatching {
                val document = PdfDocument()
                items.filter { !it.film }.sortedBy { it.date }.forEachIndexed { i, item ->
                    val picture = decode(item.uri, 2000)
                    val lying = picture.width > picture.height
                    val (w, h) = if (lying) 842 to 595 else 595 to 842
                    val page = document.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                    val part = minOf((w - 24f) / picture.width, (h - 24f) / picture.height)
                    val (pw, ph) = picture.width * part to picture.height * part
                    page.canvas.drawBitmap(picture, null, RectF((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                    document.finishPage(page)
                    picture.recycle()
                }
                val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf"); put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS) }
                val out = activity.contentResolver.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
                activity.contentResolver.openOutputStream(out)!!.use(document::writeTo)
                document.close()
                out
            }.getOrNull()
            activity.runOnUiThread { if (uri == null) say(R.string.not_saved) else { Toast.makeText(activity, activity.getString(R.string.pdf_saved, name), Toast.LENGTH_LONG).show(); sendUris(listOf(uri), "application/pdf") } }
        }
    }

    fun open(intent: Intent) = try {
        activity.startActivity(Intent.createChooser(intent, null))
    } catch (_: ActivityNotFoundException) {
        say(R.string.no_app)
    }

    fun say(text: Int) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    fun size(items: Collection<Item>): String = Formatter.formatShortFileSize(activity, items.sumOf { it.size })

    companion object {
        private const val CODE = 70

        /** [most] is the longest side that is wanted. */
        fun decode(context: Context, uri: Uri, most: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val part = most.toFloat() / maxOf(info.size.width, info.size.height)
            if (part < 1) decoder.setTargetSize((info.size.width * part).toInt().coerceAtLeast(1), (info.size.height * part).toInt().coerceAtLeast(1))
        }
    }
}

/** Takes the notes of the camera out of a JPEG file, without a change of the picture. */
object Bare {
    fun strip(file: File) {
        val bytes = file.readBytes()
        file.writeBytes(strip(bytes))
    }

    fun strip(bytes: ByteArray): ByteArray {
        require(bytes.size > 4 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) { "Not a JPEG file" }
        val out = java.io.ByteArrayOutputStream(bytes.size)
        out.write(bytes, 0, 2)
        var at = 2
        while (at + 4 <= bytes.size && bytes[at] == 0xFF.toByte()) {
            val kind = bytes[at + 1].toInt() and 255
            // From here on there is only the picture.
            if (kind == 0xDA) break
            val size = (bytes[at + 2].toInt() and 255 shl 8) + (bytes[at + 3].toInt() and 255)
            require(at + 2 + size <= bytes.size) { "A broken JPEG file" }
            // APP1 holds the place and the phone, APP13 the words, COM comments. APP2 holds the colours and stays.
            if (kind != 0xE1 && kind != 0xED && kind != 0xFE) out.write(bytes, at, 2 + size)
            at += 2 + size
        }
        out.write(bytes, at, bytes.size - at)
        return out.toByteArray()
    }
}
