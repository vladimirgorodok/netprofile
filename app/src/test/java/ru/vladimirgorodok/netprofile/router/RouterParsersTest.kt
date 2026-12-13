package ru.vladimirgorodok.netprofile.router

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterParsersTest {

    private val dhcpHtml = """
        <html><body><table>
        <tr><th>Интерфейс</th><th>IP-адрес</th><th>MAC-адрес</th><th>Время аренды (сек)</th></tr>
        <tr><td>LAN1</td><td>192.168.0.10</td><td>30:65:EC:71:92:C2</td><td>86265</td></tr>
        <tr><td>wlan0</td><td>192.168.0.11</td><td>AA:BB:CC:DD:EE:01</td><td>3600</td></tr>
        <tr><td>LAN2</td><td>192.168.0.300</td><td>AA:BB:CC:DD:EE:02</td><td>10</td></tr>
        </table></body></html>
    """.trimIndent()

    private val arpHtml = """
        <html><body><table>
        <tr><th>IP-адрес</th><th>MAC-адрес</th></tr>
        <tr><td>192.168.0.10</td><td>30:65:EC:71:92:C2</td></tr>
        <tr><td>192.168.0.20</td><td>AA:BB:CC:DD:EE:20</td></tr>
        <tr><td>192.168.0.21</td><td>00:00:00:00:00:00</td></tr>
        </table></body></html>
    """.trimIndent()

    @Test
    fun `dhcp table gives clients and drops invalid rows`() {
        val clients = RouterParsers.parseDhcpClients(dhcpHtml)

        assertEquals(2, clients.size)
        assertEquals("192.168.0.10", clients[0].ip)
        assertEquals("30:65:ec:71:92:c2", clients[0].mac)
        assertEquals("LAN1", clients[0].interfaceName)
        assertEquals(86_265L, clients[0].leaseSeconds)
        assertEquals(ClientSource.DHCP, clients[0].source)
        assertEquals("wlan0", clients[1].interfaceName)
    }

    @Test
    fun `arp table is fallback and drops invalid macs`() {
        val clients = RouterParsers.parseArpClients(arpHtml)

        assertEquals(2, clients.size)
        assertEquals(ClientSource.ARP, clients[0].source)
        assertNull(clients[0].leaseSeconds)
    }

    @Test
    fun `dhcp wins over arp for the same ip`() {
        val dhcp = RouterParsers.parseDhcpClients(dhcpHtml)
        val arp = RouterParsers.parseArpClients(arpHtml)
        val merged = RouterParsers.mergeClients(dhcp, arp)

        assertEquals(3, merged.size)
        assertEquals(ClientSource.DHCP, merged.first { it.ip == "192.168.0.10" }.source)
        assertEquals(ClientSource.ARP, merged.first { it.ip == "192.168.0.20" }.source)
    }

    @Test
    fun `clients are sorted by numeric ip`() {
        val clients = RouterParsers.sortClients(
            listOf(
                client("192.168.0.100"),
                client("192.168.0.9"),
                client("192.168.0.20"),
            ),
        )
        assertEquals(
            listOf("192.168.0.9", "192.168.0.20", "192.168.0.100"),
            clients.map { it.ip },
        )
    }

    @Test
    fun `pon counters are parsed from russian page`() {
        val html = """
            <html><body><table>
            <tr><th>Отправлено байт:</th><td>123456789</td></tr>
            <tr><th>Получено байт:</th><td>987654321</td></tr>
            <tr><th>Отправлено пакетов:</th><td>1000</td></tr>
            <tr><th>Получено пакетов:</th><td>2000</td></tr>
            <tr><th>Отправлено пакетов Unicast:</th><td>900</td></tr>
            </table></body></html>
        """.trimIndent()

        val stats = RouterParsers.parsePonStats(html)

        assertEquals(123_456_789L, stats?.bytesSent)
        assertEquals(987_654_321L, stats?.bytesReceived)
        assertEquals(1_000L, stats?.packetsSent)
        assertEquals(2_000L, stats?.packetsReceived)
    }

    @Test
    fun `pon page without counters returns null`() {
        assertNull(RouterParsers.parsePonStats("<html><body>Нет данных</body></html>"))
    }

    @Test
    fun `router info and uptime are parsed`() {
        val html = """
            <html><body><table>
            <tr><th>Модель</th><td>TS-4022</td></tr>
            <tr><td><b>Версия ПО</b></td><td>V4.0.0-240112</td></tr>
            <tr><th>Время работы</th><td>12 дней</td></tr>
            </table></body></html>
        """.trimIndent()

        val info = RouterParsers.parseRouterInfo(html)

        assertEquals("TS-4022", info.model)
        assertEquals("V4.0.0-240112", info.softwareVersion)
        assertEquals("12 дней", info.uptime)
    }

    @Test
    fun `login page is detected`() {
        val login = """
            <html><body><form action="/boaform/admin/formLogin">
            <input type="text" name="username"><input type="password" name="password">
            </form></body></html>
        """.trimIndent()

        assertTrue(RouterParsers.isLoginPage(login))
        assertFalse(RouterParsers.isLoginPage(dhcpHtml))
    }

    @Test
    fun `rate is computed between two samples`() {
        val previous = PonSample(1_000, 2_000, 0)
        val next = PonSample(3_000, 6_000, 2_000)

        val rate = RouterParsers.rate(previous, next)

        assertEquals(1_000.0, rate.sentBps!!, 0.01)
        assertEquals(2_000.0, rate.receivedBps!!, 0.01)
    }

    @Test
    fun `counter reset gives no negative rate`() {
        val rate = RouterParsers.rate(PonSample(5_000, 5_000, 0), PonSample(1_000, 9_000, 1_000))

        assertNull(rate.sentBps)
        assertEquals(4_000.0, rate.receivedBps!!, 0.01)
        assertNull(RouterParsers.rate(null, PonSample(1, 1, 1)).sentBps)
    }

    @Test
    fun `formatting is russian and compact`() {
        assertEquals("0 Б", RouterParsers.formatBytes(0))
        assertEquals("1,0 КБ", RouterParsers.formatBytes(1024))
        assertEquals("1,5 МБ", RouterParsers.formatBytes(1024L * 1024 + 512 * 1024))
        assertEquals("—", RouterParsers.formatBytes(null))
        assertEquals("1,0 Мбит/с", RouterParsers.formatRate(125_000.0))
        assertEquals("—", RouterParsers.formatRate(null))
        assertEquals("2 д 3 ч", RouterParsers.formatLease(2 * 86_400L + 3 * 3_600L))
        assertEquals("—", RouterParsers.formatLease(null))
        assertEquals("Wi-Fi", RouterParsers.interfaceLabel("wlan0"))
        assertEquals("LAN", RouterParsers.interfaceLabel("LAN1"))
    }

    private fun client(ip: String) = RouterClient(
        interfaceName = "LAN1",
        ip = ip,
        mac = "aa:bb:cc:dd:ee:01",
        leaseSeconds = 60,
        source = ClientSource.DHCP,
    )
}
