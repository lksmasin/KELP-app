package page.kelp.core.i18n

import java.util.Locale

actual fun detectSystemLanguageCode(): String {
    val lang = runCatching { Locale.getDefault().language.lowercase() }.getOrDefault("")
    return when (lang) {
        "cs", "cz" -> KelpLanguage.CS.code
        "sk" -> KelpLanguage.SK.code
        else -> KelpLanguage.EN.code
    }
}
