package org.centumos.centum.core

import java.net.InetSocketAddress
import java.net.Socket

/**
 * Debug builds also look for a root shell on a local port, because the test emulator does not give root to apps.
 * scripts/emulator-test.sh opens that port. Release builds do not contain this code.
 */
internal fun openRootChannel(): RootChannel = runCatching {
    val socket = Socket()
    socket.connect(InetSocketAddress("127.0.0.1", 8765), 500)
    RootChannel(socket.getOutputStream(), socket.getInputStream()) { socket.close() }
}.getOrElse { RootShell.openSu() }
