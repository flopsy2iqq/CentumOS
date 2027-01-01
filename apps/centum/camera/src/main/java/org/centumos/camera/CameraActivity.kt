package org.centumos.camera

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import android.media.MediaActionSound
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.centumos.kit.ButtonRole
import org.centumos.kit.Dial
import org.centumos.kit.Ring
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.text
import org.centumos.kit.wide
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class CameraActivity : Activity(), Engine.Events, SurfaceHolder.Callback, SensorEventListener {
    private val options by lazy { Options(this) }
    private val saver by lazy { Saver(this) }
    private val engine by lazy { Engine(this, saver, this) }
    private val sound = MediaActionSound()
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private lateinit var root: FrameLayout
    private lateinit var finder: FrameLayout
    private lateinit var surface: SurfaceView
    private lateinit var glass: Overlay
    private lateinit var assist: Assist
    private lateinit var bar: LinearLayout
    private lateinit var bottom: LinearLayout
    private lateinit var chips: LinearLayout
    private lateinit var dial: Dial
    private lateinit var manual: ImageView
    private lateinit var auto: TextView
    private lateinit var modes: LinearLayout
    private lateinit var shutter: Ring
    private lateinit var backButton: ImageView
    private lateinit var turnButton: ImageView
    private lateinit var bubble: TextView
    private lateinit var clock: TextView
    private lateinit var card: LinearLayout
    private lateinit var white: View
    private var question: View? = null

    private var lenses: List<Lens> = emptyList()
    private lateinit var lens: Lens
    private var mode = Mode.PHOTO
    private var controls = Controls()
    private var knobs: List<Knob> = emptyList()
    private lateinit var knob: Knob
    private var manualOpen = false
    private var reading: Reading? = null
    private var free = true
    private var filming = false
    private var paused = false
    private var filmStart = 0L
    private var filmBefore = 0L
    private var turn = 0
    private var last: Uri? = null
    private var insets = android.graphics.Insets.NONE

    /** Another app waits for one picture or film. */
    private val wantsPhoto get() = intent.action == MediaStore.ACTION_IMAGE_CAPTURE || intent.action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE
    private val wantsFilm get() = intent.action == MediaStore.ACTION_VIDEO_CAPTURE
    private val wanted get() = wantsPhoto || wantsFilm
    private val overLock get() = intent.action == MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE || intent.action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (overLock) setShowWhenLocked(true)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        window.setDecorFitsSystemWindows(false)
        window.navigationBarColor = Color.TRANSPARENT
        window.statusBarColor = Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        build()
        window.insetsController?.run {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.statusBars())
        }
        mode = when {
            wantsPhoto -> Mode.PHOTO
            wantsFilm || intent.action == MediaStore.INTENT_ACTION_VIDEO_CAMERA -> Mode.VIDEO
            intent.action in PHOTO_ACTIONS -> Mode.PHOTO
            intent.action == ACTION_CODE -> Mode.CODE
            else -> options.mode
        }
        @Suppress("DEPRECATION")
        engine.target = if (wanted) intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT) else null
        lenses = Lens.all(getSystemService(CameraManager::class.java))
        if (lenses.isEmpty()) return finish()
        lens = lenses.firstOrNull { !it.front && !it.macro } ?: lenses[0]
        show(mode)
        if (!overLock && !wanted) findLast()
    }

    // Building the page

    private fun build() {
        root = FrameLayout(this).apply { setBackgroundColor(getColor(R.color.night)) }
        surface = SurfaceView(this).apply { holder.addCallback(this@CameraActivity) }
        glass = Overlay(this)
        assist = Assist(surface, glass)
        finder = FrameLayout(this).apply {
            addView(surface)
            addView(glass)
            contentDescription = getString(R.string.finder)
            setOnTouchListener(Touches())
        }
        root.addView(finder)
        bar = line().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        root.addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, dp(48)))
        buildBottom()
        root.addView(bottom, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))

        bubble = text("", 15f, R.color.silver, bold = true).apply {
            background = shape(0xB0101114.toInt(), 20)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            alpha = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(bubble, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        clock = text("", 15f, R.color.silver, bold = true).apply {
            background = shape(0xB0101114.toInt(), 20)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            fontFeatureSettings = "tnum"
            visibility = View.GONE
        }
        root.addView(clock, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        card = column().apply {
            background = shape(0xF0212327.toInt(), 24)
            setPadding(dp(16), dp(14), dp(16), dp(8))
            visibility = View.GONE
        }
        root.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), 0) })
        white = View(this).apply {
            setBackgroundColor(Color.WHITE)
            visibility = View.GONE
        }
        root.addView(white, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.setOnApplyWindowInsetsListener { _, all ->
            insets = all.getInsets(WindowInsets.Type.displayCutout() or WindowInsets.Type.navigationBars())
            place()
            WindowInsets.CONSUMED
        }
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) root.post(::place) }
        setContentView(root)
    }

    private fun buildBottom() {
        bottom = column().apply { clipChildren = false }
        chips = line().apply { visibility = View.GONE }
        bottom.addView(chips, wide(dp(50)).apply { marginStart = dp(8); marginEnd = dp(8) })

        val scale = line()
        manual = icon(R.drawable.ic_sliders, R.string.manual, R.color.ash) { openManual(!manualOpen) }
        dial = Dial(this)
        auto = text(getString(R.string.auto), 13f, R.color.silver, bold = true).apply {
            gravity = Gravity.CENTER
            background = pressable(Color.TRANSPARENT, 24)
            accessibilityDelegate = ButtonRole
            setOnClickListener {
                change(knob.free(controls))
                dial.follow(knob.now(controls, reading))
            }
        }
        scale.addView(manual)
        scale.addView(dial, LinearLayout.LayoutParams(0, dp(64), 1f))
        scale.addView(auto, LinearLayout.LayoutParams(dp(48), dp(48)))
        bottom.addView(scale, wide(dp(66)).apply { marginStart = dp(8); marginEnd = dp(8) })
        dial.onPick = { index -> change(knob.set(controls, index), fromDial = true) }

        modes = line().apply { gravity = Gravity.CENTER }
        Mode.entries.forEach { entry ->
            modes.addView(text(getString(title(entry)), 14f, R.color.ash, bold = true).apply {
                gravity = Gravity.CENTER
                tag = entry
                setPadding(dp(11), 0, dp(11), 0)
                background = pressable(Color.TRANSPARENT, 20)
                accessibilityDelegate = ButtonRole
                setOnClickListener { if (mode != entry) show(entry) }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)))
        }
        bottom.addView(modes, wide(dp(44)))

        val row = line()
        backButton = side(R.string.last) { leftPressed() }
        shutter = Ring(this).apply {
            contentDescription = getString(R.string.shutter)
            setOnClickListener { press() }
            setOnLongClickListener { hold() }
            onLetGo = { engine.letShutterGo() }
        }
        turnButton = side(R.string.turn) { rightPressed() }
        row.addView(FrameLayout(this).apply { addView(backButton, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER)) }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        row.addView(shutter, LinearLayout.LayoutParams(dp(92), dp(92)))
        row.addView(FrameLayout(this).apply { addView(turnButton, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER)) }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        bottom.addView(row, wide(dp(100)))
    }

    private fun side(title: Int, onClick: () -> Unit) = ImageView(this).apply {
        contentDescription = getString(title)
        scaleType = ImageView.ScaleType.CENTER
        background = pressable(getColor(R.color.raised), 18)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(18).toFloat())
        }
        clipToOutline = true
        accessibilityDelegate = ButtonRole
        setOnClickListener { onClick() }
    }

    private fun title(mode: Mode) = when (mode) {
        Mode.NIGHT -> R.string.mode_night
        Mode.PHOTO -> R.string.mode_photo
        Mode.VIDEO -> R.string.mode_video
        Mode.LAPSE -> R.string.mode_lapse
        Mode.CODE -> R.string.mode_code
    }

    private val shownRatio
        get() = when {
            mode == Mode.VIDEO || mode == Mode.LAPSE -> Ratio.FILM
            mode == Mode.CODE -> Ratio.PHOTO
            else -> options.ratio
        }

    /** Puts the picture between the two rows of buttons, or under them when it is long. */
    private fun place() {
        if (root.width == 0 || lenses.isEmpty()) return
        val ratio = shownRatio
        val (w, h) = root.width to (root.width * ratio.value).toInt()
        bottom.setPadding(0, 0, 0, insets.bottom + dp(6))
        bottom.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val controlsTop = root.height - insets.bottom - dp(216)
        val barTop = insets.top.coerceAtLeast(dp(6))
        val room = controlsTop - barTop - dp(48)
        val from = when {
            h <= room -> barTop + dp(48) + if (ratio == Ratio.SQUARE) (room - h) / 2 else 0
            else -> (controlsTop - h).coerceIn(0, barTop)
        }
        finder.layoutParams = FrameLayout.LayoutParams(w, h).apply { topMargin = from }
        // A square shows the middle of a picture of 4 to 3.
        val shown = if (ratio == Ratio.SQUARE) (w * Ratio.PHOTO.value).toInt() else h
        surface.layoutParams = FrameLayout.LayoutParams(w, shown, Gravity.CENTER)
        glass.layoutParams = FrameLayout.LayoutParams(w, h)
        // White letters on a white wall cannot be read, so a long picture gets darker below the buttons.
        glass.shade((barTop + dp(56) - from).coerceAtLeast(0).takeIf { from < barTop + dp(48) } ?: 0, (from + h - controlsTop + dp(8)).coerceAtLeast(0))
        // The manual settings stand in the picture as a whole, and not across its edge.
        (chips.layoutParams as LinearLayout.LayoutParams).bottomMargin = (controlsTop - (from + h) + dp(6)).coerceAtLeast(0).takeIf { it < dp(56) } ?: 0
        chips.requestLayout()
        (bar.layoutParams as FrameLayout.LayoutParams).run {
            topMargin = barTop
            marginEnd = dp(8)
        }
        bar.requestLayout()
        (bubble.layoutParams as FrameLayout.LayoutParams).topMargin = maxOf(from, barTop + dp(48)) + dp(14)
        (clock.layoutParams as FrameLayout.LayoutParams).topMargin = barTop + dp(6)
        (card.layoutParams as FrameLayout.LayoutParams).bottomMargin = root.height - controlsTop + dp(8)
        bubble.requestLayout()
        clock.requestLayout()
        card.requestLayout()
    }

    // Modes and buttons

    private fun show(new: Mode) {
        mode = new
        if (!wanted && intent.action !in PHOTO_ACTIONS) options.mode = new
        noCard()
        glass.noSpot()
        glass.veil = 1f
        free = true
        if (new == Mode.CODE && lens.front) lens = lenses.first { !it.front }
        controls = Controls(flash = flashFor(new), steady = options.steady, flicker = options.flicker, quality = options.quality)
        for (i in 0 until modes.childCount) (modes.getChildAt(i) as TextView).run {
            val selected = tag == new
            isSelected = selected
            setTextColor(getColor(if (selected) R.color.silver else R.color.ash))
            background = pressable(if (selected) getColor(R.color.raised) else Color.TRANSPARENT, 20)
        }
        modes.visibility = if (wanted) View.INVISIBLE else View.VISIBLE
        shutter.look = if (new == Mode.VIDEO || new == Mode.LAPSE) Ring.Look.RECORD else Ring.Look.TAKE
        shutter.isEnabled = new != Mode.CODE
        shutter.visibility = if (new == Mode.CODE) View.INVISIBLE else View.VISIBLE
        shutter.progress = null
        knobs = Knob.all(this, lens, new == Mode.VIDEO || new == Mode.LAPSE)
        openManual(manualOpen && new != Mode.CODE)
        manual.visibility = if (new == Mode.CODE) View.INVISIBLE else View.VISIBLE
        buttons()
        place()
        helpers()
        start()
    }

    private fun flashFor(mode: Mode) = when (mode) {
        Mode.PHOTO -> if (lens.flash) options.flash.takeIf { it != Flash.TORCH } ?: Flash.OFF else Flash.OFF
        else -> Flash.OFF
    }

    private fun setup() = (mode == Mode.VIDEO || mode == Mode.LAPSE).let { film ->
        Setup(
            lens, mode, shownRatio, options.stack, options.raw && !wanted, lens.preview(shownRatio, resources.displayMetrics.widthPixels),
            options.height, options.hevc, options.bitrate, if (mode == Mode.LAPSE) options.speed else 1,
            film && options.sound && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        )
    }

    private var active = false

    private fun start() {
        if (!active || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        val setup = setup()
        // The surface tells the engine when it has the new size.
        surface.holder.setFixedSize(setup.preview.width, setup.preview.height)
        engine.open(setup, controls)
    }

    /** The row grows from the right: the left corner of an old screen may not feel a finger. */
    private fun buttons() {
        bar.removeAllViews()
        if (filming) return
        fun add(picture: Int, title: Int, on: Boolean, tap: () -> Unit) =
            bar.addView(icon(picture, title, if (on) R.color.silver else R.color.ash, tap).apply { rotation = -turn.toFloat() })
        fun word(value: String, title: Int, tap: () -> Unit) = bar.addView(text(value, 13f, R.color.silver, bold = true).apply {
            gravity = Gravity.CENTER
            background = pressable(Color.TRANSPARENT, 24)
            contentDescription = getString(title) + ": " + value
            accessibilityDelegate = ButtonRole
            rotation = -turn.toFloat()
            setOnClickListener { tap() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))

        if (mode == Mode.PHOTO && (lens.flash || lens.front)) {
            val (picture, title) = when (controls.flash) {
                Flash.AUTO -> R.drawable.ic_flash_auto to R.string.flash_auto
                Flash.ON -> R.drawable.ic_flash to R.string.flash_on
                else -> R.drawable.ic_flash_off to R.string.flash_off
            }
            add(picture, title, controls.flash != Flash.OFF) {
                val order = if (lens.flash) listOf(Flash.OFF, Flash.AUTO, Flash.ON) else listOf(Flash.OFF, Flash.ON)
                val next = order[(order.indexOf(controls.flash) + 1) % order.size]
                if (lens.flash) options.flash = next
                change(controls.copy(flash = next))
                say(when (next) { Flash.AUTO -> R.string.flash_auto; Flash.ON -> R.string.flash_on; else -> R.string.flash_off })
                buttons()
            }
        }
        if (mode != Mode.PHOTO && mode != Mode.NIGHT && lens.flash) {
            val on = controls.flash == Flash.TORCH
            add(R.drawable.ic_torch, R.string.torch, on) {
                change(controls.copy(flash = if (on) Flash.OFF else Flash.TORCH))
                say(if (on) R.string.torch_off else R.string.torch_on)
                buttons()
            }
        }
        if (mode == Mode.PHOTO || mode == Mode.NIGHT) {
            add(R.drawable.ic_timer, R.string.timer, options.timer > 0) {
                options.timer = Options.TIMERS[(Options.TIMERS.indexOf(options.timer) + 1) % Options.TIMERS.size]
                say(if (options.timer == 0) getString(R.string.timer_off) else getString(R.string.timer_on, options.timer))
                buttons()
            }
            word(options.ratio.label, R.string.ratio) {
                options.ratio = Ratio.entries[(options.ratio.ordinal + 1) % Ratio.entries.size]
                show(mode)
            }
        }
        if (mode == Mode.PHOTO) add(R.drawable.ic_stack, R.string.stack, options.stack) {
            options.stack = !options.stack
            say(if (options.stack) R.string.stack_on else R.string.stack_off)
            show(mode)
        }
        if (mode == Mode.VIDEO) add(if (options.sound) R.drawable.ic_mic else R.drawable.ic_mic_off, R.string.sound, options.sound) {
            options.sound = !options.sound
            say(if (options.sound) R.string.sound_on else R.string.sound_off)
            askSound()
            show(mode)
        }
        if (mode == Mode.LAPSE) word("${options.speed}×", R.string.speed) {
            options.speed = Options.SPEEDS[(Options.SPEEDS.indexOf(options.speed) + 1) % Options.SPEEDS.size]
            say(getString(R.string.speed_is, options.speed))
            show(mode)
        }
        if (mode == Mode.VIDEO || mode == Mode.LAPSE) word("${options.height}", R.string.height) {
            options.height = if (options.height == 1080) 720 else 1080
            show(mode)
        }
        if (!overLock) add(R.drawable.ic_gear, R.string.options, false) { startActivity(Intent(this, OptionsActivity::class.java)) }
    }

    private fun sides() {
        backButton.run {
            val picture = thumb
            when {
                filming -> {
                    setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
                    scaleType = ImageView.ScaleType.CENTER
                    contentDescription = getString(if (paused) R.string.go_on else R.string.pause)
                    visibility = View.VISIBLE
                }
                wanted -> {
                    setImageResource(R.drawable.ic_close)
                    scaleType = ImageView.ScaleType.CENTER
                    contentDescription = getString(R.string.cancel)
                    visibility = View.VISIBLE
                }
                else -> {
                    setImageBitmap(picture)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    contentDescription = getString(R.string.last)
                    visibility = if (picture == null) View.INVISIBLE else View.VISIBLE
                }
            }
            imageTintList = if (filming || wanted) getColorStateList(R.color.silver) else null
        }
        turnButton.run {
            setImageResource(if (filming) R.drawable.ic_photo else R.drawable.ic_turn)
            imageTintList = getColorStateList(R.color.silver)
            contentDescription = getString(if (filming) R.string.snapshot else R.string.turn)
            visibility = when {
                filming -> if (mode == Mode.VIDEO && !wanted) View.VISIBLE else View.INVISIBLE
                mode == Mode.CODE || lenses.size < 2 -> View.INVISIBLE
                else -> View.VISIBLE
            }
        }
    }

    private fun leftPressed() {
        when {
            filming -> {
                paused = !paused
                engine.pause(paused)
                if (paused) filmBefore += SystemClock.elapsedRealtime() - filmStart else filmStart = SystemClock.elapsedRealtime()
                sides()
            }
            wanted -> finish()
            else -> openLast()
        }
    }

    private fun rightPressed() {
        if (filming) return engine.shoot(turn)
        // Back, front, and the small camera for close things when the phone has one.
        val order = lenses.sortedBy { if (it.macro) 2 else if (it.front) 1 else 0 }.distinctBy { it.front to it.macro }
        lens = order[(order.indexOfFirst { it.front == lens.front && it.macro == lens.macro } + 1) % order.size]
        turnButton.animate().rotationBy(-180f).setDuration(300).setInterpolator(EASE).withEndAction { turnButton.rotation = -turn.toFloat() }.start()
        if (lens.macro) say(R.string.macro)
        show(mode)
    }

    // The scale and the manual settings

    private fun openManual(open: Boolean) {
        manualOpen = open
        manual.imageTintList = getColorStateList(if (open) R.color.silver else R.color.ash)
        chips.visibility = if (open) View.VISIBLE else View.GONE
        chips.removeAllViews()
        if (open) knobs.filter { it.kind != Knob.Kind.ZOOM }.forEach { one ->
            chips.addView(column().apply {
                gravity = Gravity.CENTER
                tag = one
                accessibilityDelegate = ButtonRole
                addView(text(getString(one.kind.title), 11f, R.color.ash).apply { gravity = Gravity.CENTER; isSingleLine = true }, wide())
                addView(text("", 13f, R.color.silver, bold = true).apply {
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    fontFeatureSettings = "tnum"
                }, wide())
                setOnClickListener { turnTo(one) }
            }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        }
        turnTo(if (open) knobs.first { it.kind != Knob.Kind.ZOOM || knobs.size == 1 } else knobs.first())
    }

    private fun turnTo(one: Knob) {
        knob = one
        dial.contentDescription = getString(one.kind.title)
        dial.show(one.count, one.now(controls, reading), one.major, one.label)
        values()
        helpers()
    }

    private fun values() {
        auto.visibility = if (knob.isSet(controls)) View.VISIBLE else View.INVISIBLE
        auto.text = if (knob.kind == Knob.Kind.ZOOM) "1×" else if (knob.kind == Knob.Kind.LIGHT) "0" else getString(R.string.auto)
        for (i in 0 until chips.childCount) {
            val chip = chips.getChildAt(i) as LinearLayout
            val one = chip.tag as Knob
            val set = one.isSet(controls)
            chip.background = pressable(if (one === knob) 0xD02C2F34.toInt() else 0xB0101114.toInt(), 14)
            (chip.getChildAt(1) as TextView).run {
                // Only numbers that the camera reports are shown for an automatic value.
                text = if (set || one.kind != Knob.Kind.WHITE) one.label(one.now(controls, reading)) else getString(R.string.auto)
                alpha = if (set) 1f else 0.6f
            }
        }
    }

    private fun change(new: Controls, fromDial: Boolean = false) {
        controls = new
        engine.control(new)
        values()
        if (!fromDial) dial.follow(knob.now(new, reading))
    }

    /** Sharp edges light up only while somebody turns the focus by hand. */
    private fun helpers() {
        glass.grid = options.grid
        assist.show(
            if (!active || mode == Mode.CODE) Assist.Wish()
            else Assist.Wish(options.histogram, options.zebra, options.edges && manualOpen && knob.kind == Knob.Kind.FOCUS && controls.focus != null),
        )
    }

    // Taking pictures

    private fun press() {
        when (mode) {
            Mode.VIDEO, Mode.LAPSE -> if (filming) engine.stop() else engine.film(turn)
            Mode.CODE -> Unit
            else -> when {
                glass.countdown > 0 -> stopCountdown()
                !free -> Unit
                options.timer > 0 -> count(options.timer)
                else -> take()
            }
        }
    }

    private fun hold(): Boolean {
        if (mode != Mode.PHOTO || !free || wanted || options.timer > 0) return false
        free = false
        engine.lastTurn = turn
        engine.shoot(turn, series = true)
        return true
    }

    private fun take() {
        free = false
        if (lens.front && !lens.flash && controls.flash == Flash.ON) {
            // The screen itself is the flash. The camera needs a moment to see the new light.
            white.visibility = View.VISIBLE
            window.attributes = window.attributes.apply { screenBrightness = 1f }
            main.postDelayed({ engine.shoot(turn) }, 600)
        } else engine.shoot(turn)
    }

    private fun noWhite() {
        if (white.visibility == View.GONE) return
        white.visibility = View.GONE
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
    }

    private val tick = object : Runnable {
        override fun run() {
            val rest = (countEnd - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            val seconds = ((rest + 999) / 1000).toInt()
            if (seconds != glass.countdown) glass.countdown = seconds
            shutter.progress = 1 - rest / (options.timer * 1000f)
            if (rest > 0) {
                main.postDelayed(this, 50)
                return
            }
            shutter.progress = null
            take()
        }
    }
    private var countEnd = 0L

    private fun count(seconds: Int) {
        countEnd = SystemClock.elapsedRealtime() + seconds * 1000L
        main.post(tick)
    }

    private fun stopCountdown() {
        main.removeCallbacks(tick)
        glass.countdown = 0
        shutter.progress = null
    }

    private val filmClock = object : Runnable {
        override fun run() {
            if (!filming) return
            val spent = filmBefore + if (paused) 0 else SystemClock.elapsedRealtime() - filmStart
            // A time lapse also tells how long the film itself will be.
            val seconds = spent / 1000
            val long = "%d:%02d".format(seconds / 60, seconds % 60)
            clock.text = if (mode == Mode.LAPSE) getString(R.string.lapse_clock, long, "%d:%02d".format(seconds / options.speed / 60, seconds / options.speed % 60)) else long
            clock.alpha = if (paused) 0.6f else 1f
            shutter.progress = spent % 60_000 / 60_000f
            main.postDelayed(this, 200)
        }
    }

    // What the engine tells

    override fun onReady() {
        glass.veil = 0f
    }

    override fun onReading(reading: Reading) {
        this.reading = reading
        if (!knob.isSet(controls) && knob.kind != Knob.Kind.ZOOM) dial.follow(knob.now(controls, reading))
        if (manualOpen) values()
        if (reading.focused) glass.spotState(Overlay.Spot.FOUND)
    }

    override fun onShutter() {
        if (options.click && !filming) sound.play(MediaActionSound.SHUTTER_CLICK)
        finder.alpha = 0.35f
        finder.animate().alpha(1f).setDuration(260).setInterpolator(EASE).start()
    }

    override fun onProgress(part: Float) {
        shutter.progress = part.takeIf { it < 1 }
        noWhite()
    }

    override fun onSaved(uri: Uri, film: Boolean) {
        noWhite()
        if (wanted) return ask(uri, film)
        last = uri
        loadThumb(uri)
    }

    override fun onFree() {
        free = true
        noWhite()
        shutter.progress = null
    }

    override fun onFilming(on: Boolean) {
        filming = on
        paused = false
        if (on) {
            filmStart = SystemClock.elapsedRealtime()
            filmBefore = 0
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (options.click && mode == Mode.VIDEO) sound.play(MediaActionSound.START_VIDEO_RECORDING)
            main.post(filmClock)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (options.click) sound.play(MediaActionSound.STOP_VIDEO_RECORDING)
        }
        shutter.look = if (on) Ring.Look.STOP else Ring.Look.RECORD
        if (!on) shutter.progress = null
        shutter.contentDescription = getString(if (on) R.string.stop else R.string.shutter)
        clock.visibility = if (on) View.VISIBLE else View.GONE
        modes.visibility = if (on || wanted) View.INVISIBLE else View.VISIBLE
        buttons()
        sides()
    }

    override fun onProblem(message: String) {
        Log.w("CentumCamera", message)
        say(message)
        free = true
        noWhite()
        shutter.progress = null
    }

    override fun onCode(code: Code) {
        if (mode != Mode.CODE || card.visibility == View.VISIBLE && card.tag == code.text) return
        card.tag = code.text
        card.removeAllViews()
        val kind = getString(when (code.kind) {
            Code.Kind.LINK -> R.string.code_link
            Code.Kind.WIFI -> R.string.code_wifi
            Code.Kind.PHONE -> R.string.code_phone
            Code.Kind.MAIL -> R.string.code_mail
            Code.Kind.PLACE -> R.string.code_place
            Code.Kind.TEXT -> R.string.code_text
        })
        card.addView(text(kind, 12f, R.color.ash))
        card.addView(text(code.title, 18f, R.color.silver, bold = true).apply { maxLines = 4 })
        // The whole address too: a code can lead somewhere else than the sign above it says.
        if (code.kind == Code.Kind.LINK) card.addView(text(code.text, 12f, R.color.ash).apply { maxLines = 3 })
        val row = line().apply { gravity = Gravity.END }
        fun action(title: Int, tap: () -> Unit) = row.addView(text(getString(title), 15f, R.color.silver, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(14), 0, dp(14), 0)
            background = pressable(Color.TRANSPARENT, 16)
            accessibilityDelegate = ButtonRole
            setOnClickListener { tap() }
        })
        action(R.string.copy) { copy(code.wifi?.second ?: code.text) }
        action(R.string.send) {
            startUnlocked(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code.text), null))
        }
        when (code.kind) {
            Code.Kind.LINK, Code.Kind.PHONE, Code.Kind.MAIL, Code.Kind.PLACE -> action(R.string.open) {
                startUnlocked(Intent(if (code.kind == Code.Kind.PHONE) Intent.ACTION_DIAL else Intent.ACTION_VIEW, Uri.parse(code.text)))
            }
            Code.Kind.WIFI -> action(R.string.open_wifi) { startUnlocked(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) }
            Code.Kind.TEXT -> Unit
        }
        card.addView(row, wide(top = dp(4)))
        card.visibility = View.VISIBLE
        card.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
    }

    private fun noCard() {
        card.visibility = View.GONE
        card.tag = null
    }

    private fun copy(value: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("code", value))
    }

    /** Nothing else opens over the lock screen. */
    private fun startUnlocked(intent: Intent) {
        val lock = getSystemService(KeyguardManager::class.java)
        val go = Runnable { runCatching { startActivity(intent) }.onFailure { say(R.string.nobody_opens) } }
        if (!lock.isKeyguardLocked) return go.run()
        lock.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = go.run()
        })
    }

    // The last picture

    private var thumb: Bitmap? = null

    private fun findLast() = worker.execute {
        // Without permission for the gallery this finds only pictures of this app. That is all it needs.
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE)
        val found = runCatching {
            contentResolver.query(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), columns,
                Bundle().apply {
                    putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "media_type IN (1, 3)")
                    putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "date_added DESC")
                    putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, 1)
                }, null,
            )?.use {
                if (!it.moveToFirst()) return@use null
                val base = if (it.getInt(1) == 3) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                android.content.ContentUris.withAppendedId(base, it.getLong(0))
            }
        }.getOrNull() ?: return@execute
        main.post {
            if (last == null) {
                last = found
                loadThumb(found)
            }
        }
    }

    private fun loadThumb(uri: Uri) = worker.execute {
        val small = runCatching { contentResolver.loadThumbnail(uri, Size(dp(52), dp(52)), null) }.getOrNull()
        main.post {
            if (uri != last) return@post
            thumb = small
            sides()
            backButton.scaleX = 0.86f
            backButton.scaleY = 0.86f
            backButton.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(EASE).start()
        }
    }

    private fun openLast() {
        val uri = last ?: return
        startUnlocked(Intent(Intent.ACTION_VIEW).setDataAndType(uri, contentResolver.getType(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    /** Another app gets the picture only after a person has seen it. */
    private fun ask(uri: Uri, film: Boolean) = worker.execute {
        val size = Size(resources.displayMetrics.widthPixels, resources.displayMetrics.widthPixels * 4 / 3)
        val picture = runCatching {
            if (film || engine.target == null) contentResolver.loadThumbnail(uri, size, null)
            else android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                decoder.setTargetSampleSize((info.size.width / size.width).coerceAtLeast(1))
            }
        }.getOrNull()
        main.post {
            val page = column().apply {
                setBackgroundColor(getColor(R.color.night))
                isClickable = true
                setPadding(0, insets.top, 0, insets.bottom)
            }
            page.addView(ImageView(this).apply { setImageBitmap(picture) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            val row = line().apply { setPadding(dp(16), dp(8), dp(16), dp(16)) }
            fun answer(title: Int, main: Boolean, tap: () -> Unit) = row.addView(text(getString(title), 15f, if (main) R.color.night else R.color.silver, bold = true).apply {
                gravity = Gravity.CENTER
                minHeight = dp(52)
                background = pressable(getColor(if (main) R.color.silver else R.color.raised), 18)
                accessibilityDelegate = ButtonRole
                setOnClickListener { tap() }
            }, share(if (main) dp(12) else 0))
            answer(R.string.again, false) {
                if (engine.target == null) saver.drop(uri)
                noQuestion()
            }
            answer(R.string.use, true) {
                val data = Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (!film && engine.target == null) data.putExtra("data", picture?.let { Bitmap.createScaledBitmap(it, 240, 240 * it.height / it.width, true) })
                setResult(RESULT_OK, data)
                finish()
            }
            page.addView(row, wide())
            question = page
            root.addView(page, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
    }

    private fun noQuestion() {
        question?.let(root::removeView)
        question = null
    }

    // Fingers

    private inner class Touches : View.OnTouchListener {
        private var pinching = false
        private var sliding = false
        private var startEv = 0
        private val pinch = ScaleGestureDetector(this@CameraActivity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                pinching = true
                change(controls.copy(zoom = (controls.zoom * detector.scaleFactor).coerceIn(lens.minZoom, lens.maxZoom)))
                return true
            }
        })
        private val taps = GestureDetector(this@CameraActivity, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent) = true

            override fun onSingleTapUp(event: MotionEvent): Boolean {
                if (card.visibility == View.VISIBLE) noCard()
                focus(event, lock = false)
                finder.performClick()
                return true
            }

            override fun onLongPress(event: MotionEvent) {
                if (pinching) return
                focus(event, lock = true)
                finder.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                glass.spotState(Overlay.Spot.LOCKED)
                say(R.string.locked)
            }

            override fun onScroll(first: MotionEvent?, now: MotionEvent, dx: Float, dy: Float): Boolean {
                // While the focus ring is there, a finger that moves up makes the picture brighter.
                if (pinching || first == null || !glass.hasSpot || lens.evRange.first == lens.evRange.last) return false
                val up = first.y - now.y
                if (!sliding && (abs(up) < dp(14) || abs(up) < abs(first.x - now.x))) return false
                if (!sliding) startEv = controls.ev
                sliding = true
                val ev = (startEv + up / finder.height * 2 * (lens.evRange.last - lens.evRange.first)).toInt().coerceIn(lens.evRange)
                if (ev != controls.ev) change(controls.copy(ev = ev))
                glass.spotBrightness(ev.toFloat() / lens.evRange.last.coerceAtLeast(1))
                return true
            }

            override fun onFling(first: MotionEvent?, last: MotionEvent, vx: Float, vy: Float): Boolean {
                if (pinching || sliding || filming || wanted || first == null || abs(vx) < dp(300) || abs(vx) < 1.5f * abs(vy)) return false
                val next = mode.ordinal + if (vx < 0) 1 else -1
                Mode.entries.getOrNull(next)?.let(::show)
                return true
            }
        })

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                pinching = false
                sliding = false
            }
            pinch.onTouchEvent(event)
            taps.onTouchEvent(event)
            return true
        }
    }

    private fun focus(event: MotionEvent, lock: Boolean) {
        if (mode == Mode.CODE || !lens.spots && !lens.lightSpots) return
        glass.spot(event.x, event.y)
        // The surface may be larger than the part that is shown.
        val x = (event.x - surface.left) / surface.width
        val y = (event.y - surface.top) / surface.height
        val (sx, sy) = Scales.toSensor(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), lens.orientation, lens.front)
        // A long picture shows only the middle of the sensor.
        val shown = surface.height.toFloat() / surface.width
        val whole = lens.sensor.width().toFloat() / lens.sensor.height()
        val part = if (shown > whole) 1f else shown / whole
        val across = if (shown > whole) whole / shown else 1f
        engine.focus(0.5f + (sx - 0.5f) * part, 0.5f + (sy - 0.5f) * across, lock)
        main.removeCallbacks(hideSpot)
        if (!lock) main.postDelayed(hideSpot, 6000)
    }

    private val hideSpot = Runnable { glass.noSpot() }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        val volume = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
        if (code == KeyEvent.KEYCODE_CAMERA || volume && options.volume == 0 && mode != Mode.CODE) {
            if (event.repeatCount == 0) press()
            return true
        }
        if (volume && options.volume == 1) {
            val step = if (code == KeyEvent.KEYCODE_VOLUME_UP) 1.06f else 1 / 1.06f
            change(controls.copy(zoom = (controls.zoom * step).coerceIn(lens.minZoom, lens.maxZoom)))
            return true
        }
        return super.onKeyDown(code, event)
    }

    override fun onKeyUp(code: Int, event: KeyEvent): Boolean {
        // Otherwise Android makes its click for the volume.
        if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && options.volume < 2 && mode != Mode.CODE) return true
        return super.onKeyUp(code, event)
    }

    // How the phone is held

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = event.values
        val flat = hypot(x, y)
        // A phone that lies on a table has no upper side.
        if (flat < 3.5f || abs(z) > 3 * flat) {
            glass.tilt = null
            return
        }
        val angle = (Math.toDegrees(atan2(-x.toDouble(), y.toDouble())).toFloat() + 360) % 360
        glass.tilt = if (options.level && mode != Mode.CODE) angle else null
        val from = abs((angle - turn + 540) % 360 - 180)
        if (from < 55) return
        turn = Math.round(angle / 90) * 90 % 360
        engine.lastTurn = turn
        val views = (0 until bar.childCount).map(bar::getChildAt) + listOf(backButton, turnButton)
        views.forEach { view ->
            // The short way round.
            val way = ((-turn - view.rotation) % 360 + 540) % 360 - 180
            view.animate().rotationBy(way).setDuration(260).setInterpolator(EASE).start()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    // Words over the picture

    private fun say(words: Int) = say(getString(words))

    private fun say(words: String) {
        bubble.text = words
        bubble.announceForAccessibility(words)
        bubble.animate().cancel()
        bubble.alpha = 1f
        bubble.animate().alpha(0f).setStartDelay(1400).setDuration(300).start()
    }

    // Life of the page

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = engine.surface(holder.surface, Size(width, height))

    override fun surfaceDestroyed(holder: SurfaceHolder) = engine.surfaceGone()

    override fun onResume() {
        super.onResume()
        if (lenses.isEmpty()) return
        active = true
        getSystemService(SensorManager::class.java).run {
            (getDefaultSensor(Sensor.TYPE_GRAVITY) ?: getDefaultSensor(Sensor.TYPE_ACCELEROMETER))
                ?.let { registerListener(this@CameraActivity, it, SensorManager.SENSOR_DELAY_UI) }
        }
        if (options.click) sound.load(MediaActionSound.SHUTTER_CLICK)
        sides()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), CAMERA)
        } else show(mode)
    }

    private fun askSound() {
        if (options.sound && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), SOUND)
        }
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) {
        if (results.isEmpty()) return
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) return show(mode)
        say(R.string.no_permission)
        main.postDelayed(::finish, 2500)
    }

    override fun onPause() {
        active = false
        stopCountdown()
        noWhite()
        main.removeCallbacks(hideSpot)
        assist.stop()
        engine.close()
        getSystemService(SensorManager::class.java).unregisterListener(this)
        super.onPause()
    }

    override fun onDestroy() {
        engine.release()
        sound.release()
        worker.shutdown()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private companion object {
        const val CAMERA = 1
        const val SOUND = 2
        const val ACTION_CODE = "org.centumos.camera.CODE"
        val PHOTO_ACTIONS = setOf(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE)
        val EASE = PathInterpolator(0.2f, 0f, 0f, 1f)
    }
}
