package com.example.casting_receiver.network.discovery


class DiscoveredReceiverRegistry {
    private val byId = LinkedHashMap<String, DiscoveredReceiver>()

    @Synchronized
    fun upsert(receiver: DiscoveredReceiver): List<DiscoveredReceiver> {
        val existing = byId[receiver.receiverId]
        val merged = if (existing != null && isIpv4(existing.host) && !isIpv4(receiver.host)) {
            existing.copy(lastSeenMs = receiver.lastSeenMs, displayName = receiver.displayName, port = receiver.port)
        } else receiver
        byId[receiver.receiverId] = merged
        return snapshot()
    }

    @Synchronized
    fun removeByServiceName(serviceName: String): List<DiscoveredReceiver> {
        byId.entries.removeAll { it.value.serviceName == serviceName }
        return snapshot()
    }

    @Synchronized
    fun pruneOlderThan(cutoffMs: Long): List<DiscoveredReceiver> {
        byId.entries.removeAll { it.value.lastSeenMs < cutoffMs }
        return snapshot()
    }

    @Synchronized
    fun snapshot(): List<DiscoveredReceiver> = byId.values.sortedBy { it.displayName.lowercase() }

    companion object {
        fun isIpv4(host: String): Boolean = host.count { it == '.' } == 3 && host.none { it == ':' }

        fun fromTxt(serviceName: String, host: String, port: Int, txt: Map<String, String>, nowMs: Long): DiscoveredReceiver =
            DiscoveredReceiver(
                receiverId = txt[TxtKeys.ID]?.takeIf { it.isNotBlank() } ?: "name:$serviceName",
                serviceName = serviceName,
                displayName = txt[TxtKeys.NAME]?.takeIf { it.isNotBlank() } ?: serviceName,
                host = host,
                port = txt[TxtKeys.PORT]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: port,
                protocolVersion = txt[TxtKeys.VERSION]?.toIntOrNull() ?: 1,
                capabilities = txt[TxtKeys.CAPABILITIES]?.split(',')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty(),
                lastSeenMs = nowMs,
            )
    }
}
