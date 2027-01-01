package org.centumos.sound

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.Dial
import org.centumos.kit.Rows
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide

class SoundActivity : Activity() {
    private val store by lazy { Store(this) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val main = Handler(Looper.getMainLooper())
    private lateinit var output: Output
    private lateinit var profile: Profile

    /** A person looks at the profile of another output than the one that plays. */
    private var chosen = false
    private lateinit var place: TextView
    private lateinit var note: TextView
    private lateinit var switch: Switch
    private lateinit var curve: CurveView
    private lateinit var dial: Dial
    private lateinit var balance: Dial
    private lateinit var boost: Dial
    private lateinit var night: Switch
    private lateinit var correction: TextView

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = later()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = later()
    }

    private fun later() {
        main.postDelayed({ if (!isDestroyed && !chosen) load(Output.now(audio)) }, 500)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(24)) }
        page.addView(text(getString(R.string.app_name), 28f, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(64)
            isAccessibilityHeading = true
        }, wide())
        page.addView(head(), wide())

        curve = CurveView(this).apply {
            background = shape(getColor(R.color.card), 24)
            onPick = { showBand() }
            onGain = { band, gain -> change(profile.copy(gains = profile.gains.mapIndexed { i, old -> if (i == band) gain else old })) }
        }
        page.addView(curve, wide(dp(250), dp(12)))
        dial = Dial(this, getColor(R.color.text)).apply {
            onPick = { i -> change(profile.copy(gains = profile.gains.mapIndexed { band, old -> if (band == curve.band) i / 2f - Curve.MOST else old })) }
        }
        page.addView(dial, wide(dp(68), dp(4)))

        val buttons = line()
        buttons.addView(button(R.string.flat) { change(profile.copy(gains = Profile().gains)) }, share())
        buttons.addView(button(R.string.curves, ::curves), share(dp(12)))
        page.addView(buttons, wide(top = dp(8)))

        page.addView(title(R.string.more))
        val card = column().apply { background = shape(getColor(R.color.card), 20) }
        balance = Dial(this, getColor(R.color.text)).apply { onPick = { change(profile.copy(balance = (it - 20) / 20f)) } }
        card.addView(number(R.string.balance, null, balance))
        card.addView(divider())
        boost = Dial(this, getColor(R.color.text)).apply { onPick = { change(profile.copy(boost = it)) } }
        card.addView(number(R.string.boost, R.string.boost_note, boost))
        card.addView(divider())
        night = Switch(this).apply {
            isClickable = false
            isFocusable = false
        }
        card.addView(row(getString(R.string.night), getString(R.string.night_note), night) {
            night.isChecked = !night.isChecked
            change(profile.copy(night = night.isChecked))
        })
        card.addView(divider())
        correction = text("", 14f, R.color.accent).apply { gravity = Gravity.END; maxWidth = dp(150) }
        card.addView(row(getString(R.string.correction), getString(R.string.correction_note), correction, ::correct))
        page.addView(card, wide())

        page.addView(title(R.string.how))
        Rows(this, store.settings) { SoundService.update(this); check() }.apply {
            card { toggle("single", false, R.string.single, R.string.single_note) }
            into(page)
        }
        show(ScrollView(this).apply { addView(page) })
        load(Output.now(audio))
    }

    // Parts of the page

    private fun head(): View {
        val row = line().apply {
            background = shape(getColor(R.color.card), 20)
            setPadding(dp(4), dp(4), dp(16), dp(4))
        }
        val words = column().apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = pressable(Color.TRANSPARENT, 16)
            accessibilityDelegate = ButtonRole
            setOnClickListener { outputs() }
        }
        place = text("", 17f, bold = true)
        note = text("", 13f, R.color.muted)
        words.addView(place)
        words.addView(note)
        row.addView(words, share())
        switch = Switch(this).apply {
            contentDescription = getString(R.string.app_name)
            setOnCheckedChangeListener { _, on ->
                if (on == store.on) return@setOnCheckedChangeListener
                store.on = on
                // The sound works without an answer. Only the line in the shade needs it.
                if (on && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
                }
                SoundService.update(this@SoundActivity)
                curve.live = on
                check()
            }
        }
        row.addView(switch, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)))
        return row
    }

    private fun title(words: Int) = text(getString(words), 13f, R.color.muted, bold = true).apply {
        setPadding(dp(16), dp(18), dp(16), dp(8))
        isAccessibilityHeading = true
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(getColor(R.color.divider))
        layoutParams = wide(dp(1)).apply { marginStart = dp(16); marginEnd = dp(16) }
    }

    private fun number(title: Int, note: Int?, dial: Dial) = column().apply {
        setPadding(dp(16), dp(12), dp(16), dp(10))
        addView(text(getString(title), 16f))
        if (note != null) addView(text(getString(note), 13f, R.color.muted))
        dial.contentDescription = getString(title)
        addView(dial, wide(dp(60)))
    }

    private fun row(title: String, note: String, end: View, tap: () -> Unit) = line().apply {
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = pressable(Color.TRANSPARENT, 20)
        accessibilityDelegate = ButtonRole
        addView(column().apply {
            addView(text(title, 16f))
            addView(text(note, 13f, R.color.muted))
        }, share())
        addView(end, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
        setOnClickListener { tap() }
    }

    // Values

    private fun load(new: Output) {
        output = new
        profile = store.profile(new)
        curve.live = store.on
        switch.isChecked = store.on
        balance.show(41, (profile.balance * 20).toInt() + 20, 10) { i ->
            val part = (i - 20) * 5
            if (part == 0) getString(R.string.middle) else getString(if (part < 0) R.string.left else R.string.right, Math.abs(part))
        }
        boost.show(13, profile.boost, 3) { getString(R.string.decibels, if (it == 0) "0" else "+$it") }
        bind()
        showBand()
        check()
    }

    private fun bind() {
        curve.gains = profile.gains
        curve.correction = profile.correction
        night.isChecked = profile.night
        correction.text = if (profile.correction == null) getString(R.string.none) else profile.correctionName ?: getString(R.string.own)
    }

    private fun showBand() = dial.show((Curve.MOST * 4).toInt() + 1, ((profile.gains[curve.band] + Curve.MOST) * 2).toInt(), 6) { i ->
        getString(R.string.band_gain, CurveView.pitch(this, Curve.BANDS[curve.band]), "%+.1f".format(i / 2f - Curve.MOST))
    }

    private fun change(new: Profile) {
        profile = new
        store.save(output, new)
        bind()
        dial.follow(((new.gains[curve.band] + Curve.MOST) * 2).toInt())
        SoundService.update(this)
    }

    private fun check() {
        place.text = output.title(this)
        val now = Output.now(audio) == output
        note.text = getString(
            when {
                !store.on -> R.string.is_off
                !Tuner.possible() -> R.string.impossible
                !now -> R.string.not_now
                !SoundService.working -> R.string.refused
                else -> R.string.now
            },
        )
        // The answer of the sound system comes a moment later.
        main.removeCallbacks(recheck)
        if (store.on) main.postDelayed(recheck, 800)
    }

    private val recheck = Runnable {
        if (store.on && !SoundService.working && Output.now(audio) == output) note.text = getString(R.string.refused)
    }

    // Lists

    private fun outputs() {
        val now = Output.now(audio)
        val all = (listOf(now, Output.SPEAKER, Output.WIRED) + store.outputs()).distinct()
        AlertDialog.Builder(this).setTitle(R.string.outputs)
            .setSingleChoiceItems(all.map { it.title(this) }.toTypedArray(), all.indexOf(output)) { dialog, i ->
                dialog.dismiss()
                chosen = all[i] != now
                load(all[i])
            }
            .setNeutralButton(R.string.copy_here) { _, _ -> copyFrom(all - output) }
            .show()
    }

    private fun copyFrom(others: List<Output>) {
        AlertDialog.Builder(this).setTitle(R.string.copy_from).setItems(others.map { it.title(this) }.toTypedArray()) { _, i ->
            store.save(output, store.profile(others[i]))
            load(output)
            SoundService.update(this)
        }.show()
    }

    private fun curves() {
        val names = store.curves()
        val items = listOf(getString(R.string.save_curve)) + names
        AlertDialog.Builder(this).setTitle(R.string.curves).setItems(items.toTypedArray()) { _, i ->
            if (i == 0) return@setItems askName()
            val name = names[i - 1]
            AlertDialog.Builder(this).setTitle(name)
                .setPositiveButton(R.string.use) { _, _ ->
                    store.curve(name)?.let { change(profile.copy(gains = it.gains)) }
                    showBand()
                }
                .setNeutralButton(R.string.delete) { _, _ -> store.dropCurve(name) }
                .show()
        }.show()
    }

    private fun askName() {
        val field = EditText(this).apply {
            hint = getString(R.string.name)
            isSingleLine = true
        }
        val frame = column().apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field, wide()) }
        AlertDialog.Builder(this).setTitle(R.string.save_curve).setView(frame).setPositiveButton(R.string.save) { _, _ ->
            val name = field.text.trim().take(40).toString()
            if (name.isNotEmpty()) store.saveCurve(name, profile)
        }.show()
        field.requestFocus()
    }

    private fun correct() {
        val items = listOfNotNull(R.string.from_file, R.string.from_clipboard, R.string.no_correction.takeIf { profile.correction != null })
        AlertDialog.Builder(this).setTitle(R.string.correction).setItems(items.map(::getString).toTypedArray()) { _, i ->
            when (items[i]) {
                R.string.from_file -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/*"), FILE)
                R.string.from_clipboard -> take(getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty(), null)
                else -> change(profile.copy(correction = null, correctionName = null))
            }
        }.show()
    }

    private fun take(words: String, name: String?) {
        val values = Curve.parse(words) ?: return Toast.makeText(this, R.string.no_curve, Toast.LENGTH_LONG).show()
        change(profile.copy(correction = values, correctionName = name))
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        val words = runCatching { contentResolver.openInputStream(uri)!!.use { it.readNBytes(256 * 1024).decodeToString() } }.getOrDefault("")
        val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        take(words, name?.substringBeforeLast('.')?.removeSuffix(" GraphicEQ")?.removeSuffix(" ParametricEQ"))
    }

    override fun onResume() {
        super.onResume()
        audio.registerAudioDeviceCallback(devices, main)
        load(if (chosen) output else Output.now(audio))
    }

    override fun onPause() {
        audio.unregisterAudioDeviceCallback(devices)
        super.onPause()
    }

    private companion object {
        const val FILE = 1
    }
}
