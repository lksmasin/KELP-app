package page.kelp.core.onboarding

import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpLanguage
import page.kelp.core.i18n.KelpStrings

/**
 * Shared step model and copy helpers for the cross-platform first-run onboarding wizard
 * across Android TV, Android Mobile & Tablet, and Desktop (Linux / Windows).
 */
enum class OnboardingStep(
    val stepNumber: Int
) {
    WELCOME(stepNumber = 1),
    PROFILE_LANGUAGE(stepNumber = 2),
    SOURCES(stepNumber = 3),
    SYNC_PAIR(stepNumber = 4);

    fun localizedTitle(strings: KelpStrings = KelpI18n.current): String = when (this) {
        WELCOME -> strings.onboardingStep1Title
        PROFILE_LANGUAGE -> strings.onboardingStep2Title
        SOURCES -> strings.onboardingStep3Title
        SYNC_PAIR -> strings.onboardingStep4Title
    }

    fun localizedSubtitle(strings: KelpStrings = KelpI18n.current): String = when (this) {
        WELCOME -> strings.onboardingStep1Subtitle
        PROFILE_LANGUAGE -> strings.onboardingStep2Subtitle
        SOURCES -> strings.onboardingStep3Subtitle
        SYNC_PAIR -> strings.onboardingStep4Subtitle
    }

    val title: String
        get() = localizedTitle()

    val subtitle: String
        get() = localizedSubtitle()

    companion object {
        val TOTAL_STEPS: Int = entries.size
    }
}

data class OnboardingFeatureItem(
    val title: String,
    val description: String
)

object OnboardingCatalogData {
    val languageOptions: List<Pair<String, String>> =
        KelpLanguage.entries.map { it.code to it.nativeName }

    fun localizedProfileNamePresets(strings: KelpStrings = KelpI18n.current): List<String> = listOf(
        strings.profileMainDefault,
        strings.onboardingProfilePresetLivingRoom,
        strings.onboardingProfilePresetBedroom,
        strings.onboardingProfilePresetFamily,
        strings.onboardingProfilePresetKids
    )

    val profileNamePresets: List<String>
        get() = localizedProfileNamePresets()

    fun languageDisplayName(code: String): String =
        KelpLanguage.fromCode(code).nativeName

    fun formatSourcesCount(
        addonsCount: Int,
        liveTvCount: Int,
        strings: KelpStrings = KelpI18n.current
    ): String {
        val addonsText = strings.addonsCount(addonsCount)
        if (liveTvCount <= 0) return addonsText
        val tvText = strings.liveTvSourcesCount(liveTvCount)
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
