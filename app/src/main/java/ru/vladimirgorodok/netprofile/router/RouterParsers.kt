package ru.vladimirgorodok.netprofile.router

import java.util.Locale

/**
 * Разбор страниц веб-интерфейса TS-4022 (Realtek/Tenda HG9).
 * Чистые функции без Android: их можно проверять юнит-тестами.
 */
object RouterParsers {

    private val trRegex = Regex("(?is)<tr\\b[^>]*>(.*?)</tr>")
    private val tdRegex = Regex("(?is)<td\\b[^>]*>(.*?)</td>")
    private val tagRegex = Regex("(?is)<[^>]+>")
    private val scriptRegex = Regex("(?is)<script\\b.*?</script>")
    private val styleRegex = Regex("(?is)<style\\b.*?</style>")
    private val spacesRegex = Regex("\\s+")
    private val macRegex = Regex("^[0-9a-fA-F]{2}(?::[0-9a-fA-F]{2}){5}$")

    /** Страница входа вместо запрошенной страницы. */
    fun isLoginPage(html: String): Boolean {
        val lower = html.lowercase(Locale.US)
        return "formlogin" in lower ||
            "cmlogin" in lower ||
            "name=\"password\"" in lower ||
            "name=password" in lower ||
            "type=\"password\"" in lower
    }

    /** dhcptbl.asp: интерфейс, IP, MAC, остаток аренды в секундах. */
    fun parseDhcpClients(html: String): List<RouterClient> =
        parseRows(html, cellsPerRow = 4) { cells ->
            val iface = cells[0]
            val ip = cells[1]
            val mac = cells[2]
            val lease = cells[3].filter { it.isDigit() }.toLongOrNull()
            if (!isValidIpv4(ip) || !isValidMac(mac)) {
                null
            } else {
                RouterClient(
                    interfaceName = iface,
                    ip = ip,
                    mac = mac.lowercase(Locale.US),
                    leaseSeconds = lease,
                    source = ClientSource.DHCP,
                )
            }
        }

    /** arptable.asp: IP + MAC. Запасной источник, если DHCP-таблица недоступна. */
    fun parseArpClients(html: String): List<RouterClient> =
        parseRows(html, cellsPerRow = 2) { cells ->
            val ip = cells[0]
            val mac = cells[1]
            if (!isValidIpv4(ip) || !isValidMac(mac)) {
                null
            } else {
                RouterClient(
                    interfaceName = "",
                    ip = ip,
                    mac = mac.lowercase(Locale.US),
                    leaseSeconds = null,
                    source = ClientSource.ARP,
                )
            }
        }

    private fun parseRows(
        html: String,
        cellsPerRow: Int,
        map: (List<String>) -> RouterClient?,
    ): List<RouterClient> {
        val result = mutableListOf<RouterClient>()
        for (row in trRegex.findAll(html)) {
            val cells = tdRegex.findAll(row.groupValues[1])
                .map { clean(it.groupValues[1]) }
                .toList()
            if (cells.size < cellsPerRow) continue
            map(cells.take(cellsPerRow))?.let { result += it }
        }
        return result
    }

    /** pon-stats.asp: общие байты и пакеты PON. */
    fun parsePonStats(html: String): PonStats? {
        val text = clean(html)
        val bytesSent = numberAfter(text, "Отправлено байт", "Bytes Sent", "Tx Bytes")
        val bytesReceived = numberAfter(text, "Получено байт", "Bytes Received", "Rx Bytes")
        val packetsSent = numberAfter(text, "Отправлено пакетов", "Packets Sent", "Tx Packets")
        val packetsReceived = numberAfter(text, "Получено пакетов", "Packets Received", "Rx Packets")
        if (bytesSent == null && bytesReceived == null && packetsSent == null && packetsReceived == null) {
            return null
        }
        return PonStats(bytesSent, bytesReceived, packetsSent, packetsReceived)
    }

    /** status.asp: модель, версия ПО, uptime. */
    fun parseRouterInfo(html: String): RouterInfo {
        val text = clean(html)
        val uptime = Regex(
            """(?:Время работы|Uptime)\s*:?\s*([0-9]+\s*[A-Za-zА-Яа-я]+)""",
            RegexOption.IGNORE_CASE,
        ).find(text)?.groupValues?.get(1)?.trim()
        return RouterInfo(
            model = valueAfter(text, "Модель", "Model"),
            softwareVersion = valueAfter(text, "Версия ПО", "Software Version"),
            uptime = uptime,
        )
    }

