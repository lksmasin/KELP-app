package page.kelp.core.network

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import page.kelp.core.addon.StremioAddonClient
import page.kelp.core.model.CastMember
import page.kelp.core.model.MediaExternalIds
import page.kelp.core.model.MediaSummary
import page.kelp.core.model.MediaType
import page.kelp.core.model.Movie
import page.kelp.core.model.TmdbAlternativeTitle
import page.kelp.core.model.TvEpisode
import page.kelp.core.model.TvEpisodeAirSummary
import page.kelp.core.model.TvSeason
import page.kelp.core.model.TvShow
import page.kelp.core.model.VideoClip
import page.kelp.core.search.TmdbAliasProvider

data class TmdbMemoryCacheStats(
    val aliasEntries: Int = 0,
    val clearLogoEntries: Int = 0,
    val seasonCountEntries: Int = 0
) {
    val totalEntries: Int
        get() = aliasEntries + clearLogoEntries + seasonCountEntries
}

class TmdbApiClient(
    private val httpClient: HttpClient,
    var language: String = "cs-CZ",
    private val bearerToken: String = DEFAULT_READ_BEARER_TOKEN,
    private val json: Json = StremioAddonClient.DefaultStremioJson
) : TmdbAliasProvider {

    private val cacheLock = Any()
    private val aliasCache = LinkedHashMap<String, List<String>>(64, 0.75f, true)
    private val clearLogoCache = LinkedHashMap<String, String?>(128, 0.75f, true)
    private val seasonCountCache = LinkedHashMap<Int, Int?>(128, 0.75f, true)

    fun getMemoryCacheStats(): TmdbMemoryCacheStats = synchronized(cacheLock) {
        TmdbMemoryCacheStats(
            aliasEntries = aliasCache.size,
            clearLogoEntries = clearLogoCache.size,
            seasonCountEntries = seasonCountCache.size
        )
    }

    fun clearMemoryCaches(): Int = synchronized(cacheLock) {
        val count = aliasCache.size + clearLogoCache.size + seasonCountCache.size
        aliasCache.clear()
        clearLogoCache.clear()
        seasonCountCache.clear()
        count
    }

    fun hasCachedClearLogo(mediaType: MediaType, tmdbId: Int): Boolean = synchronized(cacheLock) {
        clearLogoCache.containsKey("${mediaType.name}:$tmdbId")
    }

    fun getCachedClearLogoUrl(mediaType: MediaType, tmdbId: Int): String? = synchronized(cacheLock) {
        clearLogoCache["${mediaType.name}:$tmdbId"]
    }

    fun hasCachedSeasonCount(tmdbId: Int): Boolean = synchronized(cacheLock) {
        seasonCountCache.containsKey(tmdbId)
    }

    fun getCachedSeasonCount(tmdbId: Int): Int? = synchronized(cacheLock) {
        seasonCountCache[tmdbId]
    }

    override suspend fun fetchAliases(mediaType: MediaType, tmdbId: Int): List<String> {
        val cacheKey = "${mediaType.name}:$tmdbId"
        synchronized(cacheLock) {
            aliasCache[cacheKey]?.let { return it }
        }

        val (altResult, transResult) = coroutineScope {
            val altDef = async { fetchAlternativeTitlesResult(mediaType, tmdbId) }
            val transDef = async { fetchTranslationTitlesResult(mediaType, tmdbId) }
            altDef.await() to transDef.await()
        }
        val anySucceeded = altResult.first || transResult.first
        val altTitles = altResult.second
        val translations = transResult.second

        val czSkAlts = altTitles.filter { it.countryCode == "CZ" || it.countryCode == "SK" }.map { it.title }
        val enAlts = altTitles.filter { it.countryCode == "US" || it.countryCode == "GB" }.map { it.title }
        val romanizedOtherAlts = altTitles
            .filter { it.countryCode !in PREFERRED_ALIAS_COUNTRIES && isLatinScriptTitle(it.title) }
            .map { it.title }

        val seenNorm = mutableSetOf<String>()
        val merged = (translations + czSkAlts + enAlts + romanizedOtherAlts)
            .map { it.trim() }
            .filter { title ->
                if (title.length < 2) return@filter false
                val norm = page.kelp.core.search.QueryNormalizer.normalizeText(title)
                norm.length >= 2 && seenNorm.add(norm)
            }
            .take(6)

        // Avoid poisoning the cache with empty results when both requests failed (e.g., offline startup)
        if (anySucceeded) {
            synchronized(cacheLock) {
                if (aliasCache.size > 256) {
                    aliasCache.keys.firstOrNull()?.let { aliasCache.remove(it) }
                }
                aliasCache[cacheKey] = merged
            }
        }
        return merged
    }

    private fun isLatinScriptTitle(title: String): Boolean {
        val stripped = page.kelp.core.search.QueryNormalizer.stripDiacritics(title)
        val letters = stripped.count { it.isLetter() }
        if (letters < 2) return false
        val asciiLetters = stripped.count { it in 'a'..'z' || it in 'A'..'Z' }
        return asciiLetters == letters
    }

    suspend fun fetchTrendingAll(page: Int = 1): List<MediaSummary> = coroutineScope {
        val moviesDef = async { fetchTrendingMovies(page).map { it.toSummary() } }
        val showsDef = async { fetchTrendingTv(page).map { it.toSummary() } }
        (moviesDef.await() + showsDef.await()).sortedByDescending { it.voteAverage }
    }

    suspend fun fetchTrendingMovies(page: Int = 1): List<Movie> =
        fetchMovieList("$BASE_URL/trending/movie/day", mapOf("language" to language, "page" to page.toString()))

    suspend fun fetchTrendingTv(page: Int = 1): List<TvShow> =
        fetchTvList("$BASE_URL/trending/tv/day", mapOf("language" to language, "page" to page.toString()))

    suspend fun fetchPopularMovies(page: Int = 1): List<Movie> =
        fetchMovieList("$BASE_URL/movie/popular", mapOf("language" to language, "page" to page.toString()))

    suspend fun fetchNowPlayingMovies(page: Int = 1): List<Movie> =
        fetchMovieList("$BASE_URL/movie/now_playing", mapOf("language" to language, "page" to page.toString()))

    suspend fun fetchUpcomingMovies(page: Int = 1): List<Movie> =
        fetchMovieList("$BASE_URL/movie/upcoming", mapOf("language" to language, "page" to page.toString()))

    suspend fun fetchTopRatedMovies(page: Int = 1): List<Movie> =
        fetchMovieList("$BASE_URL/movie/top_rated", mapOf("language" to language, "page" to page.toString()))

    suspend fun fetchPopularTv(page: Int = 1): List<TvShow> =
        fetchTvList("$BASE_URL/tv/popular", mapOf("language" to language, "page" to page.toString()))

    suspend fun fetchTopRatedTv(page: Int = 1): List<TvShow> =
        fetchTvList("$BASE_URL/tv/top_rated", mapOf("language" to language, "page" to page.toString()))

    suspend fun fetchOnTheAirTv(page: Int = 1): List<TvShow> =
        fetchTvList("$BASE_URL/tv/on_the_air", mapOf("language" to language, "page" to page.toString()))

    suspend fun discoverMoviesByGenre(
        genreId: Int?,
        sortBy: String = "popularity.desc",
        page: Int = 1,
        isKids: Boolean = false,
        maxAgeRating: Int = 12
    ): List<Movie> = fetchMovieList(
        "$BASE_URL/discover/movie",
        buildMap {
            put("language", language)
            put("page", page.toString())
            put("include_adult", "false")
            put("include_video", "false")
            put("sort_by", sortBy)
            if (isKids) {
                put("with_genres", genreId?.toString() ?: "16|10751")
                put("without_genres", KIDS_BLOCKED_GENRE_IDS_CSV)
                put("certification_country", "US")
                put("certification.lte", if (maxAgeRating <= 7) "G" else "PG")
            } else if (genreId != null && genreId > 0) {
                put("with_genres", genreId.toString())
            }
            if (sortBy == "vote_average.desc") {
                put("vote_count.gte", "200")
            }
        }
    )

    suspend fun discoverTvByGenre(
        genreId: Int?,
        sortBy: String = "popularity.desc",
        page: Int = 1,
        isKids: Boolean = false,
        maxAgeRating: Int = 12
    ): List<TvShow> = fetchTvList(
        "$BASE_URL/discover/tv",
        buildMap {
            put("language", language)
            put("page", page.toString())
            put("include_adult", "false")
            put("sort_by", sortBy)
            if (isKids) {
                put("with_genres", genreId?.toString() ?: if (maxAgeRating <= 7) "10762|16" else "10762|16|10751")
                put("without_genres", KIDS_BLOCKED_GENRE_IDS_CSV)
            } else if (genreId != null && genreId > 0) {
                put("with_genres", genreId.toString())
            }
            if (sortBy == "vote_average.desc") {
                put("vote_count.gte", "100")
            }
        }
    )

    /**
     * Kids-safe movie discovery via TMDb `/discover/movie` with strict adult exclusion,
     * family/animation genre allowlist, mature genre blocklist, and US MPAA rating cap (`G` or `PG`).
     */
    suspend fun discoverKidsMovies(
        maxAgeRating: Int = 12,
        sortBy: String = "popularity.desc",
        page: Int = 1
    ): List<Movie> = fetchMovieList(
        "$BASE_URL/discover/movie",
        buildMap {
            put("language", language)
            put("page", page.toString())
            put("include_adult", "false")
            put("include_video", "false")
            put("sort_by", sortBy)
            put("with_genres", "16|10751")
            put("without_genres", KIDS_BLOCKED_GENRE_IDS_CSV)
            put("certification_country", "US")
            put("certification.lte", if (maxAgeRating <= 7) "G" else "PG")
            if (sortBy == "vote_average.desc") {
                put("vote_count.gte", "200")
            }
        }
    )

    /**
     * Kids-safe TV series discovery via TMDb `/discover/tv` restricted to Kids/Animation/Family
     * genres and excluding mature genres (Horror, Thriller, Crime, War).
     */
    suspend fun discoverKidsTv(
        maxAgeRating: Int = 12,
        sortBy: String = "popularity.desc",
        page: Int = 1
    ): List<TvShow> = fetchTvList(
        "$BASE_URL/discover/tv",
        buildMap {
            put("language", language)
            put("page", page.toString())
            put("include_adult", "false")
            put("sort_by", sortBy)
            put("with_genres", if (maxAgeRating <= 7) "10762|16" else "10762|16|10751")
            put("without_genres", KIDS_BLOCKED_GENRE_IDS_CSV)
            if (sortBy == "vote_average.desc") {
                put("vote_count.gte", "100")
            }
        }
    )

    suspend fun fetchMovieRecommendations(tmdbId: Int, page: Int = 1): List<Movie> =
        fetchMovieList("$BASE_URL/movie/$tmdbId/recommendations", mapOf("language" to language, "page" to page.toString()))

    suspend fun fetchTvRecommendations(tmdbId: Int, page: Int = 1): List<TvShow> =
        fetchTvList("$BASE_URL/tv/$tmdbId/recommendations", mapOf("language" to language, "page" to page.toString()))

    suspend fun fetchClearLogoUrl(mediaType: MediaType, tmdbId: Int): String? {
        val cacheKey = "${mediaType.name}:$tmdbId"
        synchronized(cacheLock) {
            if (clearLogoCache.containsKey(cacheKey)) {
                return clearLogoCache[cacheKey]
            }
        }
        val fetched = runCatching {
            val langOrder = when (language.lowercase().substringBefore('-')) {
                "en" -> listOf("en", "cs", "sk")
                "sk" -> listOf("sk", "cs", "en")
                else -> listOf("cs", "sk", "en")
            }
            val segment = if (mediaType == MediaType.SERIES) "tv" else "movie"
            val response = httpClient.get("$BASE_URL/$segment/$tmdbId/images") {
                header(HttpHeaders.Authorization, "Bearer $bearerToken")
                parameter("include_image_language", (langOrder + "null").joinToString(","))
            }
            if (!response.status.isSuccess()) return@runCatching null
            val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
            val logos = obj["logos"] as? JsonArray ?: return@runCatching null
            val parsed = logos.mapNotNull { it as? JsonObject }
            val chosen = langOrder.firstNotNullOfOrNull { code ->
                parsed.firstOrNull { it["iso_639_1"]?.jsonPrimitive?.contentOrNull == code }
            } ?: parsed.firstOrNull()
            val path = chosen?.get("file_path")?.jsonPrimitive?.contentOrNull ?: return@runCatching null
            "https://image.tmdb.org/t/p/w500$path"
        }.getOrNull()
        synchronized(cacheLock) {
            if (clearLogoCache.size > 300) {
                clearLogoCache.keys.firstOrNull()?.let { clearLogoCache.remove(it) }
            }
            clearLogoCache[cacheKey] = fetched
        }
        return fetched
    }

    suspend fun fetchSeasonCount(tmdbId: Int): Int? {
        synchronized(cacheLock) {
            if (seasonCountCache.containsKey(tmdbId)) {
                return seasonCountCache[tmdbId]
            }
        }
        val count = runCatching {
            val response = httpClient.get("$BASE_URL/tv/$tmdbId") {
                header(HttpHeaders.Authorization, "Bearer $bearerToken")
                parameter("language", language)
            }
            if (!response.status.isSuccess()) return@runCatching null
            val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
            obj["number_of_seasons"]?.jsonPrimitive?.intOrNull
                ?: (obj["seasons"] as? JsonArray)?.count { el ->
                    ((el as? JsonObject)?.get("season_number")?.jsonPrimitive?.intOrNull ?: 0) > 0
                }
        }.getOrNull()
        synchronized(cacheLock) {
            if (seasonCountCache.size > 300) {
                seasonCountCache.keys.firstOrNull()?.let { seasonCountCache.remove(it) }
            }
            seasonCountCache[tmdbId] = count
        }
        return count
    }

    suspend fun searchMovies(query: String, page: Int = 1, includeAdult: Boolean = false): List<Movie> =
        fetchMovieList(
            "$BASE_URL/search/movie",
            mapOf(
                "query" to query,
                "language" to language,
                "page" to page.toString(),
                "include_adult" to includeAdult.toString()
            )
        )

    suspend fun searchTv(query: String, page: Int = 1, includeAdult: Boolean = false): List<TvShow> =
        fetchTvList(
            "$BASE_URL/search/tv",
            mapOf(
                "query" to query,
                "language" to language,
                "page" to page.toString(),
                "include_adult" to includeAdult.toString()
            )
        )

    suspend fun fetchMovieDetails(tmdbId: Int, lang: String = language): Movie? = runCatching {
        val response = httpClient.get("$BASE_URL/movie/$tmdbId") {
            header(HttpHeaders.Authorization, "Bearer $bearerToken")
            parameter("language", lang)
            parameter("append_to_response", "videos,credits,external_ids")
        }
        if (!response.status.isSuccess()) return null
        val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
        parseMovieObject(obj)
    }.getOrNull()

    suspend fun fetchTvDetails(tmdbId: Int, lang: String = language): TvShow? = runCatching {
        val response = httpClient.get("$BASE_URL/tv/$tmdbId") {
            header(HttpHeaders.Authorization, "Bearer $bearerToken")
            parameter("language", lang)
            parameter("append_to_response", "videos,credits,external_ids")
        }
        if (!response.status.isSuccess()) return null
        val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
        parseTvObject(obj)
    }.getOrNull()

    suspend fun fetchSeasonEpisodes(tvId: Int, seasonNumber: Int, lang: String = language): List<TvEpisode> =
        runCatching {
            val response = httpClient.get("$BASE_URL/tv/$tvId/season/$seasonNumber") {
                header(HttpHeaders.Authorization, "Bearer $bearerToken")
                parameter("language", lang)
            }
            if (!response.status.isSuccess()) return emptyList()
            val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
            val episodesArray = obj["episodes"] as? JsonArray ?: return emptyList()
            episodesArray.mapNotNull { el ->
                runCatching { json.decodeFromJsonElement(TvEpisode.serializer(), el) }.getOrNull()
            }
        }.getOrDefault(emptyList())

    suspend fun fetchAlternativeTitles(mediaType: MediaType, tmdbId: Int): List<TmdbAlternativeTitle> =
        fetchAlternativeTitlesResult(mediaType, tmdbId).second

    private suspend fun fetchAlternativeTitlesResult(
        mediaType: MediaType,
        tmdbId: Int
    ): Pair<Boolean, List<TmdbAlternativeTitle>> = try {
        val segment = if (mediaType == MediaType.SERIES) "tv" else "movie"
        val response = httpClient.get("$BASE_URL/$segment/$tmdbId/alternative_titles") {
            header(HttpHeaders.Authorization, "Bearer $bearerToken")
        }
        if (!response.status.isSuccess()) {
            false to emptyList()
        } else {
            val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
            val array = (obj["titles"] ?: obj["results"]) as? JsonArray
            if (array == null) {
                true to emptyList()
            } else {
                val items = array.mapNotNull { el ->
                    val item = el as? JsonObject ?: return@mapNotNull null
                    val country = item["iso_3166_1"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (title.isBlank()) return@mapNotNull null
                    if (country !in PREFERRED_ALIAS_COUNTRIES && country !in EXTENDED_LATIN_ALIAS_COUNTRIES) return@mapNotNull null
                    TmdbAlternativeTitle(countryCode = country, title = title)
                }
                true to items
            }
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        false to emptyList()
    }

    suspend fun fetchTranslationTitles(mediaType: MediaType, tmdbId: Int): List<String> =
        fetchTranslationTitlesResult(mediaType, tmdbId).second

    private suspend fun fetchTranslationTitlesResult(
        mediaType: MediaType,
        tmdbId: Int
    ): Pair<Boolean, List<String>> = try {
        val segment = if (mediaType == MediaType.SERIES) "tv" else "movie"
        val response = httpClient.get("$BASE_URL/$segment/$tmdbId/translations") {
            header(HttpHeaders.Authorization, "Bearer $bearerToken")
        }
        if (!response.status.isSuccess()) {
            false to emptyList()
        } else {
            val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
            val translations = obj["translations"] as? JsonArray
            if (translations == null) {
                true to emptyList()
            } else {
                val items = translations.mapNotNull { el ->
                    val item = el as? JsonObject ?: return@mapNotNull null
                    val langCode = item["iso_639_1"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (langCode !in PREFERRED_ALIAS_LANGUAGES) return@mapNotNull null
                    val data = item["data"] as? JsonObject ?: return@mapNotNull null
                    (data["title"]?.jsonPrimitive?.contentOrNull ?: data["name"]?.jsonPrimitive?.contentOrNull)
                        ?.takeIf { it.isNotBlank() }
                }
                true to items
            }
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        false to emptyList()
    }

    private suspend fun fetchMovieList(url: String, params: Map<String, String>): List<Movie> = runCatching {
        val response = httpClient.get(url) {
            header(HttpHeaders.Authorization, "Bearer $bearerToken")
            params.forEach { (k, v) -> parameter(k, v) }
        }
        if (!response.status.isSuccess()) return emptyList()
        val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
        val results = obj["results"] as? JsonArray ?: return emptyList()
        results.mapNotNull { el -> (el as? JsonObject)?.let { parseMovieObject(it) } }
    }.getOrDefault(emptyList())

    private suspend fun fetchTvList(url: String, params: Map<String, String>): List<TvShow> = runCatching {
        val response = httpClient.get(url) {
            header(HttpHeaders.Authorization, "Bearer $bearerToken")
            params.forEach { (k, v) -> parameter(k, v) }
        }
        if (!response.status.isSuccess()) return emptyList()
        val obj = json.parseToJsonElement(response.bodyAsText()).jsonObject
        val results = obj["results"] as? JsonArray ?: return emptyList()
        results.mapNotNull { el -> (el as? JsonObject)?.let { parseTvObject(it) } }
    }.getOrDefault(emptyList())

    private fun parseMovieObject(obj: JsonObject): Movie {
        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: 0
        val title = obj["title"]?.jsonPrimitive?.contentOrNull
            ?: obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val originalTitle = obj["original_title"]?.jsonPrimitive?.contentOrNull ?: title
        val explicitGenres = (obj["genres"] as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
        }.orEmpty()
        val explicitGenreIds = (obj["genres"] as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.get("id")?.jsonPrimitive?.intOrNull
        }.orEmpty()
        val parsedGenreIds = explicitGenreIds.ifEmpty {
            (obj["genre_ids"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty()
        }
        val genres = explicitGenres.ifEmpty {
            val strings = page.kelp.core.i18n.KelpI18n.stringsFor(language)
            parsedGenreIds.mapNotNull { strings.genreName(it).takeIf { g -> g.isNotBlank() } }
        }
        val isAdult = obj["adult"]?.jsonPrimitive?.booleanOrNull == true
        val videos = ((obj["videos"] as? JsonObject)?.get("results") as? JsonArray)?.mapNotNull {
            runCatching { json.decodeFromJsonElement(VideoClip.serializer(), it) }.getOrNull()
        }.orEmpty()
        val cast = ((obj["credits"] as? JsonObject)?.get("cast") as? JsonArray)?.take(15)?.mapNotNull {
            runCatching { json.decodeFromJsonElement(CastMember.serializer(), it) }.getOrNull()
        }.orEmpty()
        val imdbId = obj["imdb_id"]?.jsonPrimitive?.contentOrNull
            ?: (obj["external_ids"] as? JsonObject)?.get("imdb_id")?.jsonPrimitive?.contentOrNull

        return Movie(
            id = id,
            title = title,
            originalTitle = originalTitle,
            posterPath = obj["poster_path"]?.jsonPrimitive?.contentOrNull,
            backdropPath = obj["backdrop_path"]?.jsonPrimitive?.contentOrNull,
            overview = obj["overview"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            releaseDate = obj["release_date"]?.jsonPrimitive?.contentOrNull,
            imdbId = imdbId,
            voteAverage = obj["vote_average"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            voteCount = obj["vote_count"]?.jsonPrimitive?.intOrNull ?: 0,
            genres = genres,
            genreIds = parsedGenreIds,
            isAdult = isAdult,
            videos = videos,
            runtime = obj["runtime"]?.jsonPrimitive?.intOrNull,
            cast = cast
        )
    }

    private fun parseTvObject(obj: JsonObject): TvShow {
        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: 0
        val name = obj["name"]?.jsonPrimitive?.contentOrNull
            ?: obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val originalName = obj["original_name"]?.jsonPrimitive?.contentOrNull ?: name
        val explicitGenres = (obj["genres"] as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
        }.orEmpty()
        val explicitGenreIds = (obj["genres"] as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.get("id")?.jsonPrimitive?.intOrNull
        }.orEmpty()
        val parsedGenreIds = explicitGenreIds.ifEmpty {
            (obj["genre_ids"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty()
        }
        val genres = explicitGenres.ifEmpty {
            val strings = page.kelp.core.i18n.KelpI18n.stringsFor(language)
            parsedGenreIds.mapNotNull { strings.genreName(it).takeIf { g -> g.isNotBlank() } }
        }
        val isAdult = obj["adult"]?.jsonPrimitive?.booleanOrNull == true
        val seasons = (obj["seasons"] as? JsonArray)?.mapNotNull {
            runCatching { json.decodeFromJsonElement(TvSeason.serializer(), it) }.getOrNull()
        }.orEmpty()
        val parsedSeasonCount = obj["number_of_seasons"]?.jsonPrimitive?.intOrNull
            ?: seasons.count { it.seasonNumber > 0 }.takeIf { it > 0 }
        if (id > 0 && parsedSeasonCount != null) {
            synchronized(cacheLock) {
                if (seasonCountCache.size > 300) {
                    seasonCountCache.keys.firstOrNull()?.let { seasonCountCache.remove(it) }
                }
                seasonCountCache[id] = parsedSeasonCount
            }
        }
        val externalIds = (obj["external_ids"] as? JsonObject)?.let {
            runCatching { json.decodeFromJsonElement(MediaExternalIds.serializer(), it) }.getOrNull()
        }
        val videos = ((obj["videos"] as? JsonObject)?.get("results") as? JsonArray)?.mapNotNull {
            runCatching { json.decodeFromJsonElement(VideoClip.serializer(), it) }.getOrNull()
        }.orEmpty()
        val cast = ((obj["credits"] as? JsonObject)?.get("cast") as? JsonArray)?.take(15)?.mapNotNull {
            runCatching { json.decodeFromJsonElement(CastMember.serializer(), it) }.getOrNull()
        }.orEmpty()
        val status = obj["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val lastEpToAir = (obj["last_episode_to_air"] as? JsonObject)?.let {
            runCatching { json.decodeFromJsonElement(TvEpisodeAirSummary.serializer(), it) }.getOrNull()
        }
        val nextEpToAir = (obj["next_episode_to_air"] as? JsonObject)?.let {
            runCatching { json.decodeFromJsonElement(TvEpisodeAirSummary.serializer(), it) }.getOrNull()
        }

        return TvShow(
            id = id,
            name = name,
            originalName = originalName,
            posterPath = obj["poster_path"]?.jsonPrimitive?.contentOrNull,
            backdropPath = obj["backdrop_path"]?.jsonPrimitive?.contentOrNull,
            overview = obj["overview"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            firstAirDate = obj["first_air_date"]?.jsonPrimitive?.contentOrNull,
            voteAverage = obj["vote_average"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            voteCount = obj["vote_count"]?.jsonPrimitive?.intOrNull ?: 0,
            genres = genres,
            genreIds = parsedGenreIds,
            isAdult = isAdult,
            seasons = seasons,
            externalIds = externalIds,
            videos = videos,
            cast = cast,
            status = status,
            lastEpisodeToAir = lastEpToAir,
            nextEpisodeToAir = nextEpToAir
        )
    }

    companion object {
        const val BASE_URL = "https://api.themoviedb.org/3"
        const val DEFAULT_READ_BEARER_TOKEN =
            "eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiIzMzUxNDI3NDJjNThkODQ5YmE0NGM4YTQyM2QxNGM4YyIsIm5iZiI6MTc0NzUwMDU0Mi43ODQ5OTk4LCJzdWIiOiI2ODI4YmRmZWVmNjg4Mzc3OWJmNTUzOGMiLCJzY29wZXMiOlsiYXBpX3JlYWQiXSwidmVyc2lvbiI6MX0._mK2ZeSJHqJ302yQdKOkNXe7mFdwJjlx3EsiNsb8mRI"

        // Horror (27), Thriller (53), Crime (80), War (10752), War & Politics (10768)
        const val KIDS_BLOCKED_GENRE_IDS_CSV = "27,53,80,10752,10768"
        val KIDS_BLOCKED_GENRE_IDS = setOf(27, 53, 80, 10752, 10768)
        // Animation (16), Family (10751), Kids (10762), Comedy (35), Adventure (12), Fantasy (14), Music (10402), Sci-Fi/Fantasy (10765)
        val KIDS_SAFE_PRIMARY_GENRE_IDS = setOf(16, 10751, 10762)
        val KIDS_ALLOWED_EXTENDED_GENRE_IDS = setOf(16, 10751, 10762, 12, 14, 35, 10402, 10765)

        fun isKidsAppropriate(summary: MediaSummary, maxAgeRating: Int = 12): Boolean {
            if (summary.isAdult) return false
            val ids = summary.genreIds
            if (ids.any { it in KIDS_BLOCKED_GENRE_IDS }) return false
            if (ids.isNotEmpty()) {
                return if (maxAgeRating <= 7) {
                    ids.any { it in KIDS_SAFE_PRIMARY_GENRE_IDS }
                } else {
                    ids.any { it in KIDS_ALLOWED_EXTENDED_GENRE_IDS }
                }
            }
            // Fallback when genreIds are absent (e.g. offline/fallback catalog items): check localized names safely
            val lowerGenres = summary.genres.map { it.lowercase() }
            if (lowerGenres.any { g ->
                    g.contains("horor") || g.contains("horror") ||
                        g.contains("thriller") || g.contains("krimi") || g.contains("crime") ||
                        g.contains("váleč") || g.contains("vojn") || g.contains("war")
                }
            ) return false
            return true
        }

        private val PREFERRED_ALIAS_COUNTRIES = setOf("CZ", "SK", "US", "GB")
        private val EXTENDED_LATIN_ALIAS_COUNTRIES = setOf("JP", "KR", "FR", "DE", "ES", "IT", "PL", "CA", "AU")
        private val PREFERRED_ALIAS_LANGUAGES = setOf("cs", "sk", "en")
    }
}
