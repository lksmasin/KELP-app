package page.kelp.core.sync

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import page.kelp.core.addon.StremioAddonClient

@Serializable
data class RelayDeviceSummary(
    val deviceId: String,
    val etag: String = "",
    val updatedAtEpochMs: Long = 0L
)

@Serializable
data class RelayDevicesResponse(
    val devices: List<RelayDeviceSummary> = emptyList()
)

sealed class RelayListDevicesResult {
    data class Success(val devices: List<RelayDeviceSummary>, val indexEtag: String?) : RelayListDevicesResult()
    data object NotModified : RelayListDevicesResult()
    data object Error : RelayListDevicesResult()
}

/**
 * HTTP client for the Zero-Knowledge KELP Sync Relay (Cloudflare Worker + KV).
 *
 * All payloads are encrypted/decrypted locally via [SyncCrypto] before touching the network;
 * the relay only sees opaque [EncryptedSyncEnvelope] / [EncryptedShortPairDrop] ciphertext.
 */
class RelaySyncClient(
    private val httpClient: HttpClient,
    private val json: Json = StremioAddonClient.DefaultStremioJson
) {
    suspend fun listVaultDevicesConditional(
        relayBaseUrl: String,
        material: SyncVaultMaterial,
        ifNoneMatch: String? = null
    ): RelayListDevicesResult = runCatching {
        val base = relayBaseUrl.trimEnd('/')
        val resp = httpClient.get("$base/v1/vault/${material.vaultId}/devices") {
            header(HEADER_AUTH, material.authToken)
            if (!ifNoneMatch.isNullOrBlank()) {
                header(HttpHeaders.IfNoneMatch, ifNoneMatch)
            }
        }
        if (resp.status == HttpStatusCode.NotModified) {
            return@runCatching RelayListDevicesResult.NotModified
        }
        if (!resp.status.isSuccess()) return@runCatching RelayListDevicesResult.Error
        val parsed = json.decodeFromString(RelayDevicesResponse.serializer(), resp.bodyAsText())
        RelayListDevicesResult.Success(
            devices = parsed.devices,
            indexEtag = resp.headers[HttpHeaders.ETag]
        )
    }.getOrDefault(RelayListDevicesResult.Error)

    suspend fun listVaultDevices(
        relayBaseUrl: String,
        material: SyncVaultMaterial
    ): List<RelayDeviceSummary>? = when (val res = listVaultDevicesConditional(relayBaseUrl, material, null)) {
        is RelayListDevicesResult.Success -> res.devices
        else -> null
    }

    suspend fun downloadDeviceEnvelope(
        relayBaseUrl: String,
        material: SyncVaultMaterial,
        deviceId: String
    ): Pair<EncryptedSyncEnvelope, String?>? = runCatching {
        val base = relayBaseUrl.trimEnd('/')
        val resp = httpClient.get("$base/v1/vault/${material.vaultId}/devices/$deviceId") {
            header(HEADER_AUTH, material.authToken)
        }
        if (!resp.status.isSuccess()) return@runCatching null
        val envelope = json.decodeFromString(EncryptedSyncEnvelope.serializer(), resp.bodyAsText())
        val etag = resp.headers[HttpHeaders.ETag]
        envelope to etag
    }.getOrNull()

    suspend fun uploadDeviceEnvelope(
        relayBaseUrl: String,
        material: SyncVaultMaterial,
        envelope: EncryptedSyncEnvelope
    ): Boolean = runCatching {
        val base = relayBaseUrl.trimEnd('/')
        val resp = httpClient.put("$base/v1/vault/${material.vaultId}/devices/${envelope.deviceId}") {
            header(HEADER_AUTH, material.authToken)
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(EncryptedSyncEnvelope.serializer(), envelope))
        }
        resp.status.isSuccess()
    }.getOrDefault(false)

    suspend fun deleteDeviceEnvelope(
        relayBaseUrl: String,
        material: SyncVaultMaterial,
        deviceId: String
    ): Boolean = runCatching {
        val base = relayBaseUrl.trimEnd('/')
        val resp = httpClient.delete("$base/v1/vault/${material.vaultId}/devices/$deviceId") {
            header(HEADER_AUTH, material.authToken)
        }
        resp.status.isSuccess() || resp.status == HttpStatusCode.NotFound
    }.getOrDefault(false)

    suspend fun depositShortPairCode(
        relayBaseUrl: String,
        info: SyncPairingInfo
    ): String? {
        val shortCode = SyncCrypto.generateShortPairCode()
        val slotId = SyncCrypto.shortPairDropId(shortCode)
        val drop = SyncCrypto.encryptShortPairDrop(info, shortCode)
        val ok = runCatching {
            val base = relayBaseUrl.trimEnd('/')
            val resp = httpClient.post("$base/v1/pair/$slotId") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(EncryptedShortPairDrop.serializer(), drop))
            }
            resp.status.isSuccess()
        }.getOrDefault(false)
        return if (ok) shortCode else null
    }

    suspend fun claimShortPairCode(
        relayBaseUrl: String,
        shortCode: String
    ): SyncPairingInfo? = runCatching {
        val slotId = SyncCrypto.shortPairDropId(shortCode)
        val base = relayBaseUrl.trimEnd('/')
        val resp = httpClient.get("$base/v1/pair/$slotId")
        if (!resp.status.isSuccess()) return@runCatching null
        val drop = json.decodeFromString(EncryptedShortPairDrop.serializer(), resp.bodyAsText())
        SyncCrypto.decryptShortPairDrop(drop, shortCode)
    }.getOrNull()

    companion object {
        const val HEADER_AUTH = "X-Kelp-Auth"
    }
}
