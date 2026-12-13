package ru.vladimirgorodok.netprofile.router

enum class Transport { WIFI, ETHERNET, OTHER }

data class RouterGateway(
    val gateway: String,
    val localIp: String?,
    val transport: Transport,
)

enum class ClientSource { DHCP, ARP }

data class RouterClient(
    val interfaceName: String,
    val ip: String,
    val mac: String,
    val leaseSeconds: Long?,
    val source: ClientSource,
)

data class PonStats(
    val bytesSent: Long?,
    val bytesReceived: Long?,
    val packetsSent: Long?,
    val packetsReceived: Long?,
)

data class RouterInfo(
    val model: String?,
    val softwareVersion: String?,
    val uptime: String?,
)

data class RouterSnapshot(
    val gateway: RouterGateway,
    val clients: List<RouterClient>,
    val pon: PonStats,
    val info: RouterInfo,
    val loginRequired: Boolean,
)

data class PonSample(
    val bytesSent: Long,
    val bytesReceived: Long,
    val atMillis: Long,
)

data class PonRate(
    val sentBps: Double?,
    val receivedBps: Double?,
)
