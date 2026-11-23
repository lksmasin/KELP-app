package page.kelp

import page.kelp.core.i18n.CzechStrings
import page.kelp.core.i18n.EnglishStrings
import page.kelp.core.i18n.KelpI18n
import page.kelp.core.i18n.KelpLanguage
import page.kelp.core.i18n.SlovakStrings
import page.kelp.core.onboarding.OnboardingCatalogData
import page.kelp.core.onboarding.OnboardingStep
import page.kelp.core.search.MediaTagParser
import page.kelp.core.search.StreamQuickFilter
import page.kelp.core.search.StreamSortMode
import page.kelp.core.sync.SyncPlatformKind
import page.kelp.ui.KelpAppController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class KelpI18nTest {

    @Test
    fun languageCodeParsingAndAutonyms() {
        assertEquals(KelpLanguage.CS, KelpLanguage.fromCode("cs-CZ"))
        assertEquals(KelpLanguage.CS, KelpLanguage.fromCode("cs"))
        assertEquals(KelpLanguage.CS, KelpLanguage.fromCode("CZ"))
        assertEquals(KelpLanguage.SK, KelpLanguage.fromCode("sk-SK"))
        assertEquals(KelpLanguage.SK, KelpLanguage.fromCode("sk"))
        assertEquals(KelpLanguage.EN, KelpLanguage.fromCode("en-US"))
        assertEquals(KelpLanguage.EN, KelpLanguage.fromCode("en-GB"))
        assertEquals(KelpLanguage.EN, KelpLanguage.fromCode("en"))
        assertEquals(KelpLanguage.CS, KelpLanguage.fromCode(null))
        assertEquals(KelpLanguage.CS, KelpLanguage.fromCode("de-DE"))

        assertEquals("Čeština", KelpLanguage.CS.nativeName)
        assertEquals("Slovenčina", KelpLanguage.SK.nativeName)
        assertEquals("English", KelpLanguage.EN.nativeName)
        assertEquals("Slovenčina (sk-SK)", KelpLanguage.displayNameWithCode("sk-SK"))
    }

    @Test
    fun pluralsAreGrammaticallyAccurateAcrossCsSkEn() {
        // Czech (1 / 2-4 / 0, 5+)
        assertEquals("0 řad", CzechStrings.seasonsCount(0))
        assertEquals("1 řada", CzechStrings.seasonsCount(1))
        assertEquals("3 řady", CzechStrings.seasonsCount(3))
        assertEquals("5 řad", CzechStrings.seasonsCount(5))
        assertEquals("1 díl", CzechStrings.episodesCount(1))
        assertEquals("4 díly", CzechStrings.episodesCount(4))
        assertEquals("10 dílů", CzechStrings.episodesCount(10))

        // Slovak (1 / 2-4 / 0, 5+)
        assertEquals("0 sérií", SlovakStrings.seasonsCount(0))
        assertEquals("1 séria", SlovakStrings.seasonsCount(1))
        assertEquals("2 série", SlovakStrings.seasonsCount(2))
        assertEquals("5 sérií", SlovakStrings.seasonsCount(5))
        assertEquals("1 diel", SlovakStrings.episodesCount(1))
        assertEquals("3 diely", SlovakStrings.episodesCount(3))
        assertEquals("8 dielov", SlovakStrings.episodesCount(8))
        assertEquals("1 doplnok", SlovakStrings.addonsCount(1))
        assertEquals("2 doplnky", SlovakStrings.addonsCount(2))
        assertEquals("5 doplnkov", SlovakStrings.addonsCount(5))
        assertEquals("1 zariadenie", SlovakStrings.devicesCount(1))
        assertEquals("3 zariadenia", SlovakStrings.devicesCount(3))
        assertEquals("5 zariadení", SlovakStrings.devicesCount(5))

        // English (1 / 0, 2+)
        assertEquals("0 seasons", EnglishStrings.seasonsCount(0))
        assertEquals("1 season", EnglishStrings.seasonsCount(1))
        assertEquals("4 seasons", EnglishStrings.seasonsCount(4))
        assertEquals("1 episode", EnglishStrings.episodesCount(1))
        assertEquals("2 episodes", EnglishStrings.episodesCount(2))
        assertEquals("1 add-on", EnglishStrings.addonsCount(1))
        assertEquals("0 add-ons", EnglishStrings.addonsCount(0))
        assertEquals("1 device", EnglishStrings.devicesCount(1))
        assertEquals("3 devices", EnglishStrings.devicesCount(3))
    }

    @Test
    fun onboardingAndSharedModelsLocalizeProperly() {
        assertEquals("Welcome to KELP", OnboardingStep.WELCOME.localizedTitle(EnglishStrings))
        assertEquals("Vitajte v KELP", OnboardingStep.WELCOME.localizedTitle(SlovakStrings))
        assertEquals("Vítejte v KELP", OnboardingStep.WELCOME.localizedTitle(CzechStrings))

        assertEquals("1 add-on  •  2 TV sources", OnboardingCatalogData.formatSourcesCount(1, 2, EnglishStrings))
        assertEquals("1 doplnok  •  2 zdroje TV", OnboardingCatalogData.formatSourcesCount(1, 2, SlovakStrings))
        assertEquals("1 doplněk  •  2 zdroje TV", OnboardingCatalogData.formatSourcesCount(1, 2, CzechStrings))

        assertEquals("Recommended", StreamSortMode.RECOMMENDED.localizedLabel(EnglishStrings))
        assertEquals("Odporúčané", StreamSortMode.RECOMMENDED.localizedLabel(SlovakStrings))
        assertEquals("All", StreamQuickFilter.ALL.localizedLabel(EnglishStrings))
        assertEquals("Všetko", StreamQuickFilter.ALL.localizedLabel(SlovakStrings))

        assertEquals("Android Phone", SyncPlatformKind.ANDROID_MOBILE.localizedLabel(EnglishStrings))
        assertEquals("Android telefón", SyncPlatformKind.ANDROID_MOBILE.localizedLabel(SlovakStrings))

        val czDubTags = MediaTagParser.parse("Dune.2021.1080p.CZ.mkv")
        assertEquals("CZ DAB", czDubTags.localizedLanguageBadge(CzechStrings))
        assertEquals("CZ DAB", czDubTags.localizedLanguageBadge(SlovakStrings))
        assertEquals("CZ DUB", czDubTags.localizedLanguageBadge(EnglishStrings))

        val czSubTags = MediaTagParser.parse("Dune.2021.1080p.EN.CZ.titulky.mkv")
        assertEquals("EN • CZ TIT", czSubTags.localizedLanguageBadge(CzechStrings))
        assertEquals("EN • CZ SUB", czSubTags.localizedLanguageBadge(EnglishStrings))

        assertEquals("Action", EnglishStrings.genreName(28))
        assertEquals("Akčný", SlovakStrings.genreName(28))
        assertEquals("Akční", CzechStrings.genreName(28))

        assertTrue(KelpI18n.isDefaultFavoritesName("Oblíbené"))
        assertTrue(KelpI18n.isDefaultFavoritesName("Obľúbené"))
        assertTrue(KelpI18n.isDefaultFavoritesName("Favorites"))
        assertFalse(KelpI18n.isDefaultFavoritesName("Sci-Fi"))

        assertTrue(KelpI18n.isDefaultMainProfileName("Hlavní profil"))
        assertTrue(KelpI18n.isDefaultMainProfileName("Hlavný profil"))
        assertTrue(KelpI18n.isDefaultMainProfileName("Main Profile"))
        assertFalse(KelpI18n.isDefaultMainProfileName("Living Room"))
    }

    @Test
    fun controllerLanguageSwitchUpdatesGlobalI18nAndTmdb() {
        val prevLang = KelpI18n.currentLanguage
        val controller = KelpAppController(inMemoryDatabase = true)
        try {
            assertEquals("cs-CZ", controller.appSettings.value.language)
            assertEquals(KelpLanguage.CS, KelpI18n.currentLanguage)

            controller.updateSettings { it.copy(language = "sk-SK") }
            assertEquals("sk-SK", controller.tmdbClient.language)
            assertEquals(KelpLanguage.SK, KelpI18n.currentLanguage)
            assertEquals("Domov", KelpI18n.current.navHome)

            controller.updateSettings { it.copy(language = "en-US") }
            assertEquals("en-US", controller.tmdbClient.language)
            assertEquals(KelpLanguage.EN, KelpI18n.currentLanguage)
            assertEquals("Home", KelpI18n.current.navHome)
            assertNotEquals(CzechStrings.settingsTitle, EnglishStrings.settingsTitle)
            assertNotEquals(CzechStrings.settingsTitle, SlovakStrings.settingsTitle)
        } finally {
            controller.dispose()
            KelpI18n.setLanguage(prevLang)
        }
    }
}
