package org.tabletopbanker.server

import java.net.Inet4Address
import java.net.NetworkInterface

/** Finds the address other phones on the wifi can use to reach this one. */
object LocalAddress {
    data class Candidate(val network: String, val address: String)

    fun find(): String? {
        val candidates = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { network ->
                network.inetAddresses.toList().filterIsInstance<Inet4Address>()
                    .filter { it.isSiteLocalAddress }
                    .map { Candidate(network.name, it.hostAddress.orEmpty()) }
            }
        return best(candidates)
    }

    /** Prefers wifi and hotspot networks. Mobile data and VPN addresses cannot be reached. */
    fun best(candidates: List<Candidate>): String? = candidates
        .filter { candidate -> UNREACHABLE.none { candidate.network.startsWith(it) } }
        .minByOrNull { candidate ->
            WIFI.indexOfFirst { candidate.network.startsWith(it) }.let { if (it < 0) WIFI.size else it }
        }
        ?.address

    /**
     * Turns an address someone typed, such as 192.168.1.20 or 192.168.1.20:8080, into a link to that game.
     * Returns null unless it is on a home network, so the app never opens a site from the internet.
     */
    fun gameUrl(typed: String): String? {
        val match = ADDRESS.matchEntire(typed.trim().removePrefix("http://").trimEnd('/')) ?: return null
        val (a, b, c, d) = match.destructured.toList().take(4).map { it.toInt() }
        val port = match.groupValues[5].ifEmpty { GameHost.PORT.toString() }.toInt()
        val home = a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168)
        if (!home || maxOf(b, c, d) > 255 || port !in 1..65535) return null
        return "http://$a.$b.$c.$d:$port/"
    }

    private val ADDRESS = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?::(\d{1,5}))?""")
    private val WIFI = listOf("wlan", "swlan", "ap", "wl", "eth", "en")
    private val UNREACHABLE =
        listOf("rmnet", "ccmni", "pdp", "tun", "ppp", "wg", "tailscale", "docker", "br-", "veth", "virbr")
}
