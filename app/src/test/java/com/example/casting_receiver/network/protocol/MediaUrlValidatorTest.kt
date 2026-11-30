package com.example.casting_receiver.network.protocol

import org.junit.Assert.assertTrue
import org.junit.Test

class MediaUrlValidatorTest {
    private val validator = MediaUrlValidator()
    private fun valid(url: String?) = validator.validate(url) is MediaUrlValidator.Result.Valid

    @Test
    fun `accepts phone local media server urls`() {
        assertTrue(valid("http://192.168.1.10:8090/video.mp4"))
        assertTrue(valid("http://10.0.0.5/a.mp3"))
        assertTrue(valid("http://172.20.1.1:8080/x.jpg"))
        assertTrue(valid("http://my-phone.local:8090/v.mkv"))
        assertTrue(valid("http://[fe80::1]:8090/v.mp4"))
    }

    @Test
    fun `accepts https anywhere`() {
        assertTrue(valid("https://example.com/stream/master.m3u8"))
        assertTrue(valid("https://cdn.example.org/manifest.mpd?token=abc"))
    }

    @Test
    fun `rejects cleartext internet urls by default`() {
        assertTrue(!valid("http://example.com/video.mp4"))
        assertTrue(!valid("http://8.8.8.8/video.mp4"))
    }

    @Test
    fun `cleartext internet allowed when configured`() {
        assertTrue(MediaUrlValidator { true }.validate("http://example.com/v.mp4") is MediaUrlValidator.Result.Valid)
    }

    @Test
    fun `rejects dangerous schemes and local file access`() {
        listOf(
            "file:///data/data/com.example/secret.db",
            "content://media/external/video/1",
            "javascript:alert(1)",
            "data:video/mp4;base64,AAAA",
            "ftp://192.168.1.2/x.mp4",
            "rtsp://192.168.1.2/stream",
            "/sdcard/movie.mp4",
            "intent://foo",
        ).forEach { assertTrue("should reject $it", !valid(it)) }
    }

    @Test
    fun `rejects loopback credentials and garbage`() {
        listOf(
            null, "", "   ", "http://", "http://127.0.0.1:8088/", "http://localhost/x", "https://[::1]/x",
            "http://0.0.0.0/x", "https://user:pass@example.com/v.mp4", "http://192.168.1.2/a b.mp4",
            "http://192.168.1.2/a\u0007b.mp4","https://" + "a".repeat(5000) + ".com/",
        ).forEach { assertTrue("should reject $it", !valid(it)) }
    }

    @Test
    fun `classifies hosts`() {
        assertTrue(MediaUrlValidator.classifyHost("192.168.0.1") == MediaUrlValidator.HostClass.LOCAL)
        assertTrue(MediaUrlValidator.classifyHost("172.32.0.1") == MediaUrlValidator.HostClass.PUBLIC)
        assertTrue(MediaUrlValidator.classifyHost("fd12::1") == MediaUrlValidator.HostClass.LOCAL)
        assertTrue(MediaUrlValidator.classifyHost("::ffff:192.168.1.1") == MediaUrlValidator.HostClass.LOCAL)
        assertTrue(MediaUrlValidator.classifyHost("999.1.1.1") == MediaUrlValidator.HostClass.PUBLIC)
    }
}
