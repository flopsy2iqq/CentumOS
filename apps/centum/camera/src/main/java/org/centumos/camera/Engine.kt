package org.centumos.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaRecorder
import android.net.Uri
import android.os.ConditionVariable
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.Size
import android.view.Surface
import java.io.File
import java.util.concurrent.Executor
import kotlin.math.roundToInt

enum class Mode { NIGHT, PHOTO, VIDEO, LAPSE, CODE }

enum class Flash { OFF, AUTO, ON, TORCH }

/** What the camera is set up for. A change makes a new session, which takes a moment. */
data class Setup(
    val lens: Lens,
    val mode: Mode,
    val ratio: Ratio,
    val stack: Boolean,
    val raw: Boolean,
    val preview: Size,
    val height: Int,
    val hevc: Boolean,
    val bitrate: Int,
    val speed: Int,
    val sound: Boolean,
) {
    val filming = mode == Mode.VIDEO || mode == Mode.LAPSE
    val summing = mode == Mode.NIGHT || mode == Mode.PHOTO && stack
}

/** What may change at any moment. Null means that the phone decides. */
data class Controls(
    val zoom: Float = 1f,
    val ev: Int = 0,
    val iso: Int? = null,
    val time: Long? = null,
    val focus: Float? = null,
    val kelvin: Int? = null,
    val flash: Flash = Flash.OFF,
    val steady: Boolean = true,
    val flicker: Int = CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO,
    val quality: Int = 95,
)

/** What the camera does right now. */
data class Reading(val iso: Int, val time: Long, val focus: Float, val focused: Boolean, val hunting: Boolean)

/** Runs the camera on its own thread. Every event comes on the main thread. */
class Engine(private val context: Context, private val saver: Saver, private val events: Events) {
    interface Events {
        fun onReady()
        fun onReading(reading: Reading)
        /** The moment of the picture itself. */
        fun onShutter()
        /** From 0 to 1, while a series is taken and put together. */
        fun onProgress(part: Float)
        fun onSaved(uri: Uri, film: Boolean)
        /** The next picture may be taken. */
        fun onFree()
        fun onFilming(on: Boolean)
        fun onCode(code: Code)
        fun onProblem(message: String)
    }

