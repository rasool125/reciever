package com.example.casting_receiver.network.pairing

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.security.SecureRandom


class DefaultPairingManager(
    private val store: TrustedDeviceStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    codeLifetimeMs: Long = DEFAULT_CODE_LIFETIME_MS,
    private val tokenTtlMs: Long = DEFAULT_TOKEN_TTL_MS,
    private val maxFailuresPerCode: Int = 5,
    private val maxTrustedDevices: Int = 20,
) : PairingManager {

    @Volatile
    private var codeLifetimeMs: Long = codeLifetimeMs
    private val lock = Mutex()
    private var failuresForCurrentCode = 0

    private val _currentCode = MutableStateFlow(newCode())
    override val currentCode: StateFlow<PairingCode> = _currentCode.asStateFlow()
    override val trustedDevices: Flow<List<TrustedDevice>> = store.devices

    private fun newCode(): PairingCode {
        val now = clock()
        val code = (random.nextInt(900_000) + 100_000).toString()
        return PairingCode(code, now, now + codeLifetimeMs)
    }

    @Synchronized
    override fun rotateCode() {
        failuresForCurrentCode = 0
        _currentCode.value = newCode()
    }

    override fun setCodeLifetime(lifetimeMs: Long) {
        codeLifetimeMs = lifetimeMs.coerceIn(MIN_CODE_LIFETIME_MS, MAX_CODE_LIFETIME_MS)
        rotateCode()
    }

    override suspend fun runCodeRotation() {
        while (true) {
            val remaining = _currentCode.value.expiresAtMs - clock()
            if (remaining <= 0) rotateCode() else delay(remaining.coerceAtMost(1_000))
        }
    }

    @Synchronized
    override fun checkCode(candidate: String): CodeCheck {
        val current = _currentCode.value
        if (clock() >= current.expiresAtMs) {
            rotateCode()
            return CodeCheck.EXPIRED
        }
        val normalized = candidate.filter(Char::isDigit)
        val ok = normalized.length == current.code.length &&
            MessageDigest.isEqual(normalized.toByteArray(), current.code.toByteArray())
        if (ok) {
            rotateCode() // single-use
            return CodeCheck.VALID
        }
        failuresForCurrentCode++
        if (failuresForCurrentCode >= maxFailuresPerCode) {
            rotateCode()
            return CodeCheck.LOCKED
        }
        return CodeCheck.INVALID
    }

    override suspend fun issueToken(clientId: String, deviceName: String): String = lock.withLock {
        val bytes = ByteArray(32).also(random::nextBytes)
        val token = bytes.toHex()
        val now = clock()
        val existing = store.getAll()
        if (existing.none { it.clientId == clientId } && existing.size >= maxTrustedDevices) {
            existing.minByOrNull { it.lastSeenMs }?.let { store.remove(it.clientId) }
        }
        store.upsert(TrustedDevice(clientId, deviceName, sha256(token), pairedAtMs = now, lastSeenMs = now))
        token
    }

    override suspend fun validateToken(clientId: String, token: String): Boolean = lock.withLock {
        if (token.length != 64) return@withLock false
        val device = store.getAll().firstOrNull { it.clientId == clientId } ?: return@withLock false
        val now = clock()
        if (now - device.lastSeenMs > tokenTtlMs) {
            store.remove(clientId)
            return@withLock false
        }
        val match = MessageDigest.isEqual(sha256(token).toByteArray(), device.tokenHash.toByteArray())
        if (match) store.upsert(device.copy(lastSeenMs = now))
        match
    }

    override suspend fun revoke(clientId: String) = lock.withLock { store.remove(clientId) }

    override suspend fun revokeAll() = lock.withLock {
        store.clear()
        rotateCode()
    }

    companion object {
        const val DEFAULT_CODE_LIFETIME_MS = 5 * 60_000L
        const val MIN_CODE_LIFETIME_MS = 60_000L
        const val MAX_CODE_LIFETIME_MS = 30 * 60_000L
        const val DEFAULT_TOKEN_TTL_MS = 90L * 24 * 60 * 60_000L

        fun sha256(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).toHex()

        private fun ByteArray.toHex(): String {
            val chars = "0123456789abcdef"
            val sb = StringBuilder(size * 2)
            for (b in this) {
                val v = b.toInt() and 0xff
                sb.append(chars[v ushr 4]).append(chars[v and 0x0f])
            }
            return sb.toString()
        }
    }
}
