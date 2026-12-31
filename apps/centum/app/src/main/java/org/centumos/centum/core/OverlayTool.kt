package org.centumos.centum.core

import android.annotation.SuppressLint
import android.content.om.FabricatedOverlay
import android.os.IBinder
import android.util.TypedValue

/**
 * Replaces sizes, colours and texts in system apps. Android 15 refuses sizes in "cmd overlay fabricate", although the overlay service
 * itself accepts them, so this talks to the service directly.
 *
 * It is not part of the app process. The root shell starts it with app_process:
 * `OverlayTool <overlay name> <target package> <resource> <type> <data> [<resource> <type> <data>...]`
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
object OverlayTool {
    private const val INTEGER = 0x10

    @JvmStatic
    fun main(args: Array<String>) {
        val overlay = FabricatedOverlay(args[0], args[1])
        val type = FabricatedOverlay::class.java
        type.getDeclaredMethod("setOwningPackage", String::class.java).apply { isAccessible = true }.invoke(overlay, "com.android.shell")
        args.drop(2).chunked(3).forEach { (resource, kind, data) ->
            if (Integer.decode(kind) == TypedValue.TYPE_STRING) {
                overlay.setResourceValue(resource, TypedValue.TYPE_STRING, data, null)
                return@forEach
            }
            // The public method only takes whole numbers, so the entry gets its real type afterwards.
            overlay.setResourceValue(resource, INTEGER, java.lang.Long.decode(data).toInt(), null)
            val inner = type.getDeclaredField("mOverlay").apply { isAccessible = true }.get(overlay)!!
            val entry = (inner.javaClass.getField("entries").get(inner) as List<*>).last()!!
            entry.javaClass.getField("dataType").setInt(entry, Integer.decode(kind))
        }
        val builder = Class.forName("android.content.om.OverlayManagerTransaction\$Builder").getConstructor().newInstance()
        builder.javaClass.getMethod("registerFabricatedOverlay", type).invoke(builder, overlay)
        builder.javaClass.getMethod("setEnabled", overlay.identifier.javaClass, Boolean::class.java, Int::class.java)
            .invoke(builder, overlay.identifier, true, 0)
        val transaction = builder.javaClass.getMethod("build").invoke(builder)!!
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "overlay")
        val service = Class.forName("android.content.om.IOverlayManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
        Class.forName("android.content.om.IOverlayManager").getMethod("commit", transaction.javaClass).invoke(service, transaction)
    }
}
