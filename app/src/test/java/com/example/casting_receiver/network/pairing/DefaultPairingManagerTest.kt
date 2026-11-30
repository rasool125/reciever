package com.example.casting_receiver.network.pairing

import com.example.casting_receiver.testutil.FakeClock
import com.example.casting_receiver.testutil.InMemoryTrustedDeviceStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultPairingManagerTest {
    private val clock = FakeClock()
    private val store = InMemoryTrustedDeviceStore()
    private val manager = DefaultPairingManager(store, clock = clock, codeLifetimeMs = 60_000)

    @Test
    fun `code is six digits with expiry`() {
        val code = manager.currentCode.value
        assertTrue(code.code.matches(Regex("\\d{6}")))
        assertEquals(clock.now + 60_000, code.expiresAtMs)
    }

    @Test
    fun `valid code is accepted once`() {
        val code = manager.currentCode.value.code
        assertEquals(CodeCheck.VALID, manager.checkCode(code))
        assertNotEquals(code, manager.currentCode.value.code)
        assertTrue(manager.checkCode(code) != CodeCheck.VALID)
    }

    @Test
    fun `code with spaces or dashes is normalized`() {
        val code = manager.currentCode.value.code
        assertEquals(CodeCheck.VALID, manager.checkCode("${code.take(3)} ${code.drop(3)}"))
    }

    @Test
    fun `wrong codes are rejected and the code rotates after the limit`() {
        val code = manager.currentCode.value.code
        val wrong = if (code == "123456") "654321" else "123456"
        repeat(4) { assertEquals(CodeCheck.INVALID, manager.checkCode(wrong)) }
        assertEquals(CodeCheck.LOCKED, manager.checkCode(wrong))
        assertNotEquals(code, manager.currentCode.value.code)
    }

    @Test
    fun `expired code is rejected`() {
        val code = manager.currentCode.value.code
        clock.advance(60_001)
        assertEquals(CodeCheck.EXPIRED, manager.checkCode(code))
    }

    @Test
    fun `issued token validates for the same client only`() = runTest {
        val token = manager.issueToken("phone-1", "Pixel")
        assertEquals(64, token.length)
        assertTrue(manager.validateToken("phone-1", token))
        assertFalse(manager.validateToken("phone-2", token))
        assertFalse(manager.validateToken("phone-1", token.reversed()))
        assertFalse(manager.validateToken("phone-1", "short"))
    }

    @Test
    fun `raw token is never stored`() = runTest {
        val token = manager.issueToken("phone-1", "Pixel")
        val stored = store.getAll().single()
        assertNotEquals(token, stored.tokenHash)
        assertEquals(DefaultPairingManager.sha256(token), stored.tokenHash)
    }

    @Test
    fun `revoke and reset invalidate tokens`() = runTest {
        val t1 = manager.issueToken("a", "A")
        val t2 = manager.issueToken("b", "B")
        manager.revoke("a")
        assertFalse(manager.validateToken("a", t1))
        assertTrue(manager.validateToken("b", t2))
        manager.revokeAll()
        assertFalse(manager.validateToken("b", t2))
    }

    @Test
    fun `token expires after ttl without use`() = runTest {
        val m = DefaultPairingManager(store, clock = clock, tokenTtlMs = 1_000)
        val token = m.issueToken("a", "A")
        clock.advance(500)
        assertTrue(m.validateToken("a", token)) // refreshes lastSeen
        clock.advance(900)
        assertTrue(m.validateToken("a", token))
        clock.advance(1_001)
        assertFalse(m.validateToken("a", token))
    }

    @Test
    fun `oldest trusted device is evicted past the limit`() = runTest {
        val m = DefaultPairingManager(store, clock = clock, maxTrustedDevices = 2)
        m.issueToken("a", "A"); clock.advance(10)
        m.issueToken("b", "B"); clock.advance(10)
        m.issueToken("c", "C")
        assertEquals(listOf("b", "c"), store.getAll().map { it.clientId }.sorted())
    }
}
