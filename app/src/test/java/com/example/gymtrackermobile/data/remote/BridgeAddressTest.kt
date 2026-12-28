package com.example.gymtrackermobile.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BridgeAddressTest {

    @Test
    fun localAddressesAreCompleted() {
        assertEquals("http://192.168.1.5:8000/", parseBridgeAddress(" 192.168.1.5 ").toString())
        assertEquals("http://10.0.2.2:8001/", parseBridgeAddress("10.0.2.2:8001").toString())
        assertEquals("http://192.168.1.5:8000/", parseBridgeAddress("http://192.168.1.5:8000/registos").toString())
    }

    @Test
    fun outsideTheLocalNetworkOnlyHttpsIsAccepted() {
        assertNull(parseBridgeAddress("http://exemplo.pt"))
        assertNull(parseBridgeAddress("8.8.8.8"))
        assertNull(parseBridgeAddress("10.0.2.2.exemplo.pt"))
        assertEquals("https://exemplo.pt/", parseBridgeAddress("https://exemplo.pt").toString())
    }

    @Test
    fun invalidTextIsRejected() {
        assertNull(parseBridgeAddress(""))
        assertNull(parseBridgeAddress("a minha ponte"))
    }
}
