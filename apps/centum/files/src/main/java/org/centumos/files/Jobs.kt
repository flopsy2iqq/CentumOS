package org.centumos.files

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors

/** Long work goes on when the page is left. One job at a time, because the memory of a phone is slow enough for one. */
class Jobs : Service() {
    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        if (intent?.action == "stop") stopped = true
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        running = this
        if (now == null) finish()
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val notes = getSystemService(NotificationManager::class.java)
        notes.createNotificationChannel(NotificationChannel("work", getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW))
        val one = now
        return Notification.Builder(this, "work").setSmallIcon(R.drawable.ic_folder).setContentTitle(one?.let { getString(it.title) } ?: getString(R.string.app_name)).setContentText(one?.name)
            .setProgress(1000, ((one?.part ?: 0f) * 1000).toInt(), one == null || one.part == 0f).setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, FilesActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), PendingIntent.getService(this, 1, Intent(this, Jobs::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)).build()).build()
    }

    fun update() = getSystemService(NotificationManager::class.java).notify(1, notification())

    fun finish() {
        running = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    data class Job(val title: Int, val name: String = "", val part: Float = 0f)

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
        private val main = Handler(Looper.getMainLooper())
        private var running: Jobs? = null
        @Volatile private var stopped = false
        var now: Job? = null
            private set
        var listener: (() -> Unit)? = null

        fun stop() { stopped = true }

        /** [work] gives the files that are new or gone, so that the gallery and the player learn of them. */
        fun start(context: Context, title: Int, work: (Progress) -> List<File>, done: (String?) -> Unit) {
            val app = context.applicationContext
            if (now != null) return done(app.getString(R.string.one_at_a_time))
            stopped = false
            now = Job(title)
            listener?.invoke()
            // Most jobs are over before anybody could read a notification.
            val late = Runnable { if (now != null) runCatching { app.startForegroundService(Intent(app, Jobs::class.java)) } }
            main.postDelayed(late, 700)
            worker.execute {
                var last = 0L
                var problem: String? = null
                try {
                    val changed = work(Progress { sum, all, name ->
                        if (stopped) throw Stopped()
                        val time = SystemClock.elapsedRealtime()
                        if (time - last > 250) {
                            last = time
                            main.post { if (now != null) { now = Job(title, name, if (all > 0) (sum.toFloat() / all).coerceIn(0f, 1f) else 0f); listener?.invoke(); running?.update() } }
                        }
                    })
                    scan(app, changed)
                } catch (_: Stopped) {
                    problem = app.getString(R.string.stopped)
                } catch (e: IOException) {
                    Log.w("CentumFiles", "The work ended too early", e)
                    problem = e.message ?: app.getString(R.string.did_not_work)
                } catch (e: RuntimeException) {
                    Log.w("CentumFiles", "The work ended too early", e)
                    problem = app.getString(R.string.did_not_work)
                }
                main.post {
                    now = null
                    main.removeCallbacks(late)
                    running?.finish()
                    listener?.invoke()
                    done(problem)
                }
            }
        }

        private fun scan(context: Context, files: List<File>) {
            val all = files.take(300).flatMap { if (it.isDirectory) it.walkTopDown().filter(File::isFile).take(3000).toList() else listOf(it) }
            if (all.isNotEmpty()) MediaScannerConnection.scanFile(context, all.map { it.path }.toTypedArray(), null, null)
        }
    }
}

/** Lends one file to another app. Without a grant for that very file nobody gets anything. */
class Lend : ContentProvider() {
    override fun onCreate() = true

    private fun file(uri: Uri): File {
        val file = File(uri.path.orEmpty()).canonicalFile
        // Files of this app itself, which were taken out of an archive, and those on the memory.
        val good = file.path.startsWith("/storage/") || file.path.startsWith(context!!.cacheDir.canonicalPath + "/")
        if (!good || !file.isFile) throw FileNotFoundException(uri.toString())
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))

    override fun query(uri: Uri, columns: Array<String>?, where: String?, arguments: Array<String>?, order: String?): Cursor {
        val file = file(uri)
        val names = columns ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(names, 1).apply { addRow(names.map { if (it == OpenableColumns.DISPLAY_NAME) file.name else if (it == OpenableColumns.SIZE) file.length() else null }) }
    }

    override fun getType(uri: Uri) = type(uri.path.orEmpty())
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, where: String?, arguments: Array<String>?) = 0
    override fun delete(uri: Uri, where: String?, arguments: Array<String>?) = 0

    companion object {
        fun uri(context: Context, file: File): Uri = Uri.Builder().scheme("content").authority(context.packageName + ".files").path(file.path).build()

        private val text = setOf("log", "ini", "conf", "cfg", "prop", "sh", "bat", "md", "yml", "yaml", "toml", "json", "kt", "java", "py", "c", "h", "cpp", "rc", "srt", "lrc", "properties", "gradle", "tsv", "sql")

        fun type(name: String): String {
            val end = name.substringAfterLast('/').substringAfterLast('.', "").lowercase()
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(end)?.takeUnless { it == "application/octet-stream" && end in text } ?: if (end in text) "text/plain" else "application/octet-stream"
        }
    }
}

/** Finds out in which letters an old text file was written. */
object Letters {
    fun of(bytes: ByteArray): java.nio.charset.Charset {
        if (bytes.size >= 2 && bytes[0] == (-1).toByte() && bytes[1] == (-2).toByte()) return Charsets.UTF_16LE
        if (bytes.size >= 2 && bytes[0] == (-2).toByte() && bytes[1] == (-1).toByte()) return Charsets.UTF_16BE
        val decoder = Charsets.UTF_8.newDecoder()
        val out = java.nio.CharBuffer.allocate(bytes.size + 1)
        // The end of the part may be in the middle of a letter, so this is not the end of the input.
        if (!decoder.decode(java.nio.ByteBuffer.wrap(bytes), out, false).isError) return Charsets.UTF_8
        // Russian letters are mostly small ones from "а" to "я". The right table gives many of them.
        return listOf("windows-1251", "IBM866", "KOI8-R").map { java.nio.charset.Charset.forName(it) }.maxBy { table ->
            val text = String(bytes, table)
            text.count { it in 'а'..'я' || it in " .,\n" } - text.count { it in '\u2500'..'\u25FF' } * 3 - text.zipWithNext().count { (a, b) -> a in 'а'..'я' && b in 'А'..'Я' } * 3
        }
    }
}
