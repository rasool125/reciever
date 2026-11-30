package com.example.casting_receiver.network.discovery

import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoveredReceiverRegistryTest {

    private fun rx(id: String?, service: String, host: String, name: String = service, now: Long = 0) =
        DiscoveredReceiverRegistry.fromTxt(
            service, host, 8088,
            buildMap {
                id?.let { put(TxtKeys.ID, it) }
                put(TxtKeys.NAME, name)
                put(TxtKeys.CAPABILITIES, "video, audio,image")
            },
            now,
        )

    @Test
    fun `same receiver id is deduplicated across addresses and renamed services`() {
        val reg = DiscoveredReceiverRegistry()
        reg.upsert(rx("abc", "Living Room", "192.168.1.20"))
        reg.upsert(rx("abc", "Living Room", "fe80::1"))
        val list = reg.upsert(rx("abc", "Living Room (2)", "192.168.1.21", name = "Living Room"))
        assertEquals(1, list.size)
        assertEquals("192.168.1.21", list.single().host)
    }

    @Test
    fun `ipv4 address is preferred over ipv6`() {
        val reg = DiscoveredReceiverRegistry()
        reg.upsert(rx("abc", "TV", "192.168.1.20"))
        val list = reg.upsert(rx("abc", "TV", "fe80::1"))
        assertEquals("192.168.1.20", list.single().host)
    }

    @Test
    fun `different receivers with same name are kept separately`() {
        val reg = DiscoveredReceiverRegistry()
        reg.upsert(rx("a", "TV", "192.168.1.20"))
        assertEquals(2, reg.upsert(rx("b", "TV (2)", "192.168.1.21", name = "TV")).size)
    }

    @Test
    fun `lost services and stale entries are removed`() {
        val reg = DiscoveredReceiverRegistry()
        reg.upsert(rx("a", "A", "192.168.1.2", now = 0))
        reg.upsert(rx("b", "B", "192.168.1.3", now = 100))
        assertEquals(listOf("B"), reg.removeByServiceName("A").map { it.displayName })
        assertEquals(0, reg.pruneOlderThan(200).size)
    }

    @Test
    fun `txt parsing falls back gracefully`() {
        val r = DiscoveredReceiverRegistry.fromTxt("Bedroom", "10.0.0.2", 9000, mapOf(TxtKeys.PORT to "notaport"), 0)
        assertEquals("name:Bedroom", r.receiverId)
        assertEquals(9000, r.port)
        assertEquals(1, r.protocolVersion)
        assertEquals(listOf("video", "audio", "image"), rx("x", "s", "1.1.1.1").capabilities)
    }
}
