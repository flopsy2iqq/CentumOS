package org.centumos.centum.core

/** Finds settings by words, also by parts of words, with a slip of the finger or in the wrong keyboard layout. */
object Find {
    private const val LATIN = "qwertyuiop[]asdfghjkl;'zxcvbnm,."
    private const val CYRILLIC = "йцукенгшщзхъфывапролджэячсмитьбю"

    private val BETWEEN = Regex("[^\\p{L}\\p{N}\\[\\];',.]+")

    /** 0 means that [title] and the [other] words about it do not answer the [query]. */
    fun score(query: String, title: String, other: String = ""): Int {
        val (names, more) = words(title) to words(other)
        return maxOf(score(words(query), names, more), score(words(otherLayout(query)), names, more) - 1, 0)
    }

    private fun score(asked: List<String>, names: List<String>, more: List<String>): Int {
        if (asked.isEmpty()) return 0
        var sum = 0
        for (word in asked) sum += maxOf(one(word, names) * 2, one(word, more)).also { if (it == 0) return 0 }
        // Of two that fit, the shorter name is what was meant.
        return sum * 10 - names.size
    }

    private fun one(word: String, all: List<String>): Int = all.maxOfOrNull {
        when {
            it == word -> 6
            it.startsWith(word) -> 5
            word.length >= 3 && word in it -> 3
            // Endings change with the grammar: "батареи" has to find "батарея".
            word.length >= 5 && it.startsWith(word.dropLast(2)) -> 2
            word.length >= 5 && near(word, it) -> 1
            else -> 0
        }
    } ?: 0

    fun words(text: String) = text.lowercase().replace('ё', 'е').replace("wi-fi", "wifi").replace("wi‑fi", "wifi").split(BETWEEN).map { it.trim('.', ',', ';', '\'', '[', ']') }.filter { it.isNotEmpty() }

    /** The words in the name of a package that say something: an app named "Контакты" also answers to "contacts". */
    fun telling(name: String) = name.split('.').drop(1).filter { it !in setOf("android", "google", "app", "apps") }.joinToString(" ")

    fun otherLayout(text: String) = text.lowercase().map { char ->
        LATIN.indexOf(char).takeIf { it >= 0 }?.let { CYRILLIC[it] } ?: CYRILLIC.indexOf(char).takeIf { it >= 0 }?.let { LATIN[it] } ?: char
    }.joinToString("")

    /** One letter too many, too few or wrong, or two that changed their places. */
    private fun near(word: String, full: String) = (-1..1).any { more -> full.length >= word.length + more && slip(word, full.take(word.length + more)) }

    private fun slip(a: String, b: String): Boolean {
        val same = a.zip(b).takeWhile { it.first == it.second }.size
        val (x, y) = a.drop(same) to b.drop(same)
        return when (a.length - b.length) {
            0 -> x.drop(1) == y.drop(1) || x.length > 1 && x[0] == y[1] && x[1] == y[0] && x.drop(2) == y.drop(2)
            1 -> x.drop(1) == y
            -1 -> x == y.drop(1)
            else -> false
        }
    }
}
