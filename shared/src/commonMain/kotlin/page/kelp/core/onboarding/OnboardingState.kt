package page.kelp.core.onboarding

/**
 * Shared step model and copy helpers for the cross-platform first-run onboarding wizard
 * across Android TV, Android Mobile & Tablet, and Desktop (Linux / Windows).
 */
enum class OnboardingStep(
    val stepNumber: Int,
    val title: String,
    val subtitle: String
) {
    WELCOME(
        stepNumber = 1,
        title = "Vítejte v KELP",
        subtitle = "Otevřené mediální centrum bez reklam a bez registrace. Vaše knihovna, vaše doplňky, vaše pravidla."
    ),
    PROFILE_LANGUAGE(
        stepNumber = 2,
        title = "Jazyk a profil",
        subtitle = "Nastavte jazyk katalogu a název svého profilu. Další profily můžete kdykoliv přidat později."
    ),
    SOURCES(
        stepNumber = 3,
        title = "Zdroje obsahu",
        subtitle = "KELP je čistě otevřený přehrávač bez vlastního obsahu. Přidejte doplňky (Stremio v3 / JSON) nebo Živou TV (M3U)."
    ),
    SYNC_PAIR(
        stepNumber = 4,
        title = "Synchronizace zařízení",
        subtitle = "Propojte telefon, Android TV a počítač šifrovaně bez účtu — v domácí síti i vzdáleně."
    );

    companion object {
        val TOTAL_STEPS: Int = entries.size
    }
}

data class OnboardingFeatureItem(
    val title: String,
    val description: String
)

object OnboardingCatalogData {
    val languageOptions: List<Pair<String, String>> = listOf(
        "cs-CZ" to "Čeština",
        "sk-SK" to "Slovenština",
        "en-US" to "English"
    )

    val profileNamePresets: List<String> = listOf(
        "Hlavní profil",
        "Obývák",
        "Ložnice",
        "Rodina",
        "Děti"
    )

    fun languageDisplayName(code: String): String =
        languageOptions.firstOrNull { it.first == code }?.second ?: code

    fun formatSourcesCount(addonsCount: Int, liveTvCount: Int): String {
        val addonsText = when {
            addonsCount == 0 -> "0 doplňků"
            addonsCount == 1 -> "1 doplněk"
            addonsCount in 2..4 -> "$addonsCount doplňky"
            else -> "$addonsCount doplňků"
        }
        if (liveTvCount <= 0) return addonsText
        val tvText = when {
            liveTvCount == 1 -> "1 zdroj TV"
            liveTvCount in 2..4 -> "$liveTvCount zdroje TV"
            else -> "$liveTvCount zdrojů TV"
        }
        return "$addonsText  •  $tvText"
    }

    /**
     * Determines whether onboarding should be displayed automatically on startup.
     * Existing users upgrading with persisted data bypass onboarding automatically;
     * fresh installs see the wizard on first launch.
     */
    fun shouldShowOnStartup(
        explicitlyCompleted: Boolean,
        hasSavedSettings: Boolean,
        hasInstalledAddons: Boolean,
        hasSyncConfigured: Boolean,
        hasWatchedHistory: Boolean,
        hasLiveTvSources: Boolean,
        profileCount: Int
    ): Boolean {
        if (explicitlyCompleted) return false
        val hasExistingUserData = hasSavedSettings ||
            hasInstalledAddons ||
            hasSyncConfigured ||
            hasWatchedHistory ||
            hasLiveTvSources ||
            profileCount > 1
        return !hasExistingUserData
    }
}
