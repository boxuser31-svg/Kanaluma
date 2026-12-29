package tv.own.owntv.features.nasbackup

import android.content.Context
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.channelFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.core.sync.local.LocalSyncDiscovery

/** A device on the network that shares files; [name] is null when it only answered and did not announce itself. */
data class FoundNas(val address: String, val name: String?)

/** [new] added in arrival order; a name that comes later is put on the row already there, so no row moves under the focus. */
internal fun merged(found: List<FoundNas>, new: FoundNas): List<FoundNas> = when {
    found.none { it.address == new.address } -> found + new
    new.name == null -> found
    else -> found.map { if (it.address == new.address) new else it }
}

/** The other addresses of the /24 around [own]: a home network, and never more than 253 devices to ask. */
internal fun neighbours(own: String): List<String> {
    val prefix = own.substringBeforeLast('.')
    return (1..254).map { "$prefix.$it" }.filter { it != own }
}

/** The address to save for a shared folder typed by hand, with stray slashes at either end dropped. */
internal fun shareAddress(host: String, share: String): String? =
    share.trim().replace('\\', '/').trim('/').takeIf { it.isNotEmpty() }?.let { "smb://$host/$it" }

/**
 * Looks for file servers on the home network in two ways at once: those that announce SMB over Bonjour,
 * which have a name, and those that take a connection on the SMB port, for a NAS with Bonjour off or a
 * router that drops it. Nothing is sent to them and no sign-in is tried.
 */
class NasFinder(private val context: Context) {
    fun find(): Flow<List<FoundNas>> = channelFlow {
        withTimeoutOrNull(SEARCH_MS) {
            coroutineScope {
                launch { LocalSyncDiscovery(context, SMB_SERVICE).discover().collect { send(FoundNas(it.address, it.name.ifBlank { null })) } }
                launch(Dispatchers.IO) {
                    val turns = Semaphore(AT_ONCE)
                    ownAddresses().flatMap(::neighbours).distinct().forEach { address ->
                        launch { if (turns.withPermit { answers(address) }) send(FoundNas(address, null)) }
                    }
                }
            }
        }
    }.runningFold(emptyList(), ::merged)

    /** Home network addresses only. Read from the interfaces, as with a VPN on the active network is the VPN. */
    private fun ownAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .flatMap { it.inetAddresses.toList() }
            .filter { it is Inet4Address && it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
            .distinctBy { it.substringBeforeLast('.') }
            .take(MAX_NETWORKS)
    }.getOrDefault(emptyList())

    private suspend fun answers(address: String): Boolean = runInterruptible(Dispatchers.IO) {
        runCatching { Socket().use { it.connect(InetSocketAddress(address, SMB_PORT), CONNECT_MS) } }.isSuccess
    }

    private companion object {
        const val SMB_SERVICE = "_smb._tcp."
        const val SMB_PORT = 445
        const val AT_ONCE = 40
        const val CONNECT_MS = 700
        const val MAX_NETWORKS = 2
        const val SEARCH_MS = 10_000L
    }
}
