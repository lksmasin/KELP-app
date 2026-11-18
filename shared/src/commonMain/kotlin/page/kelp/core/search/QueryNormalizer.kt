package page.kelp.core.search

import kotlinx.serialization.Serializable

@Serializable
data class NormalizedSearchPlan(
    val priorityQueries: List<String>,
    val fallbackQueries: List<String>,
    val candidateTitles: Set<String>
) {
    val allQueries: List<String>
        get() = (priorityQueries + fallbackQueries).distinct()
}

/**
 * Intelligent query normalizer for movie and TV episode stream discovery.
 * Handles diacritic stripping, release naming conventions (dots, underscores, hyphens, brackets),
 * year-prioritized vs. year-less variants, leading article removal, and TMDb localized/international aliases.
 */
object QueryNormalizer {

    private val DIACRITICS_MAP: Map<Char, Char> = buildMap {
        "áàäâãåāăąǎ".forEach { put(it, 'a') }
        "čćĉċç".forEach { put(it, 'c') }
        "ďđ".forEach { put(it, 'd') }
        "éěèëêēĕėę".forEach { put(it, 'e') }
        "ĝğġģ".forEach { put(it, 'g') }
        "ĥħ".forEach { put(it, 'h') }
        "íìïîĩīĭįı".forEach { put(it, 'i') }
        "ĵ".forEach { put(it, 'j') }
        "ķ".forEach { put(it, 'k') }
        "ľĺļłŀ".forEach { put(it, 'l') }
        "ňńņŉŋñ".forEach { put(it, 'n') }
        "óòöôõøōŏőǒ".forEach { put(it, 'o') }
        "řŕŗ".forEach { put(it, 'r') }
        "šśŝşș".forEach { put(it, 's') }
        "ťţțŧ".forEach { put(it, 't') }
        "úůùüûũūŭůűų".forEach { put(it, 'u') }
        "ŵ".forEach { put(it, 'w') }
        "ýÿŷ".forEach { put(it, 'y') }
        "žźż".forEach { put(it, 'z') }
    }

