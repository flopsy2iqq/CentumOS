package org.centumos.kit

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/** The pages of an app and the bar at the bottom that switches them, where a thumb reaches it. Pages are built when needed. */
class Tabs(private val activity: Activity, private val pages: List<Page>, private val onPage: (Int) -> Unit = {}) {
    class Page(val title: Int, val picture: Int, val build: () -> View)

    private val built = arrayOfNulls<View>(pages.size)
    private val frame = FrameLayout(activity)
    private val bar = activity.line().apply {
        background = activity.shape(activity.getColor(R.color.card), 26)
        setPadding(activity.dp(6), activity.dp(6), activity.dp(6), activity.dp(6))
    }
    private val cells = pages.mapIndexed { i, page ->
        activity.column().apply {
            gravity = Gravity.CENTER
            minimumHeight = activity.dp(52)
            background = activity.pressable(Color.TRANSPARENT, 20)
            addView(ImageView(activity).apply { setImageResource(page.picture) }, LinearLayout.LayoutParams(activity.dp(24), activity.dp(24)))
            addView(activity.text(activity.getString(page.title), 11f).apply { gravity = Gravity.CENTER; maxLines = 1 }, wide(top = activity.dp(2)))
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.RadioButton"
                }
            }
            contentDescription = activity.getString(page.title)
            setOnClickListener { go(i) }
            bar.addView(this, share())
        }
    }

    /** What the window shows: give it to [show]. */
    val root = activity.column().apply {
        addView(frame, wide(0).apply { weight = 1f })
        addView(bar, wide().apply { setMargins(activity.dp(12), activity.dp(6), activity.dp(12), activity.dp(10)) })
    }

    var now = -1
        private set

    fun page(i: Int): View? = built[i]

    fun go(i: Int) {
        if (i == now) return
        if (now >= 0) built[now]?.visibility = View.GONE
        now = i
        val page = built[i] ?: pages[i].build().also {
            built[i] = it
            frame.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        page.visibility = View.VISIBLE
        cells.forEachIndexed { k, cell ->
            val color = activity.getColor(if (k == i) R.color.text else R.color.muted)
            cell.isSelected = k == i
            (cell.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(color)
            (cell.getChildAt(1) as android.widget.TextView).setTextColor(color)
            cell.background = activity.pressable(if (k == i) activity.getColor(R.color.track) else Color.TRANSPARENT, 20)
        }
        onPage(i)
    }
}

/** The name of a page, in the middle, because the corners of an old screen may not work. */
fun Activity.heading(title: CharSequence) = text(title, 28f, bold = true).apply {
    gravity = Gravity.CENTER
    minHeight = dp(64)
    isAccessibilityHeading = true
}
