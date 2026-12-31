package org.centumos.centum.core

import java.io.InputStream
import java.io.OutputStream

class RootOutput(val ok: Boolean, val text: String)

/** Two ends of a root shell: what it reads and what it prints. */
class RootChannel(val input: OutputStream, val output: InputStream, val close: () -> Unit)

object RootShell {
    private const val EXIT = "centum-exit="

    /** Runs the commands in order and stops at the first one that fails. */
    fun run(commands: List<String>): RootOutput {
        if (commands.isEmpty()) return RootOutput(true, "")
        val script = "( set -e\n" + commands.joinToString("\n") + "\n) 2>&1\necho \"\n$EXIT\$?\"\nexit\n"
        val channel = runCatching { openRootChannel() }
            .getOrElse { return RootOutput(false, it.message.orEmpty()) }
        return try {
            channel.input.write(script.toByteArray())
            channel.input.flush()
            val text = channel.output.bufferedReader().readText()
            val end = text.lastIndexOf("\n$EXIT")
            if (end < 0) RootOutput(false, text.trim())
            else RootOutput(text.substring(end + 1 + EXIT.length).trim() == "0", text.substring(0, end))
        } catch (e: java.io.IOException) {
            RootOutput(false, e.message.orEmpty())
        } finally {
            channel.close()
        }
    }

    /** Commands that start [tool], a class of this app, outside the app with the rights of the shell. */
    fun tool(tool: String, arguments: String) = listOf(
        "export CLASSPATH=\$(pm path org.centumos.centum | head -n 1 | cut -d: -f2)",
        "app_process /system/bin org.centumos.centum.core.$tool $arguments",
    )

    fun openSu(): RootChannel {
        val process = ProcessBuilder("su").redirectErrorStream(true).start()
        return RootChannel(process.outputStream, process.inputStream) { process.destroy() }
    }
}
