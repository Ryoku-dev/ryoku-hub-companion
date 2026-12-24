package dev.ryoku.hub.link

import dev.ryoku.hub.tr
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

internal fun networkKind(host: String): String? {
    val octets = host.split('.')
    if (octets.size != 4) return null
    val ip = octets.map {
        val value = it.toIntOrNull() ?: return null
        if (value !in 0..255 || it != value.toString()) return null
        value
    }
    return when {
        host == "127.0.0.1" -> "loopback"
        ip[0] == 10 || ip[0] == 172 && ip[1] in 16..31 || ip[0] == 192 && ip[1] == 168 -> "lan"
        ip[0] == 100 && ip[1] in 64..127 -> "tailscale"
        else -> null
    }
}

internal fun verifiedRoutes(active: String, advertised: List<String>): List<String> {
    require(networkKind(active) != null)
    return (listOf(active) + advertised.filter { networkKind(it) in listOf("lan","tailscale") })
        .distinct().take(6)
}

internal suspend fun <T> readSavedRoutes(hosts: List<String>, read: suspend (String) -> T): Pair<String, T> {
    var last: IOException? = null
    val context = currentCoroutineContext()
    for (host in hosts) {
        context.ensureActive()
        try {
            val result = read(host)
            context.ensureActive()
            return host to result
        } catch (error: IOException) {
            context.ensureActive()
            // The desktop answered and refused. Another address would say the same.
            if (error is LinkException) throw error
            // A failed certificate check means another device now holds this address.
            // Every address is checked against the same pin, so trying the next is safe.
            last = error
        }
    }
    throw last ?: LinkException(tr("No matching address. Scan a new code in Super + K → Phone."))
}
