package ru.vladimirgorodok.netprofile.router

object GatewayPicker {

    data class NetworkView(
        val transport: Transport,
        val gateway: String?,
        val localIp: String?,
    )

    /**
     * Шлюз локального роутера: Wi-Fi важнее Ethernet, мобильная сеть и VPN
     * в список не попадают. Значение gateway должно быть корректным IPv4.
     */
    fun pick(views: List<NetworkView>): RouterGateway? {
        for (transport in listOf(Transport.WIFI, Transport.ETHERNET)) {
            val view = views.firstOrNull {
                it.transport == transport &&
                    it.gateway != null &&
                    it.gateway != "0.0.0.0" &&
                    RouterParsers.isValidIpv4(it.gateway)
            } ?: continue
            val gateway = view.gateway ?: continue
            return RouterGateway(gateway, view.localIp, view.transport)
        }
        return null
    }
}
