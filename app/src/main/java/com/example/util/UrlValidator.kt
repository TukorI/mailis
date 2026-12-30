package com.example.util

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress
import java.util.Locale

/**
 * Validates outbound HTTPS URLs and hostnames to prevent cleartext transport,
 * embedded credentials, and requests targeting loopback/private/link-local addresses.
 */
object UrlValidator {

    private val BLOCKED_HOST_SUFFIXES = listOf(".local", ".localhost", ".internal", ".arpa")

    private fun tr(de: String, en: String): String =
        if (Locale.getDefault().language.startsWith("de")) de else en

    fun validateHttpsUrl(rawUrl: String): Result<HttpUrl> = runCatching {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotEmpty()) { tr("URL darf nicht leer sein.", "URL must not be empty.") }
        val parsed = trimmed.toHttpUrlOrNull()
            ?: throw IllegalArgumentException(tr("Ungültige URL.", "Invalid URL."))
        require(parsed.scheme.equals("https", ignoreCase = true)) {
            tr("Nur verschlüsselte HTTPS-Verbindungen sind erlaubt.", "Only encrypted HTTPS connections are allowed.")
        }
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
            tr("URLs dürfen keine eingebetteten Zugangsdaten enthalten.", "URLs must not contain embedded credentials.")
        }
        validatePublicHost(parsed.host).getOrThrow()
        parsed
    }

    fun validatePublicHost(rawHost: String): Result<String> = runCatching {
        val host = rawHost.trim().trimEnd('.').lowercase(Locale.ROOT)
        require(host.isNotEmpty()) { tr("Host darf nicht leer sein.", "Host must not be empty.") }
        require(host.none { it.isWhitespace() || it == '\r' || it == '\n' || it == '/' || it == '@' || it == ':' && !host.startsWith("[") }) {
            tr("Host enthält ungültige Zeichen.", "Host contains invalid characters.")
        }
        require(host != "localhost" && BLOCKED_HOST_SUFFIXES.none { host.endsWith(it) }) {
            tr("Lokale Hostnamen sind aus Sicherheitsgründen blockiert.", "Local hostnames are blocked for security reasons.")
        }

        val bareHost = host.removePrefix("[").removeSuffix("]")
        val dotParts = bareHost.split('.')
        val hasOctalOrHexSegment = dotParts.isNotEmpty() && dotParts.all { seg ->
            seg.matches(Regex("^0x[0-9a-f]+$")) || seg.matches(Regex("^[0-9]+$"))
        } && dotParts.any { seg ->
            seg.startsWith("0x") || (seg.length > 1 && seg.startsWith("0"))
        }
        require(!hasOctalOrHexSegment) {
            tr("Verschleierte IP-Adressen sind nicht erlaubt.", "Obfuscated IP addresses are not allowed.")
        }

        val isNumericLiteral = bareHost.matches(Regex("^[0-9.]+$")) || bareHost.contains(":")
        if (isNumericLiteral) {
            val addr = InetAddress.getByName(bareHost)
            require(!isPrivateOrReserved(addr)) {
                tr("Private, Loopback- oder Link-Local-IP-Adressen sind blockiert.", "Private, loopback, or link-local IP addresses are blocked.")
            }
        }
        host
    }

    fun isPrivateOrReserved(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) {
            return true
        }
        val bytes = addr.address
        if (bytes.size == 4) {
            return isPrivateOrReservedV4Bytes(bytes[0].toInt() and 0xFF, bytes[1].toInt() and 0xFF, bytes[2].toInt() and 0xFF)
        } else if (bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            if ((b0 and 0xFE) == 0xFC) return true
            val isV4Mapped = (0..9).all { bytes[it].toInt() == 0 } &&
                (bytes[10].toInt() and 0xFF) == 0xFF &&
                (bytes[11].toInt() and 0xFF) == 0xFF
            if (isV4Mapped) {
                return isPrivateOrReservedV4Bytes(
                    bytes[12].toInt() and 0xFF,
                    bytes[13].toInt() and 0xFF,
                    bytes[14].toInt() and 0xFF
                )
            }
        }
        return false
    }

    private fun isPrivateOrReservedV4Bytes(b0: Int, b1: Int, b2: Int): Boolean {
        if (b0 == 0 || b0 == 10 || b0 == 127) return true
        if (b0 == 100 && b1 in 64..127) return true
        if (b0 == 169 && b1 == 254) return true
        if (b0 == 172 && b1 in 16..31) return true
        if (b0 == 192 && b1 == 168) return true
        if (b0 == 192 && b1 == 0 && b2 == 0) return true
        if (b0 == 198 && (b1 == 18 || b1 == 19)) return true
        if (b0 >= 224) return true
        return false
    }
}
