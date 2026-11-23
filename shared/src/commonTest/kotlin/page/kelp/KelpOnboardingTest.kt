package page.kelp

import page.kelp.core.onboarding.OnboardingCatalogData
import page.kelp.core.onboarding.OnboardingStep
import page.kelp.ui.KelpAppController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KelpOnboardingTest {

    @Test
    fun startupRuleShowsOnboardingOnlyOnFreshInstall() {
        assertTrue(
            OnboardingCatalogData.shouldShowOnStartup(
                explicitlyCompleted = false,
                hasSavedSettings = false,
                hasInstalledAddons = false,
                hasSyncConfigured = false,
                hasWatchedHistory = false,
                hasLiveTvSources = false,
                profileCount = 1
            )
        )
        assertFalse(
            OnboardingCatalogData.shouldShowOnStartup(
                explicitlyCompleted = true,
                hasSavedSettings = false,
                hasInstalledAddons = false,
                hasSyncConfigured = false,
                hasWatchedHistory = false,
                hasLiveTvSources = false,
                profileCount = 1
            )
        )
        assertFalse(
            OnboardingCatalogData.shouldShowOnStartup(
                explicitlyCompleted = false,
                hasSavedSettings = false,
                hasInstalledAddons = true,
                hasSyncConfigured = false,
                hasWatchedHistory = false,
                hasLiveTvSources = false,
                profileCount = 1
            )
        )
        assertFalse(
            OnboardingCatalogData.shouldShowOnStartup(
                explicitlyCompleted = false,
                hasSavedSettings = false,
                hasInstalledAddons = false,
                hasSyncConfigured = false,
                hasWatchedHistory = false,
                hasLiveTvSources = false,
                profileCount = 2
            )
        )
    }

    @Test
    fun controllerShowsCompletesAndRestartsOnboardingAndRenamesProfile() {
        val controller = KelpAppController(inMemoryDatabase = true)
        try {
            assertTrue(controller.showOnboarding.value, "Fresh controller must show onboarding")
            assertEquals(4, OnboardingStep.TOTAL_STEPS)

            controller.updateActiveProfile(name = "Obývák", isKids = true)
            assertEquals("Obývák", controller.storage.activeProfile.value.name)
            assertTrue(controller.storage.activeProfile.value.isKids)
            assertEquals(1, controller.storage.profiles.value.size)

            controller.completeOnboarding()
            assertFalse(controller.showOnboarding.value)
            assertEquals("1", controller.storage.getCachedMetadata("kelp_onboarding_completed_v1"))

            controller.restartOnboarding()
            assertTrue(controller.showOnboarding.value)
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun sourcesCountCzechPluralsAreAccurate() {
        assertEquals("0 doplňků", OnboardingCatalogData.formatSourcesCount(0, 0))
        assertEquals("1 doplněk", OnboardingCatalogData.formatSourcesCount(1, 0))
        assertEquals("3 doplňky", OnboardingCatalogData.formatSourcesCount(3, 0))
        assertEquals("5 doplňků  •  1 zdroj TV", OnboardingCatalogData.formatSourcesCount(5, 1))
        assertEquals("2 doplňky  •  3 zdroje TV", OnboardingCatalogData.formatSourcesCount(2, 3))
        assertEquals("0 doplňků  •  6 zdrojů TV", OnboardingCatalogData.formatSourcesCount(0, 6))
    }
}
