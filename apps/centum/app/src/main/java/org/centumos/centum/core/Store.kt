package org.centumos.centum.core

import org.json.JSONObject

enum class Table(val cli: String) { SYSTEM("system"), SECURE("secure"), GLOBAL("global") }

/** One readable place in the system. */
sealed interface Source {
    data class Android(val table: Table, val key: String) : Source
    data class Lineage(val table: Table, val key: String) : Source
    data class Node(val path: String) : Source

    /** A table of the launcher, as its settings provider names it. */
    data class Launcher(val path: String) : Source

    /** The value this app applied last, for places that cannot be read back. */
    data class Own(val id: String) : Source
}

/** Quotes a value for the shell. */
fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

private fun put(table: Table, key: String, value: String?) =
    if (value == null) "settings delete ${table.cli} $key" else "settings put ${table.cli} $key ${quote(value)}"

/**
 * A place in the system that holds a value.
 *
 * `raw` has one entry per source, null when that source is unset. Commands run as root, so callers must
 * check values with [Item.accepts] first.
 */
sealed interface Store {
    val sources: List<Source>

    /** The value as the user sees it, or null when the system uses its own default. */
    fun value(raw: List<String?>): String? = raw.first()

    fun write(value: String, raw: List<String?>): List<String>

    /** What has to be remembered before the first change so that [restore] can put it back. */
    fun original(raw: List<String?>): List<String?> = raw

    fun restore(original: List<String?>, raw: List<String?>): List<String>
}

/**
 * Android settings that change together. [also] holds companions that get a fixed value.
 * [addOn] marks settings that only the Centum add-on for SystemUI reads.
 */
data class AndroidSetting(
    val table: Table,
    val keys: List<String>,
    val also: Map<String, String> = emptyMap(),
    val addOn: Boolean = false,
) : Store {
    constructor(table: Table, key: String) : this(table, listOf(key))

    override val sources = (keys + also.keys).map { Source.Android(table, it) }

    override fun write(value: String, raw: List<String?>) =
        also.map { (key, fixed) -> put(table, key, fixed) } + keys.map { put(table, it, value) }

    override fun restore(original: List<String?>, raw: List<String?>) =
        (keys + also.keys).mapIndexed { i, key -> put(table, key, original[i]) }
}

/** A key of the LineageOS settings provider. */
data class LineageSetting(val table: Table, val key: String) : Store {
    private val uri = "content://lineagesettings/${table.cli}"
    override val sources = listOf(Source.Lineage(table, key))

    override fun write(value: String, raw: List<String?>) =
        listOf("content insert --uri $uri --bind name:s:$key --bind value:s:${quote(value)}")

    override fun restore(original: List<String?>, raw: List<String?>) =
        original.first()?.let { write(it, raw) } ?: listOf("content delete --uri $uri --where \"name='$key'\"")
}

/** Membership in a separated list, such as the hidden status bar icons. "1" means the member is in the list. */
data class ListMember(
    val table: Table,
    val key: String,
    val member: String,
    val separator: String,
    val also: Map<String, String> = emptyMap(),
    /** The members Android assumes while the list is unset. */
    val unset: List<String> = emptyList(),
) : Store {
    override val sources = listOf(Source.Android(table, key))

    override fun value(raw: List<String?>) = if (member in members(raw)) "1" else "0"

    override fun write(value: String, raw: List<String?>): List<String> {
        val others = members(raw) - member
        if (value != "1") return listOf(put(table, key, others.joinToString(separator).ifEmpty { null }))
        return listOf(put(table, key, (others + member).joinToString(separator))) + also.map { (k, v) -> put(table, k, v) }
    }

    override fun original(raw: List<String?>): List<String?> = listOf(value(raw))

    override fun restore(original: List<String?>, raw: List<String?>) = write(original.first() ?: "0", raw)

    private fun members(raw: List<String?>) = raw.first()?.split(separator)?.filter { it.isNotEmpty() } ?: unset
}

/** Fields of the JSON object in which Android keeps the theme colour and style. */
data class ThemeField(val fields: List<String>, val also: Map<String, String> = emptyMap()) : Store {
    override val sources = listOf(Source.Android(Table.SECURE, KEY))

    override fun value(raw: List<String?>): String? =
        parse(raw).optString(fields.first()).takeIf { it.isNotEmpty() }

    override fun write(value: String, raw: List<String?>) = save(parse(raw).also { json ->
        fields.forEach { json.put(it, value) }
        also.forEach { (key, fixed) -> json.put(key, fixed) }
    })

    override fun original(raw: List<String?>): List<String?> {
        val json = parse(raw)
        return (fields + also.keys).map { key -> json.optString(key).takeIf { it.isNotEmpty() } }
    }

    override fun restore(original: List<String?>, raw: List<String?>) = save(parse(raw).also { json ->
        (fields + also.keys).forEachIndexed { i, key ->
            val value = original[i]
            if (value == null) json.remove(key) else json.put(key, value)
        }
    })

    private fun save(json: JSONObject) = listOf(put(Table.SECURE, KEY, json.toString()))

