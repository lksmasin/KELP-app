package page.kelp.core.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import page.kelp.core.addon.InstalledAddonEntry
import page.kelp.core.model.AppProfile
import page.kelp.core.model.LiveTvSource
import page.kelp.core.model.MediaList
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.WatchedItem

@Serializable
enum class SyncPlatformKind {
    @SerialName("ANDROID_TV")
    ANDROID_TV,

    @SerialName("ANDROID_MOBILE")
    ANDROID_MOBILE,

    @SerialName("DESKTOP")
    DESKTOP;

    fun localizedLabel(strings: page.kelp.core.i18n.KelpStrings = page.kelp.core.i18n.KelpI18n.current): String = when (this) {
        ANDROID_TV -> strings.syncPlatformTv
        ANDROID_MOBILE -> strings.syncPlatformMobile
        DESKTOP -> strings.syncPlatformDesktop
    }

    val displayLabel: String
        get() = localizedLabel()

    companion object {
        fun fromWireName(raw: String?): SyncPlatformKind = when (raw?.uppercase()) {
            "ANDROID_MOBILE", "MOBILE" -> ANDROID_MOBILE
            "ANDROID_TV", "TV" -> ANDROID_TV
            else -> DESKTOP
        }
    }
}

@Serializable
data class SyncConfig(
    val enabled: Boolean = false,
    val deviceId: String = "",
    val deviceName: String = "",
    val syncKeyBase64Url: String = "",
    val relayBaseUrl: String = DEFAULT_RELAY_BASE_URL,
    val lanSyncEnabled: Boolean = true,
    val remoteRelayEnabled: Boolean = true,
    val syncAddons: Boolean = true,
    val syncLiveTv: Boolean = true,
    val syncSettings: Boolean = true,
    val allowRemoteOpen: Boolean = true,
    val lastSyncEpochMs: Long = 0L,
    val lastSyncSummary: String = "",
    val lastUploadedContentHash: String = "",
    val lastUploadedEpochMs: Long = 0L,
    val lastIndexEtag: String = ""
) {
    val isConfigured: Boolean
        get() = enabled && syncKeyBase64Url.isNotBlank() && deviceId.isNotBlank()

    companion object {
        const val DEFAULT_RELAY_BASE_URL = "https://relay.kelp.page"
    }
}

object SyncEntityType {
    const val PROFILE = "PROFILE"
    const val WATCHED = "WATCHED"
    const val COLLECTION = "COLLECTION"
    const val COLLECTION_ITEM = "COLLECTION_ITEM"
    const val ADDON = "ADDON"
    const val LIVE_TV_SOURCE = "LIVE_TV_SOURCE"
}

@Serializable
data class SyncTombstone(
    val entityType: String,
    val profileId: String,
    val entityKey: String,
    val deletedAtEpochMs: Long
)

@Serializable
data class SyncPeerInfo(
    val deviceId: String,
    val name: String,
    val platform: SyncPlatformKind = SyncPlatformKind.DESKTOP,
    val lastHost: String? = null,
    val lastPort: Int = 0,
    val lastSeenEpochMs: Long = 0L,
    val lastSyncedEpochMs: Long = 0L,
    val isOnlineOnLan: Boolean = false
)

@Serializable
data class SyncCollectionItemRecord(
    val listId: String,
    val addedAtEpochMs: Long,
    val summary: MediaSummary
)

@Serializable
data class SyncProfileSnapshot(
    val profile: AppProfile,
    val updatedAtEpochMs: Long = profile.createdAtEpochMs,
    val watchedItems: List<WatchedItem> = emptyList(),
    val mediaLists: List<MediaList> = emptyList(),
    val listItems: List<SyncCollectionItemRecord> = emptyList(),
    val addons: List<InstalledAddonEntry> = emptyList(),
    val hiddenUpNextKeys: Set<String> = emptySet()
)

@Serializable
data class SyncSharedSettings(
    val updatedAtEpochMs: Long = 0L,
    val language: String = "cs-CZ",
    val subtitleFontSizeSp: Int = 24,
    val subtitleColorHex: String = "#FFFFFF",
    val subtitleBgColorHex: String = "#000000",
    val subtitleBgOpacity: Float = 0.65f,
    val subtitleFontWeight: String = "bold",
    val subtitleBottomOffsetDp: Int = 48,
    val subtitleEncoding: String = "auto",
    val p2pMode: String = "embedded",
    val torrServerUrl: String = "",
    val skipIntroEnabled: Boolean = true,
    val upNextPopupEnabled: Boolean = true,
    val autoPlayNextEpisodeEnabled: Boolean = true
)

@Serializable
data class KelpSyncDocument(
    val schemaVersion: Int = 1,
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val sourcePlatform: SyncPlatformKind,
    val generatedAtEpochMs: Long,
    val profiles: List<SyncProfileSnapshot> = emptyList(),
    val liveTvSources: List<LiveTvSource> = emptyList(),
    val liveTvUpdatedAtEpochMs: Long = 0L,
    val sharedSettings: SyncSharedSettings = SyncSharedSettings(),
    val tombstones: List<SyncTombstone> = emptyList()
)

@Serializable
data class EncryptedSyncEnvelope(
    val version: Int = 1,
    val vaultId: String,
    val deviceId: String,
    val deviceName: String = "",
    val platform: SyncPlatformKind = SyncPlatformKind.DESKTOP,
    val ivBase64Url: String,
    val ciphertextBase64Url: String,
    val updatedAtEpochMs: Long
)

@Serializable
data class RemoteOpenCommand(
    val summary: MediaSummary,
    val seasonNumber: Int = 1,
    val episodeNumber: Int = 1,
    val autoOpenStreams: Boolean = false,
    val senderDeviceName: String = "",
    val sentAtEpochMs: Long = 0L
)

@Serializable
data class EncryptedRemoteOpenEnvelope(
    val vaultId: String,
    val senderDeviceId: String,
    val ivBase64Url: String,
    val ciphertextBase64Url: String,
    val sentAtEpochMs: Long
)

@Serializable
data class SyncPairingInfo(
    val syncKeyBase64Url: String,
    val relayBaseUrl: String = SyncConfig.DEFAULT_RELAY_BASE_URL,
    val lanHost: String? = null,
    val lanPort: Int = 0,
    val senderName: String? = null,
    val senderPlatform: SyncPlatformKind = SyncPlatformKind.DESKTOP
)

@Serializable
data class EncryptedShortPairDrop(
    val ivBase64Url: String,
    val ciphertextBase64Url: String,
    val createdAtEpochMs: Long
)

enum class SyncRunState {
    DISABLED,
    IDLE,
    SYNCING,
    SUCCESS,
    ERROR
}

data class SyncStatusUiState(
    val runState: SyncRunState = SyncRunState.DISABLED,
    val statusText: String = page.kelp.core.i18n.KelpI18n.current.syncDisabled,
    val lastSyncEpochMs: Long = 0L,
    val lanPort: Int = 0,
    val lanIps: List<String> = emptyList(),
    val activeShortPairCode: String? = null,
    val activeShortPairCodeExpiresAtMs: Long = 0L,
    val lastError: String? = null
)
