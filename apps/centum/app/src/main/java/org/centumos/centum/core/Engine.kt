package org.centumos.centum.core

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.annotation.WorkerThread
import org.json.JSONArray
import org.json.JSONObject

/** [value] is what works now. [changed] means this app replaced the original value. */
class ItemState(val value: String, val available: Boolean, val changed: Boolean)

/** Everything the catalog needs to know about the system, read in one go. */
class Snapshot(private val values: Map<Source, String>, val lineage: Boolean, val root: Boolean, val addOn: Boolean) {
    fun raw(store: Store): List<String?> = store.sources.map { values[it] }

    /** Values that only this app reads work without root. */
    fun available(store: Store): Boolean = (root || store is AppValue && store.needs.isEmpty()) && when (store) {
        is LineageSetting -> lineage
        is LauncherSetting -> values[store.sources.first()] != null
        is AndroidSetting -> addOn || !store.addOn
        is Nodes -> store.paths.any { Source.Node(it) in values }
        is AppValue -> store.needs.isEmpty() || store.needs.any { Source.Node(it) in values }
        else -> true
    }
}

@WorkerThread
class Engine(private val context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("centum", Context.MODE_PRIVATE)

    fun snapshot(): Snapshot {
        val values = HashMap<Source, String>()
        val nodes = Catalog.items.flatMap { it.store.sources }.filterIsInstance<Source.Node>().distinct()
        val output = RootShell.run(
            Table.entries.flatMap { listOf("echo $MARK${it.cli}", "settings list ${it.cli}") } +
                nodes.map { "[ ! -r ${it.path} ] || { echo $MARK${it.path}; cat ${it.path} || true; }" }
        )
        for (block in "\n${output.text}".split("\n$MARK").drop(1)) {
            val name = block.substringBefore('\n')
            val body = block.substringAfter('\n', "")
            val table = Table.entries.find { it.cli == name }
            if (table == null) values[Source.Node(name)] = body.trim()
            else body.lineSequence().filter { '=' in it }.forEach {
                values[Source.Android(table, it.substringBefore('='))] = it.substringAfter('=')
            }
        }
        val lineage = Table.entries.map { readLineage(it, values) }.all { it }
        readLauncher(values)
        prefs.all.forEach { (key, value) ->
            if (key.startsWith(VALUE)) values[Source.Own(key.removePrefix(VALUE))] = value.toString()
        }
        val addOn = runCatching { context.packageManager.getPackageInfo("org.centumos.bar", 0) }.isSuccess
        return Snapshot(values, lineage, output.ok, addOn)
    }

    fun state(item: Item, snapshot: Snapshot) = ItemState(
        value = item.store.value(snapshot.raw(item.store)) ?: item.default,
        available = snapshot.available(item.store),
        changed = prefs.contains(ORIGINAL + item.id),
    )

    /** Applies the value and reads it back. Returns null on success, or the reason of the failure. */
    fun apply(item: Item, value: String): String? {
        if (!item.accepts(value)) return "Rejected value: $value"
        val before = snapshot()
        val raw = before.raw(item.store)
        val first = !prefs.contains(ORIGINAL + item.id)
        if (first) {
            val original = JSONArray(item.store.original(raw).map { it ?: JSONObject.NULL })
            prefs.edit().putString(ORIGINAL + item.id, original.toString()).commit()
        }
        val output = RootShell.run(item.store.write(value, raw))
        // A failed first change may have done half of its work.
        if (!output.ok && first) reset(item)
        if (!output.ok) return output.text.trim().ifEmpty { "No root" }
        prefs.edit().putString(VALUE + item.id, value).commit()
        // Some changes, such as the navigation mode, reach the setting a moment later.
        repeat(8) {
            if (same(state(item, snapshot()).value, value)) return null
            Thread.sleep(250)
        }
        return "The system kept ${state(item, snapshot()).value}"
    }

    /** Puts back what was there before this app changed the setting. */
    fun reset(item: Item): String? {
        val saved = prefs.getString(ORIGINAL + item.id, null) ?: return null
        val array = JSONArray(saved)
        val original = List(array.length()) { if (array.isNull(it)) null else array.getString(it) }
        val output = RootShell.run(item.store.restore(original, snapshot().raw(item.store)))
        if (!output.ok) return output.text.trim().ifEmpty { "No root" }
        prefs.edit().remove(ORIGINAL + item.id).remove(VALUE + item.id).commit()
        return null
    }

    /** Values set in this app, for a backup file. */
    fun export(): String {
        val values = JSONObject()
        Catalog.items.forEach { item -> prefs.getString(VALUE + item.id, null)?.let { values.put(item.id, it) } }
        return JSONObject().put("centum", 1).put("values", values).toString(2)
    }

    /** Applies a backup file. Unknown settings and rejected values are skipped. Returns how many were applied. */
    fun import(text: String): Int {
        val values = JSONObject(text).getJSONObject("values")
        val snapshot = snapshot()
        return Catalog.items.count { item ->
            values.has(item.id) && snapshot.available(item.store) && apply(item, values.getString(item.id)) == null
        }
    }

    fun own(id: String): String? = prefs.getString(VALUE + id, null)

    fun listen(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)

    fun forget(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    /** Kernel files lose their values on reboot. */
    fun reapplyNodes() = Catalog.items.forEach { item ->
        val store = item.store
        if (store is Nodes) own(item.id)?.let { RootShell.run(store.write(it, emptyList())) }
    }

    private fun readLineage(table: Table, into: MutableMap<Source, String>): Boolean = runCatching {
        val uri = Uri.parse("content://lineagesettings/${table.cli}")
        context.contentResolver.query(uri, arrayOf("name", "value"), null, null, null)!!.use {
            while (it.moveToNext()) it.getString(1)?.let { value -> into[Source.Lineage(table, it.getString(0))] = value }
        }
    }.isSuccess

    private fun readLauncher(into: MutableMap<Source, String>) {
        fun rows(path: String, read: (android.database.Cursor) -> Unit) = runCatching {
            val uri = Uri.parse("content://${LauncherSetting.LAUNCHER}/$path")
            context.contentResolver.query(uri, null, null, null, null)?.use { while (it.moveToNext()) read(it) }
        }
        rows("icon_themed") {
            into[Source.Launcher("icon_themed")] = (it.getInt(it.getColumnIndexOrThrow("boolean_value")) == 1).toString()
        }
        // Other launchers name their grids in another way. The setting is only for the one of CentumOS.
        val grids = HashMap<String, Boolean>()
        rows("list_options") {
            grids[it.getString(it.getColumnIndexOrThrow("name"))] = it.getString(it.getColumnIndexOrThrow("is_default")) == "true"
        }
        val now = grids.entries.find { it.value }?.key
        if (now != null && Catalog.item("grid").default in grids) into[Source.Launcher("default_grid")] = now
    }

    private fun same(a: String, b: String) =
        a == b || (a.toFloatOrNull() != null && a.toFloatOrNull() == b.toFloatOrNull())

    private companion object {
        const val ORIGINAL = "original."
        const val VALUE = "value."
        const val MARK = "centum-block:"
    }
}