    private fun parse(raw: List<String?>) =
        runCatching { JSONObject(raw.first().orEmpty()) }.getOrElse { JSONObject() }

    private companion object {
        const val KEY = "theme_customization_overlay_packages"
    }
}

/** A setting that Android only changes through a command, with its own words for the stored numbers. */
data class CommandSetting(val key: String, val words: Map<String, String>, val fallback: String, val command: String) : Store {
    override val sources = listOf(Source.Android(Table.SECURE, key))
    override fun value(raw: List<String?>) = words[raw.first()]
    override fun write(value: String, raw: List<String?>) = listOf(command.replace("%s", value))
    override fun restore(original: List<String?>, raw: List<String?>) = write(value(original) ?: fallback, raw)
}

/** A setting of the home screen. The launcher takes it through its provider. */
data class LauncherSetting(val path: String, val column: String, val type: String) : Store {
    override val sources = listOf(Source.Launcher(path))
    override fun write(value: String, raw: List<String?>) =
        listOf("content update --uri content://$LAUNCHER/$path --bind $column:$type:${quote(value)}")
    override fun restore(original: List<String?>, raw: List<String?>) = original.first()?.let { write(it, raw) }.orEmpty()

    companion object {
        const val LAUNCHER = "com.android.launcher3.grid_control"
    }
}

/** A look that a few commands produce. [commands] holds them for every value. It cannot be read back. */
data class Look(val id: String, val commands: Map<String, List<String>>, val normal: String) : Store {
    override val sources = listOf(Source.Own(id))
    override fun write(value: String, raw: List<String?>) = commands.getValue(value)
    override fun restore(original: List<String?>, raw: List<String?>) = commands.getValue(normal)
}

/** Private DNS: "off", "opportunistic" or the name of a server. */
data object PrivateDns : Store {
    private const val MODE = "private_dns_mode"
    private const val SERVER = "private_dns_specifier"
    override val sources = listOf(Source.Android(Table.GLOBAL, MODE), Source.Android(Table.GLOBAL, SERVER))

    override fun value(raw: List<String?>) = if (raw[0] == "hostname") raw[1] else raw[0]

    override fun write(value: String, raw: List<String?>) =
        if (value == "off" || value == "opportunistic") listOf(put(Table.GLOBAL, MODE, value))
        else listOf(put(Table.GLOBAL, SERVER, value), put(Table.GLOBAL, MODE, "hostname"))

    override fun restore(original: List<String?>, raw: List<String?>) =
        listOf(put(Table.GLOBAL, SERVER, original[1]), put(Table.GLOBAL, MODE, original[0]))
}

enum class ResourceUnit(val kind: String, private val type: String) {
    DP("dimen", "0x05"), SP("dimen", "0x05"), INTEGER("integer", "0x10");

    /** The type and the value in the form Android stores compiled resources. */
    fun encode(value: Int): String {
        val data = when (this) {
            DP -> (value shl 8) or 1
            SP -> (value shl 8) or 2
            INTEGER -> value
        }
        return "$type 0x${data.toString(16)}"
    }
}

/** Resources of a system app, replaced at run time by overlays that Android removes cleanly. */
data class Overlay(val id: String, val target: String, val unit: ResourceUnit, val resources: List<String>) : Store {
    override val sources = listOf(Source.Own(id))

    override fun write(value: String, raw: List<String?>): List<String> {
        val entries = resources.joinToString(" ") { "$target:${unit.kind}/$it ${unit.encode(value.toInt())}" }
        return RootShell.tool("OverlayTool", "$name $target $entries")
    }

    override fun restore(original: List<String?>, raw: List<String?>) =
        listOf("cmd overlay disable --user 0 $OWNER:$name")

    private val name get() = "centum_$id"

    private companion object {
        const val OWNER = "com.android.shell"
    }
}

/** Kernel files. They reset on every boot, so [BootReceiver][org.centumos.centum.BootReceiver] writes them again. */
data class Nodes(val id: String, val presets: Map<String, Map<String, String>>) : Store {
    val paths: List<String> = presets.values.flatMap { it.keys }.distinct()
    override val sources = listOf(Source.Own(id)) + paths.map { Source.Node(it) }

    override fun write(value: String, raw: List<String?>) =
        presets.getValue(value).map { (path, content) -> write(path, content) }

    override fun original(raw: List<String?>) = raw.drop(1)

    override fun restore(original: List<String?>, raw: List<String?>) =
        paths.mapIndexedNotNull { i, path -> original[i]?.let { write(path, it) } }

    private fun write(path: String, content: String) = "[ ! -w $path ] || echo ${quote(content)} > $path"
}

/** A value that only this app uses. It works when at least one of the files in [needs] exists. */
data class AppValue(val id: String, val needs: List<String> = emptyList()) : Store {
    override val sources = listOf(Source.Own(id)) + needs.map { Source.Node(it) }
    override fun write(value: String, raw: List<String?>) = emptyList<String>()
    override fun restore(original: List<String?>, raw: List<String?>) = emptyList<String>()
}
