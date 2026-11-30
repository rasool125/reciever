package com.example.casting_receiver.network.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolCodecTest {
    private val codec = ProtocolCodec()

    @Test
    fun `parses the documented PLAY example`() {
        val text = """
            {
              "version": 1,
              "type": "PLAY",
              "requestId": "12345",
              "payload": {
                "mediaUrl": "http://192.168.1.5:8090/video.mp4",
                "title": "My Video",
                "mimeType": "video/mp4",
                "mediaType": "video",
                "position": 0
              }
            }
        """.trimIndent()
        val result = codec.decode(text) as DecodeResult.Command
        assertEquals(CommandType.PLAY, result.command)
        assertEquals("12345", result.envelope.requestId)
        val payload = codec.payload<MediaPayload>(result.envelope)!!
        assertEquals("http://192.168.1.5:8090/video.mp4", payload.mediaUrl)
        assertEquals("My Video", payload.title)
        assertEquals("video", payload.mediaType)
        assertEquals(0L, payload.position)
    }

    @Test
    fun `invalid json is reported, not thrown`() {
        for (bad in listOf("", "{", "not json", "[]", "null", "{\"type\": 5}", "{\"version\":1}")) {
            val result = codec.decode(bad)
            assertTrue("Expected failure for '$bad'", result is DecodeResult.Failure)
        }
    }

    @Test
    fun `unknown command returns UNSUPPORTED_COMMAND with requestId`() {
        val result = codec.decode("""{"version":1,"type":"RM_RF","requestId":"r1"}""") as DecodeResult.Failure
        assertEquals(ErrorCode.UNSUPPORTED_COMMAND, result.code)
        assertEquals("r1", result.requestId)
    }

    @Test
    fun `future protocol version is rejected`() {
        val result = codec.decode("""{"version":99,"type":"PING"}""") as DecodeResult.Failure
        assertEquals(ErrorCode.UNSUPPORTED_VERSION, result.code)
    }

    @Test
    fun `non-object payload is rejected`() {
        val result = codec.decode("""{"version":1,"type":"SEEK","payload":[1,2,3]}""") as DecodeResult.Failure
        assertEquals(ErrorCode.INVALID_PAYLOAD, result.code)
    }

    @Test
    fun `oversized message is rejected before parsing`() {
        val huge = "{\"version\":1,\"type\":\"PING\",\"requestId\":\"" + "a".repeat(ProtocolConstants.MAX_MESSAGE_BYTES) + "\"}"
        assertEquals(ErrorCode.MESSAGE_TOO_LARGE, (codec.decode(huge) as DecodeResult.Failure).code)
    }

    @Test
    fun `payload with wrong field types decodes to null`() {
        val env = (codec.decode("""{"version":1,"type":"SEEK","payload":{"position":"soon"}}""") as DecodeResult.Command).envelope
        assertNull(codec.payload<SeekPayload>(env))
    }

    @Test
    fun `unknown payload fields are ignored`() {
        val env = (codec.decode("""{"version":1,"type":"SEEK","payload":{"position":5000,"extra":true}}""") as DecodeResult.Command).envelope
        assertEquals(5000L, codec.payload<SeekPayload>(env)!!.position)
    }

    @Test
    fun `responses use the shared envelope`() {
        val text = codec.encode(ResponseType.ACK, AckPayload("PLAY"), requestId = "abc")
        val obj = Json.parseToJsonElement(text).jsonObject
        assertEquals("1", obj["version"]!!.jsonPrimitive.content)
        assertEquals("ACK", obj["type"]!!.jsonPrimitive.content)
        assertEquals("abc", obj["requestId"]!!.jsonPrimitive.content)
        assertEquals("PLAY", obj["payload"]!!.jsonObject["command"]!!.jsonPrimitive.content)
    }

    @Test
    fun `error helper encodes code`() {
        val obj = Json.parseToJsonElement(codec.error(ErrorCode.INVALID_URL, "nope", "x")).jsonObject
        assertEquals("ERROR", obj["type"]!!.jsonPrimitive.content)
        assertEquals("INVALID_URL", obj["payload"]!!.jsonObject["code"]!!.jsonPrimitive.content)
    }
}
