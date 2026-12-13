package ru.vladimirgorodok.netprofile.router

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RouterException(message: String) : Exception(message)

/**
 * Источники данных TS-4022:
 *  - dhcptbl.asp — активные DHCP-клиенты (интерфейс, IP, MAC, аренда);
 *  - arptable.asp — запасной список IP/MAC;
 *  - pon-stats.asp — общий трафик PON;
 *  - status.asp — модель, версия ПО, uptime.
 *
 * Отдельных счётчиков байт по клиентам в прошивке нет, поэтому на устройство
 * показывается только факт подключения, а трафик — общий по PON.
 */
class RouterRepository(private val gateway: RouterGateway) {

    private val http = RouterHttp(gateway.gateway)
    private var lastSample: PonSample? = null

    suspend fun load(): RouterSnapshot = withContext(Dispatchers.IO) {
        val status = http.get("/status.asp")
        val dhcp = http.get("/dhcptbl.asp")
        val arp = http.get("/arptable.asp")
        val pon = http.get("/pon-stats.asp")

        val errors = listOf(dhcp, pon).mapNotNull { it.error }
        if (dhcp.html == null && pon.html == null && errors.isNotEmpty()) {
            throw RouterException("Роутер не отвечает: ${errors.first()}")
        }

        val dhcpClients = dhcp.html?.let(RouterParsers::parseDhcpClients).orEmpty()
        val arpClients = arp.html?.let(RouterParsers::parseArpClients).orEmpty()
        val clients = RouterParsers.sortClients(
            RouterParsers.mergeClients(dhcpClients, arpClients),
        )
        val stats = pon.html?.let(RouterParsers::parsePonStats)
            ?: PonStats(null, null, null, null)

        if (stats.bytesSent != null && stats.bytesReceived != null) {
            lastSample = PonSample(stats.bytesSent, stats.bytesReceived, System.currentTimeMillis())
        }

        RouterSnapshot(
            gateway = gateway,
            clients = clients,
            pon = stats,
            info = status.html?.let(RouterParsers::parseRouterInfo)
                ?: RouterInfo(null, null, null),
            loginRequired = dhcp.loginRequired || arp.loginRequired || pon.loginRequired,
        )
    }

    /** Повторный замер только PON: из разницы двух замеров считается скорость. */
    suspend fun samplePon(): PonRate? = withContext(Dispatchers.IO) {
        val stats = http.get("/pon-stats.asp").html
            ?.let(RouterParsers::parsePonStats)
            ?: return@withContext null
        val sent = stats.bytesSent ?: return@withContext null
        val received = stats.bytesReceived ?: return@withContext null
        val sample = PonSample(sent, received, System.currentTimeMillis())
        val rate = RouterParsers.rate(lastSample, sample)
        lastSample = sample
        rate
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        http.clearCookies()
        lastSample = null
    }
}
