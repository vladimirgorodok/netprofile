package ru.vladimirgorodok.netprofile.router

import android.webkit.CookieManager
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset

/**
 * Минимальный HTTP-клиент к локальному веб-интерфейсу роутера.
 * Авторизация — cookie, которую WebView получает после ручного входа.
 */
class RouterHttp(private val gateway: String) {

    data class Page(
        val html: String?,
        val loginRequired: Boolean,
        val error: String?,
    )

    fun get(path: String): Page {
        val url = "http://$gateway$path"
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "NetProfile/1.1 (Android)")
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
            }
            CookieManager.getInstance().getCookie(url)?.let { cookie ->
                connection.setRequestProperty("Cookie", cookie)
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)

            connection.headerFields.forEach { (name, values) ->
                if (name.equals("Set-Cookie", ignoreCase = true)) {
                    values.forEach { cookie ->
                        CookieManager.getInstance().setCookie(url, cookie)
                    }
                }
            }
            CookieManager.getInstance().flush()

            val body = String(bytes, charsetOf(connection.contentType))
            Page(
                html = body.takeIf { it.isNotBlank() },
                loginRequired = body.isNotBlank() && RouterParsers.isLoginPage(body),
                error = if (code in 200..299) null else "HTTP $code",
            )
        } catch (e: Exception) {
            Page(null, false, e.message ?: e.javaClass.simpleName)
        } finally {
            connection?.disconnect()
        }
    }

    fun clearCookies() {
        val manager = CookieManager.getInstance()
        manager.removeAllCookies(null)
        manager.flush()
    }

    private fun charsetOf(contentType: String?): Charset {
        val name = contentType
            ?.substringAfter("charset=", "")
            ?.substringBefore(';')
            ?.trim()
        if (name.isNullOrBlank()) return Charsets.UTF_8
        return runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
    }
}
