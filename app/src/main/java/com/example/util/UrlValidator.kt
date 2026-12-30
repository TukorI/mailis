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

    fun validateHttpsUrl(rawUrl: String): Result<HttpUrl> = runCatching {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotEmpty()) { "URL darf nicht leer sein." }
        val parsed = trimmed.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Ungültige URL.")
        require(parsed.scheme.equals("https", ignoreCase = true)) {
            "Nur verschlüsselte HTTPS-Verbindungen sind erlaubt."
        }
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
            "URLs dürfen keine eingebetteten Zugangsdaten enthalten."
        }
        validatePublicHost(parsed.host).getOrThrow()
        parsed
    }

    fun validatePublicHost(rawHost: String): Result<String> = runCatching {
        val host = rawHost.trim().trimEnd('.').lowercase(Locale.ROOT)
        require(host.isNotEmpty()) { "Host darf nicht leer sein." }
        require(host.none { it.isWhitespace() || it == '\r' || it == '\n' || it == '/' || it == '@' || it == ':' && !host.startsWith("[") }) {
            "Host enthält ungültige Zeichen."
        }
        require(host != "localhost" && BLOCKED_HOST_SUFFIXES.none { host.endsWith(it) }) {
            "Lokale Hostnamen sind aus Sicherheitsgründen blockiert."
        }

        val bareHost = host.removePrefix("[").removeSuffix("]")
        val isNumericLiteral = bareHost.matches(Regex("^[0-9.]+$")) || bareHost.contains(":")
        if (isNumericLiteral) {
            val addr = InetAddress.getByName(bareHost)
            require(!isPrivateOrReserved(addr)) {
                "Private, Loopback- oder Link-Local-IP-Adressen sind blockiert."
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
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // 100.64.0.0/10 (CGNAT) and 0.0.0.0/8
            if (b0 == 0 || (b0 == 100 && b1 in 64..127)) return true
            // 192.0.0.0/24 and 198.18.0.0/15
            if (b0 == 192 && b1 == 0 && (bytes[2].toInt() and 0xFF) == 0) return true
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return true
        } else if (bytes.size == 16) {
            // IPv6 Unique Local Address fc00::/7
            val b0 = bytes[0].toInt() and 0xFF
            if ((b0 and 0xFE) == 0xFC) return true
        }
        return false
    }
}
