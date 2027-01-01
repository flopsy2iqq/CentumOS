package org.centumos.centum.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.Toast
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Program
import org.centumos.centum.core.Programs
import org.centumos.centum.core.RootOutput
import org.centumos.kit.ButtonRole
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.share
import org.centumos.kit.text
import org.centumos.kit.wide

/** One app on one page: its size, its rights, what it may do in the background, and its end. */
class AppActivity : Activity() {
    private val name by lazy { intent.getStringExtra(NAME) ?: intent.data?.schemeSpecificPart.orEmpty() }
    private lateinit var body: LinearLayout

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val app = runCatching { packageManager.getApplicationInfo(name, 0) }.getOrNull() ?: return finish()
        val page = page(app.loadLabel(packageManager), button(R.string.in_android) { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", name, null))) })
        page.addView(ImageView(this).apply { setImageDrawable(app.loadIcon(packageManager)) }, LinearLayout.LayoutParams(dp(72), dp(72)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        body = column()
        page.addView(body, wide())
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private class Known(val info: PackageInfo, val program: Program, val background: Programs.Background, val rights: Map<Programs.Right, Boolean>)

    private fun load() = centum.background({
        runCatching {
            val info = info()
            Known(info, Programs.measured(this, Programs.read(this).first { it.name == name }), Programs.background(this, name), Programs.rights(info))
        }.getOrNull()
    }) { if (it == null) finish() else if (!isDestroyed) fill(it) }

    private fun fill(known: Known) {
        val one = known.program
        val fixed = Programs.fixed(one, this)
        body.removeAllViews()
        body.addView(text(listOf(known.info.versionName.orEmpty(), one.name).filter { it.isNotEmpty() }.joinToString("\n"), 13f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0); setTextIsSelectable(true) }, wide())

        val acts = line()
        fun act(title: Int, on: Boolean = true, work: () -> Unit) = acts.addView(button(title, work).apply {
            isEnabled = on
            alpha = if (on) 1f else 0.4f
            setPadding(dp(4), 0, dp(4), 0)
            // Four words in a row: a long one gets smaller and does not break.
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP)
        }, share(if (acts.childCount > 0) dp(8) else 0))
        act(R.string.open_app, one.visible && !one.frozen) { packageManager.getLaunchIntentForPackage(name)?.let { open(it) } }
        act(R.string.stop, !fixed && !one.frozen) { change { Programs.stop(name) } }
        act(if (one.frozen) R.string.thaw else R.string.freeze, !fixed) {
            if (one.frozen) change { Programs.freeze(name, false) } else confirm(R.string.freeze, R.string.freeze_about) { Programs.freeze(name, true) }
        }
        act(R.string.remove, !fixed && !one.own) { open(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", name, null))) }
        body.addView(acts, wide(top = dp(16)))

        body.addView(small(R.string.takes))
        body.addView(card(
            link(0, getString(R.string.app_size), end = Formatter.formatShortFileSize(this, one.size - one.data - one.cache)).view,
            link(0, getString(R.string.app_data), end = Formatter.formatShortFileSize(this, one.data)) { if (!fixed) confirm(R.string.clear_data, R.string.clear_data_about) { Programs.clearAll(name) } }.view,
            link(0, getString(R.string.app_cache), getString(R.string.cache_about), Formatter.formatShortFileSize(this, one.cache)) { change { Programs.clearCache(name) } }.view,
            link(0, getString(R.string.week), AppsActivity.last(this, one), DateUtils.formatElapsedTime(one.week / 1000).let { if (one.week < 60_000) getString(R.string.less_minute) else it }).view,
        ), wide())

        body.addView(small(R.string.in_background))
        val modes = listOf(R.string.b_free, R.string.b_normal, R.string.b_strict)
        body.addView(card(column().apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            addView(segments(modes.map(::getString), known.background.ordinal) { change { Programs.background(name, Programs.Background.entries[it]) } }, wide())
            addView(text(getString(R.string.background_about), 13f, R.color.muted).apply { setPadding(dp(4), dp(10), dp(4), 0) }, wide())
        }), wide())

        body.addView(small(R.string.l_app_rights))
        val rows = known.rights.map { (right, on) -> toggle(title(right), on) { now -> change { move(known.info, right, now) } } }
        body.addView(if (rows.isEmpty()) card(link(0, getString(R.string.no_rights)).view) else card(*rows.toTypedArray()), wide())
        body.addView(card(link(R.drawable.ic_bell, getString(R.string.its_notes)) { open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, name)) }.view), wide(top = dp(12)))
    }

    private fun info(): PackageInfo = packageManager.getPackageInfo(name, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))

    /** Android keeps some rights of its own apps as they are, and the command does not always say so. */
    private fun move(old: PackageInfo, right: Programs.Right, on: Boolean): RootOutput {
        val output = Programs.right(old, right, on)
        return if (Programs.rights(info())[right] == on) output else RootOutput(false, output.text.lines().firstOrNull { "Exception" in it } ?: getString(R.string.stays))
    }

    private fun toggle(title: Int, on: Boolean, act: (Boolean) -> Unit): View {
        val row = line().apply { minimumHeight = dp(54); setPadding(dp(16), dp(6), dp(16), dp(6)); background = pressable(0, 20); accessibilityDelegate = ButtonRole }
        val switch = Switch(this).apply { isChecked = on; isClickable = false; isFocusable = false }
        row.addView(text(getString(title), 16f), share())
        row.addView(switch, LinearLayout.LayoutParams(-2, dp(32)))
        row.setOnClickListener { switch.isChecked = !switch.isChecked; act(switch.isChecked) }
        return row
    }

    private fun title(right: Programs.Right) = when (right) {
        Programs.Right.NOTES -> R.string.r_notes
        Programs.Right.CAMERA -> R.string.r_camera
        Programs.Right.MICROPHONE -> R.string.r_microphone
        Programs.Right.PLACE -> R.string.r_place
        Programs.Right.PICTURES -> R.string.r_pictures
        Programs.Right.MUSIC -> R.string.r_music
        Programs.Right.CONTACTS -> R.string.r_contacts
        Programs.Right.CALENDAR -> R.string.r_calendar
        Programs.Right.PHONE -> R.string.r_phone
        Programs.Right.CALLS -> R.string.r_calls
        Programs.Right.SMS -> R.string.r_sms
        Programs.Right.NEARBY -> R.string.r_nearby
        Programs.Right.MOTION -> R.string.r_motion
    }

    private fun confirm(title: Int, about: Int, work: () -> RootOutput) = AlertDialog.Builder(this).setTitle(title).setMessage(about).setNegativeButton(android.R.string.cancel, null).setPositiveButton(title) { _, _ -> change(work) }.show().let { }

    private fun change(work: () -> RootOutput) = centum.background({ work() }) { output ->
        Toast.makeText(this, if (output.ok) getString(R.string.done) else getString(R.string.failed, output.text.trim().take(200).ifEmpty { getString(R.string.no_root) }), Toast.LENGTH_SHORT).show()
        load()
    }

    companion object {
        private const val NAME = "name"
        fun intent(context: Context, name: String): Intent = Intent(context, AppActivity::class.java).putExtra(NAME, name)
    }
}
