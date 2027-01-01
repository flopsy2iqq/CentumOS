package org.centumos.centum.ui

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.widget.LinearLayout
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Phone
import org.centumos.centum.core.RootShell
import org.centumos.kit.Gauge
import org.centumos.kit.button
import org.centumos.kit.dp
import org.centumos.kit.text
import org.centumos.kit.wide
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/** What this phone is, without the numbers that nobody should see on a screenshot. */
class AboutActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = page(getString(R.string.l_about), button(R.string.in_android) { open(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) })
        val mark = Gauge(this, mark = true)
        page.addView(mark, LinearLayout.LayoutParams(dp(150), dp(150)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        mark.value = 0.8f
        // The name of the system stands in the version that the image wrote there.
        val name = Build.DISPLAY.takeIf { it.startsWith("CentumOS") } ?: "CentumOS"
        page.addView(text(name, 22f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) }, wide())
        page.addView(text("${Build.MANUFACTURER} ${Build.MODEL}", 14f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, dp(16)) }, wide())

        val patch = runCatching { LocalDate.parse(Build.VERSION.SECURITY_PATCH).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) }.getOrDefault(Build.VERSION.SECURITY_PATCH)
        val cores = Runtime.getRuntime().availableProcessors()
        val fastest = (0 until cores).mapNotNull { runCatching { File("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq").readText().trim().toInt() }.getOrNull() }.maxOrNull()
        val phone = Phone.read(this)
        val kernel = link(0, getString(R.string.kernel), System.getProperty("os.version").orEmpty())
        page.addView(card(
            link(0, getString(R.string.android_version), end = Build.VERSION.RELEASE).view,
            link(0, getString(R.string.patch), end = patch).view,
            kernel.view,
        ), wide())
        page.addView(card(
            link(0, getString(R.string.chip), end = listOfNotNull(Build.SOC_MODEL.takeIf { it != Build.UNKNOWN }, resources.getQuantityString(R.plurals.cores, cores, cores), fastest?.takeIf { it >= 100_000 }?.let { getString(R.string.gigahertz, "%.1f".format(it / 1_000_000f)) }).joinToString("  ·  ")).view,
            link(0, getString(R.string.ram), end = getString(R.string.gigabytes, "%.1f".format(phone.memory / 1_073_741_824.0))).view,
            link(0, getString(R.string.display), end = resources.displayMetrics.let { "${it.widthPixels} × ${windowManager.currentWindowMetrics.bounds.height()}  ·  ${getString(R.string.hertz, display?.refreshRate?.roundToInt() ?: 60)}" }).view,
            link(0, getString(R.string.uptime), end = DateUtils.formatElapsedTime(SystemClock.elapsedRealtime() / 1000)).view,
        ), wide(top = dp(12)))
        page.addView(card(link(R.drawable.ic_globe, getString(R.string.source), getString(R.string.source_about)) { open(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/flopsy2iqq/CentumOS"))) }.view), wide(top = dp(12)))
        centum.background({ RootShell.run(listOf("uname -r")) }) { if (it.ok) kernel.tell(it.text.trim()) }
    }
}
