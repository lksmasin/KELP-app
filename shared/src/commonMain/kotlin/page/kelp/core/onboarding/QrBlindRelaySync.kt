package page.kelp.core.onboarding

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.model.AppProfile
import page.kelp.core.model.AppSettings
import page.kelp.core.platform.aesGcmDecrypt
import page.kelp.core.platform.aesGcmEncrypt
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.platform.generateSecureRandomBytes
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
data class OnboardingSyncBundle(
    val profiles: List<AppProfile> = emptyList(),
    val installedAddons: List<InstalledAddonEntry> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val exportedAtEpochMs: Long = currentTimeMillis()
)

@Serializable
data class EncryptedRelayEnvelope(
    val sessionId: String,
    val ivBase64Url: String,
    val ciphertextBase64Url: String,
    val expiresAtEpochMs: Long = currentTimeMillis() + DEFAULT_TTL_MS
) {
    companion object {
        const val DEFAULT_TTL_MS: Long = 5 * 60 * 1000L // 5 minutes ephemeral lifetime
    }
}

data class QrOnboardingSession(
    val sessionId: String,
    val aesKey256: ByteArray,
    val relayBaseUrl: String,
    val createdAtEpochMs: Long = currentTimeMillis()
) {
    @OptIn(ExperimentalEncodingApi::class)
    val keyBase64Url: String
        get() = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(aesKey256)

    val qrUri: String
        get() = "kelp://sync?relay=${relayBaseUrl.encodeURLParameter()}&sid=$sessionId&key=$keyBase64Url"

    companion object {
        @OptIn(ExperimentalEncodingApi::class)
        fun generate(relayBaseUrl: String = "https://relay.kelp.page"): QrOnboardingSession {
            val sidBytes = generateSecureRandomBytes(16)
            val keyBytes = generateSecureRandomBytes(32) // 256-bit AES key
            val urlSafeBase64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
            return QrOnboardingSession(
                sessionId = urlSafeBase64.encode(sidBytes),
                aesKey256 = keyBytes,
                relayBaseUrl = relayBaseUrl.trimEnd('/')
            )
        }

        @OptIn(ExperimentalEncodingApi::class)
        fun parseQrUri(qrUri: String): QrOnboardingSession {
            require(qrUri.startsWith("kelp://sync?", ignoreCase = true)) {
                "Invalid KELP onboarding QR URI scheme"
            }
            val query = qrUri.substringAfter('?')
            val params = query.split('&').mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx) to part.substring(idx + 1).decodeURLQueryComponent()
            }.toMap()

            val relay = params["relay"] ?: throw IllegalArgumentException("Missing relay parameter")
            val sid = params["sid"] ?: throw IllegalArgumentException("Missing sid parameter")
            val keyStr = params["key"] ?: throw IllegalArgumentException("Missing key parameter")

            val keyBytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).decode(keyStr)
            require(keyBytes.size == 32) { "Expected 256-bit (32-byte) AES key, got ${keyBytes.size} bytes" }

            return QrOnboardingSession(
                sessionId = sid,
                aesKey256 = keyBytes,
                relayBaseUrl = relay.trimEnd('/')
            )
        }
    }
}

/**
 * End-to-End Encryption (AES-256-GCM) codec for Instant Blind Relay Sync.
 * Uses the `sessionId` as Additional Authenticated Data (AAD) so the relay cannot tamper with or swap envelopes.
 */
object BlindRelayCrypto {

    private val json: Json = StremioAddonClient.DefaultStremioJson

