package org.centumos.centum

import org.centumos.centum.core.Find
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FindTest {
    private fun finds(query: String, title: String, other: String = "") = Find.score(query, title, other) > 0

    @Test fun partsAndOtherNames() {
        assertTrue(finds("блок", "Экран и блокировка"))
        assertTrue(finds("экран блок", "Экран и блокировка"))
        assertTrue(finds("вайфай", "Wi-Fi", "вайфай интернет"))
        assertTrue(finds("wifi", "Wi-Fi"))
        assertTrue(finds("wi-fi", "Wi-Fi"))
        assertTrue(finds("тёмная", "Темная тема"))
        assertTrue(!finds("экран звук", "Экран и блокировка"))
        assertTrue(!finds("", "Экран"))
        assertTrue(!finds("xyz", "Экран"))
    }

    @Test fun endingsAndSlips() {
        assertTrue(finds("батареи", "Батарея"))
        assertTrue(finds("уведомлений", "Уведомления"))
        assertTrue(finds("увидомления", "Уведомления"))
        assertTrue(finds("blutooth", "Bluetooth"))
        assertTrue(finds("bleutooth", "Bluetooth"))
        assertTrue(finds("brightnes", "Brightness"))
        // Short words have to be right, or everything would answer.
        assertTrue(!finds("язва", "Язык"))
    }

    @Test fun theOtherKeyboard() {
        assertTrue(finds(",fnfhtz", "Батарея"))
        assertTrue(finds("цшаш", "Wi-Fi", "wifi"))
        assertEquals("батарея", Find.otherLayout(",fnfhtz"))
    }

    @Test fun appsAnswerToTheirPackage() {
        assertTrue(finds("contacts", "Контакты", Find.telling("com.android.contacts")))
        assertTrue(!finds("android", "Контакты", Find.telling("com.android.contacts")))
    }

    @Test fun theBestAnswerIsFirst() {
        fun order(query: String, vararg all: Pair<String, String>) = all.sortedByDescending { Find.score(query, it.first, it.second) }.first().first
        assertEquals("Звук", order("звук", "Звук в Android" to "", "Уведомления" to "звук", "Звук" to ""))
        assertEquals("Батарея", order("батарея", "Кто ест батарею" to "", "Виджет" to "батарея", "Батарея" to ""))
    }
}
