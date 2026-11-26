package page.kelp

/**
 * Single source of truth for KELP application version metadata across all targets
 * (Android TV, Android Mobile & Tablet, Linux, Windows).
 *
 * Kept in sync with `gradle.properties` (`kelpVersionName`, `kelpDesktopPackageVersion`, `kelpVersionCode`)
 * and verified by unit tests in `SharedLogicDesktopTest`.
 */
object KelpVersion {
    const val NAME: String = "7.0.0-beta.1"
    const val DISPLAY: String = "v$NAME"
    const val DESKTOP_PACKAGE_VERSION: String = "7.0.0"
    const val BASE_VERSION_CODE: Int = 7000
    const val IS_PRERELEASE: Boolean = true
    const val USER_AGENT_PRODUCT: String = "KELP/$NAME"
}
