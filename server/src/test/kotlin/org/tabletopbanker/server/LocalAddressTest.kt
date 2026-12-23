package org.tabletopbanker.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LocalAddressTest {
    @Test
    fun wifiIsPreferredAndMobileDataAndVpnAreNeverUsed() {
        val vpn = LocalAddress.Candidate("tun0", "10.8.0.2")
        val mobile = LocalAddress.Candidate("rmnet_data0", "10.20.30.40")
        val usb = LocalAddress.Candidate("usb0", "10.0.1.9")
        val wifi = LocalAddress.Candidate("wlan0", "10.0.0.5")
        assertNull(LocalAddress.best(listOf(vpn, mobile)))
        assertEquals("10.0.0.5", LocalAddress.best(listOf(vpn, mobile, usb, wifi)))
    }

    @Test
    fun aTypedAddressMustBeOnAHomeNetwork() {
        assertEquals("http://192.168.0.7:8080/", LocalAddress.gameUrl(" 192.168.0.7 "))
        assertEquals("http://10.0.0.7:41000/", LocalAddress.gameUrl("http://10.0.0.7:41000/"))
        for (wrong in listOf("", "example.com", "8.8.8.8", "172.32.0.1", "10.0.0.999", "10.0.0.7:99999", "10.0.0.7@example.com")) {
            assertNull(LocalAddress.gameUrl(wrong), wrong)
        }
    }
}
