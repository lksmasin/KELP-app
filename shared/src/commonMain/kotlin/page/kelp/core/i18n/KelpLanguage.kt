package page.kelp.core.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Supported application UI & catalog languages.
 * Uses native autonyms so language selectors remain recognizable from any active language.
 */
enum class KelpLanguage(
    val code: String,
    val nativeName: String,
    val iso2: String
) {
    CS(code = "cs-CZ", nativeName = "Čeština", iso2 = "cs"),
    SK(code = "sk-SK", nativeName = "Slovenčina", iso2 = "sk"),
    EN(code = "en-US", nativeName = "English", iso2 = "en");

    companion object {
        fun fromCode(raw: String?): KelpLanguage {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return when {
                normalized.startsWith("sk") -> SK
                normalized.startsWith("en") -> EN
                normalized.startsWith("cs") || normalized.startsWith("cz") -> CS
                else -> CS
            }
        }

        fun displayNameWithCode(code: String): String {
            val lang = fromCode(code)
            return "${lang.nativeName} (${lang.code})"
        }
    }
}

/**
 * Detects the host OS / device default locale and maps it to one of the supported [KelpLanguage] codes.
 * Czech -> `cs-CZ`, Slovak -> `sk-SK`, English or other locales -> `en-US`.
 */
expect fun detectSystemLanguageCode(): String

/**
 * Global reactive localization holder shared across Compose UI (via [LocalKelpStrings])
 * and non-Composable layers (controllers, sync coordinator, offline manager, Android services).
 */
object KelpI18n {
    private val _languageFlow = MutableStateFlow(KelpLanguage.CS)
    val languageFlow: StateFlow<KelpLanguage> = _languageFlow.asStateFlow()

    val currentLanguage: KelpLanguage
        get() = _languageFlow.value

    val current: KelpStrings
        get() = stringsFor(_languageFlow.value)

    fun setLanguage(language: KelpLanguage) {
        if (_languageFlow.value != language) {
            _languageFlow.value = language
        }
    }

    fun setLanguageCode(code: String?) {
        setLanguage(KelpLanguage.fromCode(code))
    }

    fun stringsFor(language: KelpLanguage): KelpStrings = when (language) {
        KelpLanguage.CS -> CzechStrings
        KelpLanguage.SK -> SlovakStrings
        KelpLanguage.EN -> EnglishStrings
    }

    fun stringsFor(code: String?): KelpStrings = stringsFor(KelpLanguage.fromCode(code))

    /**
     * Checks whether a persisted collection name matches the built-in default Favorites name
     * in any supported language so the UI can always render it in the currently active language.
     */
    fun isDefaultFavoritesName(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.equals(CzechStrings.collectionFavorites, ignoreCase = true) ||
            trimmed.equals(SlovakStrings.collectionFavorites, ignoreCase = true) ||
            trimmed.equals(EnglishStrings.collectionFavorites, ignoreCase = true)
    }

    /**
     * Checks whether a persisted profile name matches the built-in default main profile name
     * in any supported language so unmodified default profiles adapt when switching language.
     */
    fun isDefaultMainProfileName(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.equals(CzechStrings.profileMainDefault, ignoreCase = true) ||
            trimmed.equals(SlovakStrings.profileMainDefault, ignoreCase = true) ||
            trimmed.equals(EnglishStrings.profileMainDefault, ignoreCase = true)
    }
}

val LocalKelpStrings = compositionLocalOf<KelpStrings> { CzechStrings }

@Composable
fun kelpStrings(): KelpStrings = LocalKelpStrings.current
