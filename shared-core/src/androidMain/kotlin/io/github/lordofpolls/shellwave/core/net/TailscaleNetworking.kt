package io.github.lordofpolls.shellwave.core.net

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

data class TailscaleWebForward(
    val localPort: Int,
    val targetHost: String,
    val targetPort: Int,
)

data class TailscalePingResult(
    val ip: String = "",
    val nodeName: String = "",
    val latencyMs: Double = 0.0,
    val direct: Boolean = false,
    val endpoint: String = "",
    val derpRegionCode: String = "",
    val derpRegionId: Int = 0,
    val peerRelay: String = "",
    val error: String? = null,
) {
    val isSuccess: Boolean
        get() = error.isNullOrBlank()

    val summaryLabel: String
        get() {
            if (!error.isNullOrBlank()) return error
            val ms = latencyMs.roundToInt().coerceAtLeast(0)
            return when {
                direct -> "Direct · $ms ms"
                derpRegionCode.isNotBlank() -> "DERP ${derpRegionCode.uppercase(Locale.ROOT)} · $ms ms"
                derpRegionId > 0 -> "DERP #$derpRegionId · $ms ms"
                peerRelay.isNotBlank() -> "Peer relay · $ms ms"
                else -> "$ms ms"
            }
        }
}

data class WatchedPeerState(
    val watchKey: String,
    val label: String,
    val peerHostname: String,
    val reconnectSessionId: Long? = null,
    val waitForOfflineFirst: Boolean = false,
)

data class WatchedPeerOnlineEvent(
    val peer: TailscalePeer,
    val reconnectSessionId: Long?,
)

fun findMatchingSubnetPeer(
    hostname: String,
    peers: List<TailscalePeer>,
): Pair<TailscalePeer, String>? {
    val clean = hostname.trim().removePrefix("[").removeSuffix("]").substringBefore('%')
    if (clean.isEmpty()) return null
    if (parseIpv4Bytes(clean) == null && parseIpv6Bytes(clean) == null) return null

    for (peer in peers) {
        if (!peer.online) continue
        for (cidr in peer.primaryRoutes) {
            if (ipMatchesCidr(clean, cidr)) {
                return peer to cidr
            }
        }
    }
    return null
}

fun parseTailscalePingJson(raw: String): TailscalePingResult =
    runCatching {
        val obj = JSONObject(raw)
        TailscalePingResult(
            ip = obj.optString("ip", ""),
            nodeName = obj.optString("nodeName", ""),
            latencyMs = obj.optDouble("latencyMs", 0.0),
            direct = obj.optBoolean("direct", false),
            endpoint = obj.optString("endpoint", ""),
            derpRegionCode = obj.optString("derpRegionCode", ""),
            derpRegionId = obj.optInt("derpRegionId", 0),
            peerRelay = obj.optString("peerRelay", ""),
            error = obj.optString("error", "").trim().takeIf { it.isNotEmpty() },
        )
    }.getOrElse {
        TailscalePingResult(error = it.message ?: "Failed to parse ping result")
    }

fun parseActiveTcpForwardsJson(raw: String): List<TailscaleWebForward> =
    runCatching {
        val arr = JSONArray(raw)
        val out = ArrayList<TailscaleWebForward>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val localPort = obj.optInt("localPort", 0)
            val targetHost = obj.optString("targetHost", "").trim()
            val targetPort = obj.optInt("targetPort", 0)
            if (localPort > 0 && targetHost.isNotEmpty() && targetPort > 0) {
                out += TailscaleWebForward(
                    localPort = localPort,
                    targetHost = targetHost,
                    targetPort = targetPort,
                )
            }
        }
        out
    }.getOrDefault(emptyList())

fun formatPeerPathBadge(curAddr: String, relay: String): Pair<String, Boolean>? =
    when {
        curAddr.isNotBlank() -> "Direct" to true
        relay.isNotBlank() -> "DERP ${relay.trim().uppercase(Locale.ROOT)}" to false
        else -> null
    }
