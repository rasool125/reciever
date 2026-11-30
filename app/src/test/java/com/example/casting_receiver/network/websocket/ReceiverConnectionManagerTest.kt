package com.example.casting_receiver.network.websocket

import com.example.casting_receiver.domain.model.ConnectionPhase
import com.example.casting_receiver.domain.usecase.ExecuteMediaCommandUseCase
import com.example.casting_receiver.media.controller.DefaultCastController
import com.example.casting_receiver.media.model.MediaKind
import com.example.casting_receiver.media.model.PlaybackStatus
import com.example.casting_receiver.network.pairing.DefaultPairingManager
import com.example.casting_receiver.network.protocol.MediaPayloadMapper
import com.example.casting_receiver.network.protocol.MediaUrlValidator
import com.example.casting_receiver.network.protocol.ProtocolCodec
import com.example.casting_receiver.network.protocol.ReceiverInfoPayload
import com.example.casting_receiver.testutil.FakeClock
import com.example.casting_receiver.testutil.FakeImageLoader
import com.example.casting_receiver.testutil.FakeMediaPlayerManager
import com.example.casting_receiver.testutil.FakeReceiverServer
import com.example.casting_receiver.testutil.InMemoryTrustedDeviceStore
import com.example.casting_receiver.testutil.NoAdsManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReceiverConnectionManagerTest {

    private class Harness(scope: TestScope) {
        val dispatcher = StandardTestDispatcher(scope.testScheduler)
        val clock = FakeClock()
        val server = FakeReceiverServer()
        val codec = ProtocolCodec()
        val store = InMemoryTrustedDeviceStore()
        val pairing = DefaultPairingManager(store, clock = clock)
        val player = FakeMediaPlayerManager()
        val controller = DefaultCastController(player, FakeImageLoader(), NoAdsManager(), { }, scope.backgroundScope)
        val manager = ReceiverConnectionManager(
            server = server,
            codec = codec,
            pairing = pairing,
            executeCommand = ExecuteMediaCommandUseCase(codec, MediaPayloadMapper(MediaUrlValidator()), controller),
            castState = controller.state,
            receiverInfo = { ReceiverInfoPayload("rx-1", "Living Room") },
            mainDispatcher = dispatcher,
            clock = clock,
        )

        init {
            manager.start(scope.backgroundScope)
            // Let the collectors subscribe before the test emits server events.
            scope.testScheduler.runCurrent()
        }

        fun open(id: String) = server.eventFlow.tryEmit(ServerEvent.Opened(id, "192.168.1.20"))
        fun msg(id: String, text: String) = server.eventFlow.tryEmit(ServerEvent.Message(id, text))
        fun last(id: String): JsonObject = Json.parseToJsonElement(server.messagesFor(id).last()).jsonObject
        fun all(id: String): List<JsonObject> = server.messagesFor(id).map { Json.parseToJsonElement(it).jsonObject }
        fun types(id: String) = all(id).map { it["type"]!!.jsonPrimitive.content }
    }

    private fun JsonObject.type() = this["type"]!!.jsonPrimitive.content
    private fun JsonObject.payload() = this["payload"]!!.jsonObject
    private fun JsonObject.errorCode() = payload()["code"]!!.jsonPrimitive.content

    private suspend fun TestScope.pair(h: Harness, id: String = "c1", clientId: String = "phone-1"): String {
        h.open(id); runCurrent()
        h.msg(id, """{"version":1,"type":"PAIR","requestId":"p","payload":{"clientId":"$clientId","deviceName":"Pixel 9","code":"${h.pairing.currentCode.value.code}"}}""")
        runCurrent()
        val paired = h.all(id).first { it.type() == "PAIRED" }
        return paired.payload()["token"]!!.jsonPrimitive.content
    }

    @Test
    fun `unauthenticated media commands are rejected`() = runTest {
        val h = Harness(this)
        h.open("c1"); runCurrent()
        h.msg("c1", """{"version":1,"type":"PLAY","requestId":"1","payload":{"mediaUrl":"http://192.168.1.5/v.mp4"}}""")
        runCurrent()
        assertEquals("ERROR", h.last("c1").type())
        assertEquals("NOT_AUTHENTICATED", h.last("c1").errorCode())
        assertFalse(h.controller.state.value.isActive)
    }

    @Test
    fun `invalid json and unknown commands produce errors without crashing`() = runTest {
        val h = Harness(this)
        h.open("c1"); runCurrent()
        h.msg("c1", "garbage{{"); runCurrent()
        assertEquals("INVALID_JSON", h.last("c1").errorCode())
        h.msg("c1", """{"version":1,"type":"EXEC","payload":{"cmd":"rm -rf /"}}"""); runCurrent()
        assertEquals("UNSUPPORTED_COMMAND", h.last("c1").errorCode())
        h.msg("c1", """{"version":1,"type":"PING","requestId":"x"}"""); runCurrent()
        assertEquals("PONG", h.last("c1").type())
    }

    @Test
    fun `pairing with the on-screen code authenticates and allows PLAY`() = runTest {
        val h = Harness(this)
        val token = pair(h)
        assertEquals(64, token.length)
        assertEquals(ConnectionPhase.CONNECTED, h.manager.connections.value.phase)
        assertEquals("Pixel 9", h.manager.connections.value.primaryClient?.deviceName)

        h.msg("c1", """{"version":1,"type":"PLAY","requestId":"2","payload":{"mediaUrl":"http://192.168.1.5:8090/video.mp4","title":"My Video","mimeType":"video/mp4","mediaType":"video","position":0}}""")
        runCurrent()
        val ack = h.all("c1").first { it["requestId"]?.jsonPrimitive?.content == "2" }
        assertEquals("ACK", ack.type())
        assertEquals(MediaKind.VIDEO, h.controller.state.value.current?.kind)
        assertEquals("http://192.168.1.5:8090/video.mp4", h.player.loaded.single().url)
    }

    @Test
    fun `ACK for a command is sent before the STATUS it causes`() = runTest {
        val h = Harness(this)
        pair(h)
        val before = h.server.messagesFor("c1").size
        h.msg("c1", """{"version":1,"type":"PLAY","requestId":"order","payload":{"mediaUrl":"http://192.168.1.5/v.mp4"}}""")
        runCurrent()
        val after = h.all("c1").drop(before)
        val ackIndex = after.indexOfFirst { it.type() == "ACK" }
        val statusIndex = after.indexOfFirst { it.type() == "STATUS" }
        assertTrue("expected ACK and STATUS, got ${after.map { it.type() }}", ackIndex >= 0 && statusIndex >= 0)
        assertTrue("ACK must precede STATUS: ${after.map { it.type() }}", ackIndex < statusIndex)
    }

    @Test
    fun `status sent right after pairing reports CONNECTED`() = runTest {
        val h = Harness(this)
        pair(h)
        val firstStatus = h.all("c1").first { it.type() == "STATUS" }
        assertEquals("CONNECTED", firstStatus.payload()["connectionState"]!!.jsonPrimitive.content)
    }

    @Test
    fun `wrong pairing code is rejected and connection closed after 3 attempts`() = runTest {
        val h = Harness(this)
        h.open("c1"); runCurrent()
        val wrong = if (h.pairing.currentCode.value.code == "111111") "222222" else "111111"
        repeat(3) {
            h.msg("c1", """{"version":1,"type":"PAIR","payload":{"clientId":"p","code":"$wrong"}}""")
            runCurrent()
        }
        assertTrue(h.all("c1").count { it.type() == "ERROR" && it.errorCode() == "PAIRING_FAILED" } >= 1)
        assertEquals(CloseCodes.POLICY_VIOLATION, h.server.closed["c1"])
    }

    @Test
    fun `reconnect with token skips pairing and replaces stale socket`() = runTest {
        val h = Harness(this)
        val token = pair(h, id = "old")
        h.open("new"); runCurrent()
        h.msg("new", """{"version":1,"type":"CONNECT","requestId":"c","payload":{"clientId":"phone-1","deviceName":"Pixel 9","token":"$token"}}""")
        runCurrent()
        val connected = h.all("new").first { it.type() == "CONNECTED" }
        assertEquals("true", connected.payload()["authenticated"]!!.jsonPrimitive.content)
        assertTrue(h.types("new").contains("STATUS"))
        assertNotNull(h.server.closed["old"])
    }

    @Test
    fun `connect with bad token requires pairing`() = runTest {
        val h = Harness(this)
        h.open("c1"); runCurrent()
        h.msg("c1", """{"version":1,"type":"CONNECT","payload":{"clientId":"phone-1","token":"${"0".repeat(64)}"}}""")
        runCurrent()
        val connected = h.all("c1").first { it.type() == "CONNECTED" }
        assertEquals("false", connected.payload()["authenticated"]!!.jsonPrimitive.content)
        assertEquals("INVALID_TOKEN", h.last("c1").errorCode())
        assertEquals(ConnectionPhase.CONNECTING, h.manager.connections.value.phase)
    }

    @Test
    fun `unauthenticated sockets time out`() = runTest {
        val h = Harness(this)
        h.open("c1"); runCurrent()
        advanceTimeBy(30_001); runCurrent()
        assertEquals(CloseCodes.POLICY_VIOLATION, h.server.closed["c1"])
        assertEquals(ConnectionPhase.WAITING, h.manager.connections.value.phase)
    }

    @Test
    fun `rate limit kicks in`() = runTest {
        val h = Harness(this)
        h.open("c1"); runCurrent()
        repeat(40) { h.msg("c1", """{"version":1,"type":"PING"}""") }
        runCurrent()
        assertTrue(h.all("c1").any { it.type() == "ERROR" && it.errorCode() == "RATE_LIMITED" })
        assertEquals(30, h.types("c1").count { it == "PONG" })
    }

    @Test
    fun `invalid media url is rejected for paired client`() = runTest {
        val h = Harness(this)
        pair(h)
        h.msg("c1", """{"version":1,"type":"PLAY","requestId":"9","payload":{"mediaUrl":"file:///data/secret"}}""")
        runCurrent()
        assertEquals("INVALID_URL", h.last("c1").errorCode())
        assertFalse(h.controller.state.value.isActive)
    }

    @Test
    fun `commands without active media return NO_ACTIVE_MEDIA`() = runTest {
        val h = Harness(this)
        pair(h)
        h.msg("c1", """{"version":1,"type":"SEEK","requestId":"s","payload":{"position":1000}}"""); runCurrent()
        assertEquals("NO_ACTIVE_MEDIA", h.last("c1").errorCode())
        h.msg("c1", """{"version":1,"type":"SET_VOLUME","requestId":"v","payload":{"volume":1.5}}"""); runCurrent()
        assertEquals("INVALID_PAYLOAD", h.last("c1").errorCode())
    }

    @Test
    fun `status is pushed on playback state changes and position throttled`() = runTest {
        val h = Harness(this)
        pair(h)
        h.msg("c1", """{"version":1,"type":"PLAY","payload":{"mediaUrl":"http://192.168.1.5/v.mp4"}}"""); runCurrent()
        val before = h.types("c1").count { it == "STATUS" }
        h.player.emit(PlaybackStatus.PLAYING, positionMs = 0); runCurrent()
        val statuses = h.all("c1").filter { it.type() == "STATUS" }
        assertTrue(statuses.size > before)
        assertEquals("PLAYING", statuses.last().payload()["playbackState"]!!.jsonPrimitive.content)
        assertEquals("rx-1", statuses.last().payload()["receiverId"]!!.jsonPrimitive.content)

        // Position-only updates within the interval are not sent.
        val count = h.types("c1").count { it == "STATUS" }
        h.player.emit(PlaybackStatus.PLAYING, positionMs = 500); runCurrent()
        assertEquals(count, h.types("c1").count { it == "STATUS" })
        h.clock.advance(1_000)
        h.player.emit(PlaybackStatus.PLAYING, positionMs = 1_000); runCurrent()
        assertEquals(count + 1, h.types("c1").count { it == "STATUS" })
    }

    @Test
    fun `GET_STATUS and GET_POSITION respond with requestId`() = runTest {
        val h = Harness(this)
        pair(h)
        h.msg("c1", """{"version":1,"type":"GET_STATUS","requestId":"gs"}"""); runCurrent()
        assertEquals("STATUS", h.last("c1").type()); assertEquals("gs", h.last("c1")["requestId"]!!.jsonPrimitive.content)
        h.msg("c1", """{"version":1,"type":"GET_POSITION","requestId":"gp"}"""); runCurrent()
        assertEquals("POSITION", h.last("c1").type())
    }

    @Test
    fun `disconnect with forget revokes pairing`() = runTest {
        val h = Harness(this)
        val token = pair(h)
        h.msg("c1", """{"version":1,"type":"DISCONNECT","payload":{"forget":true}}"""); runCurrent()
        assertEquals(CloseCodes.NORMAL, h.server.closed["c1"])
        assertFalse(h.pairing.validateToken("phone-1", token))
    }

    @Test
    fun `reset pairing disconnects everyone`() = runTest {
        val h = Harness(this)
        val token = pair(h)
        h.manager.resetPairing(); runCurrent()
        assertTrue(h.types("c1").contains("DISCONNECTED"))
        assertFalse(h.pairing.validateToken("phone-1", token))
        advanceUntilIdle()
        backgroundScope.cancel()
    }
}
