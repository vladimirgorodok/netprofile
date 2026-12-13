package ru.vladimirgorodok.netprofile.router

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.Inet4Address

object RouterGatewayReader {

    fun read(context: Context): RouterGateway? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm != null) {
            val views = mutableListOf<GatewayPicker.NetworkView>()
            for (network in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(network) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                val transport = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
                    else -> continue
                }
                val lp = cm.getLinkProperties(network) ?: continue
                val gateway = lp.routes
                    .firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
                    ?.gateway
                    ?.hostAddress
                val localIp = lp.linkAddresses
                    .map { it.address }
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    ?.hostAddress
                if (gateway != null) {
                    views += GatewayPicker.NetworkView(transport, gateway, localIp)
                }
            }
            GatewayPicker.pick(views)?.let { return it }
        }
        return readFromWifiDhcp(context)
    }

    @Suppress("DEPRECATION")
    private fun readFromWifiDhcp(context: Context): RouterGateway? {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return null
        return try {
            val dhcp = wifi.dhcpInfo ?: return null
            val gateway = intToIp(dhcp.gateway)
            if (gateway == "0.0.0.0") return null
            val local = intToIp(wifi.connectionInfo?.ipAddress ?: 0)
            RouterGateway(
                gateway = gateway,
                localIp = local.takeIf { it != "0.0.0.0" },
                transport = Transport.WIFI,
            )
        } catch (e: SecurityException) {
            null
        }
    }

    private fun intToIp(value: Int): String =
        "${value and 0xff}.${(value shr 8) and 0xff}.${(value shr 16) and 0xff}.${(value shr 24) and 0xff}"
}
