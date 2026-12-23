package io.github.lordofpolls.shellwave.core.net

import java.net.URI
import java.util.Locale

data class TailscaleWebTarget(
    val scheme: String,
    val host: String,
    val port: Int,
    val originalUrl: String,
)

private val WEB_LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1", "0.0.0.0")

/**
 * Parses an IPv4 dotted-quad literal into 4 unsigned bytes, without triggering DNS resolution.
 */
fun parseIpv4Bytes(host: String): ByteArray? {
    val clean = host.trim()
    val parts = clean.split('.')
    if (parts.size != 4) return null
    val out = ByteArray(4)
    for (i in 0 until 4) {
        val part = parts[i]
        if (part.isEmpty() || (part.length > 1 && part[0] == '0')) return null
        val value = part.toIntOrNull() ?: return null
        if (value !in 0..255) return null
        out[i] = value.toByte()
    }
    return out
}

/**
 * Parses an IPv6 literal (with optional `[...]` brackets, optional `%zone`, `::` compression, or
 * trailing IPv4-mapped suffix) into 16 bytes without triggering DNS resolution.
 */
fun parseIpv6Bytes(host: String): ByteArray? {
    var clean = host.trim()
    if (clean.startsWith("[") && clean.endsWith("]")) {
        clean = clean.substring(1, clean.length - 1)
    }
    clean = clean.substringBefore('%')
    if (clean.isEmpty() || !clean.contains(':')) return null

    val lastColon = clean.lastIndexOf(':')
    var ipv4Tail: ByteArray? = null
    if (lastColon >= 0 && clean.substring(lastColon + 1).contains('.')) {
        ipv4Tail = parseIpv4Bytes(clean.substring(lastColon + 1)) ?: return null
        clean = clean.substring(0, lastColon + 1)
    }

    val doubleColonIdx = clean.indexOf("::")
    if (doubleColonIdx >= 0 && clean.indexOf("::", doubleColonIdx + 2) >= 0) {
        return null
    }

    val leftGroups: List<Int>
    val rightGroups: List<Int>
    if (doubleColonIdx >= 0) {
        val leftPart = clean.substring(0, doubleColonIdx)
        val rightPart = clean.substring(doubleColonIdx + 2)
        leftGroups = if (leftPart.isEmpty()) emptyList() else parseHexGroups(leftPart) ?: return null
        rightGroups = if (rightPart.isEmpty()) emptyList() else parseHexGroups(rightPart) ?: return null
    } else {
        leftGroups = parseHexGroups(clean.trimEnd(':')) ?: return null
        rightGroups = emptyList()
    }

    val totalTargetGroups = if (ipv4Tail != null) 6 else 8
    val explicitGroups = leftGroups.size + rightGroups.size
    if (doubleColonIdx >= 0) {
        if (explicitGroups > totalTargetGroups) return null
    } else {
        if (explicitGroups != totalTargetGroups) return null
    }

    val out = ByteArray(16)
    var pos = 0
    for (g in leftGroups) {
        out[pos++] = ((g ushr 8) and 0xFF).toByte()
        out[pos++] = (g and 0xFF).toByte()
    }
    val zeroGroups = (totalTargetGroups - explicitGroups).coerceAtLeast(0)
    pos += zeroGroups * 2
    for (g in rightGroups) {
        out[pos++] = ((g ushr 8) and 0xFF).toByte()
        out[pos++] = (g and 0xFF).toByte()
    }
    if (ipv4Tail != null) {
        System.arraycopy(ipv4Tail, 0, out, 12, 4)
    }
    return out
}

private fun parseHexGroups(part: String): List<Int>? {
    if (part.isEmpty()) return emptyList()
    val tokens = part.split(':')
    val groups = ArrayList<Int>(tokens.size)
    for (tok in tokens) {
        if (tok.isEmpty() || tok.length > 4) return null
        val v = tok.toIntOrNull(16) ?: return null
        if (v !in 0..0xFFFF) return null
        groups += v
    }
    return groups
}

