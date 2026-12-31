package org.centumos.centum.core

import android.annotation.SuppressLint
import android.os.IBinder
import android.telephony.SubscriptionInfo
import java.lang.reflect.InvocationTargetException

/**
 * Shows or changes the SIM card that carries mobile data. The root shell starts it with app_process:
 * `SimTool show` or `SimTool next`. It prints the number of cards and the name of the active one.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
object SimTool {
    private const val CALLER = "com.android.shell"
    private const val USER_CHOICE = 0

    @JvmStatic
    fun main(args: Array<String>) {
        val cards = service("isub", "com.android.internal.telephony.ISub")
        val list = (call(cards, "getActiveSubscriptionInfoList", CALLER, null, true) as List<*>?).orEmpty()
            .map { it as SubscriptionInfo }.sortedBy { it.simSlotIndex }
        val now = call(cards, "getDefaultDataSubId") as Int
        var active = list.find { it.subscriptionId == now }
        if (args.firstOrNull() == "next" && list.size > 1) {
            val next = list[(list.indexOf(active) + 1) % list.size]
            val phone = service("phone", "com.android.internal.telephony.ITelephony")
            val on = active == null || call(phone, "isDataEnabledForReason", now, USER_CHOICE) as Boolean
            call(cards, "setDefaultDataSubId", next.subscriptionId)
            // Every card has its own data switch. The choice of the user moves along with the card.
            call(phone, "setDataEnabledForReason", next.subscriptionId, USER_CHOICE, on, CALLER)
            if (active != null) call(phone, "setDataEnabledForReason", now, USER_CHOICE, false, CALLER)
            active = next
        }
        println("${list.size} ${active?.displayName ?: ""}")
    }

    private fun service(name: String, type: String): Any {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, name)
        return Class.forName("$type\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }

    private fun call(service: Any, name: String, vararg values: Any?): Any? {
        val method = service.javaClass.methods.first { it.name == name && it.parameterCount == values.size }
        return try {
            method.invoke(service, *values)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }
}
