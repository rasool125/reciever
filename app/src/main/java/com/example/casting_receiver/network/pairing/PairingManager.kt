package com.example.casting_receiver.network.pairing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class PairingCode(
    val code: String,
    val issuedAtMs: Long,
    val expiresAtMs: Long,
)

data class TrustedDevice(
    val clientId: String,
    val deviceName: String,
    val tokenHash: String,
    val pairedAtMs: Long,
    val lastSeenMs: Long,
)

enum class CodeCheck { VALID, INVALID, EXPIRED, LOCKED }

interface PairingManager {
    val currentCode: StateFlow<PairingCode>
    val trustedDevices: Flow<List<TrustedDevice>>

    fun rotateCode()
    fun setCodeLifetime(lifetimeMs: Long)

    suspend fun runCodeRotation()

    fun checkCode(candidate: String): CodeCheck
    suspend fun issueToken(clientId: String, deviceName: String): String
    suspend fun validateToken(clientId: String, token: String): Boolean
    suspend fun revoke(clientId: String)
    suspend fun revokeAll()
}
interface TrustedDeviceStore {
    val devices: Flow<List<TrustedDevice>>
    suspend fun getAll(): List<TrustedDevice>
    suspend fun upsert(device: TrustedDevice)
    suspend fun remove(clientId: String)
    suspend fun clear()
}