    private val LEADING_ARTICLE_REGEX = Regex("""^(?:the|a|an)\s+""", RegexOption.IGNORE_CASE)
    private val NON_ALPHANUM_REGEX = Regex("""[^a-z0-9]+""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    /**
     * Strips diacritics while preserving original case and punctuation.
     */
    fun stripDiacritics(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val lower = ch.lowercaseChar()
            val mapped = DIACRITICS_MAP[lower]
            if (mapped != null) {
                sb.append(if (ch.isUpperCase()) mapped.uppercaseChar() else mapped)
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Lowercases, strips diacritics, replaces all non-alphanumeric sequences with single spaces, and trims.
     */
    fun normalizeText(input: String): String {
        if (input.isBlank()) return ""
        val ascii = stripDiacritics(input).lowercase()
        return ascii
            .replace(NON_ALPHANUM_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    /**
     * Removes leading English articles ("The ", "A ", "An ") if the remaining title has at least 3 characters.
     */
    fun stripLeadingArticle(title: String): String? {
        val stripped = title.trim().replaceFirst(LEADING_ARTICLE_REGEX, "").trim()
        return stripped.takeIf { it != title.trim() && it.length >= 3 }
    }

    /**
     * Builds a complete movie search plan from primary title, original title, release year,
     * and optional TMDb aliases / localized titles.
     */
    fun buildMovieSearchPlan(
        title: String,
        year: String = "",
        originalTitle: String? = null,
        aliases: Collection<String> = emptyList(),
        includeLanguageHints: List<String> = listOf("CZ")
    ): NormalizedSearchPlan {
        val cleanYear = year.trim().take(4).filter { it.isDigit() }
        val prioritySet = linkedSetOf<String>()
        val fallbackSet = linkedSetOf<String>()
        val candidateTitles = linkedSetOf<String>()

        fun registerCandidateVariants(rawName: String) {
            val clean = rawName.trim().replace(WHITESPACE_REGEX, " ")
            if (clean.isEmpty()) return
            candidateTitles.add(clean)

            val asciiClean = stripDiacritics(clean)
            val normLower = normalizeText(clean)
            val dotted = clean.replace(' ', '.')
            val asciiDotted = asciiClean.replace(' ', '.')
            val underscored = clean.replace(' ', '_')
            val hyphenated = clean.replace(' ', '-')
            val compressed = clean.replace(" ", "")

            if (cleanYear.isNotEmpty()) {
                prioritySet.add("$clean $cleanYear")
                prioritySet.add("$dotted.$cleanYear")
                prioritySet.add("${underscored}_$cleanYear")
                prioritySet.add("$hyphenated-$cleanYear")
                prioritySet.add("$clean ($cleanYear)")
                prioritySet.add("$compressed$cleanYear")

                if (!asciiClean.equals(clean, ignoreCase = true)) {
                    prioritySet.add("$asciiClean $cleanYear")
                    prioritySet.add("$asciiDotted.$cleanYear")
                }
                if (normLower != clean.lowercase()) {
                    prioritySet.add("$normLower $cleanYear")
                    prioritySet.add("${normLower.replace(' ', '.')}.$cleanYear")
                }

                for (langHint in includeLanguageHints) {
                    if (langHint.isNotBlank()) {
                        prioritySet.add("$clean $cleanYear $langHint")
                        prioritySet.add("$asciiDotted.$cleanYear.$langHint")
                    }
                }
            }

            fallbackSet.add(clean)
            fallbackSet.add(dotted)
            if (!asciiClean.equals(clean, ignoreCase = true)) {
                fallbackSet.add(asciiClean)
                fallbackSet.add(asciiDotted)
            }
            if (normLower != clean.lowercase()) {
                fallbackSet.add(normLower)
            }
        }

        // 1. Original / international title first (most widely used in release filenames)
        if (!originalTitle.isNullOrBlank() && !originalTitle.equals(title, ignoreCase = true)) {
            registerCandidateVariants(originalTitle)
            stripLeadingArticle(originalTitle)?.let { registerCandidateVariants(it) }
        }

        // 2. Primary localized title
        registerCandidateVariants(title)
        stripLeadingArticle(title)?.let { registerCandidateVariants(it) }

        // 3. TMDb alternative titles & translations
        for (alias in aliases) {
            val trimmed = alias.trim()
            if (trimmed.isNotEmpty() && candidateTitles.none { it.equals(trimmed, ignoreCase = true) }) {
                registerCandidateVariants(trimmed)
            }
        }

        // 4. Cross-language combination ("LocalizedTitle OriginalTitle Year")
        if (!originalTitle.isNullOrBlank() && cleanYear.isNotEmpty()) {
            val normPrimary = normalizeText(title)
            val normOriginal = normalizeText(originalTitle)
            if (normPrimary.isNotEmpty() && normOriginal.isNotEmpty() && normPrimary != normOriginal) {
                prioritySet.add("${title.trim()} ${originalTitle.trim()} $cleanYear")
                prioritySet.add("${stripDiacritics(title.trim())}.${stripDiacritics(originalTitle.trim())}.$cleanYear".replace(' ', '.'))
            }
        }

        return NormalizedSearchPlan(
            priorityQueries = prioritySet.filter { it.isNotBlank() },
            fallbackQueries = fallbackSet.filter { it.isNotBlank() && it !in prioritySet },
            candidateTitles = candidateTitles
        )
    }

    /**
     * Builds a complete TV episode search plan covering S01E05, 1x05, and normalized alias combinations.
     */
    fun buildEpisodeSearchPlan(
        showTitle: String,
        seasonNumber: Int,
        episodeNumber: Int,
        originalShowTitle: String? = null,
        episodeTitle: String? = null,
        aliases: Collection<String> = emptyList()
    ): NormalizedSearchPlan {
        val prioritySet = linkedSetOf<String>()
        val fallbackSet = linkedSetOf<String>()
        val candidateTitles = linkedSetOf<String>()

        val sPadded = seasonNumber.toString().padStart(2, '0')
        val ePadded = episodeNumber.toString().padStart(2, '0')

        fun registerShowEpisodeVariants(rawShowName: String) {
            val clean = rawShowName.trim().replace(WHITESPACE_REGEX, " ")
            if (clean.isEmpty()) return
            candidateTitles.add(clean)

            val asciiClean = stripDiacritics(clean)
            val normLower = normalizeText(clean)
            val dotted = clean.replace(' ', '.')
            val asciiDotted = asciiClean.replace(' ', '.')
            val underscored = clean.replace(' ', '_')

            // Standard S01E05 patterns
            prioritySet.add("$clean S${sPadded}E$ePadded")
            prioritySet.add("$dotted.S${sPadded}E$ePadded")
            prioritySet.add("${underscored}_S${sPadded}E$ePadded")

            // 1x05 / 1x5 patterns
            prioritySet.add("$clean ${seasonNumber}x$ePadded")
            prioritySet.add("$clean ${seasonNumber}x$episodeNumber")
            prioritySet.add("$dotted.${seasonNumber}x$ePadded")

            // Diacritic-stripped & normalized variants
            if (!asciiClean.equals(clean, ignoreCase = true)) {
                prioritySet.add("$asciiClean S${sPadded}E$ePadded")
                prioritySet.add("$asciiDotted.S${sPadded}E$ePadded")
            }
            if (normLower != clean.lowercase()) {
                prioritySet.add("$normLower S${sPadded}E$ePadded")
                prioritySet.add("${normLower.replace(' ', '.')}.S${sPadded}E$ePadded")
            }

            if (!episodeTitle.isNullOrBlank()) {
                fallbackSet.add("$clean S${sPadded}E$ePadded ${episodeTitle.trim()}")
            }
            fallbackSet.add("$clean S$sPadded E$ePadded")
        }

        registerShowEpisodeVariants(showTitle)
        if (!originalShowTitle.isNullOrBlank() && !originalShowTitle.equals(showTitle, ignoreCase = true)) {
            registerShowEpisodeVariants(originalShowTitle)
            stripLeadingArticle(originalShowTitle)?.let { registerShowEpisodeVariants(it) }
        }
        for (alias in aliases) {
            val trimmed = alias.trim()
            if (trimmed.isNotEmpty() && candidateTitles.none { it.equals(trimmed, ignoreCase = true) }) {
                registerShowEpisodeVariants(trimmed)
            }
        }

        return NormalizedSearchPlan(
            priorityQueries = prioritySet.filter { it.isNotBlank() },
            fallbackQueries = fallbackSet.filter { it.isNotBlank() && it !in prioritySet },
            candidateTitles = candidateTitles
        )
    }
}