    private fun numberAfter(text: String, vararg labels: String): Long? {
        for (label in labels) {
            val match = Regex(
                Regex.escape(label) + """\s*:?\s*([0-9]+)""",
                RegexOption.IGNORE_CASE,
            ).find(text)
            if (match != null) return match.groupValues[1].toLongOrNull()
        }
        return null
    }

    private fun valueAfter(text: String, vararg labels: String): String? {
        for (label in labels) {
            val match = Regex(
                Regex.escape(label) + """\s*:?\s*([^\s]+)""",
                RegexOption.IGNORE_CASE,
            ).find(text)
            if (match != null) return match.groupValues[1].takeIf { it.isNotBlank() }
        }
        return null
    }

    /** DHCP важнее ARP: там есть интерфейс и время аренды. */
    fun mergeClients(dhcp: List<RouterClient>, arp: List<RouterClient>): List<RouterClient> {
        val byIp = LinkedHashMap<String, RouterClient>()
        dhcp.forEach { byIp[it.ip] = it }
        arp.forEach { if (it.ip !in byIp) byIp[it.ip] = it }
        return byIp.values.toList()
    }

    fun sortClients(clients: List<RouterClient>): List<RouterClient> =
        clients.distinctBy { it.ip }
            .sortedWith(compareBy({ ipToLong(it.ip) }, { it.mac }))

    fun ipToLong(ip: String): Long =
        ip.split('.').fold(0L) { acc, part -> (acc shl 8) or (part.toLongOrNull() ?: 0L) }

    fun isValidIpv4(ip: String?): Boolean {
        if (ip == null) return false
        val parts = ip.split('.')
        return parts.size == 4 && parts.all { part ->
            val n = part.toIntOrNull()
            n != null && n in 0..255
        }
    }

    fun isValidMac(mac: String?): Boolean {
        if (mac == null || !macRegex.matches(mac)) return false
        val normalized = mac.lowercase(Locale.US)
        return normalized != "00:00:00:00:00:00" && normalized != "ff:ff:ff:ff:ff:ff"
    }

    fun interfaceLabel(name: String): String = when {
        name.startsWith("wlan", ignoreCase = true) -> "Wi-Fi"
        name.startsWith("ra", ignoreCase = true) -> "Wi-Fi"
        name.startsWith("lan", ignoreCase = true) -> "LAN"
        name.startsWith("eth", ignoreCase = true) -> "LAN"
        name.startsWith("br", ignoreCase = true) -> "LAN"
        name.isBlank() -> "—"
        else -> name
    }

    fun formatBytes(bytes: Long?): String {
        if (bytes == null) return "—"
        if (bytes < 1024) return "$bytes Б"
        val units = listOf("КБ", "МБ", "ГБ", "ТБ")
        var value = bytes.toDouble()
        var index = -1
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return String.format(Locale.US, "%.1f", value).replace('.', ',') + " " + units[index]
    }

    fun formatLease(seconds: Long?): String {
        if (seconds == null || seconds <= 0) return "—"
        val days = seconds / 86_400
        val hours = (seconds % 86_400) / 3_600
        val minutes = (seconds % 3_600) / 60
        return when {
            days > 0 -> "$days д $hours ч"
            hours > 0 -> "$hours ч $minutes мин"
            else -> "$minutes мин"
        }
    }

    fun formatRate(bps: Double?): String {
        if (bps == null || bps < 0) return "—"
        val bits = bps * 8
        return if (bits >= 1_000_000) {
            String.format(Locale.US, "%.1f", bits / 1_000_000).replace('.', ',') + " Мбит/с"
        } else {
            String.format(Locale.US, "%.0f", bits / 1_000) + " Кбит/с"
        }
    }

    /** Скорость по двум замерам PON. При сбросе счётчика (минус) — null. */
    fun rate(previous: PonSample?, next: PonSample): PonRate {
        if (previous == null) return PonRate(null, null)
        val seconds = (next.atMillis - previous.atMillis) / 1000.0
        if (seconds <= 0) return PonRate(null, null)
        val sent = next.bytesSent - previous.bytesSent
        val received = next.bytesReceived - previous.bytesReceived
        return PonRate(
            sentBps = if (sent >= 0) sent / seconds else null,
            receivedBps = if (received >= 0) received / seconds else null,
        )
    }

    private fun clean(html: String): String =
        html.replace(scriptRegex, " ")
            .replace(styleRegex, " ")
            .replace(tagRegex, " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(spacesRegex, " ")
            .trim()
}
