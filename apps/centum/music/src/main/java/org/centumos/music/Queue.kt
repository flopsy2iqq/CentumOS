package org.centumos.music

import kotlin.random.Random

enum class Repeat { OFF, ALL, ONE }

/** What plays and what comes next. It never changes: every step gives a new one. */
data class Queue(
    val songs: List<Song> = emptyList(),
    /** Places in [songs] in the order of playing. */
    val order: List<Int> = emptyList(),
    val at: Int = 0,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.OFF,
) {
    val now: Song? get() = order.getOrNull(at)?.let(songs::getOrNull)
    val coming: List<Song> get() = order.drop(at + 1).map(songs::get)

    fun of(new: List<Song>, start: Int, random: Random = Random): Queue {
        val first = start.coerceIn(0, (new.size - 1).coerceAtLeast(0))
        return if (shuffle) copy(songs = new, order = mixed(new.size, first, random), at = 0) else copy(songs = new, order = new.indices.toList(), at = first)
    }

    private fun mixed(size: Int, first: Int, random: Random) = if (size == 0) emptyList() else listOf(first) + (0 until size).filter { it != first }.shuffled(random)

    /** The song that plays goes on either way. */
    fun shuffled(on: Boolean, random: Random = Random): Queue {
        val current = order.getOrNull(at) ?: return copy(shuffle = on)
        return if (on) copy(shuffle = true, order = mixed(songs.size, current, random), at = 0) else copy(shuffle = false, order = songs.indices.toList(), at = current)
    }

    /** After the end of a song ([byItself]) one song may repeat. A person who presses "next" wants another one. */
    fun next(byItself: Boolean): Queue? = when {
        order.isEmpty() -> null
        byItself && repeat == Repeat.ONE -> this
        at + 1 < order.size -> copy(at = at + 1)
        repeat == Repeat.ALL || !byItself && repeat == Repeat.ONE -> copy(at = 0)
        else -> null
    }

    fun previous(): Queue? = when {
        at > 0 -> copy(at = at - 1)
        repeat != Repeat.OFF && order.isNotEmpty() -> copy(at = order.size - 1)
        else -> null
    }

    fun go(song: Song): Queue = order.indexOfFirst { songs[it].id == song.id }.let { if (it < 0) this else copy(at = it) }

    /** Right after this song. */
    fun then(new: List<Song>): Queue = if (order.isEmpty()) of(new, 0) else copy(songs = songs + new, order = order.take(at + 1) + new.indices.map { songs.size + it } + order.drop(at + 1))

    fun add(new: List<Song>): Queue = if (order.isEmpty()) of(new, 0) else copy(songs = songs + new, order = order + new.indices.map { songs.size + it })

    /** [place] counts from the song after this one. */
    fun without(place: Int): Queue = copy(order = order.filterIndexed { i, _ -> i != at + 1 + place })

    fun move(from: Int, to: Int): Queue {
        val rest = order.drop(at + 1).toMutableList()
        if (from !in rest.indices || to !in rest.indices) return this
        rest.add(to, rest.removeAt(from))
        return copy(order = order.take(at + 1) + rest)
    }
}
