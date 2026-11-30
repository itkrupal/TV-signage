package com.kpcc.signage.data

import com.kpcc.signage.core.Subnet
import org.junit.Assert.assertEquals
import org.junit.Test

class LinkTest {
    private val links = listOf(LinkNet(Subnet("192.168.1.23", 24), Link.Wifi), LinkNet(Subnet("192.168.42.129", 24), Link.UsbTether))

    @Test fun labelsTheLinkEachServerIsReachedOver() {
        assertEquals(Link.UsbAdb, LocalNetwork.linkFor("127.0.0.1", links))
        assertEquals(Link.Wifi, LocalNetwork.linkFor("192.168.1.8", links))
        assertEquals(Link.UsbTether, LocalNetwork.linkFor("192.168.42.37", links))
        assertEquals(Link.Other, LocalNetwork.linkFor("10.0.0.5", links))
        assertEquals(Link.Other, LocalNetwork.linkFor("signage.local", links))  // never a DNS lookup
    }
}