    private val manager = context.getSystemService(CameraManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("camera").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val millThread = HandlerThread("pictures").apply { start() }
    private val mill = Handler(millThread.looper)

    // Everything below belongs to the camera thread, unless a comment says otherwise.
    private var wanted: Setup? = null
    private var controls = Controls()
    private var surface: Surface? = null
    private var surfaceSize: Size? = null
    private var opening: String? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var current: Setup? = null
    private var attempt = 0
    private var generation = 0
    private var still: ImageReader? = null
    @Volatile private var stillFrame: Frame? = null
    private var raw: ImageReader? = null
    private var codes: ImageReader? = null
    private var film: Surface? = null
    private var recorder: MediaRecorder? = null
    private var recording: Pair<Uri, ParcelFileDescriptor>? = null
    private var recordingInto: Uri? = null
    private var busy = false
    private var holding = false
    private var spot: FloatArray? = null
    private var locked = false
    private var latest: TotalCaptureResult? = null
    private var toldAt = 0L
    private val waiters = ArrayList<Waiter>()

    private class Waiter(val test: (TotalCaptureResult) -> Boolean, val then: () -> Unit)

    /** A series on its way. Belongs to the picture thread. */
    private class Job(val plan: Plan, val turn: Int, val target: Uri?, val quality: Int, val frame: Frame, var expected: Int) {
        val waiting = ArrayList<Image>()
        var stack: Stack? = null
        var seen = 0
        var result: TotalCaptureResult? = null
    }

    private var job: Job? = null
    private val rawImages = HashMap<Long, Image>()
    private val rawResults = HashMap<Long, Pair<TotalCaptureResult, Int>>()

    /** Another app asked for the picture or the film and gave a place for it. */
    @Volatile var target: Uri? = null

    private fun tell(event: Events.() -> Unit) = main.post { events.event() }

    private fun problem(what: String, cause: Throwable? = null) {
        Log.w(TAG, what, cause)
        tell { onProblem(cause?.message?.let { "$what: $it" } ?: what) }
    }

    // Opening and closing

    fun open(setup: Setup, controls: Controls) {
        handler.post {
            wanted = setup
            this.controls = controls
            refresh()
        }
    }

    fun surface(surface: Surface, size: Size) {
        handler.post {
            this.surface = surface
            surfaceSize = size
            refresh()
        }
    }

    /** Returns only when nothing draws on the surface any more. */
    fun surfaceGone() {
        val done = ConditionVariable()
        handler.post {
            stopFilm()
            closeSession()
            surface = null
            surfaceSize = null
            done.open()
        }
        done.block(2000)
    }

    fun close() {
        handler.post {
            wanted = null
            stopFilm()
            closeDevice()
        }
    }

    fun release() {
        close()
        // Pictures on their way are still saved.
        handler.post { millThread.quitSafely() }
        thread.quitSafely()
    }

    private fun refresh() {
        val setup = wanted ?: return
        val now = device
        if (now != null && now.id != setup.lens.id) closeDevice()
        if (device == null) {
            if (opening == null) openDevice(setup.lens.id)
            return
        }
        if (surface == null || surfaceSize != setup.preview) return
        if (setup == current && session != null) return repeat()
        stopFilm()
        attempt = 0
        configure(setup)
    }

    @SuppressLint("MissingPermission") // The activity asks for it before it opens the camera.
    private fun openDevice(id: String) {
        opening = id
        try {
            manager.openCamera(id, executor, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    opening = null
                    device = camera
                    if (wanted == null) closeDevice() else refresh()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    opening = null
                    device = device ?: camera
                    closeDevice()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    opening = null
                    device = device ?: camera
                    closeDevice()
                    problem("The camera stopped with error $error")
                }
            })
        } catch (e: Exception) {
            opening = null
            problem("The camera does not open", e)
        }
    }

    private fun closeDevice() {
        closeSession()
        device?.close()
        device = null
    }

    private fun closeSession() {
        generation++
        waiters.clear()
        busy = false
        holding = false
        spot = null
        locked = false
        latest = null
        current = null
        session?.close()
        session = null
        film?.release()
        film = null
        val readers = listOfNotNull(still, raw, codes)
        still = null
        raw = null
        codes = null
        // The picture thread may still read from them.
        mill.post {
            job?.let { finish(it) }
            rawImages.values.forEach(Image::close)
            rawImages.clear()
            rawResults.clear()
            readers.forEach(ImageReader::close)
        }
    }

    /** Some cameras refuse some sets of pictures at once. Every attempt asks for less. */
    private fun configure(setup: Setup) {
        closeSession()
        val camera = device ?: return
        val preview = surface ?: return
        current = setup
        val mine = generation
        val outputs = arrayListOf(preview)
        try {
            when (setup.mode) {
                Mode.PHOTO, Mode.NIGHT -> {
                    val format = if (setup.summing) ImageFormat.YUV_420_888 else ImageFormat.JPEG
                    val frame = setup.lens.photo(format, setup.ratio)
                    stillFrame = frame
                    still = ImageReader.newInstance(frame.size.width, frame.size.height, format, if (setup.summing) 5 else 3).also {
                        it.setOnImageAvailableListener(if (setup.summing) ::onPart else ::onJpeg, mill)
                        outputs += it.surface
                    }
                    if (setup.raw && setup.lens.raw && attempt == 0) {
                        val size = setup.lens.rawSize()
                        raw = ImageReader.newInstance(size.width, size.height, ImageFormat.RAW_SENSOR, 3).also {
                            it.setOnImageAvailableListener(::onRaw, mill)
                            outputs += it.surface
                        }
                    }
                }
                Mode.VIDEO, Mode.LAPSE -> {
                    film = filmSurface(setup).also { outputs += it }
                    if (setup.mode == Mode.VIDEO && attempt == 0) {
                        val size = setup.lens.film(setup.height)
                        stillFrame = Frame(size, Rect(0, 0, size.width, size.height))
                        still = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 2).also {
                            it.setOnImageAvailableListener(::onJpeg, mill)
                            outputs += it.surface
                        }
                    }
                }
                Mode.CODE -> {
                    val size = setup.lens.codes()
                    codes = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2).also {
                        it.setOnImageAvailableListener(::onCodeImage, mill)
                        outputs += it.surface
                    }
                }
            }
            val callback = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(new: CameraCaptureSession) {
                    if (mine != generation) return new.close()
                    session = new
                    repeat()
                    tell { onReady() }
                }

                override fun onConfigureFailed(failed: CameraCaptureSession) {
                    if (mine != generation) return
                    if (attempt++ == 0) configure(setup) else problem("The camera refuses this mode")
                }
            }
            val configuration = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs.map(::OutputConfiguration), executor, callback)
            configuration.sessionParameters = request(camera, setup).build()
            camera.createCaptureSession(configuration)
        } catch (e: Exception) {
            problem("The camera refuses this mode", e)
        }
    }

    // The preview and the manual settings

    fun control(controls: Controls) {
        handler.post {
            this.controls = controls
            repeat()
        }
    }

    private fun request(camera: CameraDevice, setup: Setup): CaptureRequest.Builder {
        val builder = camera.createCaptureRequest(if (setup.filming) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW)
        builder.addTarget(surface!!)
        dress(builder, setup, preview = true)
        return builder
    }

    private fun repeat() {
        val (camera, session, setup) = Triple(device ?: return, session ?: return, current ?: return)
        guarded {
            val builder = request(camera, setup)
            if (recorder != null) film?.let(builder::addTarget)
            codes?.let { builder.addTarget(it.surface) }
            session.setRepeatingRequest(builder.build(), watcher, handler)
        }
    }

    /** The camera can go away at any moment, and then its next callback tidies up. */
    private fun guarded(work: () -> Unit) {
        try {
            work()
        } catch (e: CameraAccessException) {
            Log.w(TAG, "The camera is gone", e)
            busy = false
        } catch (e: IllegalStateException) {
            Log.w(TAG, "The session is gone", e)
            busy = false
        }
    }

    private fun dress(b: CaptureRequest.Builder, setup: Setup, preview: Boolean) {
        val lens = setup.lens
        val c = controls
        b[CaptureRequest.CONTROL_MODE] = CameraMetadata.CONTROL_MODE_AUTO
        b[CaptureRequest.CONTROL_AE_ANTIBANDING_MODE] = c.flicker
        (if (setup.filming) lens.filmRate else lens.calmRate)?.let { b[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE] = it }

        val touched = spot
        when {
            c.focus != null && lens.near > 0 -> {
                b[CaptureRequest.CONTROL_AF_MODE] = CameraMetadata.CONTROL_AF_MODE_OFF
                b[CaptureRequest.LENS_FOCUS_DISTANCE] = c.focus
            }
            touched != null && CameraMetadata.CONTROL_AF_MODE_AUTO in lens.focusModes -> {
                b[CaptureRequest.CONTROL_AF_MODE] = CameraMetadata.CONTROL_AF_MODE_AUTO
                if (lens.spots) b[CaptureRequest.CONTROL_AF_REGIONS] = arrayOf(region(lens, touched, 0.10f))
            }
            else -> {
                val modes = if (setup.filming) listOf(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                else listOf(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                b[CaptureRequest.CONTROL_AF_MODE] = modes.firstOrNull { it in lens.focusModes } ?: CameraMetadata.CONTROL_AF_MODE_OFF
            }
        }

        if (lens.manual && (c.iso != null || c.time != null)) {
            b[CaptureRequest.CONTROL_AE_MODE] = CameraMetadata.CONTROL_AE_MODE_OFF
            var time = c.time ?: latest?.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: (SECOND / 60)
            var iso = c.iso ?: latest?.get(CaptureResult.SENSOR_SENSITIVITY) ?: lens.iso!!.first
            // A preview of whole seconds would freeze. It gets a shorter time and a louder sensor instead.
            val longest = if (setup.filming) SECOND / 30 else if (preview) SECOND / 10 else lens.times!!.last
            if (time > longest) {
                iso = (iso.toDouble() * time / longest).coerceAtMost(lens.iso!!.last.toDouble()).toInt()
                time = longest
            }
            b[CaptureRequest.SENSOR_EXPOSURE_TIME] = time.coerceIn(lens.times!!)
            b[CaptureRequest.SENSOR_SENSITIVITY] = iso.coerceIn(lens.iso!!)
            b[CaptureRequest.SENSOR_FRAME_DURATION] = maxOf(time, SECOND / 30)
        } else {
            b[CaptureRequest.CONTROL_AE_MODE] = when {
                !lens.flash || setup.filming -> CameraMetadata.CONTROL_AE_MODE_ON
                c.flash == Flash.AUTO -> CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
                c.flash == Flash.ON -> CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                else -> CameraMetadata.CONTROL_AE_MODE_ON
            }
            b[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION] = c.ev.coerceIn(lens.evRange)
            b[CaptureRequest.CONTROL_AE_LOCK] = locked
            if (touched != null && lens.lightSpots) b[CaptureRequest.CONTROL_AE_REGIONS] = arrayOf(region(lens, touched, 0.16f))
        }
        if (lens.flash && c.flash == Flash.TORCH) b[CaptureRequest.FLASH_MODE] = CameraMetadata.FLASH_MODE_TORCH

        val colours = latest?.get(CaptureResult.COLOR_CORRECTION_TRANSFORM) ?: lastColours
        if (c.kelvin != null && lens.colours && colours != null) {
            lastColours = colours
            val (red, green, blue) = lens.gains(c.kelvin)
            b[CaptureRequest.CONTROL_AWB_MODE] = CameraMetadata.CONTROL_AWB_MODE_OFF
            b[CaptureRequest.COLOR_CORRECTION_MODE] = CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
            b[CaptureRequest.COLOR_CORRECTION_GAINS] = RggbChannelVector(red, green, green, blue)
            b[CaptureRequest.COLOR_CORRECTION_TRANSFORM] = colours
        } else {
            b[CaptureRequest.CONTROL_AWB_MODE] = CameraMetadata.CONTROL_AWB_MODE_AUTO
            b[CaptureRequest.CONTROL_AWB_LOCK] = locked
        }

        if (lens.zoomByRatio) {
            b[CaptureRequest.CONTROL_ZOOM_RATIO] = c.zoom.coerceIn(lens.minZoom, lens.maxZoom)
        } else if (c.zoom > 1) {
            val (w, h) = (lens.sensor.width() / c.zoom / 2).roundToInt() to (lens.sensor.height() / c.zoom / 2).roundToInt()
            b[CaptureRequest.SCALER_CROP_REGION] = lens.sensor.run { Rect(centerX() - w, centerY() - h, centerX() + w, centerY() + h) }
        }
        if (setup.filming && lens.steady) {
            b[CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE] =
                if (c.steady) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
        }
    }

    private var lastColours: ColorSpaceTransform? = null

    private fun region(lens: Lens, at: FloatArray, side: Float): MeteringRectangle {
        val area = lens.sensor
        val (w, h) = (area.width() * side).toInt() to (area.width() * side).toInt()
        val x = (at[0] * area.width() - w / 2).toInt().coerceIn(0, area.width() - w)
        val y = (at[1] * area.height() - h / 2).toInt().coerceIn(0, area.height() - h)
        return MeteringRectangle(area.left + x, area.top + y, w, h, MeteringRectangle.METERING_WEIGHT_MAX)
    }

    private val watcher = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            latest = result
            val done = waiters.filter { it.test(result) }
            waiters.removeAll(done.toSet())
            done.forEach { it.then() }
            val now = System.nanoTime()
            if (now - toldAt < SECOND / 5) return
            toldAt = now
            val state = result[CaptureResult.CONTROL_AF_STATE]
            val reading = Reading(
                result[CaptureResult.SENSOR_SENSITIVITY] ?: 0,
                result[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0,
                result[CaptureResult.LENS_FOCUS_DISTANCE] ?: 0f,
                state == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED || state == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                state == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN || state == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
            )
            tell { onReading(reading) }
        }
    }

    /** Goes on when a preview picture passes the test, or after [timeout] milliseconds anyway. */
    private fun await(timeout: Long, test: (TotalCaptureResult) -> Boolean, then: () -> Unit) {
        val mine = generation
        var over = false
        val waiter = Waiter(test) { if (!over) { over = true; then() } }
        waiters += waiter
        handler.postDelayed({
            if (!over && mine == generation) {
                waiters -= waiter
                over = true
                then()
            }
        }, timeout)
    }

    private fun trigger(key: CaptureRequest.Key<Int>, value: Int) {
        val (camera, session, setup) = Triple(device ?: return, session ?: return, current ?: return)
        guarded {
            val builder = request(camera, setup)
            if (recorder != null) film?.let(builder::addTarget)
            builder[key] = value
            session.capture(builder.build(), null, handler)
        }
    }

    /** [x] and [y] go from 0 to 1 over the sensor. With [lock] focus and brightness stay until the next touch. */
    fun focus(x: Float, y: Float, lock: Boolean) {
        handler.post {
            trigger(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
            spot = floatArrayOf(x, y)
            locked = false
            repeat()
            trigger(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
            val mine = spot
            if (lock) await(1500, { focusEnded(it) }) {
                if (spot === mine) {
                    locked = true
                    repeat()
                }
            } else handler.postDelayed({ if (spot === mine && !locked) letGo() }, 6000)
        }
    }

    fun unfocus() {
        handler.post(::letGo)
    }

    private fun letGo() {
        if (spot == null && !locked) return
        trigger(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
        spot = null
        locked = false
        repeat()
    }

    private fun focusEnded(result: TotalCaptureResult) = when (result[CaptureResult.CONTROL_AF_STATE]) {
        CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED, CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED -> true
        else -> false
    }

    // Photos

    /** [turn] tells how the phone is held, in degrees clockwise. [series] goes on until [letShutterGo]. */
    fun shoot(turn: Int, series: Boolean = false) {
        handler.post {
            val setup = current
            if (setup == null || session == null || still == null || busy) return@post
            busy = true
            holding = series
            if (setup.filming || series) return@post single(setup, turn)
            sharpen(setup) {
                light(setup) { flash -> if (setup.summing && !flash) sum(setup, turn) else single(setup, turn) }
            }
        }
    }

    fun letShutterGo() {
        handler.post { holding = false }
    }

    private fun sharpen(setup: Setup, then: () -> Unit) {
        val state = latest?.get(CaptureResult.CONTROL_AF_STATE)
        val searching = controls.focus == null && setup.lens.near > 0 &&
            (state == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN || state == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN)
        if (!searching) return then()
        await(1200, { result ->
            val now = result[CaptureResult.CONTROL_AF_STATE]
            now != CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN && now != CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN
        }, then)
    }

    /** A flash first lights up once to measure. */
    private fun light(setup: Setup, then: (Boolean) -> Unit) {
        val dark = latest?.get(CaptureResult.CONTROL_AE_STATE) == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
        val automatic = controls.iso == null && controls.time == null
        val flash = setup.lens.flash && automatic && (controls.flash == Flash.ON || controls.flash == Flash.AUTO && dark)
        if (!flash) return then(false)
        trigger(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START)
        var started = false
        await(2500, { result ->
            val state = result[CaptureResult.CONTROL_AE_STATE]
            if (state == CaptureResult.CONTROL_AE_STATE_PRECAPTURE) started = true
            started && state != CaptureResult.CONTROL_AE_STATE_PRECAPTURE
        }) { then(true) }
    }

    private fun single(setup: Setup, turn: Int) {
        val (camera, session, reader) = Triple(device ?: return, session ?: return, still ?: return)
        guarded {
            val builder = camera.createCaptureRequest(if (setup.filming) CameraDevice.TEMPLATE_VIDEO_SNAPSHOT else CameraDevice.TEMPLATE_STILL_CAPTURE)
            dress(builder, setup, preview = false)
            builder.addTarget(reader.surface)
            if (recorder != null) film?.let(builder::addTarget)
            val angle = setup.lens.turn(turn)
            builder[CaptureRequest.JPEG_ORIENTATION] = angle
            builder[CaptureRequest.JPEG_QUALITY] = controls.quality.toByte()
            val raw = raw.takeIf { !holding }?.also { builder.addTarget(it.surface) }
            if (setup.summing) expect(Job(Plan.SINGLE, angle, target, controls.quality, stillFrame!!, 1))
            session.capture(builder.build(), Taker(angle, raw != null), handler)
        }
    }

    private fun sum(setup: Setup, turn: Int) {
        val (camera, session, reader) = Triple(device ?: return, session ?: return, still ?: return)
        val lens = setup.lens
        val iso = latest?.get(CaptureResult.SENSOR_SENSITIVITY)
        val time = latest?.get(CaptureResult.SENSOR_EXPOSURE_TIME)
        // Somebody who sets the numbers by hand gets exactly them.
        val own = controls.iso != null || controls.time != null
        val plan = when {
            lens.manual && iso != null && time != null && !own ->
                if (setup.mode == Mode.NIGHT) Plan.night(iso, time, lens.iso!!, lens.times!!) else Plan.clean(iso, time, lens.iso!!, lens.times!!)
            (controls.time ?: 0) > SECOND / 2 -> Plan.SINGLE
            else -> Plan(8, 0, 0, 1f, if (setup.mode == Mode.NIGHT) 3f else 1f)
        }
        val angle = setup.lens.turn(turn)
        guarded {
            val requests = List(plan.frames) { i ->
                val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                dress(builder, setup, preview = false)
                builder.addTarget(reader.surface)
                if (i == 0) raw?.let { builder.addTarget(it.surface) }
                builder[CaptureRequest.FLASH_MODE] = if (controls.flash == Flash.TORCH) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF
                if (plan.iso > 0) {
                    builder[CaptureRequest.CONTROL_AE_MODE] = CameraMetadata.CONTROL_AE_MODE_OFF
                    builder[CaptureRequest.SENSOR_SENSITIVITY] = plan.iso
                    builder[CaptureRequest.SENSOR_EXPOSURE_TIME] = plan.time
                    builder[CaptureRequest.SENSOR_FRAME_DURATION] = maxOf(plan.time, SECOND / 30)
                }
                if (plan.frames > 1) {
                    // The sum removes noise without smearing leaves and hair, as the filter of the camera does.
                    builder[CaptureRequest.NOISE_REDUCTION_MODE] = CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL
                        .takeIf { it in lens.info[CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES]!! }
                        ?: CameraMetadata.NOISE_REDUCTION_MODE_FAST
                    builder[CaptureRequest.EDGE_MODE] = CameraMetadata.EDGE_MODE_OFF
                        .takeIf { it in lens.info[CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES]!! }
                        ?: CameraMetadata.EDGE_MODE_FAST
                }
                builder.build()
            }
            expect(Job(plan, angle, target, controls.quality, stillFrame!!, plan.frames))
            session.captureBurst(requests, Taker(angle, raw != null), handler)
        }
    }

    private fun expect(new: Job) {
        mill.post {
            job?.let { finish(it) }
            job = new
        }
        // A lost picture must not stop the others for ever.
        val longest = 6000L + new.plan.frames * (new.plan.time / 1_000_000 + 400)
        mill.postDelayed({ if (job === new) finish(new) }, longest)
    }

    private inner class Taker(private val angle: Int, private var rawWanted: Boolean) : CameraCaptureSession.CaptureCallback() {
        private var first = true

        override fun onCaptureStarted(session: CameraCaptureSession, request: CaptureRequest, timestamp: Long, frame: Long) {
            if (!first) return
            first = false
            tell { onShutter() }
        }

        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            val stamp = result[CaptureResult.SENSOR_TIMESTAMP] ?: 0
            mill.post {
                job?.let { if (it.result == null) it.result = result }
                // Only the first picture of a series also comes raw.
                if (rawWanted) {
                    rawWanted = false
                    rawResults[stamp] = result to angle
                    saveRaw()
                }
            }
        }

        override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
            Log.w(TAG, "A picture failed: ${failure.reason}")
            mill.post {
                val now = job
                if (now == null) free() else if (--now.expected <= now.seen) finish(now)
            }
        }
    }

    private fun free() {
        handler.post {
            busy = false
            val setup = current
            if (holding && setup != null && session != null) {
                busy = true
                single(setup, lastTurn)
            } else tell { onFree() }
        }
    }

    /** The phone may turn during a long series. */
    @Volatile var lastTurn = 0

    // From here on the picture thread works

    private fun onJpeg(reader: ImageReader) {
        val image = reader.acquireNextImage() ?: return
        val bytes = image.use { it.planes[0].buffer.run { ByteArray(remaining()).also(::get) } }
        // The camera is ready for the next picture while this one is written.
        free()
        save { saver.jpeg(bytes, stillFrame ?: return, controls.quality, target) }
    }

    private fun onPart(reader: ImageReader) {
        val image = reader.acquireNextImage() ?: return
        val job = job ?: return image.close()
        job.seen++
        try {
            // A hand shakes most when it presses the button. The sharpest of the first three pictures leads.
            if (job.stack == null) {
                job.waiting += image
                if (job.waiting.size >= minOf(3, job.expected)) start(job)
            } else image.use { job.stack!!.add(it) }
        } catch (e: OutOfMemoryError) {
            problem("Not enough memory", e)
        }
        tell { onProgress(0.9f * job.seen / job.expected) }
        if (job.seen >= job.expected) finish(job)
    }

    private fun start(job: Job) {
        val images = job.waiting.toList()
        job.waiting.clear()
        try {
            val best = images.maxByOrNull { if (images.size > 1) Stack.sharpness(it) else 1.0 } ?: return
            job.stack = Stack(best.width, best.height).apply {
                add(best)
                images.forEach { if (it !== best) add(it) }
            }
        } finally {
            images.forEach(Image::close)
        }
    }

    private fun finish(job: Job) {
        if (this.job === job) this.job = null
        if (job.stack == null && job.waiting.isNotEmpty()) start(job)
        val stack = job.stack
        job.stack = null
        if (stack != null) save {
            val (w, h) = job.frame.size.run { width to height }
            val pixels = ByteArray(w * h * 3 / 2)
            val many = job.plan.frames > 1
            stack.use { it.finish(job.plan, if (many) 1.08f else 1f, if (many) 0.7f else 0f, pixels) }
            saver.nv21(pixels, job.frame, job.quality, job.turn, job.result, job.target)
        } else problem("The camera gave no picture")
        tell { onProgress(1f) }
        free()
    }

    private inline fun save(work: () -> Uri) {
        try {
            val uri = work()
            tell { onSaved(uri, false) }
        } catch (e: Exception) {
            problem("The picture is not saved", e)
        } catch (e: OutOfMemoryError) {
            problem("The picture is not saved", e)
        }
    }

    private fun onRaw(reader: ImageReader) {
        val image = reader.acquireNextImage() ?: return
        rawImages[image.timestamp] = image
        saveRaw()
    }

    private fun saveRaw() {
        val (stamp, found) = rawResults.entries.firstOrNull { it.key in rawImages } ?: return
        val image = rawImages.remove(stamp)!!
        rawResults.clear()
        try {
            saver.dng(image, current?.lens ?: return, found.first, found.second)
        } catch (e: Exception) {
            problem("The raw picture is not saved", e)
        } finally {
            image.close()
            rawImages.values.forEach(Image::close)
            rawImages.clear()
        }
    }

    private val scanner = Scanner()
    private var scannedAt = 0L

    private fun onCodeImage(reader: ImageReader) {
        val image = reader.acquireLatestImage() ?: return
        image.use {
            val now = System.nanoTime()
            if (now - scannedAt < SECOND / 6) return
            scannedAt = now
            val code = scanner.read(it) ?: return
            tell { onCode(code) }
        }
    }

    // Films. These belong to the camera thread again

    /** The session needs the surface before the first film starts. A recorder that is thrown away gives it the right size. */
    private fun filmSurface(setup: Setup): Surface {
        val surface = MediaCodec.createPersistentInputSurface()
        val probe = File(context.cacheDir, "probe.mp4")
        ParcelFileDescriptor.open(probe, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE).use { file ->
            recorder(setup, file, 0, surface).release()
        }
        probe.delete()
        return surface
    }

    private fun recorder(setup: Setup, file: ParcelFileDescriptor, turn: Int, surface: Surface) = MediaRecorder(context).apply {
        val size = setup.lens.film(setup.height)
        val sound = setup.sound && setup.mode == Mode.VIDEO
        if (sound) setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
        setVideoSource(MediaRecorder.VideoSource.SURFACE)
        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        setOutputFile(file.fileDescriptor)
        setVideoEncoder(if (setup.hevc) MediaRecorder.VideoEncoder.HEVC else MediaRecorder.VideoEncoder.H264)
        setVideoSize(size.width, size.height)
        setVideoFrameRate(30)
        setVideoEncodingBitRate(setup.bitrate * 1_000_000)
        if (setup.mode == Mode.LAPSE) setCaptureRate(30.0 / setup.speed)
        if (sound) {
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(48000)
            setAudioChannels(2)
            setAudioEncodingBitRate(192_000)
        }
        setOrientationHint(turn)
        setInputSurface(surface)
        prepare()
    }

    fun film(turn: Int) {
        handler.post {
            val setup = current ?: return@post
            val surface = film ?: return@post
            if (session == null || recorder != null) return@post
            var uri: Uri? = null
            try {
                val place = target ?: saver.film().also { uri = it }
                val file = saver.open(place)
                recording = place to file
                recordingInto = target
                recorder = recorder(setup, file, setup.lens.turn(turn), surface).apply {
                    setOnErrorListener { _, what, _ ->
                        problem("The film stopped with error $what")
                        this@Engine.stop()
                    }
                    setOnInfoListener { _, what, _ ->
                        if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) this@Engine.stop()
                    }
                }
                repeat()
                recorder!!.start()
                tell { onFilming(true) }
            } catch (e: Exception) {
                recorder?.release()
                recorder = null
                recording?.second?.close()
                recording = null
                uri?.let(saver::drop)
                repeat()
                problem("The film does not start", e)
            }
        }
    }

    fun pause(on: Boolean) {
        handler.post { runCatching { recorder?.run { if (on) pause() else resume() } } }
    }

    fun stop() {
        handler.post(::stopFilm)
    }

    private fun stopFilm() {
        val now = recorder ?: return
        recorder = null
        val (uri, file) = recording!!
        recording = null
        val foreign = recordingInto != null
        try {
            now.stop()
            if (!foreign) saver.finish(uri)
            tell { onSaved(uri, true) }
        } catch (e: RuntimeException) {
            // Android throws this when the film ends before its first picture.
            Log.w(TAG, "The film is empty", e)
            if (!foreign) saver.drop(uri)
        } finally {
            now.release()
            file.close()
            tell { onFilming(false) }
            repeat()
        }
    }

    private companion object {
        const val TAG = "CentumCamera"
        const val SECOND = 1_000_000_000L
    }
}
