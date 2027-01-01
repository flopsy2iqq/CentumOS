package org.centumos.centum.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Process
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Load
import org.centumos.centum.core.RootShell
import org.centumos.centum.core.quote
import org.centumos.kit.ButtonRole
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide

/** Shows who loads the phone and stops an app on request. It measures only when it is opened or refreshed. */
class LoadActivity : Activity() {
    private lateinit var list: LinearLayout

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column()
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(16)) }
        page.addView(text(getString(R.string.load_title), 24f, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(64)
            isAccessibilityHeading = true
        }, wide())
        list = column()
        page.addView(list, wide())
        root.addView(ScrollView(this).apply { addView(page) }, wide(0).apply { weight = 1f })
        val bottom = line().apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
        bottom.addView(button(R.string.back, ::finish), share())
        bottom.addView(button(R.string.measure_again, ::measure), share(dp(12)))
        root.addView(bottom, wide())
        show(root)
        measure()
    }

    private fun measure() {
        list.removeAllViews()
        list.addView(text(getString(R.string.measuring), 16f, R.color.muted).apply {
            gravity = Gravity.CENTER
            minHeight = dp(120)
        }, wide())
        centum.background({ Load.read() }, ::fill)
    }

    private fun fill(load: Load) {
        list.removeAllViews()
        card(R.string.load_processor, load.processor.map { row(app(it.name), it.name, getString(R.string.u_percent, it.amount)) })
        card(R.string.load_memory, load.memory.map { row(app(it.name), it.name, size(it.amount * 1024)) })
        card(R.string.load_storage, load.writers.map { (uid, bytes) ->
            val name = packageManager.getPackagesForUid(uid)?.singleOrNull()
            row(name?.let(::app), name ?: packageManager.getNameForUid(uid) ?: "UID $uid", size(bytes))
        })
    }

    private fun card(title: Int, rows: List<View>) {
        list.addView(text(getString(title), 13f, R.color.muted, bold = true).apply {
            setPadding(dp(16), dp(16), 0, dp(8))
            isAccessibilityHeading = true
        })
        val card = column().apply { background = shape(getColor(R.color.card), 20) }
        if (rows.isEmpty()) card.addView(row(null, getString(R.string.unknown), ""))
        rows.take(ROWS).forEach { card.addView(it, wide()) }
        list.addView(card, wide())
    }

    private fun row(app: ApplicationInfo?, name: String, amount: String): View {
        val line = line().apply { minimumHeight = dp(52); setPadding(dp(16), dp(6), dp(8), dp(6)) }
        val label = app?.loadLabel(packageManager)?.toString() ?: name
        line.addView(text(label, 16f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, share())
        line.addView(text(amount, 14f, R.color.muted).apply { setPadding(dp(12), 0, dp(8), 0) })
        if (app != null && stoppable(app)) line.addView(text(getString(R.string.stop), 14f, R.color.accent, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            contentDescription = getString(R.string.stop) + ": " + label
            accessibilityDelegate = ButtonRole
            setOnClickListener { confirm(app.packageName, label) }
        })
        return line
    }

    private fun confirm(name: String, label: String) {
        AlertDialog.Builder(this).setTitle(label).setMessage(R.string.stop_about)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.stop) { _, _ ->
                centum.background({ RootShell.run(listOf("am force-stop ${quote(name)}")) }) { measure() }
            }.show()
    }

    /** System parts restart at once or break something, so only installed apps can be stopped. */
    private fun stoppable(app: ApplicationInfo) =
        app.packageName != packageName && app.uid >= Process.FIRST_APPLICATION_UID &&
            app.flags and ApplicationInfo.FLAG_SYSTEM == 0

    /** A process is named after its app, with an optional suffix after a colon. */
    private fun app(process: String) =
        runCatching { packageManager.getApplicationInfo(process.substringBefore(':'), 0) }.getOrNull()

    private fun size(bytes: Long) = Formatter.formatShortFileSize(this, bytes)

    private companion object {
        const val ROWS = 6
    }
}
