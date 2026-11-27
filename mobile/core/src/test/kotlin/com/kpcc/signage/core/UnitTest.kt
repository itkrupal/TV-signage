package com.kpcc.signage.core

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnitTest {
    @Test fun subnetHosts() {
        val d = Discovery()
        val h = d.hosts(Subnet("192.168.1.8", 24))
        assertEquals(254, h.size)
        assertEquals("192.168.1.7", h[1].takeIf { it == "192.168.1.7" } ?: h[2])  // nearest first
        assertTrue("192.168.1.1" in h && "192.168.1.254" in h && "192.168.1.0" !in h && "192.168.1.255" !in h)
        assertEquals(1022, d.hosts(Subnet("10.0.5.9", 22)).size)
        assertEquals(254, d.hosts(Subnet("10.20.30.40", 16)).size)  // big networks: own /24 only
        assertTrue(d.hosts(Subnet("10.20.30.40", 16)).all { it.startsWith("10.20.30.") })
        assertEquals(listOf("127.0.0.1", "127.0.0.2"), d.hosts(Subnet("127.0.0.1", 30)))
    }

    @Test fun normalizeAddress() {
        assertEquals("http://192.168.0.126:8080", KpccApi.normalize("192.168.0.126"))
        assertEquals("http://192.168.0.126:8099", KpccApi.normalize("192.168.0.126:8099"))
        assertEquals("http://signage.local:8080", KpccApi.normalize("http://signage.local/admin/"))
        assertEquals("http://host:80", KpccApi.normalize("http://host:80"))
        assertEquals("http://192.168.0.126:8080", KpccApi(KpccApi.normalize("192.168.0.126")).origin)
    }

    @Test fun originMatchesHostHeader() {
        assertEquals("http://h:8099", KpccApi("http://h:8099").origin)
        assertEquals("http://h", KpccApi("http://h:80").origin)
    }

    @Test fun scheduleMath() {
        val s = obj("id" to 1, "enabled" to true, "days" to "1111100", "start_time" to "20:00", "end_time" to "07:00",
            "start_date" to null, "end_date" to null, "priority" to 0, "screen_id" to null)
        // Friday 23:00 is inside; Saturday 02:00 belongs to Friday's slot; Saturday 23:00 is not
        assertTrue(ScheduleMath.matches(s, LocalDateTime.of(2026, 11, 27, 23, 0)))
        assertTrue(ScheduleMath.matches(s, LocalDateTime.of(2026, 11, 28, 2, 0)))
        assertTrue(!ScheduleMath.matches(s, LocalDateTime.of(2026, 11, 28, 23, 0)))
        val allDay = s.with("start_time", "00:00", ).with("end_time", "00:00").with("days", "0000011").with("id", 2).with("priority", 5)
        assertEquals(2, ScheduleMath.slotAt(listOf(s, allDay), 1, LocalDateTime.of(2026, 11, 28, 2, 0))?.i("id"))
        assertNull(ScheduleMath.slotAt(listOf(s), 1, LocalDateTime.of(2026, 11, 27, 12, 0)))
        val next = ScheduleMath.nextChange(listOf(s), 1, LocalDateTime.of(2026, 11, 27, 12, 0))!!
        assertEquals(LocalDateTime.of(2026, 11, 27, 20, 0), next.first)
        assertEquals("Mon–Fri", ScheduleMath.daysText("1111100"))
        assertEquals(2, ScheduleMath.blocks(listOf(s), 1).size)  // Tue: evening + spill from Mon night
    }

    @Test fun qrPayloadsMatchWeb() {
        assertEquals("https://krupal.com", QrPayload.of(obj("kind" to "link", "url" to "krupal.com")))
        assertEquals("WIFI:T:WPA;S:Guest\\;1;P:a\\:b;;", QrPayload.of(obj("kind" to "wifi", "ssid" to "Guest;1", "password" to "a:b")))
        assertEquals("WIFI:T:nopass;S:Open;H:true;;", QrPayload.of(obj("kind" to "wifi", "ssid" to "Open", "security" to "nopass", "hidden" to true)))
        assertEquals("https://wa.me/919099979977?text=Hello%20there!", QrPayload.of(obj("kind" to "whatsapp", "wa_phone" to "+91 90999 79977", "wa_message" to "Hello there!")))
        assertEquals("BEGIN:VCARD\nVERSION:3.0\nFN:A\\, B\nTEL;TYPE=WORK,VOICE:+1\nEND:VCARD",
            QrPayload.of(obj("kind" to "contact", "name" to "A, B", "phone" to "+1")))
    }

    @Test fun jsonHelpers() {
        val o = obj("a" to obj("b" to 2, "c" to listOf(1, 2)), "s" to "x")
        assertEquals(2, o.o("a").i("b"))
        assertEquals(3, o.merge("a", "b" to 3).o("a").i("b"))
        assertEquals(listOf(1, 2), o.o("a").a("c").map { it.int() })
        val m = DesignDefaults.mergeDesign(obj("layout" to "bar", "bar" to obj("speed" to 2)))
        assertEquals("NEWS", m.o("bar").s("label"))
        assertEquals(2.0, m.o("bar").d("speed"))
        assertEquals("bar", m.s("layout"))
        assertEquals("3.5 KB", Fmt.bytes(3584L))
        assertEquals("1m 05s", Fmt.dur(65.0))
    }
}
