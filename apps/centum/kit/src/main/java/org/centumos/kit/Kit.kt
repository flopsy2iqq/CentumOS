package org.centumos.kit

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

fun Context.shape(color: Int, radius: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
}

/** A press is the only motion in the app. */
fun Context.pressable(color: Int, radius: Int) =
    RippleDrawable(ColorStateList.valueOf(getColor(R.color.press)), shape(color, radius), shape(-1, radius))

fun Context.text(value: CharSequence, size: Float, color: Int = R.color.text, bold: Boolean = false) = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(getColor(color))
    if (bold) typeface = Typeface.create(Typeface.DEFAULT, 500, false)
}

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.line() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

fun Context.button(title: Int, onClick: () -> Unit) = text(getString(title), 15f, bold = true).apply {
    gravity = Gravity.CENTER
    minHeight = dp(48)
    setPadding(dp(16), 0, dp(16), 0)
    background = pressable(getColor(R.color.card), 16)
    accessibilityDelegate = ButtonRole
    setOnClickListener { onClick() }
}

object ButtonRole : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.className = "android.widget.Button"
    }
}

fun wide(height: Int = WRAP_CONTENT, top: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, height).apply { topMargin = top }

fun share(start: Int = 0) = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = start }

/** Keeps the content clear of the system bars, the camera hole and the keyboard. */
fun Activity.show(root: View, dark: Boolean = false) {
    root.setBackgroundColor(getColor(if (dark) R.color.night else R.color.page))
    // The own margins of the page stay and are added to those of the system.
    val (left, top, right, bottom) = listOf(root.paddingLeft, root.paddingTop, root.paddingRight, root.paddingBottom)
    root.setOnApplyWindowInsetsListener { view, insets ->
        val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
        view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
        WindowInsets.CONSUMED
    }
    setContentView(root)
    val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
    window.insetsController?.setSystemBarsAppearance(if (!dark && resources.getBoolean(R.bool.light)) light else 0, light)
}

/** A picture that works as a button. It is 48 dp wide, so that a finger finds it. */
fun Context.icon(picture: Int, title: Int, tint: Int = R.color.text, onClick: () -> Unit) = ImageView(this).apply {
    setImageResource(picture)
    imageTintList = ColorStateList.valueOf(getColor(tint))
    scaleType = ImageView.ScaleType.CENTER
    contentDescription = getString(title)
    background = RippleDrawable(ColorStateList.valueOf(getColor(R.color.press)), null, shape(-1, 24))
    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    accessibilityDelegate = ButtonRole
    setOnClickListener { onClick() }
}
