package com.kpcc.signage.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.kpcc.signage.core.Discovery
import com.kpcc.signage.core.Subnet
import java.net.Inet4Address
import java.net.NetworkInterface

/** How the phone reaches a server. */
enum class Link(val label: String) {
    Wifi("Wi-Fi"), Ethernet("Ethernet"), UsbTether("USB tethering"), UsbAdb("USB cable"), Other("Network");
}

data class LinkNet(val subnet: Subnet, val link: Link)

/** The IPv4 networks the phone is on (what router apps scan), including a USB-tethering link to a PC. */
object LocalNetwork {
    /** Over a USB cable with `adb reverse tcp:8080 tcp:8080` (scripts/usb-connect.sh) the PC is reachable here. */
    const val USB_HOST = "127.0.0.1"

    private val TETHER = Regex("^(rndis|usb|ncm|eem)\\d*", RegexOption.IGNORE_CASE)

    fun links(context: Context): List<LinkNet> {
        val out = LinkedHashMap<String, LinkNet>()
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm != null) {
            @Suppress("DEPRECATION")
            val nets = (listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()).distinct()
            for (n in nets) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                val link = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Link.Wifi
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Link.Ethernet
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_USB) -> Link.UsbTether
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> continue
                    else -> Link.Other  // emulator / some phones report the LAN without a transport
                }
                val lp = cm.getLinkProperties(n) ?: continue
                val ifLink = if (TETHER.containsMatchIn(lp.interfaceName.orEmpty())) Link.UsbTether else link
                for (la in lp.linkAddresses) {
                    val a = la.address
                    if (a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) {
                        val ip = a.hostAddress ?: continue
                        out[ip] = LinkNet(Subnet(ip, la.prefixLength), ifLink)
                    }
                }
            }
        }
        // USB tethering: the phone *provides* the network on rndis0/usb0/ncm0, which ConnectivityManager
        // does not list as one of the phone's own networks, so read the interfaces directly.
        runCatching {
            for (ni in NetworkInterface.getNetworkInterfaces().toList()) {
                if (!ni.isUp || !TETHER.containsMatchIn(ni.name)) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address
                    if (a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) {
                        val ip = a.hostAddress ?: continue
                        out[ip] = LinkNet(Subnet(ip, ia.networkPrefixLength.toInt()), Link.UsbTether)
                    }
                }
            }
        }
        return out.values.toList()
    }

    fun subnets(context: Context): List<Subnet> = links(context).map { it.subnet }

    /** Which link a server at [host] is reached over, given the phone's current networks. */
    fun linkFor(host: String, links: List<LinkNet>): Link {
        if (host == USB_HOST || host == "localhost") return Link.UsbAdb
        // IPv4 literals only: a host name would need a DNS lookup here
        if (!Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(host)) return Link.Other
        val ip = runCatching { Discovery.ipToInt(host) }.getOrNull() ?: return Link.Other
        for (l in links) {
            val p = l.subnet.prefix.coerceIn(0, 32)
            val mask = if (p == 0) 0 else (-1 shl (32 - p))
            if ((Discovery.ipToInt(l.subnet.address) and mask) == (ip and mask)) return l.link
        }
        return Link.Other
    }
}