/**
 * Returns true if literal [ipString] falls inside [cidr] (`a.b.c.d/len` or `addr/len`), excluding
 * `/0` default routes so exit-node routes never auto-capture arbitrary hosts.
 */
fun ipMatchesCidr(ipString: String, cidr: String): Boolean {
    val slashIdx = cidr.indexOf('/')
    if (slashIdx <= 0) return false
    val networkRaw = cidr.substring(0, slashIdx).trim()
    val prefixLen = cidr.substring(slashIdx + 1).trim().toIntOrNull() ?: return false
    if (prefixLen <= 0) return false

    val ip4 = parseIpv4Bytes(ipString)
    val net4 = parseIpv4Bytes(networkRaw)
    if (ip4 != null && net4 != null) {
        return prefixLen <= 32 && bytesMatchPrefix(ip4, net4, prefixLen)
    }

    val ip6 = parseIpv6Bytes(ipString)
    val net6 = parseIpv6Bytes(networkRaw)
    if (ip6 != null && net6 != null) {
        return prefixLen <= 128 && bytesMatchPrefix(ip6, net6, prefixLen)
    }
    return false
}

private fun bytesMatchPrefix(a: ByteArray, b: ByteArray, prefixBits: Int): Boolean {
    val fullBytes = prefixBits / 8
    val remBits = prefixBits % 8
    for (i in 0 until fullBytes) {
        if (a[i] != b[i]) return false
    }
    if (remBits > 0) {
        val mask = (0xFF shl (8 - remBits)) and 0xFF
        if ((a[fullBytes].toInt() and mask) != (b[fullBytes].toInt() and mask)) {
            return false
        }
    }
    return true
}

fun isTailscaleRoutableHost(
    host: String,
    peers: List<BackendTailscalePeer>,
    tailnetName: String? = null,
): Boolean {
    val clean = host.trim().removePrefix("[").removeSuffix("]").substringBefore('%').trimEnd('.')
    if (clean.isEmpty()) return false
    val lower = clean.lowercase(Locale.ROOT)
    if (lower in WEB_LOOPBACK_HOSTS) return false
    if (lower.endsWith(".ts.net")) return true
    if (!tailnetName.isNullOrBlank() && lower.endsWith("." + tailnetName.trim('.').lowercase(Locale.ROOT))) {
        return true
    }
    if (ipMatchesCidr(clean, "100.64.0.0/10")) return true
    for (peer in peers) {
        val peerName = peer.hostName.trim().lowercase(Locale.ROOT)
        val dns = peer.dnsName.trim().trimEnd('.').lowercase(Locale.ROOT)
        if (peerName.isNotEmpty() && lower == peerName) return true
        if (dns.isNotEmpty() && lower == dns) return true
        if (peer.ips.any { it.trim().equals(clean, ignoreCase = true) }) return true
        if (peer.online && peer.primaryRoutes.any { cidr -> ipMatchesCidr(clean, cidr) }) return true
    }
    return false
}

fun parseTailscaleWebTarget(
    url: String,
    isTailscaleHost: (String) -> Boolean,
): TailscaleWebTarget? {
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.trim('[', ']')?.takeIf { it.isNotEmpty() } ?: return null
    if (host.lowercase(Locale.ROOT) in WEB_LOOPBACK_HOSTS) return null
    if (!isTailscaleHost(host)) return null
    val port = uri.port.takeIf { it in 1..65535 } ?: if (scheme == "https") 443 else 80
    return TailscaleWebTarget(
        scheme = scheme,
        host = host,
        port = port,
        originalUrl = url.trim(),
    )
}

fun rewriteUrlToLoopback(originalUrl: String, localPort: Int): String {
    val uri = runCatching { URI(originalUrl.trim()) }.getOrNull() ?: return "http://127.0.0.1:$localPort"
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: "http"
    val path = uri.rawPath.orEmpty()
    val query = uri.rawQuery?.let { "?$it" }.orEmpty()
    val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
    return "$scheme://127.0.0.1:$localPort$path$query$fragment"
}
