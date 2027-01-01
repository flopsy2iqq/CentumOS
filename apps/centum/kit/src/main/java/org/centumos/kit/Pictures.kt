package org.centumos.kit

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** Loads small pictures for long lists beside the main thread. What has left the screen meanwhile is not loaded at all. */
class Pictures(megabytes: Int = 16, threads: Int = 2) {
    private val main = Handler(Looper.getMainLooper())
    private val workers = Executors.newFixedThreadPool(threads) { work -> Thread(work, "pictures").apply { priority = Thread.MIN_PRIORITY + 1 } }
    private val cache = object : LruCache<String, Bitmap>(megabytes * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** [empty] stands for things without a picture. */
    fun into(view: ImageView, key: String, empty: Int = 0, load: () -> Bitmap?) {
        view.setTag(R.id.picture, key)
        val known = cache.get(key)
        if (known != null) return put(view, known)
        if (empty == 0) view.setImageDrawable(null) else {
            view.scaleType = ImageView.ScaleType.CENTER
            view.imageTintList = view.context.getColorStateList(R.color.muted)
            view.setImageResource(empty)
        }
        try {
            workers.execute {
                if (view.getTag(R.id.picture) != key) return@execute
                val picture = try {
                    load()
                } catch (_: Exception) {
                    // A file that is broken or gone simply has no picture.
                    null
                } ?: return@execute
                cache.put(key, picture)
                main.post { if (view.getTag(R.id.picture) == key) put(view, picture) }
            }
        } catch (_: RejectedExecutionException) {
            // The page is closing.
        }
    }

    private fun put(view: ImageView, picture: Bitmap) {
        view.imageTintList = null
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.setImageBitmap(picture)
    }

    fun forget() = cache.evictAll()

    fun close() {
        workers.shutdownNow()
        cache.evictAll()
    }
}
