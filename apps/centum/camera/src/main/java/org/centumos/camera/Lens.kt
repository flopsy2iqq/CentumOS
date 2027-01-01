package org.centumos.camera

import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.MediaRecorder
import android.util.Size
import android.view.SurfaceHolder
import kotlin.math.abs

/** The long side divided by the short one. */
enum class Ratio(val value: Float, val label: String) {
    PHOTO(4f / 3, "4:3"),
    FILM(16f / 9, "16:9"),
    SQUARE(1f, "1:1"),
}

/** A size that the camera gives, and the part of it to keep when it has no size of the wanted shape. */
data class Frame(val size: Size, val crop: Rect)

/** One camera of the phone and what it can do. */
class Lens(val id: String, val info: CameraCharacteristics) {
    private val map = info[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]!!
    private val abilities = info[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES]?.toSet().orEmpty()
    val focusModes = info[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]?.toSet().orEmpty()

    val front = info[CameraCharacteristics.LENS_FACING] == CameraMetadata.LENS_FACING_FRONT
    val orientation = info[CameraCharacteristics.SENSOR_ORIENTATION] ?: 90
    val sensor: Rect = info[CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE]!!
    val flash = info[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true
    val raw = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW in abilities && !map.getOutputSizes(ImageFormat.RAW_SENSOR).isNullOrEmpty()
    val iso: IntRange? = info[CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE]?.let { it.lower..it.upper }
    val times: LongRange? = info[CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE]?.let { it.lower..it.upper }
    val manual = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in abilities && iso != null && times != null
    val colours = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING in abilities

    /** The closest distance in dioptres. Zero is a lens that does not move. */
    val near = if (CameraMetadata.CONTROL_AF_MODE_OFF in focusModes) info[CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE] ?: 0f else 0f
    val evRange: IntRange = info[CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE]?.let { it.lower..it.upper } ?: 0..0
    val evStep: Float = info[CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP]?.toFloat() ?: 0f
    private val zoomRange = info[CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE]
    val zoomByRatio = zoomRange != null
    val minZoom = zoomRange?.lower ?: 1f
    val maxZoom = (zoomRange?.upper ?: info[CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM] ?: 1f).coerceAtMost(10f)
    val steady = info[CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES]
        ?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
    val spots = (info[CameraCharacteristics.CONTROL_MAX_REGIONS_AF] ?: 0) > 0
    val lightSpots = (info[CameraCharacteristics.CONTROL_MAX_REGIONS_AE] ?: 0) > 0
    private val rates = info[CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES].orEmpty()

    /** In the dark a photo preview may slow down to stay bright. A film may not. */
    val calmRate = rates.filter { it.upper == 30 }.minByOrNull { it.lower } ?: rates.maxByOrNull { it.upper }
    val filmRate = rates.firstOrNull { it.lower == 30 && it.upper == 30 } ?: calmRate

    /** A second camera on the back with a small sensor is for very close things. */
    val macro = !front && sensor.width() * sensor.height() < 6_000_000

    /** The makers of the camera measured how it sees colours under two lamps. Between them the values are mixed. */
    private val lamps: List<Pair<Int, DoubleArray>> = listOf(
        Triple(info[CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1], info[CameraCharacteristics.SENSOR_COLOR_TRANSFORM1], 2856),
        Triple(info[CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2]?.toInt(), info[CameraCharacteristics.SENSOR_COLOR_TRANSFORM2], 6504),
    ).mapNotNull { (lamp, matrix, usual) ->
        matrix?.let { m -> (LAMPS[lamp] ?: usual) to DoubleArray(9) { m.getElement(it % 3, it / 3).toDouble() } }
    }

    fun gains(kelvin: Int): FloatArray {
        val matrix = when (lamps.size) {
            0 -> USUAL
            1 -> lamps[0].second
            else -> {
                val (warm, cold) = lamps.sortedBy { it.first }
                val part = if (warm.first == cold.first) 0.0
                else ((1.0 / warm.first - 1.0 / kelvin) / (1.0 / warm.first - 1.0 / cold.first)).coerceIn(0.0, 1.0)
                DoubleArray(9) { warm.second[it] * (1 - part) + cold.second[it] * part }
            }
        }
        return Scales.gains(kelvin, matrix)
    }

    fun photo(format: Int, ratio: Ratio): Frame {
        val sizes = map.getOutputSizes(format)?.toList().orEmpty() + map.getHighResolutionOutputSizes(format)?.toList().orEmpty()
        return frame(sizes, ratio.value)
    }

    fun rawSize(): Size = map.getOutputSizes(ImageFormat.RAW_SENSOR).maxBy { it.width * it.height }

    /** As sharp as the screen, and no sharper: every pixel costs battery. */
    fun preview(ratio: Ratio, width: Int): Size {
        val shape = if (ratio == Ratio.SQUARE) Ratio.PHOTO else ratio
        return preview(map.getOutputSizes(SurfaceHolder::class.java).toList(), shape.value, width)
    }

    fun film(height: Int): Size = map.getOutputSizes(MediaRecorder::class.java).toList()
        .let { sizes -> sizes.find { it.height == height && it.width == height * 16 / 9 } ?: preview(sizes, Ratio.FILM.value, height) }

    fun codes(): Size = preview(map.getOutputSizes(ImageFormat.YUV_420_888).toList(), Ratio.PHOTO.value, 960)

    /** How far a picture has to be turned when the phone is held [turn] degrees clockwise from upright. */
    fun turn(turn: Int): Int = (if (front) orientation - turn + 360 else orientation + turn) % 360

    companion object {
        /** Colour temperatures of the lamps that Android has numbers for. */
        private val LAMPS = mapOf(
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_STANDARD_A to 2856,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_TUNGSTEN to 2856,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_COOL_WHITE_FLUORESCENT to 4150,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D50 to 5003,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D55 to 5503,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_DAYLIGHT to 5503,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D65 to 6504,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D75 to 7504,
        )

        /** For a camera that tells nothing about its colours: how a common phone sensor sees them. */
        private val USUAL = doubleArrayOf(0.90, -0.32, -0.12, -0.38, 1.22, 0.16, -0.05, 0.20, 0.55)

        /** All cameras. Some phones hide the macro camera from the list, but open it when asked by number. */
        fun all(manager: CameraManager): List<Lens> {
            val listed = manager.cameraIdList.toList()
            return (listed + (0..5).map { it.toString() }).distinct().mapNotNull { id ->
                runCatching { Lens(id, manager.getCameraCharacteristics(id)) }.getOrNull()
            }
        }

        fun frame(sizes: List<Size>, ratio: Float): Frame {
            val largest = sizes.maxBy { it.width.toLong() * it.height }
            val exact = sizes.filter { abs(it.width.toFloat() / it.height - ratio) < 0.02f }.maxByOrNull { it.width.toLong() * it.height }
            val crop = crop(largest, ratio)
            // A ready size saves work, but not when it throws away half of the sensor.
            if (exact != null && exact.width.toLong() * exact.height >= crop.width().toLong() * crop.height() * 9 / 10) {
                return Frame(exact, Rect(0, 0, exact.width, exact.height))
            }
            return Frame(largest, crop)
        }

        private fun crop(size: Size, ratio: Float): Rect {
            val wide = size.width.toFloat() / size.height > ratio
            val w = if (wide) (size.height * ratio).toInt() else size.width
            val h = if (wide) size.height else (size.width / ratio).toInt()
            // Colour is stored for pairs of pixels.
            val (evenW, evenH) = w / 2 * 2 to h / 2 * 2
            val (x, y) = (size.width - evenW) / 4 * 2 to (size.height - evenH) / 4 * 2
            return Rect(x, y, x + evenW, y + evenH)
        }

        fun preview(sizes: List<Size>, ratio: Float, width: Int): Size {
            val shaped = sizes.filter { abs(it.width.toFloat() / it.height - ratio) < 0.02f }.ifEmpty { sizes }
            return shaped.filter { it.height >= width }.minByOrNull { it.height } ?: shaped.maxBy { it.height }
        }
    }
}
