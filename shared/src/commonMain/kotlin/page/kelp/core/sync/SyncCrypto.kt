package page.kelp.core.sync

import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.json.Json
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.platform.aesGcmDecrypt
import page.kelp.core.platform.aesGcmEncrypt
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.platform.generateSecureRandomBytes
import page.kelp.core.platform.gzipCompress
import page.kelp.core.platform.gzipDecompress
import page.kelp.core.platform.sha256Bytes
import page.kelp.core.platform.sha256Hex
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

data class SyncVaultMaterial(
    val syncKeyBase64Url: String,
    val syncKeyBytes: ByteArray,
    val vaultId: String,
    val authToken: String,
    val lanGroupHash: String,
    val encKey256: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SyncVaultMaterial) return false
        return syncKeyBase64Url == other.syncKeyBase64Url && vaultId == other.vaultId
    }

    override fun hashCode(): Int = 31 * syncKeyBase64Url.hashCode() + vaultId.hashCode()
}

sealed class ParsedPairingInput {
    data class DirectPairing(val info: SyncPairingInfo) : ParsedPairingInput()
    data class ShortRelayCode(val normalizedCode: String) : ParsedPairingInput()
    data class Invalid(val reason: String) : ParsedPairingInput()
}

/**
 * Zero-knowledge End-to-End Encryption (AES-256-GCM + GZIP) and key derivation for KELP Sync.
 *
 * The 256-bit `syncKey` never leaves the user's paired devices. Domain-separated SHA-256 hashes
 * derive `vaultId` (public storage bucket), `authToken` (relay write/read bearer token),
 * `lanGroupHash` (unauthenticated LAN beacon tag), and `encKey256` (local-only AES-256-GCM key).
 */
@OptIn(ExperimentalEncodingApi::class)
object SyncCrypto {

    private val json: Json = StremioAddonClient.DefaultStremioJson
    private val b64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
    private const val SHORT_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun generateSyncKeyBase64Url(): String =
        b64.encode(generateSecureRandomBytes(32))

    fun generateDeviceId(): String {
        val bytes = generateSecureRandomBytes(12)
        return "dev_${b64.encode(bytes)}"
    }

    fun generateShortPairCode(): String {
        val rand = generateSecureRandomBytes(6)
        val raw = CharArray(6) { idx ->
            SHORT_CODE_ALPHABET[(rand[idx].toInt() and 0xFF) % SHORT_CODE_ALPHABET.length]
        }.concatToString()
        return "${raw.substring(0, 3)}-${raw.substring(3, 6)}"
    }

    fun normalizeShortPairCode(input: String): String =
        input.uppercase().filter { it in SHORT_CODE_ALPHABET }

    fun deriveVaultMaterial(syncKeyBase64Url: String): SyncVaultMaterial {
        val trimmed = syncKeyBase64Url.trim()
        val keyBytes = b64.decode(trimmed)
        require(keyBytes.size == 32) { KelpI18n.current.syncCryptoErrKeyLen }

        val vaultId = sha256Hex("kelp-sync-v1:vault:$trimmed").take(32)
        val authToken = sha256Hex("kelp-sync-v1:auth:$trimmed")
        val lanGroupHash = sha256Hex("kelp-sync-v1:lan:$trimmed").take(16)
        val encKey = sha256Bytes("kelp-sync-v1:enc:$trimmed".encodeToByteArray())

        return SyncVaultMaterial(
            syncKeyBase64Url = trimmed,
            syncKeyBytes = keyBytes,
            vaultId = vaultId,
            authToken = authToken,
            lanGroupHash = lanGroupHash,
            encKey256 = encKey
        )
    }

    /**
     * Computes a deterministic content fingerprint of [document] ignoring its volatile
     * `generatedAtEpochMs` timestamp so unchanged sync states never trigger redundant uploads.
     */
    fun computeDocumentContentHash(document: KelpSyncDocument): String {
        val canonical = document.copy(generatedAtEpochMs = 0L)
        val encoded = json.encodeToString(KelpSyncDocument.serializer(), canonical)
        return sha256Hex("kelp-sync-doc-v1:$encoded")
    }

