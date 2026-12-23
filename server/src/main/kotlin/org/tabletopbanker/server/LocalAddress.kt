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

    private val WIFI = listOf("wlan", "swlan", "ap", "wl", "eth", "en")
    private val UNREACHABLE =
        listOf("rmnet", "ccmni", "pdp", "tun", "ppp", "wg", "tailscale", "docker", "br-", "veth", "virbr")
}