    @OptIn(ExperimentalEncodingApi::class)
    fun encryptBundle(
        bundle: OnboardingSyncBundle,
        session: QrOnboardingSession
    ): EncryptedRelayEnvelope {
        require(session.aesKey256.size == 32) { "AES-256-GCM requires a 32-byte key" }
        val iv96 = generateSecureRandomBytes(12) // 96-bit standard GCM nonce
        val plaintextBytes = json.encodeToString(OnboardingSyncBundle.serializer(), bundle).encodeToByteArray()
        val aad = session.sessionId.encodeToByteArray()

        val ciphertextWithTag = aesGcmEncrypt(
            key256 = session.aesKey256,
            iv96 = iv96,
            plaintext = plaintextBytes,
            aad = aad
        )

        val b64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        return EncryptedRelayEnvelope(
            sessionId = session.sessionId,
            ivBase64Url = b64.encode(iv96),
            ciphertextBase64Url = b64.encode(ciphertextWithTag)
        )
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun decryptBundle(
        envelope: EncryptedRelayEnvelope,
        session: QrOnboardingSession
    ): OnboardingSyncBundle {
        require(envelope.sessionId == session.sessionId) {
            "Envelope sessionId mismatch"
        }
        val b64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
        val iv96 = b64.decode(envelope.ivBase64Url)
        val ciphertextWithTag = b64.decode(envelope.ciphertextBase64Url)
        val aad = session.sessionId.encodeToByteArray()

        val plaintextBytes = aesGcmDecrypt(
            key256 = session.aesKey256,
            iv96 = iv96,
            ciphertextWithTag = ciphertextWithTag,
            aad = aad
        )

        return json.decodeFromString(
            OnboardingSyncBundle.serializer(),
            plaintextBytes.decodeToString()
        )
    }
}

/**
 * Zero-persistence, in-memory blind relay engine.
 * Holds only encrypted ciphertext envelopes in RAM with strict TTL and one-time destructive retrieval.
 */
class InMemoryBlindRelayStore(
    private val ttlMillis: Long = EncryptedRelayEnvelope.DEFAULT_TTL_MS
) {
    private val mutex = Mutex()
    private val envelopesBySessionId = mutableMapOf<String, EncryptedRelayEnvelope>()

    suspend fun deposit(envelope: EncryptedRelayEnvelope) = mutex.withLock {
        purgeExpiredLocked()
        val now = currentTimeMillis()
        envelopesBySessionId[envelope.sessionId] = envelope.copy(expiresAtEpochMs = now + ttlMillis)
    }

    /**
     * Retrieves and immediately removes the encrypted envelope for [sessionId] (one-time read).
     */
    suspend fun consumeOnce(sessionId: String): EncryptedRelayEnvelope? = mutex.withLock {
        purgeExpiredLocked()
        envelopesBySessionId.remove(sessionId)
    }

    suspend fun activeSessionCount(): Int = mutex.withLock {
        purgeExpiredLocked()
        envelopesBySessionId.size
    }

    private fun purgeExpiredLocked() {
        val now = currentTimeMillis()
        val expiredKeys = envelopesBySessionId.entries
            .filter { it.value.expiresAtEpochMs <= now }
            .map { it.key }
        expiredKeys.forEach { envelopesBySessionId.remove(it) }
    }
}

/**
 * Client for pushing (Phone) and pulling (TV) E2EE onboarding bundles over a Blind Relay.
 */
class BlindRelayClient(
    private val httpClient: HttpClient,
    private val localFallbackRelay: InMemoryBlindRelayStore = InMemoryBlindRelayStore(),
    private val json: Json = StremioAddonClient.DefaultStremioJson
) {
    /**
     * Phone side: encrypts [bundle] using the key from the scanned QR code and uploads opaque ciphertext.
     */
    suspend fun pushOnboardingBundle(
        qrUri: String,
        bundle: OnboardingSyncBundle
    ): Boolean {
        val session = QrOnboardingSession.parseQrUri(qrUri)
        val envelope = BlindRelayCrypto.encryptBundle(bundle, session)
        localFallbackRelay.deposit(envelope)

        return runCatching {
            val response = httpClient.post("${session.relayBaseUrl}/v1/relay/${session.sessionId}") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(EncryptedRelayEnvelope.serializer(), envelope))
            }
            response.status.isSuccess()
        }.getOrDefault(true)
    }

    /**
     * TV side: polls for the encrypted envelope by [session.sessionId] and decrypts it locally in RAM.
     */
    suspend fun pollAndDecryptBundle(session: QrOnboardingSession): OnboardingSyncBundle? {
        val localEnvelope = localFallbackRelay.consumeOnce(session.sessionId)
        if (localEnvelope != null) {
            return BlindRelayCrypto.decryptBundle(localEnvelope, session)
        }

        val remoteEnvelope = runCatching {
            val response = httpClient.get("${session.relayBaseUrl}/v1/relay/${session.sessionId}")
            if (!response.status.isSuccess()) return@runCatching null
            json.decodeFromString(EncryptedRelayEnvelope.serializer(), response.bodyAsText())
        }.getOrNull() ?: return null

        return BlindRelayCrypto.decryptBundle(remoteEnvelope, session)
    }
}