    fun encryptDocument(
        document: KelpSyncDocument,
        material: SyncVaultMaterial
    ): EncryptedSyncEnvelope {
        val jsonBytes = json.encodeToString(KelpSyncDocument.serializer(), document).encodeToByteArray()
        val compressed = gzipCompress(jsonBytes)
        val iv96 = generateSecureRandomBytes(12)
        val aad = "${material.vaultId}:${document.sourceDeviceId}".encodeToByteArray()
        val ciphertext = aesGcmEncrypt(
            key256 = material.encKey256,
            iv96 = iv96,
            plaintext = compressed,
            aad = aad
        )
        return EncryptedSyncEnvelope(
            version = 1,
            vaultId = material.vaultId,
            deviceId = document.sourceDeviceId,
            deviceName = document.sourceDeviceName,
            platform = document.sourcePlatform,
            ivBase64Url = b64.encode(iv96),
            ciphertextBase64Url = b64.encode(ciphertext),
            updatedAtEpochMs = document.generatedAtEpochMs
        )
    }

    fun decryptDocument(
        envelope: EncryptedSyncEnvelope,
        material: SyncVaultMaterial
    ): KelpSyncDocument {
        require(envelope.vaultId == material.vaultId) { KelpI18n.current.syncCryptoErrVaultMismatch }
        val iv96 = b64.decode(envelope.ivBase64Url)
        val ciphertext = b64.decode(envelope.ciphertextBase64Url)
        val aad = "${material.vaultId}:${envelope.deviceId}".encodeToByteArray()
        val compressed = aesGcmDecrypt(
            key256 = material.encKey256,
            iv96 = iv96,
            ciphertextWithTag = ciphertext,
            aad = aad
        )
        val jsonText = gzipDecompress(compressed).decodeToString()
        return json.decodeFromString(KelpSyncDocument.serializer(), jsonText)
    }

    fun encryptRemoteOpen(
        command: RemoteOpenCommand,
        senderDeviceId: String,
        material: SyncVaultMaterial
    ): EncryptedRemoteOpenEnvelope {
        val plaintext = json.encodeToString(RemoteOpenCommand.serializer(), command).encodeToByteArray()
        val iv96 = generateSecureRandomBytes(12)
        val aad = "remote-open:${material.vaultId}".encodeToByteArray()
        val ciphertext = aesGcmEncrypt(material.encKey256, iv96, plaintext, aad)
        return EncryptedRemoteOpenEnvelope(
            vaultId = material.vaultId,
            senderDeviceId = senderDeviceId,
            ivBase64Url = b64.encode(iv96),
            ciphertextBase64Url = b64.encode(ciphertext),
            sentAtEpochMs = command.sentAtEpochMs.takeIf { it > 0L } ?: currentTimeMillis()
        )
    }

    fun decryptRemoteOpen(
        envelope: EncryptedRemoteOpenEnvelope,
        material: SyncVaultMaterial
    ): RemoteOpenCommand {
        require(envelope.vaultId == material.vaultId) { KelpI18n.current.syncCryptoErrVaultMismatch }
        val iv96 = b64.decode(envelope.ivBase64Url)
        val ciphertext = b64.decode(envelope.ciphertextBase64Url)
        val aad = "remote-open:${material.vaultId}".encodeToByteArray()
        val plaintext = aesGcmDecrypt(material.encKey256, iv96, ciphertext, aad)
        return json.decodeFromString(RemoteOpenCommand.serializer(), plaintext.decodeToString())
    }

    fun encryptShortPairDrop(
        info: SyncPairingInfo,
        shortCode: String
    ): EncryptedShortPairDrop {
        val norm = normalizeShortPairCode(shortCode)
        require(norm.length == 6) { KelpI18n.current.syncCryptoErrCodeLen }
        val key = sha256Bytes("kelp-pair-v1:enc:$norm".encodeToByteArray())
        val iv96 = generateSecureRandomBytes(12)
        val plaintext = json.encodeToString(SyncPairingInfo.serializer(), info).encodeToByteArray()
        val ciphertext = aesGcmEncrypt(key, iv96, plaintext, norm.encodeToByteArray())
        return EncryptedShortPairDrop(
            ivBase64Url = b64.encode(iv96),
            ciphertextBase64Url = b64.encode(ciphertext),
            createdAtEpochMs = currentTimeMillis()
        )
    }

