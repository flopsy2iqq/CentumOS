package org.centumos.notes

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.KeyguardManager
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.MimeTypeMap
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.Files
import org.centumos.kit.column
import org.centumos.kit.dp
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
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.Executors

/** One note. Everything is saved by itself. */
class EditActivity : Activity() {
    private val store by lazy { Store.of(this) }
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var note = Note()
    private var open = false
    private var dirty = false
    private lateinit var editor: Editor
    private lateinit var info: TextView
    private lateinit var pin: ImageView
    private lateinit var bell: ImageView
    private lateinit var voice: ImageView
    private lateinit var files: LinearLayout
    private lateinit var page: ScrollView
    private lateinit var tools: LinearLayout
    private var waiting: String? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val known = state?.getString("id") ?: intent.data?.takeIf { it.scheme == "note" }?.schemeSpecificPart
        waiting = state?.getString("waiting")
        if (known != null) note = store.get(known) ?: return finish()
        if (note.locked) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        build()
        if (!note.locked) open() else unlock(::open) { finish() }
        if (known == null && state == null) take(intent)
    }

    private fun build() {
        val root = column()
        val head = line().apply { setPadding(dp(20), dp(8), dp(8), 0) }
        info = text("", 13f, R.color.muted).apply { gravity = Gravity.END; setPadding(0, 0, dp(8), 0) }
        head.addView(info, share())
        pin = icon(R.drawable.ic_pin, R.string.pin) { change(note.copy(pinned = !note.pinned)) }
        bell = icon(R.drawable.ic_bell, R.string.remind) { remind() }
        head.addView(pin)
        head.addView(bell)
        val more = icon(R.drawable.ic_more, R.string.more) { }
        more.setOnClickListener { menu(more) }
        head.addView(more)
        root.addView(head, wide())

        page = ScrollView(this).apply { isFillViewport = true; visibility = View.INVISIBLE }
        val inside = column().apply { setPadding(0, 0, 0, dp(24)) }
        editor = Editor(this).apply {
            hint = getString(R.string.write_here)
            setPadding(dp(20), dp(8), dp(20), dp(16))
            onText = {
                dirty = true
                main.removeCallbacks(saveLater)
                main.postDelayed(saveLater, 1000)
            }
        }
        inside.addView(editor, wide())
        files = column().apply { setPadding(dp(16), 0, dp(16), 0) }
        inside.addView(files, wide())
        // The rest of the sheet belongs to the text too.
        inside.addView(View(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnClickListener { type(end = true) }
        }, wide(0).apply { weight = 1f })
        page.addView(inside)
        root.addView(page, wide(0).apply { weight = 1f })

        tools = line().apply {
            background = shape(getColor(R.color.card), 24)
            gravity = Gravity.CENTER
            visibility = View.INVISIBLE
        }
        voice = icon(R.drawable.ic_mic, R.string.voice) { speak() }
        for (one in listOf(
            icon(R.drawable.ic_task, R.string.task) { editor.press(Marks.OPEN) }, icon(R.drawable.ic_point, R.string.point) { editor.press(Marks.DOT) },
            icon(R.drawable.ic_photo, R.string.photo) { photo() }, icon(R.drawable.ic_pen, R.string.drawing) { draw(null) }, voice,
            icon(R.drawable.ic_undo, R.string.undo) { editor.onTextContextMenuItem(android.R.id.undo) },
            icon(R.drawable.ic_redo, R.string.redo) { editor.onTextContextMenuItem(android.R.id.redo) },
        )) tools.addView(one, LinearLayout.LayoutParams(0, dp(52), 1f))
        root.addView(tools, wide().apply { setMargins(dp(12), dp(6), dp(12), dp(10)) })
        show(root)
    }

    private fun open() {
        open = true
        editor.fill(note.text)
        page.visibility = View.VISIBLE
        tools.visibility = View.VISIBLE
        bind()
        showFiles()
        if (note.empty) type(end = true)
    }

    private fun type(end: Boolean) {
        editor.requestFocus()
        if (end) editor.setSelection(editor.length())
        editor.post { getSystemService(InputMethodManager::class.java).showSoftInput(editor, 0) }
    }

    private fun bind() {
        info.text = if (note.remind > 0) getString(R.string.remind_at, date(this, note.remind)) else getString(R.string.changed, date(this, note.changed))
        for ((view, on) in listOf(pin to note.pinned, bell to (note.remind > 0))) view.imageTintList = getColorStateList(if (on) R.color.text else R.color.muted)
        pin.contentDescription = getString(if (note.pinned) R.string.unpin else R.string.pin)
    }

    // Saving

    private val saveLater = Runnable { save() }

    private fun change(new: Note) {
        note = new
        dirty = true
        save()
        bind()
    }

    private fun save() {
        main.removeCallbacks(saveLater)
        if (!open || !dirty) return
        val words = editor.text.toString()
        note = note.copy(text = words, changed = if (words != note.text) System.currentTimeMillis() else note.changed)
        dirty = false
        if (!note.empty || store.get(note.id) != null) store.put(note)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        if (store.get(note.id) != null) out.putString("id", note.id)
        out.putString("waiting", waiting)
    }

    override fun onPause() {
        quiet()
        save()
        NotesWidget.update(this)
        super.onPause()
    }

    override fun onDestroy() {
        // Nobody needs an empty sheet.
        if (isFinishing && open && note.empty && note.trashed == 0L) store.drop(note)
        worker.shutdown()
        super.onDestroy()
    }

    // What other apps send

    private fun take(from: Intent) {
        if (from.action == Intent.ACTION_SEND || from.action == Intent.ACTION_SEND_MULTIPLE) {
            val title = from.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
            val words = from.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
            val whole = if (title.isNotBlank() && title !in words) "$title\n$words" else words
            if (whole.isNotBlank()) {
                editor.fill(whole)
                dirty = true
            }
            val uris = if (from.action == Intent.ACTION_SEND_MULTIPLE) from.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else listOfNotNull(from.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
            if (uris.isNotEmpty()) copy(uris)
            save()
        } else if (from.action == VOICE) speak()
    }

    // The lock

    private fun unlock(good: () -> Unit, bad: () -> Unit) {
        val prompt = BiometricPrompt.Builder(this).setTitle(getString(R.string.locked_note))
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL).build()
        prompt.authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = good()
            override fun onAuthenticationError(code: Int, words: CharSequence) {
                // Without any lock on the phone there is nothing to ask for, and the note must not be lost.
                if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) good() else bad()
            }
        })
    }

    private fun lock() {
        if (note.locked) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            return change(note.copy(locked = false))
        }
        if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) return Toast.makeText(this, R.string.no_phone_lock, Toast.LENGTH_LONG).show()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        change(note.copy(locked = true))
        Toast.makeText(this, R.string.lock_note, Toast.LENGTH_LONG).show()
    }

    // The menu

    private fun menu(anchor: View) {
        PopupMenu(this, anchor, Gravity.END).apply {
            for (name in listOf(R.string.send, if (note.locked) R.string.unlock else R.string.lock, R.string.sort_tasks, R.string.clear_tasks, R.string.delete)) menu.add(0, name, 0, name)
            setOnMenuItemClickListener { item -> choose(item.itemId); true }
        }.show()
    }

    private fun choose(name: Int) {
        if (!open) return
        when (name) {
            R.string.send -> send()
            R.string.lock, R.string.unlock -> lock()
            R.string.sort_tasks -> rewrite(Marks.sorted(editor.text.toString()))
            R.string.clear_tasks -> rewrite(Marks.cleared(editor.text.toString()))
            R.string.delete -> {
                quiet()
                save()
                if (!note.empty) NotesActivity.bin(this, store, note)
                note = note.copy(trashed = 1)
                dirty = false
                finish()
            }
        }
    }

    private fun rewrite(new: String) {
        editor.fill(new)
        dirty = true
        save()
    }

    private fun send() {
        save()
        val uris = ArrayList(note.files.map { Files.uri(this, store.file(note, it)) })
        val intent = Intent(if (uris.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, note.text).putExtra(Intent.EXTRA_SUBJECT, Marks.title(note.text))
        if (uris.isEmpty()) intent.type = "text/plain"
        else {
            intent.type = if (note.files.all(Kind::picture)) "image/*" else "*/*"
            if (uris.size == 1) intent.putExtra(Intent.EXTRA_STREAM, uris[0]) else intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            intent.clipData = android.content.ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, null))
    }

    // Reminders

    private fun remind() {
        val now = LocalDateTime.now()
        val evening = now.toLocalDate().atTime(20, 0)
        val times = listOf(R.string.in_an_hour to now.plusHours(1), R.string.in_the_evening to evening, R.string.tomorrow to now.toLocalDate().plusDays(1).atTime(9, 0))
            .filter { it.second > now }
        val names = times.map { getString(it.first) } + getString(R.string.choose_time) + if (note.remind > 0) listOf(getString(R.string.no_reminder)) else emptyList()
        AlertDialog.Builder(this).setTitle(R.string.remind).setItems(names.toTypedArray()) { _, i ->
            when {
                i < times.size -> remind(times[i].second, Repeat.NEVER)
                i == times.size -> pickDate()
                else -> remindAt(0, Repeat.NEVER)
            }
        }.show()
    }

    private fun pickDate() {
        val start = (if (note.remind > 0) local(note.remind) else LocalDateTime.now().plusHours(1).withMinute(0))
        DatePickerDialog(this, { _, year, month, day ->
            TimePickerDialog(this, { _, hour, minute ->
                val time = LocalDateTime.of(year, month + 1, day, 0, 0).with(LocalTime.of(hour, minute))
                AlertDialog.Builder(this).setTitle(R.string.how_often).setItems(Repeat.entries.map { getString(it.title) }.toTypedArray()) { _, i ->
                    if (time <= LocalDateTime.now() && Repeat.entries[i] == Repeat.NEVER) Toast.makeText(this, R.string.time_over, Toast.LENGTH_LONG).show()
                    else remind(time, Repeat.entries[i])
                }.show()
            }, start.hour, start.minute, DateFormat.is24HourFormat(this)).show()
        }, start.year, start.monthValue - 1, start.dayOfMonth).show()
    }

    private fun remind(time: LocalDateTime, repeat: Repeat) {
        var moment = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        if (moment <= now) moment = Reminders.next(moment, repeat, now)
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        remindAt(moment, repeat)
    }

    private fun remindAt(moment: Long, repeat: Repeat) {
        change(note.copy(remind = moment, repeat = repeat))
        if (note.empty) store.put(note)
        Reminders.set(this, note)
    }

    // Pictures, drawings and voices

    private fun photo() {
        AlertDialog.Builder(this).setItems(arrayOf(getString(R.string.take_photo), getString(R.string.choose_photos))) { _, i ->
            if (i == 1) return@setItems startActivityForResult(Intent(MediaStore.ACTION_PICK_IMAGES).putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 20), CHOOSE)
            val name = "photo-${System.currentTimeMillis()}.jpg"
            val file = store.file(note, name).apply { createNewFile() }
            val uri = Files.uri(this, file)
            waiting = name
            keep()
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(null, uri) }
            try {
                startActivityForResult(intent, TAKE)
            } catch (_: ActivityNotFoundException) {
                file.delete()
                Toast.makeText(this, R.string.no_camera, Toast.LENGTH_LONG).show()
            }
        }.show()
    }

    /** Another page comes to the front, and Android may end this one meanwhile. */
    private fun keep() {
        dirty = true
        save()
        store.put(note)
    }

    private fun draw(file: String?) {
        keep()
        startActivityForResult(Intent(this, DrawActivity::class.java).putExtra("note", note.id).putExtra("file", file ?: "drawing-${System.currentTimeMillis()}.png"), DRAW)
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        when (request) {
            TAKE -> waiting?.let { name ->
                waiting = null
                if (store.file(note, name).length() > 0) add(name) else store.file(note, name).delete()
            }
            DRAW -> data?.getStringExtra("file")?.let { name -> if (name in note.files) showFiles() else if (store.file(note, name).length() > 0) add(name) }
            CHOOSE -> if (result == RESULT_OK && data != null) copy(data.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } } ?: listOfNotNull(data.data))
        }
    }

    private fun copy(uris: List<Uri>) {
        keep()
        val here = note
        worker.execute {
            for ((i, uri) in uris.withIndex()) {
                val type = contentResolver.getType(uri).orEmpty()
                if (!type.startsWith("image/")) continue
                val end = MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "jpg"
                val name = "photo-${System.currentTimeMillis()}-$i.$end"
                val file = store.file(here, name)
                try {
                    contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use(input::copyTo) }
                    main.post { add(name) }
                } catch (e: IOException) {
                    file.delete()
                    main.post { Toast.makeText(this, getString(R.string.problem, e.message), Toast.LENGTH_LONG).show() }
                }
            }
        }
    }

    private fun add(name: String) {
        change(note.copy(files = note.files + name, changed = System.currentTimeMillis()))
        if (isDestroyed) store.put(note) else showFiles()
    }

    private fun showFiles() {
        files.removeAllViews()
        for (name in note.files) {
            val file = store.file(note, name)
            val view = if (Kind.voice(name)) voiceRow(file) else pictureView(file)
            view.setOnLongClickListener {
                AlertDialog.Builder(this).setMessage(R.string.take_away).setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.delete) { _, _ ->
                    quiet()
                    file.delete()
                    File(file.path.removeSuffix(".png") + ".json").delete()
                    change(note.copy(files = note.files - name))
                    showFiles()
                }.show()
                true
            }
            files.addView(view, wide(top = dp(10)))
        }
    }

    private fun pictureView(file: File) = ImageView(this).apply {
        adjustViewBounds = true
        background = shape(getColor(R.color.card), 18)
        clipToOutline = true
        minimumHeight = dp(80)
        contentDescription = getString(if (Kind.drawing(file.name)) R.string.drawing else R.string.photo)
        setOnClickListener {
            if (Kind.drawing(file.name)) return@setOnClickListener draw(file.name)
            val uri = Files.uri(this@EditActivity, file)
            try {
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, contentResolver.getType(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this@EditActivity, R.string.no_viewer, Toast.LENGTH_LONG).show()
            }
        }
        worker.execute {
            val picture = Kind.decode(file, resources.displayMetrics.widthPixels)
            main.post { if (picture != null) setImageBitmap(picture) else setImageResource(R.drawable.ic_photo) }
        }
    }

    // Voices

    private var recorder: MediaRecorder? = null
    private var recording: String? = null
    private var began = 0L
    private var player: MediaPlayer? = null
    private var playing: Pair<String, ImageView>? = null

    private fun speak() {
        if (recorder != null) return quiet()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        quiet()
        val name = "voice-${System.currentTimeMillis()}.m4a"
        val new = MediaRecorder(this)
        try {
            new.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            new.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            new.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            new.setAudioSamplingRate(44100)
            new.setAudioEncodingBitRate(96_000)
            new.setOutputFile(store.file(note, name))
            new.prepare()
            new.start()
        } catch (e: Exception) {
            new.release()
            return Toast.makeText(this, getString(R.string.problem, e.message), Toast.LENGTH_LONG).show()
        }
        recorder = new
        recording = name
        began = System.currentTimeMillis()
        voice.imageTintList = getColorStateList(R.color.red)
        voice.contentDescription = getString(R.string.stop)
        window.decorView.keepScreenOn = true
        main.post(count)
    }

    private val count = object : Runnable {
        override fun run() {
            if (recorder == null) return
            info.text = getString(R.string.speaking, DateUtils.formatElapsedTime((System.currentTimeMillis() - began) / 1000))
            main.postDelayed(this, 500)
        }
    }

    /** Ends recording and playing. */
    private fun quiet() {
        recorder?.let { old ->
            recorder = null
            // A recording shorter than a moment has nothing inside, and Android says so with an error.
            val good = runCatching { old.stop() }.isSuccess
            old.release()
            voice.imageTintList = getColorStateList(R.color.text)
            voice.contentDescription = getString(R.string.voice)
            window.decorView.keepScreenOn = false
            recording?.let { if (good) add(it) else store.file(note, it).delete() }
            bind()
        }
        player?.release()
        player = null
        playing?.second?.setImageResource(R.drawable.ic_play)
        playing = null
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) {
        if (code == 1 && results.firstOrNull() == PackageManager.PERMISSION_GRANTED) speak()
    }

    private fun voiceRow(file: File) = line().apply {
        background = pressable(getColor(R.color.card), 18)
        minimumHeight = dp(60)
        setPadding(dp(16), 0, dp(20), 0)
        val sign = ImageView(context).apply { setImageResource(R.drawable.ic_play); imageTintList = getColorStateList(R.color.text) }
        addView(sign, LinearLayout.LayoutParams(dp(24), dp(24)))
        addView(text(getString(R.string.voice), 16f), share(dp(14)))
        val length = text("", 14f, R.color.muted).apply { fontFeatureSettings = "tnum" }
        addView(length, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        worker.execute {
            val seconds = runCatching {
                android.media.MediaMetadataRetriever().use { it.setDataSource(file.path); it.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000 }
            }.getOrDefault(0)
            main.post { length.text = DateUtils.formatElapsedTime(seconds) }
        }
        setOnClickListener {
            val same = playing?.first == file.name
            quiet()
            if (same) return@setOnClickListener
            try {
                player = MediaPlayer().apply {
                    setDataSource(file.path)
                    setOnCompletionListener { quiet() }
                    prepare()
                    start()
                }
                playing = file.name to sign
                sign.setImageResource(R.drawable.ic_pause)
            } catch (e: IOException) {
                quiet()
                Toast.makeText(context, getString(R.string.problem, e.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        private const val TAKE = 1
        private const val CHOOSE = 2
        private const val DRAW = 3
        const val VOICE = "org.centumos.notes.VOICE"

        private fun local(time: Long) = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(time), ZoneId.systemDefault())

        fun date(context: Context, time: Long): String = DateUtils.formatDateTime(
            context, time, if (DateUtils.isToday(time)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or if (time > System.currentTimeMillis()) DateUtils.FORMAT_SHOW_TIME else 0,
        )
    }
}
