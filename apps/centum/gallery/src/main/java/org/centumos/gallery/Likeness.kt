package org.centumos.gallery

import android.graphics.Bitmap

/** Finds pictures that look the same, such as five photos of one cat. */
object Likeness {
    /** 64 comparisons of neighbours in a picture of 9 to 8 points. Size, format and light hardly change them. */
    fun print(grey: IntArray): Long {
        require(grey.size == 72)
        var out = 0L
        for (y in 0 until 8) for (x in 0 until 8) out = (out shl 1) or if (grey[y * 9 + x] > grey[y * 9 + x + 1]) 1 else 0
        return out
    }

    fun grey(picture: Bitmap): IntArray {
        // In two steps, because one big step would look at a few single points only.
        val soft = picture.copy(Bitmap.Config.ARGB_8888, false)
        val wide = soft.width
        val high = soft.height
        val pixels = IntArray(wide * high).also { soft.getPixels(it, 0, wide, 0, 0, wide, high) }
        return IntArray(72) { i ->
            val (x0, x1) = i % 9 * wide / 9 to (i % 9 + 1) * wide / 9
            val (y0, y1) = i / 9 * high / 8 to (i / 9 + 1) * high / 8
            var sum = 0L
            for (y in y0 until maxOf(y1, y0 + 1)) for (x in x0 until maxOf(x1, x0 + 1)) {
                val p = pixels[y.coerceAtMost(high - 1) * wide + x.coerceAtMost(wide - 1)]
                sum += (p shr 16 and 255) * 3 + (p shr 8 and 255) * 6 + (p and 255)
            }
            (sum / ((maxOf(y1, y0 + 1) - y0) * (maxOf(x1, x0 + 1) - x0))).toInt()
        }
    }

    /** A wall or a black picture has no edges, and would look like every other one. */
    fun plain(grey: IntArray) = grey.max() - grey.min() < 120

    fun distance(a: Long, b: Long) = java.lang.Long.bitCount(a xor b)

    /** Groups of at least two. Pictures of one day may differ more than pictures that lie far apart. */
    fun groups(prints: List<Pair<Item, Long>>): List<List<Item>> {
        val parent = IntArray(prints.size) { it }
        fun root(i: Int): Int {
            var k = i
            while (parent[k] != k) { parent[k] = parent[parent[k]]; k = parent[k] }
            return k
        }
        // The same print anywhere.
        prints.indices.groupBy { prints[it].second }.values.forEach { same -> same.drop(1).forEach { parent[root(it)] = root(same[0]) } }
        // A similar one within ten minutes. The list runs from new to old.
        for (i in prints.indices) {
            var k = i + 1
            while (k < prints.size && prints[i].first.date - prints[k].first.date < 600_000) {
                if (distance(prints[i].second, prints[k].second) <= 9) parent[root(k)] = root(i)
                k++
            }
        }
        return prints.indices.groupBy(::root).values.filter { it.size > 1 }.map { group -> group.map { prints[it].first } }
    }

    /** The one to keep: loved, then the most points, then the largest file. */
    fun best(group: List<Item>): Item = group.maxWith(compareBy({ it.loved }, { it.width.toLong() * it.height }, { it.size }))
}
