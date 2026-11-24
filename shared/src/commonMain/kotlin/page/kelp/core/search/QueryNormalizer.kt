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
 * Handles diacritic stripping, multi-character transliteration, release naming conventions,
 * sequel/numeral equivalence, year-prioritized vs. year-less variants, leading article removal,
 * interleaved multi-title query prioritization, and TMDb localized/international aliases.
 */
object QueryNormalizer {

    private val DIACRITICS_MAP: Map<Char, Char> = buildMap {
        "áàäâãåāăąǎ".forEach { put(it, 'a') }
        "čćĉċç".forEach { put(it, 'c') }
        "ďđð".forEach { put(it, 'd') }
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
        "úůùüûũūŭűų".forEach { put(it, 'u') }
        "ŵ".forEach { put(it, 'w') }
        "ýÿŷ".forEach { put(it, 'y') }
        "žźż".forEach { put(it, 'z') }
    }

    private val MULTI_CHAR_TRANSLIT: Map<Char, String> = mapOf(
        'ß' to "ss",
        'æ' to "ae",
        'Æ' to "Ae",
        'œ' to "oe",
        'Œ' to "Oe",
        'þ' to "th",
        'Þ' to "Th"
    )

    private val LEADING_ARTICLE_REGEX = Regex("""^(?:the|a|an)\s+""", RegexOption.IGNORE_CASE)
    private val INTRA_WORD_APOSTROPHE_REGEX = Regex("""(?<=[\p{L}\p{N}])['’`´](?=[\p{L}\p{N}])""")
    private val NON_ALPHANUM_REGEX = Regex("""[^a-z0-9]+""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val SEARCH_NOISE_PUNCT_REGEX = Regex("""[:;!?,"„“”‚‘…()\[\]{}/\\|]+""")
    private val HYPHEN_BETWEEN_WORDS_REGEX = Regex("""(?<=\p{L})-(?=\p{L})""")
    private val AMPERSAND_REGEX = Regex("""\s*&\s*""")

    // Sequel/part phrasing equivalence (ONLY matches when an explicit sequel indicator is already present)
    private val PART_WORD_TO_NUM = linkedMapOf(
        "part two" to 2,
        "part 2" to 2,
        "part ii" to 2,
        "chapter two" to 2,
        "chapter 2" to 2,
        "chapter ii" to 2,
        "cast druha" to 2,
        "cast 2" to 2,
        "dil druhy" to 2,
        "kapitola 2" to 2,
        "part three" to 3,
        "part 3" to 3,
        "part iii" to 3,
        "chapter three" to 3,
        "chapter 3" to 3,
        "chapter iii" to 3,
        "cast treti" to 3,
        "cast 3" to 3,
        "part four" to 4,
        "part 4" to 4,
        "part iv" to 4,
        "chapter four" to 4,
        "chapter 4" to 4,
        "chapter iv" to 4,
        "cast ctvrta" to 4,
        "part five" to 5,
        "part 5" to 5,
        "part v" to 5
    )

    // Case-sensitive multi-character Roman numerals only (excludes single letters V and X to avoid "Malcolm X" -> "Malcolm 10")
    private val ROMAN_TO_ARABIC = mapOf(
        "II" to 2,
        "III" to 3,
        "IV" to 4,
        "VI" to 6,
        "VII" to 7,
        "VIII" to 8,
        "IX" to 9
    )

    private val TRAILING_ROMAN_REGEX = Regex("""^(.+?)\s+(II|III|IV|VI|VII|VIII|IX)$""")
    private val TRAILING_QUERY_META_REGEX = Regex("""(?:\s+(?:(?:19|20)\d{2}|s\d{1,2}e\d{1,3}|\d{1,2}x\d{1,3}|cz|sk|en))+$""", RegexOption.IGNORE_CASE)

    /**
     * Strips diacritics while preserving original case and punctuation.
     * Also transliterates ligatures (`ß`, `æ`, `œ`, `þ`) cleanly.
     */
    fun stripDiacritics(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length + 4)
        for (ch in input) {
            val multi = MULTI_CHAR_TRANSLIT[ch]
            if (multi != null) {
                sb.append(multi)
                continue
            }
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
     * Lowercases, strips diacritics, collapses intra-word apostrophes (`Don't` -> `dont`,
     * `Ocean's` -> `oceans`), replaces remaining non-alphanumeric sequences with single spaces, and trims.
     */
    fun normalizeText(input: String): String {
        if (input.isBlank()) return ""
        val ascii = stripDiacritics(input).lowercase()
        val apostropheCollapsed = INTRA_WORD_APOSTROPHE_REGEX.replace(ascii, "")
        return apostropheCollapsed
            .replace(NON_ALPHANUM_REGEX, " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    /**
     * Strips search-breaking punctuation (`:`, `;`, `!`, `?`, quotes, brackets) while preserving
     * readable spaces and letter case, and collapses intra-word apostrophes (`Ocean's` -> `Oceans`)
     * so full-text search APIs match scene/release filenames cleanly.
     */
    fun cleanForTextSearch(input: String): String {
        if (input.isBlank()) return ""
        return INTRA_WORD_APOSTROPHE_REGEX.replace(input, "")
            .replace("'", "")
            .replace("’", "")
            .replace(SEARCH_NOISE_PUNCT_REGEX, " ")
            .replace(" - ", " ")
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

    internal data class EquivalentTitleForms(
        val queryForms: List<String>,
        val matchOnlyForms: List<String>
    )

    /**
     * Expands legitimate equivalent variants for a single title:
     * - `queryForms`: clean forms suitable for both search queries and filename matching
     *   (collapsed apostrophe `Don't` -> `Dont`, ampersand `&` -> `and`, compound hyphen
     *   `Spider-Man` -> `Spiderman`, explicit sequel/Roman-numeral `Dune: Part Two` -> `Dune 2`,
     *   `Rocky II` -> `Rocky 2`).
     * - `matchOnlyForms`: variants only for strict filename matching (e.g., split apostrophe
     *   `Don t Look Up` so dotted filenames like `Don.t.Look.Up.mkv` match without polluting search queries).
     * Never fabricates a sequel number when none is present, and never converts arbitrary trailing
     * Arabic numbers into Roman numerals (e.g., `District 9` stays `District 9`).
     */
    internal fun expandEquivalentTitleForms(rawTitle: String): EquivalentTitleForms {
        val clean = rawTitle.trim().replace(WHITESPACE_REGEX, " ")
        if (clean.isEmpty()) return EquivalentTitleForms(emptyList(), emptyList())

        val queryForms = linkedSetOf<String>()
        val matchOnlyForms = linkedSetOf<String>()
        val norm = normalizeText(clean)

        // 0. Apostrophe equivalence: collapsed form for queries + matching; split form for matching only
        if (INTRA_WORD_APOSTROPHE_REGEX.containsMatchIn(clean)) {
            val collapsed = INTRA_WORD_APOSTROPHE_REGEX.replace(clean, "")
            val split = INTRA_WORD_APOSTROPHE_REGEX.replace(clean, " ").replace(WHITESPACE_REGEX, " ").trim()
            if (!collapsed.equals(clean, ignoreCase = true)) queryForms.add(collapsed)
            if (!split.equals(clean, ignoreCase = true)) matchOnlyForms.add(split)
        }

        // 1. Ampersand equivalence: "Rick & Morty" -> "Rick and Morty"
        if (clean.contains('&')) {
            queryForms.add(AMPERSAND_REGEX.replace(clean, " and ").replace(WHITESPACE_REGEX, " ").trim())
        }

        // 2. Hyphenated compound equivalence: "Spider-Man: No Way Home" -> "Spiderman: No Way Home"
        if (HYPHEN_BETWEEN_WORDS_REGEX.containsMatchIn(clean)) {
            val collapsed = HYPHEN_BETWEEN_WORDS_REGEX.replace(clean, "")
            if (!collapsed.equals(clean, ignoreCase = true)) {
                queryForms.add(collapsed)
            }
        }

        // 3. Explicit "Part Two" / "Část druhá" / "Chapter 4" -> "<Base> <Num>"
        for ((phrase, num) in PART_WORD_TO_NUM) {
            if (norm.endsWith(" $phrase") && norm.length > phrase.length + 2) {
                val baseNorm = norm.removeSuffix(" $phrase").trim()
                if (baseNorm.length >= 2) {
                    val baseWordsCount = baseNorm.split(' ').size
                    val cleanedOrigWords = cleanForTextSearch(clean).split(' ').filter { it.isNotBlank() }
                    val readableBase = if (cleanedOrigWords.size >= baseWordsCount) {
                        cleanedOrigWords.take(baseWordsCount).joinToString(" ")
                    } else {
                        baseNorm
                    }
                    queryForms.add("$readableBase $num")
                }
                break
            }
        }

        // 4. Explicit uppercase multi-char trailing Roman -> Arabic numeral: "Rocky II" -> "Rocky 2"
        val cleanNoPunct = cleanForTextSearch(clean)
        val romanMatch = TRAILING_ROMAN_REGEX.find(cleanNoPunct)
        if (romanMatch != null) {
            val base = romanMatch.groupValues[1].trim()
            val num = ROMAN_TO_ARABIC[romanMatch.groupValues[2]]
            if (base.length >= 2 && num != null) {
                queryForms.add("$base $num")
            }
        }

        queryForms.removeIf { it.equals(clean, ignoreCase = true) || it.isBlank() }
        matchOnlyForms.removeIf { it.equals(clean, ignoreCase = true) || it.isBlank() || it in queryForms }
        return EquivalentTitleForms(queryForms.toList(), matchOnlyForms.toList())
    }

    /**
     * Selects high-signal, non-redundant text search queries for declarative/text-search addons.
     * Filters out punctuation-heavy duplicates (`.`, `_`, `(`, `)`, `:`) when clean space-separated
     * queries exist, deduplicates by normalized tokens while preserving UTF-8/ASCII distinction unless
     * [preferAscii] is enabled, and round-robins across distinct title stems so no single stem
     * monopolizes the query budget.
     */
    fun selectTextSearchQueries(
        rawQueries: List<String>,
        fallbackTitle: String,
        maxQueries: Int = 8,
        preferAscii: Boolean = false
    ): List<String> {
        val cap = maxQueries.coerceIn(1, 20)
        val source = rawQueries.ifEmpty { listOf(fallbackTitle) }
        val cleanCandidates = mutableListOf<String>()
        val noisyCandidates = mutableListOf<String>()

        for (raw in source) {
            val trimmed = raw.trim().replace(WHITESPACE_REGEX, " ")
            if (trimmed.isBlank()) continue
            val hasReleaseNoise = trimmed.contains('.') ||
                trimmed.contains('_') ||
                trimmed.contains('(') ||
                trimmed.contains(')') ||
                trimmed.contains(':')
            if (hasReleaseNoise) {
                noisyCandidates.add(trimmed)
            } else {
                cleanCandidates.add(trimmed)
            }
        }

        val deduped = mutableListOf<String>()
        val seenKeys = mutableSetOf<String>()

        fun addFromPool(pool: List<String>) {
            for (candidate in pool) {
                val queryText = if (preferAscii) stripDiacritics(candidate) else candidate
                val trimmed = queryText.trim().replace(WHITESPACE_REGEX, " ")
                if (trimmed.isBlank()) continue

                val normTokens = normalizeText(trimmed)
                if (normTokens.isBlank()) continue
                val isAscii = stripDiacritics(trimmed) == trimmed
                val dedupKey = if (preferAscii) {
                    "ascii:$normTokens"
                } else {
                    "${if (isAscii) "ascii" else "utf8"}:$normTokens"
                }
                if (seenKeys.add(dedupKey)) {
                    deduped.add(trimmed)
                }
            }
        }

        addFromPool(cleanCandidates)
        if (deduped.size < cap && noisyCandidates.isNotEmpty()) {
            val sanitizedNoisy = noisyCandidates
                .map { cleanForTextSearch(it.replace('.', ' ').replace('_', ' ')) }
                .filter { it.isNotBlank() }
            addFromPool(sanitizedNoisy)
        }

        if (deduped.isEmpty()) {
            return source.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(cap.coerceAtMost(3))
        }
        if (deduped.size <= cap) return deduped

        // Round-robin across distinct title stems so localized, original, and alias titles all get coverage
        val buckets = linkedMapOf<String, MutableList<String>>()
        for (q in deduped) {
            val stem = normalizeText(TRAILING_QUERY_META_REGEX.replace(q, "")).ifBlank { normalizeText(q) }
            buckets.getOrPut(stem) { mutableListOf() }.add(q)
        }
        val selected = mutableListOf<String>()
        var round = 0
        while (selected.size < cap) {
            var addedInRound = false
            for (bucket in buckets.values) {
                if (round < bucket.size) {
                    selected.add(bucket[round])
                    addedInRound = true
                    if (selected.size >= cap) break
                }
            }
            if (!addedInRound) break
            round++
        }
        return selected
    }

    /**
     * Builds a complete movie search plan from primary title, original title, release year,
     * and optional TMDb aliases / localized titles.
     *
     * Queries are emitted in interleaved tiers so text-search addons with a query budget cover
     * BOTH the international and localized titles (plus top aliases and language hints) before
     * spending requests on dotted/underscored release-style variants.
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
        val primaryTitleEntries = mutableListOf<String>()

        fun addCandidate(rawName: String, isPrimaryQueryTitle: Boolean) {
            val clean = rawName.trim().replace(WHITESPACE_REGEX, " ")
            if (clean.isEmpty()) return
            if (candidateTitles.none { it.equals(clean, ignoreCase = true) }) {
                candidateTitles.add(clean)
            }
            if (isPrimaryQueryTitle && primaryTitleEntries.none { it.equals(clean, ignoreCase = true) }) {
                primaryTitleEntries.add(clean)
            }
        }

        // Collect ordered title list: international original + localized title + article-stripped + aliases + sequel equivalents
        val distinctOriginal = originalTitle?.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) }
        if (distinctOriginal != null) {
            addCandidate(distinctOriginal, isPrimaryQueryTitle = true)
        }
        addCandidate(title, isPrimaryQueryTitle = true)

        if (distinctOriginal != null) {
            stripLeadingArticle(distinctOriginal)?.let { addCandidate(it, isPrimaryQueryTitle = true) }
        }
        stripLeadingArticle(title)?.let { addCandidate(it, isPrimaryQueryTitle = true) }

        for (alias in aliases) {
            val trimmed = alias.trim()
            if (trimmed.isNotEmpty()) {
                addCandidate(trimmed, isPrimaryQueryTitle = true)
            }
        }

        // Expand sequel/numeral & ampersand/compound equivalents into candidateTitles (and query list for key titles)
        val snapshotTitles = primaryTitleEntries.toList()
        for (baseTitle in snapshotTitles) {
            val expanded = expandEquivalentTitleForms(baseTitle)
            for (eq in expanded.queryForms) {
                addCandidate(eq, isPrimaryQueryTitle = primaryTitleEntries.size < 8)
            }
            for (matchOnly in expanded.matchOnlyForms) {
                addCandidate(matchOnly, isPrimaryQueryTitle = false)
            }
        }

        val cleanHints = includeLanguageHints.map { it.trim().uppercase() }.filter { it.isNotBlank() }.distinct()

        // --- PRIORITY TIER 1: Interleaved clean space-separated queries with year (highest search hit rate) ---
        if (cleanYear.isNotEmpty()) {
            for (rawName in primaryTitleEntries) {
                val searchClean = cleanForTextSearch(rawName)
                val asciiSearchClean = stripDiacritics(searchClean)
                if (searchClean.isNotEmpty()) {
                    prioritySet.add("$searchClean $cleanYear")
                }
                if (asciiSearchClean.isNotEmpty() && !asciiSearchClean.equals(searchClean, ignoreCase = true)) {
                    prioritySet.add("$asciiSearchClean $cleanYear")
                }
            }

            // Interleaved language-hinted queries (e.g., "Duna 2021 CZ", "Dune 2021 CZ")
            for (langHint in cleanHints) {
                for (rawName in primaryTitleEntries.take(3)) {
                    val searchClean = cleanForTextSearch(rawName)
                    val asciiSearchClean = stripDiacritics(searchClean)
                    if (asciiSearchClean.isNotEmpty()) {
                        prioritySet.add("$asciiSearchClean $cleanYear $langHint")
                    }
                    if (searchClean.isNotEmpty() && !searchClean.equals(asciiSearchClean, ignoreCase = true)) {
                        prioritySet.add("$searchClean $cleanYear $langHint")
                    }
                }
            }

            // --- PRIORITY TIER 2: Exact original punctuation & release-style variants (for WebDAV/Local/strict APIs) ---
            for (rawName in primaryTitleEntries) {
                val asciiClean = stripDiacritics(rawName)
                val normLower = normalizeText(rawName)
                val dotted = rawName.replace(' ', '.')
                val asciiDotted = asciiClean.replace(' ', '.')
                val underscored = rawName.replace(' ', '_')
                val hyphenated = rawName.replace(' ', '-')

                prioritySet.add("$rawName $cleanYear")
                if (!asciiClean.equals(rawName, ignoreCase = true)) {
                    prioritySet.add("$asciiClean $cleanYear")
                }
                if (normLower != rawName.lowercase()) {
                    prioritySet.add("$normLower $cleanYear")
                    prioritySet.add("${normLower.replace(' ', '.')}.$cleanYear")
                }
                prioritySet.add("$dotted.$cleanYear")
                prioritySet.add("${underscored}_$cleanYear")
                prioritySet.add("$hyphenated-$cleanYear")
                prioritySet.add("$rawName ($cleanYear)")
                if (!asciiClean.equals(rawName, ignoreCase = true)) {
                    prioritySet.add("$asciiDotted.$cleanYear")
                }
                for (langHint in cleanHints) {
                    prioritySet.add("$rawName $cleanYear $langHint")
                    prioritySet.add("$asciiDotted.$cleanYear.$langHint")
                }
            }

            // Cross-language combination ("LocalizedTitle OriginalTitle Year")
            if (distinctOriginal != null) {
                val normPrimary = normalizeText(title)
                val normOriginal = normalizeText(distinctOriginal)
                if (normPrimary.isNotEmpty() && normOriginal.isNotEmpty() && normPrimary != normOriginal) {
                    prioritySet.add("${cleanForTextSearch(title)} ${cleanForTextSearch(distinctOriginal)} $cleanYear")
                    prioritySet.add("${title.trim()} ${distinctOriginal.trim()} $cleanYear")
                    prioritySet.add("${stripDiacritics(title.trim())}.${stripDiacritics(distinctOriginal.trim())}.$cleanYear".replace(' ', '.'))
                }
            }
        }

        // --- FALLBACK TIER 1: Interleaved clean year-less queries (localized + original + language hints) ---
        // Crucial for releases that omit release year (very common in localized uploads like "Duna CZ 1080p.mkv")
        val fallbackOrderedTitles = buildList {
            // Put localized title first in fallback so localized year-less uploads are found immediately
            add(title.trim().replace(WHITESPACE_REGEX, " "))
            primaryTitleEntries.forEach { t ->
                if (none { it.equals(t, ignoreCase = true) }) add(t)
            }
        }.filter { it.isNotBlank() }

        for (rawName in fallbackOrderedTitles) {
            val searchClean = cleanForTextSearch(rawName)
            val asciiSearchClean = stripDiacritics(searchClean)
            if (searchClean.isNotEmpty()) fallbackSet.add(searchClean)
            if (asciiSearchClean.isNotEmpty() && !asciiSearchClean.equals(searchClean, ignoreCase = true)) {
                fallbackSet.add(asciiSearchClean)
            }
        }
        for (langHint in cleanHints) {
            for (rawName in fallbackOrderedTitles.take(3)) {
                val asciiSearchClean = stripDiacritics(cleanForTextSearch(rawName))
                if (asciiSearchClean.isNotEmpty()) {
                    fallbackSet.add("$asciiSearchClean $langHint")
                }
            }
        }
        // --- FALLBACK TIER 2: Original punctuation & dotted release variants without year ---
        for (rawName in fallbackOrderedTitles) {
            val asciiClean = stripDiacritics(rawName)
            val normLower = normalizeText(rawName)
            val dotted = rawName.replace(' ', '.')
            val asciiDotted = asciiClean.replace(' ', '.')
            fallbackSet.add(rawName)
            fallbackSet.add(dotted)
            if (!asciiClean.equals(rawName, ignoreCase = true)) {
                fallbackSet.add(asciiClean)
                fallbackSet.add(asciiDotted)
            }
            if (normLower != rawName.lowercase()) {
                fallbackSet.add(normLower)
            }
        }

        // If no release year was provided, promote clean year-less queries into priorityQueries so priority isn't empty
        if (prioritySet.isEmpty()) {
            prioritySet.addAll(fallbackSet)
            fallbackSet.clear()
        }

        return NormalizedSearchPlan(
            priorityQueries = prioritySet.filter { it.isNotBlank() },
            fallbackQueries = fallbackSet.filter { it.isNotBlank() && it !in prioritySet },
            candidateTitles = candidateTitles
        )
    }

    /**
     * Builds a complete TV episode search plan covering `S01E05`, `1x05`, diacritic-stripped,
     * localized/international interleaved queries, and season-1 / episode-title fallbacks.
     */
    fun buildEpisodeSearchPlan(
        showTitle: String,
        seasonNumber: Int,
        episodeNumber: Int,
        originalShowTitle: String? = null,
        episodeTitle: String? = null,
        aliases: Collection<String> = emptyList(),
        year: String = "",
        includeLanguageHints: List<String> = listOf("CZ")
    ): NormalizedSearchPlan {
        val prioritySet = linkedSetOf<String>()
        val fallbackSet = linkedSetOf<String>()
        val candidateTitles = linkedSetOf<String>()
        val orderedShowTitles = mutableListOf<String>()

        fun addShowCandidate(rawShowName: String, includeInQueries: Boolean) {
            val clean = rawShowName.trim().replace(WHITESPACE_REGEX, " ")
            if (clean.isEmpty()) return
            if (candidateTitles.none { it.equals(clean, ignoreCase = true) }) {
                candidateTitles.add(clean)
            }
            if (includeInQueries && orderedShowTitles.none { it.equals(clean, ignoreCase = true) }) {
                orderedShowTitles.add(clean)
            }
        }

        val distinctOriginalShow = originalShowTitle?.takeIf { it.isNotBlank() && !it.equals(showTitle, ignoreCase = true) }
        // Interleave international original title and localized title right at the top
        if (distinctOriginalShow != null) {
            addShowCandidate(distinctOriginalShow, includeInQueries = true)
        }
        addShowCandidate(showTitle, includeInQueries = true)

        if (distinctOriginalShow != null) {
            stripLeadingArticle(distinctOriginalShow)?.let { addShowCandidate(it, includeInQueries = true) }
        }
        stripLeadingArticle(showTitle)?.let { addShowCandidate(it, includeInQueries = true) }

        for (alias in aliases) {
            val trimmed = alias.trim()
            if (trimmed.isNotEmpty()) {
                addShowCandidate(trimmed, includeInQueries = true)
            }
        }

        // Equivalent forms (& -> and, hyphenated compounds, apostrophe collapse/split)
        for (base in orderedShowTitles.toList()) {
            val expanded = expandEquivalentTitleForms(base)
            for (eq in expanded.queryForms) {
                addShowCandidate(eq, includeInQueries = orderedShowTitles.size < 6)
            }
            for (matchOnly in expanded.matchOnlyForms) {
                addShowCandidate(matchOnly, includeInQueries = false)
            }
        }

        val sPadded = seasonNumber.toString().padStart(2, '0')
        val ePadded = episodeNumber.toString().padStart(2, '0')
        val cleanYear = year.trim().take(4).filter { it.isDigit() }
        val cleanHints = includeLanguageHints.map { it.trim().uppercase() }.filter { it.isNotBlank() }.distinct()

        // --- PRIORITY TIER 1: Interleaved clean `Show S01E05` across all primary show titles ---
        for (rawShow in orderedShowTitles) {
            val searchClean = cleanForTextSearch(rawShow)
            val asciiSearchClean = stripDiacritics(searchClean)
            if (searchClean.isNotEmpty()) {
                prioritySet.add("$searchClean S${sPadded}E$ePadded")
            }
            if (asciiSearchClean.isNotEmpty() && !asciiSearchClean.equals(searchClean, ignoreCase = true)) {
                prioritySet.add("$asciiSearchClean S${sPadded}E$ePadded")
            }
        }

        // --- PRIORITY TIER 2: Interleaved `Show 1x05` across top show titles ---
        for (rawShow in orderedShowTitles.take(4)) {
            val searchClean = cleanForTextSearch(rawShow)
            val asciiSearchClean = stripDiacritics(searchClean)
            if (searchClean.isNotEmpty()) {
                prioritySet.add("$searchClean ${seasonNumber}x$ePadded")
            }
            if (asciiSearchClean.isNotEmpty() && !asciiSearchClean.equals(searchClean, ignoreCase = true)) {
                prioritySet.add("$asciiSearchClean ${seasonNumber}x$ePadded")
            }
        }

        // --- PRIORITY TIER 3: Language-hinted `Show S01E05 CZ` + release-style dotted/underscored ---
        for (langHint in cleanHints) {
            for (rawShow in orderedShowTitles.take(2)) {
                val asciiSearchClean = stripDiacritics(cleanForTextSearch(rawShow))
                if (asciiSearchClean.isNotEmpty()) {
                    prioritySet.add("$asciiSearchClean S${sPadded}E$ePadded $langHint")
                }
            }
        }

        for (rawShow in orderedShowTitles) {
            val asciiClean = stripDiacritics(rawShow)
            val normLower = normalizeText(rawShow)
            val dotted = rawShow.replace(' ', '.')
            val asciiDotted = asciiClean.replace(' ', '.')
            val underscored = rawShow.replace(' ', '_')

            prioritySet.add("$rawShow S${sPadded}E$ePadded")
            prioritySet.add("$dotted.S${sPadded}E$ePadded")
            prioritySet.add("${underscored}_S${sPadded}E$ePadded")
            prioritySet.add("$rawShow ${seasonNumber}x$ePadded")
            prioritySet.add("$rawShow ${seasonNumber}x$episodeNumber")
            prioritySet.add("$dotted.${seasonNumber}x$ePadded")

            if (!asciiClean.equals(rawShow, ignoreCase = true)) {
                prioritySet.add("$asciiClean S${sPadded}E$ePadded")
                prioritySet.add("$asciiDotted.S${sPadded}E$ePadded")
            }
            if (normLower != rawShow.lowercase()) {
                prioritySet.add("$normLower S${sPadded}E$ePadded")
                prioritySet.add("${normLower.replace(' ', '.')}.S${sPadded}E$ePadded")
            }
        }

        // --- FALLBACK: Alternative episode formats (`S01 E05`, year-disambiguated, miniseries `E05`, episode title) ---
        for (rawShow in orderedShowTitles.take(3)) {
            val searchClean = cleanForTextSearch(rawShow)
            val asciiSearchClean = stripDiacritics(searchClean)
            if (searchClean.isNotEmpty()) {
                fallbackSet.add("$searchClean S$sPadded E$ePadded")
                if (cleanYear.isNotEmpty()) {
                    fallbackSet.add("$searchClean $cleanYear S${sPadded}E$ePadded")
                }
                if (seasonNumber == 1) {
                    fallbackSet.add("$searchClean E$ePadded")
                    if (asciiSearchClean.isNotEmpty() && !asciiSearchClean.equals(searchClean, ignoreCase = true)) {
                        fallbackSet.add("$asciiSearchClean E$ePadded")
                    }
                }
                if (!episodeTitle.isNullOrBlank()) {
                    fallbackSet.add("$searchClean S${sPadded}E$ePadded ${cleanForTextSearch(episodeTitle)}")
                }
            }
            fallbackSet.add("$rawShow S$sPadded E$ePadded")
        }

        return NormalizedSearchPlan(
            priorityQueries = prioritySet.filter { it.isNotBlank() },
            fallbackQueries = fallbackSet.filter { it.isNotBlank() && it !in prioritySet },
            candidateTitles = candidateTitles
        )
    }
}
