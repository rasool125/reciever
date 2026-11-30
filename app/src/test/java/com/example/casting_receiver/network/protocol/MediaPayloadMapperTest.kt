package com.example.casting_receiver.network.protocol

import com.example.casting_receiver.media.model.MediaKind
import com.example.casting_receiver.media.model.StreamFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPayloadMapperTest {
    private val mapper = MediaPayloadMapper(MediaUrlValidator())

    private fun ok(p: MediaPayload) = (mapper.map(p) as MediaPayloadMapper.Result.Ok).item

    @Test
    fun `infers kind and format`() {
        assertEquals(StreamFormat.HLS, ok(MediaPayload("https://x.com/live/master.m3u8")).format)
        assertEquals(StreamFormat.DASH, ok(MediaPayload("https://x.com/a.mpd")).format)
        assertEquals(StreamFormat.HLS, ok(MediaPayload("https://x.com/play?id=1", mimeType = "application/vnd.apple.mpegurl")).format)
        assertEquals(MediaKind.AUDIO, ok(MediaPayload("http://192.168.1.2/song.flac")).kind)
        assertEquals(MediaKind.IMAGE, ok(MediaPayload("http://192.168.1.2/p.JPG")).kind)
        assertEquals(MediaKind.VIDEO, ok(MediaPayload("http://192.168.1.2/v.webm")).kind)
        assertEquals(MediaKind.IMAGE, ok(MediaPayload("http://192.168.1.2/blob", mimeType = "image/png")).kind)
        assertEquals(MediaKind.VIDEO, ok(MediaPayload("http://192.168.1.2/unknown")).kind)
    }

    @Test
    fun `explicit mediaType wins over extension`() {
        assertEquals(MediaKind.AUDIO, ok(MediaPayload("http://192.168.1.2/a.mp4", mediaType = "audio")).kind)
    }

    @Test
    fun `rejects invalid url and unknown media type`() {
        assertEquals(ErrorCode.INVALID_URL, (mapper.map(MediaPayload("file:///etc/hosts")) as MediaPayloadMapper.Result.Rejected).code)
        assertEquals(ErrorCode.UNSUPPORTED_MEDIA, (mapper.map(MediaPayload("http://192.168.1.2/a.mp4", mediaType = "hologram")) as MediaPayloadMapper.Result.Rejected).code)
        assertTrue(mapper.map(MediaPayload("https://x.com/a.m3u8", mediaType = "image")) is MediaPayloadMapper.Result.Rejected)
    }

    @Test
    fun `sanitizes text and derives title from url`() {
        val item = ok(MediaPayload("http://192.168.1.2/My%20Holiday.mp4", title = "  \u0000 "))
        assertEquals("My Holiday.mp4", item.title)
        val long = ok(MediaPayload("http://192.168.1.2/a.mp4", title = "x".repeat(5000)))
        assertEquals(ProtocolConstants.MAX_TEXT_FIELD_LENGTH, long.title.length)
    }

    @Test
    fun `drops invalid artwork and subtitles, clamps negative position`() {
        val item = ok(
            MediaPayload(
                "http://192.168.1.2/a.mp4",
                artworkUrl = "file:///sdcard/a.jpg",
                position = -50,
                subtitles = listOf(
                    SubtitlePayload("http://192.168.1.2/a.vtt"),
                    SubtitlePayload("content://x/sub.vtt"),
                    SubtitlePayload("http://192.168.1.2/a.exe", mimeType = "application/octet-stream"),
                ),
            ),
        )
        assertNull(item.artworkUrl)
        assertEquals(0L, item.startPositionMs)
        assertEquals(1, item.subtitles.size)
    }
}
