package org.centumos.centum.core

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.IBinder

/** A network in the air. [level] is in dBm. [id] is its number if the phone knows the password. */
data class Network(val name: String, val level: Int, val fast: Boolean, val lock: Lock, val id: Int? = null, val here: Boolean = false)

enum class Lock(val word: String) { OPEN("open"), WPA2("wpa2"), WPA3("wpa3"), OTHER("") }

class Air(val on: Boolean, val name: String?, val level: Int?, val speed: Int?, val frequency: Int?, val address: String?, val networks: List<Network>)

/** Wi-Fi through the commands of Android. Unlike an app they do not need the location to be switched on. */
object Wifi {
    private const val MARK = "centum-part"

    /** Nothing without root: then only Android's own page can tell. */
    fun read(scan: Boolean = false): Air? = RootShell.run(listOf(if (scan) "cmd wifi start-scan > /dev/null || true; sleep 2" else "true", "cmd wifi status || true", "echo $MARK", "cmd wifi list-scan-results || true", "echo $MARK", "cmd wifi list-networks || true")).text.takeIf { MARK in it }?.let(::parse)

    fun parse(text: String): Air {
        val (status, air, known) = (text.split(Regex("(?m)^$MARK$")) + listOf("", "")).take(3)
        val saved = Regex("""(?m)^(\d+)\s+(.*?)\s+\S+\s*$""").findAll(known).associate { it.groupValues[2] to it.groupValues[1].toInt() }
        val name = Regex("""Wifi is connected to "(.*)"""").find(status)?.groupValues?.get(1)
        fun number(key: String) = Regex("""\b$key: (-?\d+)""").find(status)?.groupValues?.get(1)?.toIntOrNull().takeIf { name != null }
        val networks = Regex("""(?m)^\s*[0-9a-fA-F:]{17}\s+(\d+)\s+(-?\d+)\s*(?:\([^)]*\))?\s+\S+ {2,}(.*?)\s+(\[.*])\s*$""").findAll(air).mapNotNull { match ->
            val (frequency, level, title, flags) = match.destructured
            if (title.isBlank()) null else Network(
                title.trim(), level.toInt(), frequency.toInt() > 3000,
                when { "EAP" in flags || "WEP" in flags -> Lock.OTHER; "PSK" in flags -> Lock.WPA2; "SAE" in flags -> Lock.WPA3; "WPA" in flags || "RSN" in flags -> Lock.OTHER; else -> Lock.OPEN },
                saved[title.trim()], title.trim() == name,
            )
        }.groupBy { it.name }.map { (_, same) -> same.maxBy { it.level }.let { best -> best.copy(fast = same.any { it.fast }) } }
            .sortedWith(compareByDescending<Network> { it.here }.thenByDescending { it.id != null }.thenByDescending { it.level })
        return Air("Wifi is enabled" in status, name, number("RSSI"), number("Link speed"), number("Frequency"), Regex("""IP: /?([\d.]+)""").find(status)?.groupValues?.get(1).takeIf { name != null }, networks)
    }

    fun switch(on: Boolean) = RootShell.run(listOf("cmd wifi set-wifi-enabled ${if (on) "enabled" else "disabled"}"))

    fun connect(network: Network, password: String) = RootShell.run(listOf("cmd wifi connect-network ${quote(network.name)} ${network.lock.word}${if (password.isEmpty()) "" else " " + quote(password)}"))

    fun connect(id: Int) = RootShell.run(RootShell.tool("WifiTool", "$id"))

    fun forget(id: Int) = RootShell.run(listOf("cmd wifi forget-network $id"))

    /** From 0 to 1: weaker than -90 is nothing, stronger than -45 is as good as it gets. */
    fun strength(level: Int) = ((level + 90) / 45f).coerceIn(0.05f, 1f)
}

/**
 * Connects to a network that the phone knows already. There is no command for it, so the root shell starts this with app_process:
 * `WifiTool <number of the network>`.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
object WifiTool {
    @JvmStatic
    fun main(args: Array<String>) {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "wifi")
        val type = Class.forName("android.net.wifi.IWifiManager")
        val service = Class.forName("android.net.wifi.IWifiManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
        val connect = type.methods.first { it.name == "connect" }
        // The number of the network goes in, the answer comes as a call back that nobody waits for here.
        val values = connect.parameterTypes.map { part ->
            when {
                part == Int::class.javaPrimitiveType -> args[0].toInt()
                part == String::class.java -> "com.android.shell"
                part == Bundle::class.java -> Bundle()
                else -> null
            }
        }
        connect.invoke(service, *values.toTypedArray())
    }
}
