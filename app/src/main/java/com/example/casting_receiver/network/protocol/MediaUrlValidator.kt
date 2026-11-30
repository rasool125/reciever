package com.example.casting_receiver.network.protocol

import java.net.URI
import java.net.URISyntaxException


class MediaUrlValidator(
    private val allowCleartextInternet: () -> Boolean = { false },
) {

    sealed interface Result {
        data class Valid(val uri: URI) : Result
        data class Invalid(val reason: String) : Result
    }

    fun validate(raw: String?): Result {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty()) return Result.Invalid("URL is empty")
        if (url.length > ProtocolConstants.MAX_URL_LENGTH) return Result.Invalid("URL is too long")
        if (url.any { it.isISOControl() || it == ' ' }) return Result.Invalid("URL contains illegal characters")

        val uri = try {
            URI(url)
        } catch (e: URISyntaxException) {
            return Result.Invalid("URL is malformed")
        }
        val scheme = uri.scheme?.lowercase() ?: return Result.Invalid("URL has no scheme")
        if (scheme != "http" && scheme != "https") return Result.Invalid("Only http and https URLs are allowed")
        if (uri.rawUserInfo != null) return Result.Invalid("Credentials in URLs are not allowed")
        val host = uri.host?.lowercase()?.removePrefix("[")?.removeSuffix("]")
        if (host.isNullOrEmpty()) return Result.Invalid("URL has no host")
        if (uri.port != -1 && (uri.port < 1 || uri.port > 65535)) return Result.Invalid("Invalid port")

        val hostClass = classifyHost(host)
        if (hostClass == HostClass.LOOPBACK_OR_UNSPECIFIED) return Result.Invalid("Loopback addresses are not allowed")
        if (scheme == "http" && hostClass != HostClass.LOCAL && !allowCleartextInternet()) {
            return Result.Invalid("Plain http is only allowed for local-network media servers; use https")
        }
        return Result.Valid(uri)
    }

    enum class HostClass { LOCAL, LOOPBACK_OR_UNSPECIFIED, PUBLIC }

    companion object {
        fun classifyHost(host: String): HostClass {
            val h = host.lowercase().trimEnd('.')
            if (h == "localhost" || h.endsWith(".localhost")) return HostClass.LOOPBACK_OR_UNSPECIFIED
            if (h.endsWith(".local")) return HostClass.LOCAL
            parseIpv4(h)?.let { return classifyIpv4(it) }
            if (h.contains(':')) return classifyIpv6(h)
            return HostClass.PUBLIC
        }

        private fun parseIpv4(h: String): IntArray? {
            val parts = h.split('.')
            if (parts.size != 4) return null
            val out = IntArray(4)
            for (i in 0 until 4) {
                val p = parts[i]
                if (p.isEmpty() || p.length > 3 || !p.all(Char::isDigit)) return null
                val v = p.toInt()
                if (v > 255) return null
                out[i] = v
            }
            return out
        }

        private fun classifyIpv4(o: IntArray): HostClass = when {
            o[0] == 127 || o[0] == 0 -> HostClass.LOOPBACK_OR_UNSPECIFIED
            o[0] == 10 -> HostClass.LOCAL
            o[0] == 172 && o[1] in 16..31 -> HostClass.LOCAL
            o[0] == 192 && o[1] == 168 -> HostClass.LOCAL
            o[0] == 169 && o[1] == 254 -> HostClass.LOCAL
            // Carrier-grade NAT range is used by some mesh / hotspot setups.
            o[0] == 100 && o[1] in 64..127 -> HostClass.LOCAL
            else -> HostClass.PUBLIC
        }

        private fun classifyIpv6(h: String): HostClass {
            val addr = h.substringBefore('%')
            if (addr == "::1" || addr == "::") return HostClass.LOOPBACK_OR_UNSPECIFIED
            if (addr.startsWith("fe8") || addr.startsWith("fe9") || addr.startsWith("fea") || addr.startsWith("feb")) return HostClass.LOCAL
            if (addr.startsWith("fc") || addr.startsWith("fd")) return HostClass.LOCAL
            if (addr.startsWith("::ffff:")) {
                return parseIpv4(addr.removePrefix("::ffff:"))?.let(::classifyIpv4) ?: HostClass.PUBLIC
            }
            return HostClass.PUBLIC
        }
    }
}
