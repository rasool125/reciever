package com.example.casting_receiver.media.controller

import com.example.casting_receiver.ads.AdPlacement
import com.example.casting_receiver.media.model.CastMediaItem
import com.example.casting_receiver.media.model.ImageState
import com.example.casting_receiver.media.model.MediaKind
import com.example.casting_receiver.media.model.PlaybackStatus
import com.example.casting_receiver.media.player.PlayerEvent
import com.example.casting_receiver.testutil.FakeImageLoader
import com.example.casting_receiver.testutil.FakeMediaPlayerManager
import com.example.casting_receiver.testutil.NoAdsManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultCastControllerTest {

    private fun video(n: Int) = CastMediaItem("http://192.168.1.2/$n.mp4", "Video $n", MediaKind.VIDEO, "video/mp4")
    private fun audio(n: Int) = CastMediaItem("http://192.168.1.2/$n.mp3", "Song $n", MediaKind.AUDIO, "audio/mpeg")
    private fun photo(n: Int) = CastMediaItem("http://192.168.1.2/$n.jpg", "Photo $n", MediaKind.IMAGE, "image/jpeg")

    private class H(scope: TestScope, imageFail: Boolean = false) {
        val player = FakeMediaPlayerManager()
        val images = FakeImageLoader(imageFail)
        val ads = NoAdsManager()
        var serviceStarts = 0
        val controller = DefaultCastController(player, images, ads, { serviceStarts++ }, scope.backgroundScope)
    }

    @Test
    fun `loading video routes to player and starts service`() = runTest {
        val h = H(this)
        h.controller.load(listOf(video(1)))
        runCurrent()
        assertEquals(1, h.serviceStarts)
        assertEquals("Video 1", h.player.loaded.single().title)
        assertEquals(PlaybackStatus.LOADING, h.controller.state.value.playback.status)
        assertEquals(listOf(AdPlacement.VIDEO_PRE_ROLL), h.ads.videoBreaks)
    }

    @Test
    fun `player snapshot transitions are reflected`() = runTest {
        val h = H(this)
        h.controller.load(listOf(video(1))); runCurrent()
        h.player.emit(PlaybackStatus.BUFFERING); runCurrent()
        assertEquals(PlaybackStatus.BUFFERING, h.controller.state.value.playback.status)
        h.player.emit(PlaybackStatus.PLAYING, positionMs = 1_000); runCurrent()
        assertEquals(1_000L, h.controller.state.value.playback.positionMs)
        h.controller.togglePlayPause(); runCurrent()
        assertEquals(PlaybackStatus.PAUSED, h.controller.state.value.playback.status)
        h.controller.togglePlayPause(); runCurrent()
        assertEquals(PlaybackStatus.PLAYING, h.controller.state.value.playback.status)
    }

    @Test
    fun `queue advances automatically on media end and between-items ad slot is consulted`() = runTest {
        val h = H(this)
        h.controller.load(listOf(audio(1), audio(2))); runCurrent()
        h.player.eventsFlow.emit(PlayerEvent.MediaEnded); runCurrent()
        assertEquals(1, h.controller.state.value.index)
        assertEquals(listOf("Song 1", "Song 2"), h.player.loaded.map { it.title })
        assertEquals(listOf(AdPlacement.VIDEO_PRE_ROLL, AdPlacement.VIDEO_BETWEEN_ITEMS), h.ads.videoBreaks)
        // Last item ended: stays on it.
        h.player.eventsFlow.emit(PlayerEvent.MediaEnded); runCurrent()
        assertEquals(1, h.controller.state.value.index)
        assertFalse(h.controller.next())
    }

    @Test
    fun `previous restarts track when past threshold`() = runTest {
        val h = H(this)
        h.controller.load(listOf(audio(1), audio(2)), startIndex = 1); runCurrent()
        h.player.emit(PlaybackStatus.PLAYING, positionMs = 10_000); runCurrent()
        assertTrue(h.controller.previous())
        assertEquals(1, h.controller.state.value.index)
        assertTrue(h.player.calls.contains("seekTo:0"))
        h.player.emit(PlaybackStatus.PLAYING, positionMs = 0); runCurrent()
        assertTrue(h.controller.previous())
        assertEquals(0, h.controller.state.value.index)
    }

    @Test
    fun `repeat wraps around`() = runTest {
        val h = H(this)
        h.controller.load(listOf(video(1), video(2)), startIndex = 1, repeat = true); runCurrent()
        assertTrue(h.controller.next())
        assertEquals(0, h.controller.state.value.index)
    }

    @Test
    fun `photos load through image loader and slideshow advances`() = runTest {
        val h = H(this)
        h.controller.load(listOf(photo(1), photo(2), photo(3)), slideshowIntervalMs = 5_000); runCurrent()
        val s = h.controller.state.value
        assertTrue(s.image is ImageState.Ready)
        assertTrue(s.slideshowRunning)
        assertEquals(PlaybackStatus.PLAYING, s.playback.status)
        assertTrue(h.player.calls.contains("stop"))
        advanceTimeBy(5_001); runCurrent()
        assertEquals(1, h.controller.state.value.index)
        h.controller.pause(); runCurrent()
        assertFalse(h.controller.state.value.slideshowRunning)
        advanceTimeBy(20_000); runCurrent()
        assertEquals(1, h.controller.state.value.index)
    }

    @Test
    fun `image failure surfaces an error`() = runTest {
        val h = H(this, imageFail = true)
        h.controller.load(listOf(photo(1))); runCurrent()
        val s = h.controller.state.value
        assertTrue(s.image is ImageState.Failed)
        assertEquals(PlaybackStatus.ERROR, s.playback.status)
        assertTrue(s.playback.error != null)
    }

    @Test
    fun `images cannot seek and stop resets state but keeps volume`() = runTest {
        val h = H(this)
        h.controller.setVolume(0.4f)
        h.controller.load(listOf(photo(1))); runCurrent()
        assertFalse(h.controller.seekTo(1000))
        h.controller.stop(); runCurrent()
        assertFalse(h.controller.state.value.isActive)
        assertEquals(0.4f, h.controller.state.value.playback.volume)
    }

    @Test
    fun `backgrounding pauses video but not audio`() = runTest {
        val h = H(this)
        h.controller.load(listOf(audio(1))); runCurrent()
        h.player.emit(PlaybackStatus.PLAYING); runCurrent()
        h.controller.onBackgrounded()
        assertFalse(h.player.calls.contains("pause"))
        h.controller.load(listOf(video(1))); runCurrent()
        h.controller.onBackgrounded()
        assertTrue(h.player.calls.contains("pause"))
    }
}
