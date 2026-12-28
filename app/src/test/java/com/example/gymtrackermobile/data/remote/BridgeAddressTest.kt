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
    fun missingPortIsAlwaysTheBridgeOne() {
        val expected = "http://192.168.1.5:8000/"
        listOf("192.168.1.5/", "http://192.168.1.5", " http://192.168.1.5/ ", "192.168.1.5/registos", "192.168.1.5:8000/")
            .forEach { assertEquals(it, expected, parseBridgeAddress(it).toString()) }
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
