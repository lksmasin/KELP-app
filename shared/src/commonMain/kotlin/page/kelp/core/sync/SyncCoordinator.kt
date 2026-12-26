package page.kelp.core.sync

import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.model.LiveTvSource
import page.kelp.core.model.MediaSummary
import page.kelp.core.platform.currentPlatformKind
import page.kelp.core.platform.currentTimeMillis
import page.kelp.core.platform.defaultSyncDeviceName
import page.kelp.core.platform.getLocalLanIpv4Addresses
import page.kelp.core.storage.KelpStorageRepository

/**
 * Orchestrates Hybrid Zero-Knowledge Synchronization across Android Mobile, Android TV, and Desktop:
 * 1. LAN P2P Sync (UDP discovery + embedded HTTP/1.1 ServerSocket + AES-256-GCM + Remote Open "Přehrát na TV")
 * 2. Quota-Optimized Zero-Knowledge Relay Sync (Cloudflare Worker + KV v3 single-key index,
 *    canonical content-hash dirty tracking so idle polls make 0 KV writes, `If-None-Match` 304 support,
 *    and 6-char pairing codes).
 */
class SyncCoordinator(
    private val scope: CoroutineScope,
    private val storage: KelpStorageRepository,
    private val httpClient: HttpClient,
    private val liveTvSourcesProvider: () -> Pair<List<LiveTvSource>, Long>,
    private val sharedSettingsProvider: () -> SyncSharedSettings,
    private val onRemoteLiveTvSourcesApplied: (List<LiveTvSource>, Long) -> Unit,
    private val onRemoteSharedSettingsApplied: (SyncSharedSettings) -> Unit,
    private val onAddonsReloadRequested: () -> Unit,
    private val isPlaybackActiveProvider: () -> Boolean = { false },
    private val lanTransport: LanSyncTransport = createPlatformLanSyncTransport(),
    private val json: Json = StremioAddonClient.DefaultStremioJson
) {
    private val relayClient = RelaySyncClient(httpClient = httpClient, json = json)
    private val syncMutex = Mutex()

    private val _config = MutableStateFlow(loadOrInitConfig())
    val config: StateFlow<SyncConfig> = _config.asStateFlow()

    private val _peers = MutableStateFlow<List<SyncPeerInfo>>(storage.loadSyncPeers())
    val peers: StateFlow<List<SyncPeerInfo>> = _peers.asStateFlow()

    // Ephemeral LAN peer discovered from a QR/short-code payload before the first handshake reveals its real deviceId.
    // Kept strictly in memory so ghost `lan_*` entries are never persisted in SQLite.
    private var pendingBootstrapPeer: SyncPeerInfo? = null

    private val _status = MutableStateFlow(
        SyncStatusUiState(
            runState = if (_config.value.isConfigured) SyncRunState.IDLE else SyncRunState.DISABLED,
            statusText = if (_config.value.isConfigured) {
                _config.value.lastSyncSummary.ifBlank { KelpI18n.current.syncReady }
            } else {
                KelpI18n.current.syncDisabled
            },
            lastSyncEpochMs = _config.value.lastSyncEpochMs,
            lanIps = getLocalLanIpv4Addresses()
        )
    )
    val status: StateFlow<SyncStatusUiState> = _status.asStateFlow()

    private val _incomingRemoteOpen = MutableStateFlow<RemoteOpenCommand?>(null)
    val incomingRemoteOpen: StateFlow<RemoteOpenCommand?> = _incomingRemoteOpen.asStateFlow()

    private var serverHandle: LanSyncServerHandle? = null
    private var autoSyncJob: Job? = null
    private var periodicSyncJob: Job? = null

    private fun loadOrInitConfig(): SyncConfig {
        val raw = storage.getCachedMetadata(SYNC_CONFIG_CACHE_KEY)
        val parsed = raw?.let {
            runCatching { json.decodeFromString(SyncConfig.serializer(), it) }.getOrNull()
        }
        if (parsed != null && parsed.deviceId.isNotBlank()) {
            return if (parsed.deviceName.isBlank()) {
                parsed.copy(deviceName = defaultSyncDeviceName())
            } else {
                parsed
            }
        }
        val fresh = SyncConfig(
            enabled = false,
            deviceId = SyncCrypto.generateDeviceId(),
            deviceName = defaultSyncDeviceName()
        )
        persistConfig(fresh)
        return fresh
    }

    private fun persistConfig(cfg: SyncConfig) {
        runCatching {
            storage.putCachedMetadata(
                SYNC_CONFIG_CACHE_KEY,
                json.encodeToString(SyncConfig.serializer(), cfg),
                ttlMillis = 3650L * 24L * 3600L * 1000L
            )
        }
    }

    fun startIfEnabled() {
        val cfg = _config.value
        if (!cfg.isConfigured) return
        ensureLanServerRunning()
        startPeriodicSyncLoop()
        scheduleAutoSync(delayMs = 2_500L)
    }

    fun shutdown() {
        autoSyncJob?.cancel()
        periodicSyncJob?.cancel()
        serverHandle?.stop()
        serverHandle = null
    }

    fun consumeIncomingRemoteOpen() {
        _incomingRemoteOpen.value = null
    }

    fun buildCurrentPairingQrUri(): String? {
        val cfg = _config.value
        if (!cfg.isConfigured) return null
        val lanIp = getLocalLanIpv4Addresses().firstOrNull()
        val info = SyncPairingInfo(
            syncKeyBase64Url = cfg.syncKeyBase64Url,
            relayBaseUrl = cfg.relayBaseUrl,
            lanHost = lanIp,
            lanPort = serverHandle?.boundPort ?: 0,
            senderName = cfg.deviceName,
            senderPlatform = SyncPlatformKind.fromWireName(currentPlatformKind())
        )
        return SyncCrypto.buildPairingQrUri(info)
    }

    fun enableNewSyncGroup(): SyncConfig {
        val current = _config.value
        val key = current.syncKeyBase64Url.ifBlank { SyncCrypto.generateSyncKeyBase64Url() }
        val updated = current.copy(
            enabled = true,
            deviceId = current.deviceId.ifBlank { SyncCrypto.generateDeviceId() },
            deviceName = current.deviceName.ifBlank { defaultSyncDeviceName() },
            syncKeyBase64Url = key,
            lastUploadedContentHash = "",
            lastIndexEtag = ""
        )
        _config.value = updated
        persistConfig(updated)
        ensureLanServerRunning()
        startPeriodicSyncLoop()
        _status.value = _status.value.copy(
            runState = SyncRunState.IDLE,
            statusText = KelpI18n.current.syncStatusEnabledScanQr,
            lanIps = getLocalLanIpv4Addresses(),
            lastError = null
        )
        scheduleAutoSync(delayMs = 1_200L)
        return updated
    }

    fun updateConfig(transform: (SyncConfig) -> SyncConfig) {
        val prev = _config.value
        val next = transform(prev)
        _config.value = next
        persistConfig(next)
        if (!next.enabled) {
            stopTransport()
            _status.value = _status.value.copy(
                runState = SyncRunState.DISABLED,
                statusText = KelpI18n.current.syncDisabled,
                lanPort = 0
            )
        } else {
            if (next.lanSyncEnabled && serverHandle == null) {
                ensureLanServerRunning()
            } else if (!next.lanSyncEnabled && serverHandle != null) {
                serverHandle?.stop()
                serverHandle = null
                _status.value = _status.value.copy(lanPort = 0)
            }
            if (!prev.enabled) {
                startPeriodicSyncLoop()
            }
        }
    }

    fun disconnectSync(clearKey: Boolean = true) {
        stopTransport()
        pendingBootstrapPeer = null
        if (clearKey) {
            storage.clearSyncPeersAndEtags()
            _peers.value = emptyList()
        }
        val updated = _config.value.copy(
            enabled = false,
            syncKeyBase64Url = if (clearKey) "" else _config.value.syncKeyBase64Url,
            lastSyncSummary = "",
            lastUploadedContentHash = if (clearKey) "" else _config.value.lastUploadedContentHash,
            lastIndexEtag = if (clearKey) "" else _config.value.lastIndexEtag
        )
        _config.value = updated
        persistConfig(updated)
        _status.value = SyncStatusUiState(
            runState = SyncRunState.DISABLED,
            statusText = if (clearKey) KelpI18n.current.syncDisconnected else KelpI18n.current.syncPaused,
            lanIps = getLocalLanIpv4Addresses()
        )
    }

    fun removeSyncedDevice(deviceId: String, onDone: (Boolean) -> Unit = {}) {
        val cleanId = deviceId.trim()
        if (cleanId.isBlank()) {
            onDone(false)
            return
        }
        scope.launch {
            val cfg = _config.value
            if (cfg.isConfigured && cfg.remoteRelayEnabled && cfg.relayBaseUrl.isNotBlank()) {
                val material = runCatching { SyncCrypto.deriveVaultMaterial(cfg.syncKeyBase64Url) }.getOrNull()
                if (material != null) {
                    relayClient.deleteDeviceEnvelope(cfg.relayBaseUrl, material, cleanId)
                }
            }
            storage.deleteSyncPeer(cleanId)
            if (pendingBootstrapPeer?.deviceId == cleanId) {
                pendingBootstrapPeer = null
            }
            _peers.value = _peers.value.filterNot { it.deviceId == cleanId }
            val updatedCfg = _config.value.copy(lastIndexEtag = "")
            _config.value = updatedCfg
            persistConfig(updatedCfg)
            onDone(true)
        }
    }

    fun generateShortPairCode(onResult: (String?, String) -> Unit = { _, _ -> }) {
        scope.launch {
            val cfg = if (_config.value.isConfigured) _config.value else enableNewSyncGroup()
            val lanIp = getLocalLanIpv4Addresses().firstOrNull()
            val info = SyncPairingInfo(
                syncKeyBase64Url = cfg.syncKeyBase64Url,
                relayBaseUrl = cfg.relayBaseUrl,
                lanHost = lanIp,
                lanPort = serverHandle?.boundPort ?: 0,
                senderName = cfg.deviceName,
                senderPlatform = SyncPlatformKind.fromWireName(currentPlatformKind())
            )
            val code = relayClient.depositShortPairCode(cfg.relayBaseUrl, info)
            if (code != null) {
                val expiresAt = currentTimeMillis() + 5L * 60L * 1000L
                val s = KelpI18n.current
                _status.value = _status.value.copy(
                    activeShortPairCode = code,
                    activeShortPairCodeExpiresAtMs = expiresAt,
                    statusText = s.syncShortCodeStatus(code),
                    lastError = null
                )
                onResult(code, s.syncShortCodeResult(code))
            } else {
                val msg = KelpI18n.current.syncShortCodeFailed
                _status.value = _status.value.copy(lastError = msg)
                onResult(null, msg)
            }
        }
    }

    fun pairFromQrOrCode(
        rawInput: String,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        scope.launch {
            when (val parsed = SyncCrypto.parsePairingInput(rawInput)) {
                is ParsedPairingInput.Invalid -> {
                    _status.value = _status.value.copy(lastError = parsed.reason)
                    onComplete(false, parsed.reason)
                }

                is ParsedPairingInput.DirectPairing -> {
                    applyPairingInfo(parsed.info)
                    onComplete(true, KelpI18n.current.syncPairedStartingSync)
                    syncNow(manual = true)
                }

                is ParsedPairingInput.ShortRelayCode -> {
                    _status.value = _status.value.copy(
                        runState = SyncRunState.SYNCING,
                        statusText = KelpI18n.current.syncVerifyingCode
                    )
                    val relayBase = _config.value.relayBaseUrl.ifBlank { SyncConfig.DEFAULT_RELAY_BASE_URL }
                    val claimed = relayClient.claimShortPairCode(relayBase, parsed.normalizedCode)
                    if (claimed != null) {
                        applyPairingInfo(claimed)
                        onComplete(true, KelpI18n.current.syncCodeAcceptedStartingSync)
                        syncNow(manual = true)
                    } else {
                        val err = KelpI18n.current.syncCodeNotFoundOrExpired
                        _status.value = _status.value.copy(
                            runState = if (_config.value.isConfigured) SyncRunState.ERROR else SyncRunState.DISABLED,
                            statusText = err,
                            lastError = err
                        )
                        onComplete(false, err)
                    }
                }
            }
        }
    }

    private fun applyPairingInfo(info: SyncPairingInfo) {
        val current = _config.value
        val keyChanged = current.syncKeyBase64Url != info.syncKeyBase64Url
        if (keyChanged) {
            storage.clearSyncPeersAndEtags()
            _peers.value = emptyList()
            pendingBootstrapPeer = null
        }
        val updated = current.copy(
            enabled = true,
            deviceId = current.deviceId.ifBlank { SyncCrypto.generateDeviceId() },
            deviceName = current.deviceName.ifBlank { defaultSyncDeviceName() },
            syncKeyBase64Url = info.syncKeyBase64Url,
            relayBaseUrl = info.relayBaseUrl.ifBlank { SyncConfig.DEFAULT_RELAY_BASE_URL },
            lastUploadedContentHash = "",
            lastIndexEtag = ""
        )
        _config.value = updated
        persistConfig(updated)

        if (!info.lanHost.isNullOrBlank() && info.lanPort > 0) {
            // Keep strictly in-memory for the initial LAN handshake; never persist synthetic `lan_*` peer to SQLite
            pendingBootstrapPeer = SyncPeerInfo(
                deviceId = "lan_${info.lanHost}_${info.lanPort}",
                name = info.senderName?.takeIf { it.isNotBlank() } ?: KelpI18n.current.syncPairedDeviceFallback,
                platform = info.senderPlatform,
                lastHost = info.lanHost,
                lastPort = info.lanPort,
                lastSeenEpochMs = currentTimeMillis(),
                isOnlineOnLan = true
            )
        }

        ensureLanServerRunning()
        startPeriodicSyncLoop()
    }

    fun scheduleAutoSync(delayMs: Long = MUTATION_DEBOUNCE_MS) {
        if (!_config.value.isConfigured) return
        autoSyncJob?.cancel()
        autoSyncJob = scope.launch {
            delay(delayMs)
            syncNow(manual = false)
        }
    }

    fun syncNow(manual: Boolean = true) {
        val cfg = _config.value
        if (!cfg.isConfigured) return
        scope.launch {
            syncMutex.withLock {
                performFullSyncLocked(manual = manual)
            }
        }
    }

    fun sendRemoteOpenToPeer(
        peer: SyncPeerInfo,
        summary: MediaSummary,
        season: Int = 1,
        episode: Int = 1,
        autoOpenStreams: Boolean = false,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val cfg = _config.value
        val host = peer.lastHost
        if (!cfg.isConfigured || host.isNullOrBlank() || peer.lastPort <= 0) {
            onResult(false, KelpI18n.current.syncTargetUnavailableLan)
            return
        }
        scope.launch {
            val material = runCatching { SyncCrypto.deriveVaultMaterial(cfg.syncKeyBase64Url) }.getOrNull()
            if (material == null) {
                onResult(false, KelpI18n.current.syncInvalidKey)
                return@launch
            }
            val cmd = RemoteOpenCommand(
                summary = summary,
                seasonNumber = season,
                episodeNumber = episode,
                autoOpenStreams = autoOpenStreams,
                senderDeviceName = cfg.deviceName,
                sentAtEpochMs = currentTimeMillis()
            )
            val envelope = SyncCrypto.encryptRemoteOpen(cmd, cfg.deviceId, material)
            val ok = lanTransport.sendRemoteOpen(host, peer.lastPort, envelope)
            if (ok) {
                onResult(true, KelpI18n.current.syncSentToPeer(peer.name))
            } else {
                onResult(false, KelpI18n.current.syncPeerNotRespondingLan(peer.name))
            }
        }
    }

    private fun startPeriodicSyncLoop() {
        periodicSyncJob?.cancel()
        periodicSyncJob = scope.launch {
            while (true) {
                delay(PERIODIC_POLL_INTERVAL_MS)
                if (_config.value.isConfigured && !isPlaybackActiveProvider()) {
                    syncMutex.withLock {
                        performFullSyncLocked(manual = false)
                    }
                }
            }
        }
    }

    private fun stopTransport() {
        autoSyncJob?.cancel()
        periodicSyncJob?.cancel()
        serverHandle?.stop()
        serverHandle = null
    }

    private fun ensureLanServerRunning() {
        val cfg = _config.value
        if (!cfg.isConfigured || !cfg.lanSyncEnabled) return
        if (serverHandle != null) return

        val handle = lanTransport.startServer(
            preferredPort = LanSyncTransport.DEFAULT_LAN_HTTP_PORT,
            beaconProvider = {
                val liveCfg = _config.value
                if (!liveCfg.isConfigured || !liveCfg.lanSyncEnabled) return@startServer null
                val mat = runCatching { SyncCrypto.deriveVaultMaterial(liveCfg.syncKeyBase64Url) }.getOrNull()
                    ?: return@startServer null
                LanBeaconPacket(
                    gidHash = mat.lanGroupHash,
                    deviceId = liveCfg.deviceId,
                    name = liveCfg.deviceName,
                    platform = SyncPlatformKind.fromWireName(currentPlatformKind()),
                    port = serverHandle?.boundPort ?: LanSyncTransport.DEFAULT_LAN_HTTP_PORT
                )
            },
            onExchangeRequest = { incomingEnvelope ->
                handleIncomingLanExchange(incomingEnvelope)
            },
            onRemoteOpenRequest = { incomingCmd ->
                handleIncomingRemoteOpen(incomingCmd)
            },
            onPeerDiscovered = { beacon, senderIp ->
                handleLanPeerBeacon(beacon, senderIp)
            }
        )
        serverHandle = handle
        _status.value = _status.value.copy(
            lanPort = handle?.boundPort ?: 0,
            lanIps = getLocalLanIpv4Addresses()
        )
    }

    private fun handleLanPeerBeacon(beacon: LanBeaconPacket, senderIp: String) {
        val cfg = _config.value
        if (!cfg.isConfigured) return
        val material = runCatching { SyncCrypto.deriveVaultMaterial(cfg.syncKeyBase64Url) }.getOrNull() ?: return
        if (beacon.gidHash != material.lanGroupHash) return
        if (beacon.deviceId == cfg.deviceId) return

        val existing = _peers.value.firstOrNull { it.deviceId == beacon.deviceId }
        val updated = SyncPeerInfo(
            deviceId = beacon.deviceId,
            name = beacon.name.ifBlank { beacon.platform.displayLabel },
            platform = beacon.platform,
            lastHost = senderIp,
            lastPort = beacon.port,
            lastSeenEpochMs = currentTimeMillis(),
            lastSyncedEpochMs = existing?.lastSyncedEpochMs ?: 0L,
            isOnlineOnLan = true
        )
        val isNewOrBackOnline = existing == null || !existing.isOnlineOnLan
        upsertPeer(updated)
        if (isNewOrBackOnline) {
            scheduleAutoSync(delayMs = 2_000L)
        }
    }

    private suspend fun handleIncomingLanExchange(incoming: EncryptedSyncEnvelope): EncryptedSyncEnvelope? {
        val cfg = _config.value
        if (!cfg.isConfigured) return null
        val material = runCatching { SyncCrypto.deriveVaultMaterial(cfg.syncKeyBase64Url) }.getOrNull() ?: return null
        if (incoming.vaultId != material.vaultId) return null

        return syncMutex.withLock {
            val remoteDoc = runCatching { SyncCrypto.decryptDocument(incoming, material) }.getOrNull()
                ?: return@withLock null
            val localDoc = buildLocalDocument(cfg)
            val outcome = SyncMergeEngine.merge(
                local = localDoc,
                remote = remoteDoc,
                includeAddons = cfg.syncAddons,
                includeLiveTv = cfg.syncLiveTv,
                includeSettings = cfg.syncSettings,
                nowEpochMs = currentTimeMillis()
            )
            if (outcome.hasAnyChanges) {
                applyMergedDocument(outcome, cfg)
            }
            val now = currentTimeMillis()
            val prevPeer = _peers.value.firstOrNull { it.deviceId == remoteDoc.sourceDeviceId }
            upsertPeer(
                SyncPeerInfo(
                    deviceId = remoteDoc.sourceDeviceId,
                    name = remoteDoc.sourceDeviceName.ifBlank { remoteDoc.sourcePlatform.displayLabel },
                    platform = remoteDoc.sourcePlatform,
                    lastHost = prevPeer?.lastHost,
                    lastPort = prevPeer?.lastPort ?: 0,
                    lastSeenEpochMs = now,
                    lastSyncedEpochMs = now,
                    isOnlineOnLan = true
                )
            )
            val replyDoc = buildLocalDocument(cfg)
            val summary = KelpI18n.current.syncLanSuccessWithPeer(remoteDoc.sourceDeviceName)
            markSyncSuccess(summary)
            SyncCrypto.encryptDocument(replyDoc, material)
        }
    }

    private fun handleIncomingRemoteOpen(incoming: EncryptedRemoteOpenEnvelope): Boolean {
        val cfg = _config.value
        if (!cfg.isConfigured || !cfg.allowRemoteOpen) return false
        val material = runCatching { SyncCrypto.deriveVaultMaterial(cfg.syncKeyBase64Url) }.getOrNull() ?: return false
        val cmd = runCatching { SyncCrypto.decryptRemoteOpen(incoming, material) }.getOrNull() ?: return false
        _incomingRemoteOpen.value = cmd
        return true
    }

    private suspend fun performFullSyncLocked(manual: Boolean) {
        val cfg = _config.value
        if (!cfg.isConfigured) return
        val material = runCatching { SyncCrypto.deriveVaultMaterial(cfg.syncKeyBase64Url) }.getOrElse {
            _status.value = _status.value.copy(
                runState = SyncRunState.ERROR,
                statusText = KelpI18n.current.syncInvalidKey,
                lastError = it.message
            )
            return
        }

        _status.value = _status.value.copy(
            runState = SyncRunState.SYNCING,
            statusText = KelpI18n.current.syncSyncing,
            lastError = null
        )

        var lanSyncedCount = 0
        var relayPulledCount = 0
        var relayReachable = false
        var relayPushed = false
        var nextIndexEtag = cfg.lastIndexEtag
        var nextUploadedHash = cfg.lastUploadedContentHash
        var nextUploadedAtMs = cfg.lastUploadedEpochMs

        // 1. Direct LAN P2P exchange with known/online peers (plus any in-memory pairing bootstrap peer)
        if (cfg.lanSyncEnabled) {
            val candidates = (_peers.value + listOfNotNull(pendingBootstrapPeer))
                .filter { !it.lastHost.isNullOrBlank() && it.lastPort > 0 }
                .distinctBy { "${it.lastHost}:${it.lastPort}" }
            for (peer in candidates) {
                val localDoc = buildLocalDocument(cfg)
                val localEnv = SyncCrypto.encryptDocument(localDoc, material)
                val replyEnv = lanTransport.exchangeWithPeer(peer.lastHost!!, peer.lastPort, localEnv)
                if (replyEnv != null) {
                    val remoteDoc = runCatching { SyncCrypto.decryptDocument(replyEnv, material) }.getOrNull()
                    if (remoteDoc != null) {
                        val outcome = SyncMergeEngine.merge(
                            local = localDoc,
                            remote = remoteDoc,
                            includeAddons = cfg.syncAddons,
                            includeLiveTv = cfg.syncLiveTv,
                            includeSettings = cfg.syncSettings,
                            nowEpochMs = currentTimeMillis()
                        )
                        if (outcome.hasAnyChanges) {
                            applyMergedDocument(outcome, cfg)
                        }
                        val now = currentTimeMillis()
                        if (peer.deviceId.startsWith("lan_")) {
                            pendingBootstrapPeer = null
                        }
                        upsertPeer(
                            SyncPeerInfo(
                                deviceId = remoteDoc.sourceDeviceId,
                                name = remoteDoc.sourceDeviceName.ifBlank { peer.name },
                                platform = remoteDoc.sourcePlatform,
                                lastHost = peer.lastHost,
                                lastPort = peer.lastPort,
                                lastSeenEpochMs = now,
                                lastSyncedEpochMs = now,
                                isOnlineOnLan = true
                            )
                        )
                        lanSyncedCount++
                    }
                } else if (!peer.deviceId.startsWith("lan_")) {
                    upsertPeer(peer.copy(isOnlineOnLan = false))
                }
            }
        }

        // 2. Quota-Optimized Zero-Knowledge Relay Sync (remote across internet)
        if (cfg.remoteRelayEnabled && cfg.relayBaseUrl.isNotBlank()) {
            val conditionalEtag = if (manual) null else cfg.lastIndexEtag.takeIf { it.isNotBlank() }
            val listResult = relayClient.listVaultDevicesConditional(
                relayBaseUrl = cfg.relayBaseUrl,
                material = material,
                ifNoneMatch = conditionalEtag
            )

            var selfMissingOnRelay = false
            when (listResult) {
                RelayListDevicesResult.NotModified -> {
                    relayReachable = true
                }

                is RelayListDevicesResult.Success -> {
                    relayReachable = true
                    if (!listResult.indexEtag.isNullOrBlank()) {
                        nextIndexEtag = listResult.indexEtag
                    }
                    selfMissingOnRelay = listResult.devices.none { it.deviceId == cfg.deviceId }

                    for (entry in listResult.devices) {
                        if (entry.deviceId == cfg.deviceId) continue
                        val cachedEtag = storage.getRemoteEtag(entry.deviceId)
                        if (entry.etag.isNotBlank() && entry.etag == cachedEtag) continue

                        val downloaded = relayClient.downloadDeviceEnvelope(cfg.relayBaseUrl, material, entry.deviceId)
                        if (downloaded != null) {
                            val (envelope, etag) = downloaded
                            val remoteDoc = runCatching { SyncCrypto.decryptDocument(envelope, material) }.getOrNull()
                            if (remoteDoc != null) {
                                val localDoc = buildLocalDocument(cfg)
                                val outcome = SyncMergeEngine.merge(
                                    local = localDoc,
                                    remote = remoteDoc,
                                    includeAddons = cfg.syncAddons,
                                    includeLiveTv = cfg.syncLiveTv,
                                    includeSettings = cfg.syncSettings,
                                    nowEpochMs = currentTimeMillis()
                                )
                                if (outcome.hasAnyChanges) {
                                    applyMergedDocument(outcome, cfg)
                                }
                                val effectiveEtag = etag?.takeIf { it.isNotBlank() } ?: entry.etag.takeIf { it.isNotBlank() }
                                if (effectiveEtag != null) {
                                    storage.saveRemoteEtag(entry.deviceId, effectiveEtag)
                                }
                                val existingPeer = _peers.value.firstOrNull { it.deviceId == remoteDoc.sourceDeviceId }
                                val now = currentTimeMillis()
                                upsertPeer(
                                    SyncPeerInfo(
                                        deviceId = remoteDoc.sourceDeviceId,
                                        name = remoteDoc.sourceDeviceName.ifBlank { remoteDoc.sourcePlatform.displayLabel },
                                        platform = remoteDoc.sourcePlatform,
                                        lastHost = existingPeer?.lastHost,
                                        lastPort = existingPeer?.lastPort ?: 0,
                                        lastSeenEpochMs = maxOf(existingPeer?.lastSeenEpochMs ?: 0L, remoteDoc.generatedAtEpochMs),
                                        lastSyncedEpochMs = now,
                                        isOnlineOnLan = existingPeer?.isOnlineOnLan ?: false
                                    )
                                )
                                relayPulledCount++
                            }
                        }
                    }
                }

                RelayListDevicesResult.Error -> {
                    relayReachable = false
                }
            }

            // Upload our encrypted snapshot ONLY when local content hash actually changed
            // (or this device is absent from relay, or >30 days TTL refresh) -> 0 KV writes on idle polls!
            if (relayReachable) {
                val finalLocalDoc = buildLocalDocument(cfg)
                val contentHash = SyncCrypto.computeDocumentContentHash(finalLocalDoc)
                val now = currentTimeMillis()
                val ttlRefreshDue = cfg.lastUploadedEpochMs <= 0L || (now - cfg.lastUploadedEpochMs) >= RELAY_KEEPALIVE_REFRESH_MS
                val needsUpload = selfMissingOnRelay || contentHash != cfg.lastUploadedContentHash || ttlRefreshDue

                if (needsUpload) {
                    val finalEnvelope = SyncCrypto.encryptDocument(finalLocalDoc, material)
                    relayPushed = relayClient.uploadDeviceEnvelope(cfg.relayBaseUrl, material, finalEnvelope)
                    if (relayPushed) {
                        nextUploadedHash = contentHash
                        nextUploadedAtMs = now
                        // Invalidate cached index ETag because our own PUT updated the vault index
                        nextIndexEtag = ""
                    }
                }
            }
        }

        val s = KelpI18n.current
        val summary = when {
            lanSyncedCount > 0 && (relayPushed || relayReachable) ->
                s.syncSummaryLanAndRelay(lanSyncedCount)
            lanSyncedCount > 0 ->
                s.syncSummaryLanOnly(lanSyncedCount)
            relayPulledCount > 0 ->
                s.syncSummaryRelayPulled(relayPulledCount)
            relayPushed || relayReachable ->
                s.syncSummaryRelayBackedUp
            else -> null
        }

        if (summary != null) {
            markSyncSuccess(
                summary = summary,
                uploadedHash = nextUploadedHash,
                uploadedAtMs = nextUploadedAtMs,
                indexEtag = nextIndexEtag
            )
        } else {
            val err = if (cfg.remoteRelayEnabled) {
                s.syncErrNoLanNoRelay
            } else {
                s.syncErrNoLanPeers
            }
            _status.value = _status.value.copy(
                runState = SyncRunState.IDLE,
                statusText = err,
                lanIps = getLocalLanIpv4Addresses()
            )
        }
    }

    private fun markSyncSuccess(
        summary: String,
        uploadedHash: String = _config.value.lastUploadedContentHash,
        uploadedAtMs: Long = _config.value.lastUploadedEpochMs,
        indexEtag: String = _config.value.lastIndexEtag
    ) {
        val now = currentTimeMillis()
        val updatedCfg = _config.value.copy(
            lastSyncEpochMs = now,
            lastSyncSummary = summary,
            lastUploadedContentHash = uploadedHash,
            lastUploadedEpochMs = uploadedAtMs,
            lastIndexEtag = indexEtag
        )
        _config.value = updatedCfg
        persistConfig(updatedCfg)
        _status.value = _status.value.copy(
            runState = SyncRunState.SUCCESS,
            statusText = summary,
            lastSyncEpochMs = now,
            lanIps = getLocalLanIpv4Addresses(),
            lastError = null
        )
    }

    private fun buildLocalDocument(cfg: SyncConfig): KelpSyncDocument {
        val (profiles, tombstones) = storage.exportAllProfilesSyncSnapshots()
        val (liveTvSources, liveTvUpdatedAt) = liveTvSourcesProvider()
        val sharedSettings = sharedSettingsProvider()
        return KelpSyncDocument(
            schemaVersion = 1,
            sourceDeviceId = cfg.deviceId,
            sourceDeviceName = cfg.deviceName,
            sourcePlatform = SyncPlatformKind.fromWireName(currentPlatformKind()),
            generatedAtEpochMs = currentTimeMillis(),
            profiles = profiles,
            liveTvSources = liveTvSources,
            liveTvUpdatedAtEpochMs = liveTvUpdatedAt,
            sharedSettings = sharedSettings,
            tombstones = tombstones
        )
    }

    private fun applyMergedDocument(outcome: SyncMergeOutcome, cfg: SyncConfig) {
        val doc = outcome.mergedDocument
        storage.applyMergedSyncSnapshots(
            snapshots = doc.profiles,
            tombstones = doc.tombstones,
            applyAddons = cfg.syncAddons
        )
        if (cfg.syncAddons && outcome.changedAddonCount > 0) {
            onAddonsReloadRequested()
        }
        if (cfg.syncLiveTv && outcome.changedLiveTvCount > 0) {
            onRemoteLiveTvSourcesApplied(doc.liveTvSources, doc.liveTvUpdatedAtEpochMs)
        }
        if (cfg.syncSettings && outcome.settingsUpdated) {
            onRemoteSharedSettingsApplied(doc.sharedSettings)
        }
    }

    private fun upsertPeer(peer: SyncPeerInfo) {
        if (peer.deviceId.isBlank() || peer.deviceId.startsWith("lan_")) return
        storage.saveSyncPeer(peer)
        val current = _peers.value.toMutableList()
        val idx = current.indexOfFirst { it.deviceId == peer.deviceId }
        if (idx >= 0) {
            current[idx] = peer
        } else {
            current.add(0, peer)
        }
        _peers.value = current.sortedByDescending { it.lastSeenEpochMs }
    }

    companion object {
        private const val SYNC_CONFIG_CACHE_KEY = "kelp_sync_config_v1"
        private const val MUTATION_DEBOUNCE_MS = 12_000L
        private const val PERIODIC_POLL_INTERVAL_MS = 30L * 60L * 1000L
        private const val RELAY_KEEPALIVE_REFRESH_MS = 30L * 24L * 3600L * 1000L
    }
}
