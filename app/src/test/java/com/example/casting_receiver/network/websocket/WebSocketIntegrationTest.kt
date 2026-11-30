package com.example.casting_receiver.network.websocket

import com.example.casting_receiver.domain.usecase.ExecuteMediaCommandUseCase
import com.example.casting_receiver.media.controller.DefaultCastController
import com.example.casting_receiver.network.pairing.DefaultPairingManager
import com.example.casting_receiver.network.protocol.MediaPayloadMapper
import com.example.casting_receiver.network.protocol.MediaUrlValidator
import com.example.casting_receiver.network.protocol.ProtocolCodec
import com.example.casting_receiver.network.protocol.ReceiverInfoPayload
import com.example.casting_receiver.testutil.FakeImageLoader
import com.example.casting_receiver.testutil.FakeMediaPlayerManager
import com.example.casting_receiver.testutil.InMemoryTrustedDeviceStore
import com.example.casting_receiver.testutil.NoAdsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.java_websocket.client.WebSocketClient
import org.java_websocket.handshake.ServerHandshake
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** End-to-end over real sockets: Java-WebSocket server + protocol stack + a WebSocket client. */
class WebSocketIntegrationTest {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainLike = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainScope = CoroutineScope(SupervisorJob() + mainLike)
    private lateinit var server: JavaWebSocketReceiverServer
    private lateinit var pairing: DefaultPairingManager
    private lateinit var player: FakeMediaPlayerManager
    private var port = 0
    private val clients = mutableListOf<TestClient>()

    private class TestClient(uri: URI) : WebSocketClient(uri) {
        val inbox = LinkedBlockingQueue<JsonObject>()
        @Volatile var closeCode: Int? = null
        override fun onOpen(handshakedata: ServerHandshake?) = Unit
        override fun onMessage(message: String) { inbox.add(Json.parseToJsonElement(message).jsonObject) }
        override fun onClose(code: Int, reason: String?, remote: Boolean) { closeCode = code }
        override fun onError(ex: Exception?) = Unit

        fun await(type: String, timeoutSec: Long = 5): JsonObject {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSec)
            while (true) {
                val left = deadline - System.nanoTime()
                check(left > 0) { "Timed out waiting for $type" }
                val msg = inbox.poll(left, TimeUnit.NANOSECONDS) ?: continue
                if (msg["type"]!!.jsonPrimitive.content == type) return msg
            }
        }
    }

    @Before
    fun setUp(): Unit = runBlocking {
        port = ServerSocket(0).use { it.localPort }
        val codec = ProtocolCodec()
        pairing = DefaultPairingManager(InMemoryTrustedDeviceStore())
        player = FakeMediaPlayerManager()
        val controller = DefaultCastController(player, FakeImageLoader(), NoAdsManager(), { }, mainScope)
        server = JavaWebSocketReceiverServer(Dispatchers.IO, maxConnections = 2)
        val manager = ReceiverConnectionManager(
            server, codec, pairing,
            ExecuteMediaCommandUseCase(codec, MediaPayloadMapper(MediaUrlValidator()), controller),
            controller.state,
            { ReceiverInfoPayload("rx-int", "Test TV") },
            mainLike,
        )
        manager.start(scope)
        server.start(port)
        withTimeout(5_000) { server.status.first { it == ServerStatus.RUNNING } }
    }

    @After
    fun tearDown(): Unit = runBlocking {
        clients.forEach { runCatching { it.closeBlocking() } }
        server.stop()
        scope.cancel()
        mainScope.cancel()
        executor.shutdownNow()
    }

    private fun connect(): TestClient = TestClient(URI("ws://127.0.0.1:$port/")).also {
        assertTrue(it.connectBlocking(5, TimeUnit.SECONDS))
        clients += it
    }

    @Test
    fun `pair then play over a real websocket`() {
        val client = connect()
        client.send("""{"version":1,"type":"CONNECT","requestId":"1","payload":{"clientId":"phone-it","deviceName":"Test Phone"}}""")
        val connected = client.await("CONNECTED")
        assertEquals("false", connected["payload"]!!.jsonObject["authenticated"]!!.jsonPrimitive.content)
        assertEquals("rx-int", connected["payload"]!!.jsonObject["receiver"]!!.jsonObject["receiverId"]!!.jsonPrimitive.content)

        client.send("""{"version":1,"type":"PAIR","requestId":"2","payload":{"clientId":"phone-it","code":"${pairing.currentCode.value.code}"}}""")
        val paired = client.await("PAIRED")
        val token = paired["payload"]!!.jsonObject["token"]!!.jsonPrimitive.content
        assertEquals(64, token.length)

        client.send("""{"version":1,"type":"PLAY","requestId":"3","payload":{"mediaUrl":"http://192.168.1.5:8090/video.mp4","title":"My Video","mimeType":"video/mp4","mediaType":"video","position":0}}""")
        val ack = client.await("ACK")
        assertEquals("3", ack["requestId"]!!.jsonPrimitive.content)
        val status = client.await("STATUS")
        assertNotNull(status["payload"]!!.jsonObject["playbackState"])
        Thread.sleep(200)
        assertEquals("http://192.168.1.5:8090/video.mp4", player.loaded.single().url)

        // Reconnect with the token on a fresh socket.
        val second = connect()
        second.send("""{"version":1,"type":"CONNECT","payload":{"clientId":"phone-it","token":"$token"}}""")
        val again = second.await("CONNECTED")
        assertEquals("true", again["payload"]!!.jsonObject["authenticated"]!!.jsonPrimitive.content)
    }

    @Test
    fun `garbage input never kills the server`() {
        val client = connect()
        listOf("", "{", "\u0000\u0001", "[]", """{"type":"PLAY"}""", """{"version":1,"type":"PLAY","payload":"x"}""")
            .forEach { client.send(it.ifEmpty { " " }) }
        client.send(ByteArray(16))
        client.send("""{"version":1,"type":"PING","requestId":"alive"}""")
        assertEquals("alive", client.await("PONG")["requestId"]!!.jsonPrimitive.content)
        assertTrue(client.isOpen)
    }

    @Test
    fun `connections beyond the limit are refused`() {
        connect(); connect()
        val third = TestClient(URI("ws://127.0.0.1:$port/"))
        clients += third
        third.connectBlocking(5, TimeUnit.SECONDS)
        val deadline = System.currentTimeMillis() + 3_000
        while (third.closeCode == null && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(CloseCodes.TRY_AGAIN_LATER, third.closeCode)
    }

    @Test
    fun `local peer check`() {
        assertTrue(JavaWebSocketReceiverServer.isLocalPeer(InetAddress.getByName("192.168.1.10")))
        assertTrue(JavaWebSocketReceiverServer.isLocalPeer(InetAddress.getByName("10.1.2.3")))
        assertTrue(JavaWebSocketReceiverServer.isLocalPeer(InetAddress.getByName("127.0.0.1")))
        assertTrue(JavaWebSocketReceiverServer.isLocalPeer(InetAddress.getByName("fe80::1")))
        assertFalse(JavaWebSocketReceiverServer.isLocalPeer(InetAddress.getByName("8.8.8.8")))
        assertFalse(JavaWebSocketReceiverServer.isLocalPeer(null))
    }
}
