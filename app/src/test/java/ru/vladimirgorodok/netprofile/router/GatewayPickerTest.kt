package ru.vladimirgorodok.netprofile.router

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GatewayPickerTest {

    @Test
    fun `wifi is preferred over ethernet`() {
        val picked = GatewayPicker.pick(
            listOf(
                GatewayPicker.NetworkView(Transport.ETHERNET, "192.168.1.1", "192.168.1.2"),
                GatewayPicker.NetworkView(Transport.WIFI, "192.168.0.1", "192.168.0.2"),
            ),
        )

        assertEquals("192.168.0.1", picked?.gateway)
        assertEquals(Transport.WIFI, picked?.transport)
        assertEquals("192.168.0.2", picked?.localIp)
    }

    @Test
    fun `invalid gateway is skipped`() {
        val picked = GatewayPicker.pick(
            listOf(
                GatewayPicker.NetworkView(Transport.WIFI, "0.0.0.0", "192.168.0.2"),
                GatewayPicker.NetworkView(Transport.ETHERNET, "10.0.0.1", "10.0.0.2"),
            ),
        )

        assertEquals("10.0.0.1", picked?.gateway)
        assertEquals(Transport.ETHERNET, picked?.transport)
    }

    @Test
    fun `no lan network gives null`() {
        assertNull(GatewayPicker.pick(emptyList()))
    }
}
