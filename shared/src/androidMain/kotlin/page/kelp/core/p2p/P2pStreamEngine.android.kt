package page.kelp.core.p2p

/**
 * On Android, embedded BitTorrent P2P streaming is registered exclusively by the `sideload`
 * distribution flavor inside `SideloadApkUpdater.register()`. Google Play (`play` flavor) builds
 * intentionally leave [P2pEngineRegistry.embeddedEngineFactory] null and support TorrServer HTTP
 * bridge or external magnet handoff instead.
 */
actual fun ensurePlatformP2pEngineRegistered() = Unit
