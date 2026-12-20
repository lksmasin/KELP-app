package page.kelp

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import page.kelp.core.diagnostics.KelpCrashReport
import page.kelp.core.diagnostics.KelpDiagnosticsStore
import page.kelp.core.diagnostics.KelpLogger
import page.kelp.core.platform.PlatformRuntimeHints
import page.kelp.core.update.AppUpdateChecker
import page.kelp.core.update.AppUpdateStatus
import page.kelp.core.update.ParsedSemVer
import page.kelp.core.update.UpdateChannel
import page.kelp.core.update.UpdatePlatformTarget
import page.kelp.ui.KelpAppController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KelpReleaseFeaturesTest {

    @Test
    fun testParsedSemVerOrderingBetaRcAndStable() {
        val v7Beta1 = ParsedSemVer.parseOrNull("7.0.0-beta.1")!!
        val v7Beta2 = ParsedSemVer.parseOrNull("v7.0.0-beta.2")!!
        val v7Rc1 = ParsedSemVer.parseOrNull("7.0.0-rc.1")!!
        val v7Stable = ParsedSemVer.parseOrNull("7.0.0")!!
        val v7Patch1 = ParsedSemVer.parseOrNull("7.0.1")!!

        assertTrue(v7Beta1.isPrerelease)
        assertFalse(v7Stable.isPrerelease)
        assertTrue(v7Beta1 < v7Beta2)
        assertTrue(v7Beta2 < v7Rc1)
        assertTrue(v7Rc1 < v7Stable)
        assertTrue(v7Stable < v7Patch1)
        assertEquals(0, v7Beta1.compareTo(ParsedSemVer.parseOrNull("v7.0.0-beta.1")!!))
    }

    @Test
    fun testAppUpdateCheckerFiltersChannelsDraftsAndMatchesPlatformAssets() = runTest {
        val sampleReleasesJson = """
            [
              {
                "tag_name": "v7.0.0-beta.99",
                "name": "Draft Release",
                "draft": true,
                "prerelease": true,
                "html_url": "https://example.invalid/draft",
                "assets": []
              },
              {
                "tag_name": "v7.0.0-beta.3",
                "name": "KELP 7.0.0-beta.3",
                "body": "Opravy prehravace a diagnostika",
                "draft": false,
                "prerelease": true,
                "published_at": "2026-11-26T12:00:00Z",
                "html_url": "https://example.invalid/beta3",
                "assets": [
                  { "name": "KELP-7.0.0-beta.3-android-tv.apk", "browser_download_url": "https://example.invalid/tv.apk", "size": 25000000 },
                  { "name": "KELP-7.0.0-beta.3-android-tv.aab", "browser_download_url": "https://example.invalid/tv.aab", "size": 24000000 },
                  { "name": "KELP-7.0.0-beta.3-android-mobile.apk", "browser_download_url": "https://example.invalid/mobile.apk", "size": 26000000 },
                  { "name": "KELP-7.0.0-beta.3-windows-x64.msi", "browser_download_url": "https://example.invalid/win.msi", "size": 80000000 },
                  { "name": "KELP-7.0.0-beta.3-linux-x64.deb", "browser_download_url": "https://example.invalid/linux.deb", "size": 75000000 },
                  { "name": "SHA256SUMS.txt", "browser_download_url": "https://example.invalid/sums.txt", "size": 500 }
                ]
              },
              {
                "tag_name": "v6.9.0",
                "name": "Legacy 6.9",
                "draft": false,
                "prerelease": false,
                "html_url": "https://example.invalid/69",
                "assets": []
              }
            ]
        """.trimIndent()

        val mockEngine = MockEngine {
            respond(
                content = sampleReleasesJson,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }
        val checker = AppUpdateChecker(HttpClient(mockEngine))

        // Beta channel picks 7.0.0-beta.3 (skips draft beta.99) and matches exact platform asset (ignoring .aab / .txt)
        val tvUpdate = checker.checkForUpdate(
            channel = UpdateChannel.BETA,
            currentVersion = "7.0.0-beta.1",
            platformTarget = UpdatePlatformTarget.ANDROID_TV
        ).getOrThrow()
        assertNotNull(tvUpdate)
        assertEquals("7.0.0-beta.3", tvUpdate.versionName)
        assertEquals("KELP-7.0.0-beta.3-android-tv.apk", tvUpdate.assetName)

        val mobileUpdate = checker.checkForUpdate(
            channel = UpdateChannel.BETA,
            currentVersion = "7.0.0-beta.1",
            platformTarget = UpdatePlatformTarget.ANDROID_MOBILE
        ).getOrThrow()
        assertEquals("KELP-7.0.0-beta.3-android-mobile.apk", mobileUpdate?.assetName)

        val winUpdate = checker.checkForUpdate(
            channel = UpdateChannel.BETA,
            currentVersion = "7.0.0-beta.1",
            platformTarget = UpdatePlatformTarget.DESKTOP_WINDOWS
        ).getOrThrow()
        assertEquals("KELP-7.0.0-beta.3-windows-x64.msi", winUpdate?.assetName)

        val linuxUpdate = checker.checkForUpdate(
            channel = UpdateChannel.BETA,
            currentVersion = "7.0.0-beta.1",
            platformTarget = UpdatePlatformTarget.DESKTOP_LINUX
        ).getOrThrow()
        assertEquals("KELP-7.0.0-beta.3-linux-x64.deb", linuxUpdate?.assetName)

        // Stable channel ignores prerelease beta.3 and older 6.9.0
        val stableUpdate = checker.checkForUpdate(
            channel = UpdateChannel.STABLE,
            currentVersion = "7.0.0-beta.1",
            platformTarget = UpdatePlatformTarget.DESKTOP_LINUX
        ).getOrThrow()
        assertNull(stableUpdate)

        // Already up to date on beta.3 -> null
        val upToDate = checker.checkForUpdate(
            channel = UpdateChannel.BETA,
            currentVersion = "7.0.0-beta.3",
            platformTarget = UpdatePlatformTarget.DESKTOP_LINUX
        ).getOrThrow()
        assertNull(upToDate)
    }

    @Test
    fun testKelpLoggerAndDiagnosticsReportRedactAllSecrets() {
        val raw = """
            Authorization: Bearer secret_jwt_token_12345
            Basic dXNlcjpwYXNz
            https://alice:superSecretPass@webdav.example.invalid/file.mkv?token=abc999&password=myPwd
            {"syncKeyBase64Url":"TopSecretSyncKey999","pinHash":"deadbeef","username":"ok"}
            X-Kelp-Auth: headerSecret42
        """.trimIndent()

        val redacted = KelpLogger.redactSecrets(raw)
        assertFalse(redacted.contains("secret_jwt_token_12345"))
        assertFalse(redacted.contains("dXNlcjpwYXNz"))
        assertFalse(redacted.contains("superSecretPass"))
        assertFalse(redacted.contains("abc999"))
        assertFalse(redacted.contains("myPwd"))
        assertFalse(redacted.contains("TopSecretSyncKey999"))
        assertFalse(redacted.contains("deadbeef"))
        assertFalse(redacted.contains("headerSecret42"))
        assertTrue(redacted.contains("[REDACTED]"))

        KelpLogger.clear()
        KelpLogger.info("TEST", "Loaded stream https://u:p@host.invalid/?api_key=XYZ123")
        val report = KelpDiagnosticsStore.buildDiagnosticReportText(
            osSummary = "TestOS 1.0",
            playerDiagnostic = "MockPlayer",
            databaseSummary = "10 KB",
            cacheSummary = "0 MB",
            offlineSummary = "0 items",
            addonSummaries = listOf("Demo (https://addon.invalid/?token=SECRET_TOK)"),
            liveTvSourceCount = 0,
            lastCrash = KelpCrashReport(
                timestampMs = 123456L,
                exceptionType = "IllegalStateException",
                message = "Auth failed: Bearer CRASH_TOKEN",
                stackTrace = "at Foo.bar(Foo.kt:10)"
            )
        )
        assertFalse(report.contains("XYZ123"))
        assertFalse(report.contains("SECRET_TOK"))
        assertFalse(report.contains("CRASH_TOKEN"))
        assertTrue(report.contains("IllegalStateException"))
    }

    @Test
    fun testControllerDisposeIsIdempotentAndCleansUp() = runTest {
        val mockEngine = MockEngine {
            respond(
                content = """{"results":[]}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }
        val controller = KelpAppController(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            httpClient = HttpClient(mockEngine),
            inMemoryDatabase = true
        )
        controller.dispose()
        // Calling dispose twice must never throw
        controller.dispose()
    }

    @Test
    fun testPlayModeControllerDisablesInAppUpdateChecksAndPlatformHintsFailClosed() = runTest {
        assertFalse(PlatformRuntimeHints.androidInAppUpdaterEnabled)
        assertNull(PlatformRuntimeHints.androidUpdateHandler)

        val requestedUrls = mutableListOf<String>()
        val mockEngine = MockEngine { request ->
            requestedUrls += request.url.toString()
            respond(
                content = """{"results":[]}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }
        val playController = KelpAppController(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            httpClient = HttpClient(mockEngine),
            inMemoryDatabase = true,
            isInAppUpdaterSupported = false
        )
        assertFalse(playController.isInAppUpdaterSupported)
        playController.checkForUpdates(manual = true)
        playController.downloadAndInstallUpdate()
        playController.installDownloadedOrOpenReleasePage()
        assertEquals(AppUpdateStatus.IDLE, playController.updateState.value.status)
        assertTrue(requestedUrls.none { it.contains("github", ignoreCase = true) || it.contains("releases", ignoreCase = true) })
        playController.dispose()
    }
}