    fun decryptShortPairDrop(
        drop: EncryptedShortPairDrop,
        shortCode: String
    ): SyncPairingInfo {
        val norm = normalizeShortPairCode(shortCode)
        val key = sha256Bytes("kelp-pair-v1:enc:$norm".encodeToByteArray())
        val iv96 = b64.decode(drop.ivBase64Url)
        val ciphertext = b64.decode(drop.ciphertextBase64Url)
        val plaintext = aesGcmDecrypt(key, iv96, ciphertext, norm.encodeToByteArray())
        return json.decodeFromString(SyncPairingInfo.serializer(), plaintext.decodeToString())
    }

    fun shortPairDropId(shortCode: String): String {
        val norm = normalizeShortPairCode(shortCode)
        return sha256Hex("kelp-pair-v1:slot:$norm").take(24)
    }

    fun buildPairingQrUri(info: SyncPairingInfo): String {
        val params = buildList {
            add("v=1")
            add("key=${info.syncKeyBase64Url.encodeURLParameter()}")
            val normalizedRelay = info.relayBaseUrl.trimEnd('/')
            if (normalizedRelay.isNotBlank() && normalizedRelay != SyncConfig.DEFAULT_RELAY_BASE_URL) {
                add("relay=${normalizedRelay.encodeURLParameter()}")
            }
            if (!info.lanHost.isNullOrBlank() && info.lanPort > 0) {
                add("host=${info.lanHost.encodeURLParameter()}")
                add("port=${info.lanPort}")
            }
            if (!info.senderName.isNullOrBlank()) {
                add("name=${info.senderName.take(20).encodeURLParameter()}")
            }
            val platCode = when (info.senderPlatform) {
                SyncPlatformKind.ANDROID_TV -> "tv"
                SyncPlatformKind.ANDROID_MOBILE -> "mob"
                SyncPlatformKind.DESKTOP -> "pc"
            }
            add("p=$platCode")
        }
        return "kelp://pair?${params.joinToString("&")}"
    }

    fun parsePairingInput(rawInput: String): ParsedPairingInput {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            return ParsedPairingInput.Invalid(KelpI18n.current.syncCryptoErrEmptyInput)
        }

        if (trimmed.startsWith("kelp://pair?", ignoreCase = true)) {
            val query = trimmed.substringAfter('?')
            val params = query.split('&').mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) null
                else part.substring(0, eq).lowercase() to part.substring(eq + 1).decodeURLQueryComponent()
            }.toMap()
            val key = params["key"]?.trim().orEmpty()
            val validKey = runCatching { b64.decode(key).size == 32 }.getOrDefault(false)
            if (!validKey) {
                return ParsedPairingInput.Invalid(KelpI18n.current.syncCryptoErrInvalidQrKey)
            }
            val relay = params["relay"]?.trim()?.takeIf { it.isNotBlank() } ?: SyncConfig.DEFAULT_RELAY_BASE_URL
            val host = params["host"]?.trim()?.takeIf { it.isNotBlank() }
            val port = params["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 0
            val name = params["name"]?.trim()?.takeIf { it.isNotBlank() }
            val platform = when (params["p"]?.trim()?.lowercase()) {
                "tv", "android_tv" -> SyncPlatformKind.ANDROID_TV
                "mob", "mobile", "android_mobile" -> SyncPlatformKind.ANDROID_MOBILE
                else -> SyncPlatformKind.DESKTOP
            }
            return ParsedPairingInput.DirectPairing(
                SyncPairingInfo(
                    syncKeyBase64Url = key,
                    relayBaseUrl = relay.trimEnd('/'),
                    lanHost = host,
                    lanPort = port,
                    senderName = name,
                    senderPlatform = platform
                )
            )
        }

        // Direct 256-bit Base64Url key (43 chars)
        val compact = trimmed.replace("\\s+".toRegex(), "")
        if (compact.length in 42..46) {
            val decoded = runCatching { b64.decode(compact) }.getOrNull()
            if (decoded != null && decoded.size == 32) {
                return ParsedPairingInput.DirectPairing(
                    SyncPairingInfo(syncKeyBase64Url = compact)
                )
            }
        }

        // Short 6-character relay pair code (e.g. "A7K-9M2" or "A7K9M2")
        val normalizedShort = normalizeShortPairCode(trimmed)
        if (normalizedShort.length == 6 && trimmed.length <= 12) {
            return ParsedPairingInput.ShortRelayCode(normalizedShort)
        }

        return ParsedPairingInput.Invalid(KelpI18n.current.syncCryptoErrUnrecognized)
    }
}
