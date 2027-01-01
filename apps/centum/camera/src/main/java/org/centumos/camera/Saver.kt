package org.centumos.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.media.ExifInterface
import android.media.Image
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Puts pictures and films into the gallery. Other apps see a file only when it is complete. */
class Saver(private val context: Context) {
    private val resolver = context.contentResolver

    private fun name(prefix: String) = prefix + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmssSSS"))

    private fun entry(collection: Uri, name: String, type: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Camera")
            put(MediaStore.MediaColumns.DATE_TAKEN, System.currentTimeMillis())
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return resolver.insert(collection, values) ?: error("the gallery takes no files")
    }

    private fun publish(uri: Uri) {
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }

    fun drop(uri: Uri) {
        resolver.delete(uri, null, null)
    }

    /** Writes to [target] when another app asked for a picture, otherwise to the gallery. */
    private fun picture(target: Uri?, type: String, extension: String, after: (Uri) -> Unit = {}, write: (OutputStream) -> Unit): Uri {
        val uri = target ?: entry(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, name("IMG_") + extension, type)
        try {
            resolver.openOutputStream(uri, "wt")!!.use(write)
            after(uri)
            if (target == null) publish(uri)
            return uri
        } catch (e: Exception) {
            if (target == null) drop(uri)
            throw e
        }
    }

    /** A finished JPEG of the camera. */
    fun jpeg(bytes: ByteArray, frame: Frame, quality: Int, target: Uri?): Uri {
        val whole = frame.crop.width() == frame.size.width && frame.crop.height() == frame.size.height
        if (whole) return picture(target, "image/jpeg", ".jpg") { it.write(bytes) }
        val decoder = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
        val part = decoder.decodeRegion(Rect(frame.crop), BitmapFactory.Options())
        decoder.recycle()
        val old = ExifInterface(bytes.inputStream())
        return picture(target, "image/jpeg", ".jpg", { uri ->
            exif(uri) { new -> KEPT.forEach { tag -> old.getAttribute(tag)?.let { new.setAttribute(tag, it) } } }
        }) { part.compress(Bitmap.CompressFormat.JPEG, quality, it) }.also { part.recycle() }
    }

    /** The sum of a series. */
    fun nv21(pixels: ByteArray, frame: Frame, quality: Int, turn: Int, result: CaptureResult?, target: Uri?): Uri =
        picture(target, "image/jpeg", ".jpg", { uri ->
            exif(uri) { tags ->
                tags.setAttribute(ExifInterface.TAG_ORIENTATION, orientation(turn).toString())
                val now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))
                tags.setAttribute(ExifInterface.TAG_DATETIME, now)
                tags.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, now)
                tags.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
                tags.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
                result?.get(CaptureResult.SENSOR_SENSITIVITY)?.let { tags.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, it.toString()) }
                result?.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { tags.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, (it / 1e9).toString()) }
                result?.get(CaptureResult.LENS_APERTURE)?.let { tags.setAttribute(ExifInterface.TAG_F_NUMBER, it.toString()) }
                result?.get(CaptureResult.LENS_FOCAL_LENGTH)?.let { tags.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${(it * 1000).toInt()}/1000") }
            }
        }) { out ->
            val memory = ByteArrayOutputStream(pixels.size / 4)
            check(YuvImage(pixels, ImageFormat.NV21, frame.size.width, frame.size.height, null).compressToJpeg(frame.crop, quality, memory))
            memory.writeTo(out)
        }

    fun dng(image: Image, lens: Lens, result: TotalCaptureResult, turn: Int): Uri =
        picture(null, "image/x-adobe-dng", ".dng") { out ->
            DngCreator(lens.info, result).use { it.setOrientation(orientation(turn)).writeImage(out, image) }
        }

    private fun exif(uri: Uri, change: (ExifInterface) -> Unit) {
        // Another app may give a target that cannot be read back. The picture itself is there, so that is no failure.
        runCatching {
            resolver.openFileDescriptor(uri, "rw")!!.use { file -> ExifInterface(file.fileDescriptor).apply(change).saveAttributes() }
        }
    }

    fun film(): Uri = entry(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, name("VID_") + ".mp4", "video/mp4")

    fun open(uri: Uri): ParcelFileDescriptor = resolver.openFileDescriptor(uri, "rw") ?: error("no access to $uri")

    fun finish(uri: Uri) = publish(uri)

    private fun orientation(turn: Int) = when (turn) {
        90 -> ExifInterface.ORIENTATION_ROTATE_90
        180 -> ExifInterface.ORIENTATION_ROTATE_180
        270 -> ExifInterface.ORIENTATION_ROTATE_270
        else -> ExifInterface.ORIENTATION_NORMAL
    }

    private companion object {
        val KEPT = listOf(
            ExifInterface.TAG_ORIENTATION, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE,
        )
    }
}
