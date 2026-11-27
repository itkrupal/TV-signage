package com.kpcc.signage.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.kpcc.signage.core.Subnet
import java.net.Inet4Address

/** The IPv4 subnets of the phone's Wi-Fi / Ethernet connections (what router apps scan). */
object LocalNetwork {
    fun subnets(context: Context): List<Subnet> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        @Suppress("DEPRECATION")
        val nets = (listOfNotNull(cm.activeNetwork) + cm.allNetworks.toList()).distinct()
        val out = LinkedHashSet<Subnet>()
        for (n in nets) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            val lan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_USB) ||
                // emulator / some phones report the local network without a Wi-Fi transport
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            if (!lan) continue
            val lp = cm.getLinkProperties(n) ?: continue
            for (la in lp.linkAddresses) {
                val a = la.address
                if (a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) out += Subnet(a.hostAddress ?: continue, la.prefixLength)
            }
        }
        return out.toList()
    }

    fun onWifiOrLan(context: Context): Boolean = subnets(context).isNotEmpty()
}
