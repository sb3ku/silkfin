package org.jellyfin.androidtv.ui.requests

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.androidtv.ui.home.watchedHistory
import org.jellyfin.androidtv.ui.itemdetail.episodeScores
import org.jellyfin.androidtv.ui.itemdetail.episodeImdbId
import org.jellyfin.androidtv.ui.itemdetail.DetailScores
import org.jellyfin.androidtv.ui.itemdetail.tmdbNumber
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import java.time.LocalDate

private val posterPath = Regex("""/[a-zA-Z0-9_-]{1,128}\.(jpg|jpeg|png|webp)""")
internal val statuses = setOf("Pending", "Processing", "Available", "Declined", "Failed", "Partial", "Blocked", "Deleted")

internal enum class RequestAction(val label: String, val success: String) {
	Create("Request", "Request submitted"),
	Approve("Approve", "Request approved"),
	Decline("Decline", "Request declined"),
	Cancel("Cancel request", "Request canceled"),
}

internal data class QualityProfile(val id: Int, val name: String) {
	val label get() = when (name) {
		"Any" -> "Any resolution"
		"SD" -> "Standard definition"
		"HD-720p" -> "HD 720p"
		"HD-1080p" -> "Full HD 1080p"
		"Ultra-HD" -> "4K with upgrades"
		else -> name
	}

	val description get() = when (name) {
		"Any" -> "Any   ·   Accept any quality allowed by this profile."
		"SD" -> "SD   ·   Standard definition for smaller files."
		"HD-720p" -> "HD-720p   ·   Look for a 720p release."
		"HD-1080p" -> "HD-1080p   ·   Look for a Full HD release."
		"Ultra-HD" -> "Ultra-HD   ·   Start at 1080p if needed and upgrade to 4K."
		"Best available" -> "Prefer 4K, then 1080p, 720p or SD. No automatic upgrades."
		else -> "Use the settings of this Seerr profile."
	}
}

internal fun requestSearchTerm(input: String?) = input?.filterNot(Char::isISOControl)?.trim()?.take(150)?.ifBlank { null }

// A library shortcut only identifies a title. The server supplies availability and permissions.
internal fun requestShortcut(query: String?, type: String?, tmdbId: Int): RequestTitle? {
	if (query.isNullOrBlank() || (type != "tv" && type != "movie") || tmdbId <= 0) return null
	return RequestTitle(
		id = null, tmdbId = tmdbId, type = type, title = query, year = null, poster = null, status = "",
		seasons = emptyList(), canManage = false, canCancel = false, canRequest = false,
		availableSeasons = emptyList(), overview = "", qualityProfiles = emptyList(),
		defaultProfileId = null, usesExistingProfile = false,
	)
}

internal data class RequestTitle(
	val id: Int?,
	val tmdbId: Int,
	val type: String,
	val title: String,
	val year: Int?,
	val poster: String?,
	val status: String,
	val seasons: List<Int>,
	val canManage: Boolean,
	val canCancel: Boolean,
	val canRequest: Boolean,
	val availableSeasons: List<Int>,
	val overview: String,
	val qualityProfiles: List<QualityProfile>,
	val defaultProfileId: Int?,
	val usesExistingProfile: Boolean,
	val downloadPercent: Int? = null,
	val profileName: String? = null,
	val requestedAt: String? = null,
	val requestedBy: String? = null,
	val requestState: String? = null,
	val canDeleteRequest: Boolean = false,
	val canRemoveFromRadarr: Boolean = false,
	val origin: RequestPage = RequestPage(),
	val backdrop: String? = null,
	val releaseDate: LocalDate? = null,
	val rating: Double? = null,
	val genres: List<String> = emptyList(),
	val runtime: Int? = null,
	val director: String? = null,
	val cast: List<String> = emptyList(),
	val tagline: String? = null,
	val etaSeconds: Int? = null,
	val upcomingSeasons: List<SeasonPremiere> = emptyList(),
	val remainingBytes: Long? = null,
	val transferState: String? = null,
	val collectionName: String? = null,
	val criticsScore: Int? = null,
	val audienceScore: Int? = null,
	val imdbRating: Double? = null,
	val certifiedFresh: Boolean = false,
) {
	val key get() = type to tmdbId
	val isSeries get() = type == "tv"
	val kind get() = if (isSeries) "TV Show" else "Movie"
	val metadata get() = listOfNotNull(tmdbScore ?: kind, year?.toString()).joinToString("  ·  ")
	fun detailParameters(ratings: Boolean) = when {
		!ratings -> parameters
		isSeries -> parameters + ("ratings" to "true")
		else -> parameters + mapOf("ratings" to "true", "critics" to "true")
	}
	val parameters get() = mapOf("type" to type, "tmdbId" to tmdbId.toString())

	fun sameRequest(other: RequestTitle) =
		id != null && id == other.id && type == other.type && tmdbId == other.tmdbId

	fun permits(action: RequestAction): Boolean = when (action) {
		RequestAction.Create -> id == null && canRequest && (!isSeries || availableSeasons.isNotEmpty())
		RequestAction.Approve, RequestAction.Decline -> id != null && status == "Pending" && canManage
		RequestAction.Cancel -> id != null && status == "Pending" && canCancel
	}

	fun requestParameters(selection: Set<Int>, profileId: Int? = defaultProfileId): Map<String, String> {
		require(permits(RequestAction.Create))
		val params = parameters.toMutableMap()
		if (usesExistingProfile) {
			require(isSeries && profileId == null)
		} else {
			require(profileId != null && qualityProfiles.any { it.id == profileId })
			params["profileId"] = profileId.toString()
		}
		if (isSeries) {
			require(selection.isNotEmpty() && availableSeasons.containsAll(selection))
			params["seasons"] = selection.sorted().joinToString(",")
		}
		return params
	}
}

internal fun JsonObject.requestTitle(): RequestTitle? {
	fun text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
	fun flag(key: String) = (get(key) as? JsonPrimitive)?.booleanOrNull == true
	fun positiveNumbers(key: String) = (get(key) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }
		.filter { it > 0 }.distinct().sorted()

	fun names(key: String) = (get(key) as? JsonArray).orEmpty().mapNotNull {
		(it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
	}.distinct().take(6)
	val existing = text("type") == "tv" && flag("usesExistingProfile")
	val profiles = if (existing) emptyList() else (get("qualityProfiles") as? JsonArray).orEmpty().mapNotNull { row ->
		val profile = row as? JsonObject ?: return@mapNotNull null
		val id = (profile["id"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 } ?: return@mapNotNull null
		val name = (profile["name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
			?: return@mapNotNull null
		QualityProfile(id, name)
	}.distinctBy { it.id }
	return RequestTitle(
		id = text("id").toIntOrNull()?.takeIf { it > 0 },
		tmdbId = text("tmdbId").toIntOrNull()?.takeIf { it > 0 } ?: return null,
		type = text("type").takeIf { it == "tv" || it == "movie" } ?: return null,
		title = text("title").takeIf { it.isNotBlank() } ?: return null,
		year = text("year").toIntOrNull()?.takeIf { it in 1000..9999 },
		poster = text("poster").takeIf(posterPath::matches)?.let { "https://image.tmdb.org/t/p/w342$it" },
		status = text("status").takeIf(statuses::contains).orEmpty(),
		seasons = positiveNumbers("seasons"),
		canManage = flag("canManage"),
		canCancel = flag("canCancel"),
		canRequest = flag("canRequest"),
		availableSeasons = positiveNumbers("availableSeasons"),
		overview = text("overview"),
		backdrop = text("backdrop").takeIf(posterPath::matches)?.let { "https://image.tmdb.org/t/p/w1280$it" },
		releaseDate = text("releaseDate").takeIf { it.length == 10 }?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
		rating = text("rating").toDoubleOrNull()?.takeIf { it > 0 && it <= 10 },
		criticsScore = text("criticsScore").toIntOrNull()?.takeIf { it in 0..100 },
		audienceScore = text("audienceScore").toIntOrNull()?.takeIf { it in 0..100 },
		imdbRating = text("imdbRating").toDoubleOrNull()?.takeIf { it > 0 && it <= 10 },
		certifiedFresh = text("type") == "movie" && flag("certifiedFresh") && text("criticsScore").toIntOrNull() in 60..100,
		genres = names("genres").ifEmpty { positiveNumbers("genreIds").mapNotNull(tmdbGenres::get) },
		runtime = text("runtime").toIntOrNull()?.takeIf { it in 1..1440 },
		director = text("director").ifBlank { null },
		cast = names("cast"),
		tagline = text("tagline").ifBlank { null },
		qualityProfiles = profiles,
		defaultProfileId = text("defaultProfileId").toIntOrNull()?.takeIf { id -> profiles.any { it.id == id } },
		usesExistingProfile = existing,
		downloadPercent = downloadPercent(),
		etaSeconds = etaSeconds(),
		remainingBytes = remainingBytes(),
		transferState = transferState(),
		collectionName = text("collectionName").takeIf { it.length in 1..160 && it.none(Char::isISOControl) },
		upcomingSeasons = premieres(LocalDate.now()),
		profileName = text("profileName").ifBlank { null },
		requestedAt = text("requestedAt").ifBlank { null },
		requestedBy = text("requestedBy").ifBlank { null },
		requestState = text("requestState").ifBlank { null },
		canDeleteRequest = flag("canDeleteRequest"),
		canRemoveFromRadarr = flag("canRemoveFromRadarr"),
	)
}

internal data class SeasonEpisode(val number: Int, val date: LocalDate?, val tmdbId: Int? = null, val rating: Double? = null)

internal fun JsonObject.seasonEpisodes() = getValue("items").jsonArray.mapNotNull { entry ->
	val item = entry as? JsonObject ?: return@mapNotNull null
	val number = (item["number"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 } ?: return@mapNotNull null
	val date = (item["airDate"] as? JsonPrimitive)?.contentOrNull?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
	val id = (item["tmdbId"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 }
	val rating = (item["rating"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 && it <= 10 }
	SeasonEpisode(number, date, id, rating)
}.distinctBy { it.number }.sortedBy { it.number }

internal data class RequestPage(val page: Int = 1, val pending: Boolean = false, val filter: String? = null) {
	init {
		require(page in 1..500)
		require(filter == null || (!pending && filter in setOf("completed", "processing", "failed", "unavailable")))
	}
	val params get() = buildMap {
		put("page", page.toString())
		put("pending", pending.toString())
		if (filter != null) put("filter", filter)
	}
}

internal data class RequestList(
	val items: List<RequestTitle>,
	val total: Int?,
	val hasMore: Boolean = false,
	val limited: Boolean = false,
)

internal fun JsonObject.historyPage(origin: RequestPage): RequestList {
	val page = (get("page") as? JsonPrimitive)?.intOrNull
	val limited = page == null && !containsKey("page")
	check((get("filter") as? JsonPrimitive)?.contentOrNull == origin.filter)
	if (limited) check(origin.page == 1) else {
		check(page == origin.page && (get("pending") as? JsonPrimitive)?.booleanOrNull == origin.pending)
	}
	val items = getValue("items").jsonArray.mapNotNull { (it as? JsonObject)?.requestTitle() }
		.filter { it.id != null && (!origin.pending || it.status == "Pending") }
		.map { it.copy(origin = origin) }
	check(items.map { it.id }.distinct().size == items.size)
	return RequestList(
		items, (get("total") as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 },
		!limited && origin.page < 500 && (get("hasMore") as? JsonPrimitive)?.booleanOrNull == true,
		limited,
	)
}

private class RequestChanged : Exception()

internal fun requestError(error: Exception, writing: Boolean = false): String = when ((error as? InvalidStatusException)?.status) {
	401, 403 -> "Requests are unavailable for this account."
	409 -> "This request has changed. Refresh the list."
	429 -> "Too many requests. Try again shortly."
	else -> if (error is RequestChanged) "This request has changed. Refresh the list."
	else if (writing) "Couldn’t confirm the change. Refresh the list before trying again."
	else "Couldn’t load requests. Please try again."
}

internal data class DiscoveryShelf(
	val key: String,
	val title: String,
	val page: Int,
	val hasMore: Boolean,
	val items: List<RequestTitle>,
) {
	fun append(next: DiscoveryShelf): DiscoveryShelf {
		check(next.key == key && next.page == page + 1)
		val combined = (items + next.items).distinctBy { it.type to it.tmdbId }
		return next.copy(items = combined, hasMore = next.hasMore && combined.size > items.size)
	}
}

// Suppress repeats from the previous opening screen without changing the full grid or the trending order.
internal fun List<DiscoveryShelf>.previews(): List<DiscoveryShelf> {
	var previous = emptySet<Pair<String, Int>>()
	return map { shelf ->
		val ranked = shelf.key == "trending"
		val visible = if (ranked) shelf.items else shelf.items.filterNot { it.key in previous }.ifEmpty { shelf.items }
		previous = visible.take(if (ranked) 4 else 7).mapTo(mutableSetOf()) { it.key }
		shelf.copy(items = visible)
	}
}

internal fun JsonObject.discoveryShelves(section: String?, page: Int): List<DiscoveryShelf> {
	val rows = getValue("shelves").jsonArray.mapNotNull { entry ->
		val row = entry as? JsonObject ?: return@mapNotNull null
		val key = row["key"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
		val title = row["title"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
		if ((section != null && key != section) || row["page"]?.jsonPrimitive?.intOrNull != page) return@mapNotNull null
		val items = row["items"]?.jsonArray.orEmpty()
			.mapNotNull { (it as? JsonObject)?.requestTitle() }
			.filter { it.id == null }
			.distinctBy { it.type to it.tmdbId }
		if (items.isEmpty()) return@mapNotNull null
		DiscoveryShelf(key, title, page, row["hasMore"]?.jsonPrimitive?.booleanOrNull == true, items)
	}.distinctBy { it.key }
	check(rows.isNotEmpty())
	return rows
}

internal data class CleanupReply(val ticket: String?, val downloading: Boolean)
internal class CleanupFailure(message: String) : Exception(message)

internal fun RequestTitle.cleanupBody(combined: Boolean, step: String, ticket: String?): JsonObject {
	val requestId = requireNotNull(id)
	require(canDeleteRequest && (!combined || (canRemoveFromRadarr && type == "movie")))
	require(step == "Preview" || step == "Execute" || (combined && step == "Confirm"))
	require(if (step == "Preview") ticket == null else !ticket.isNullOrBlank())
	return buildJsonObject {
		put("requestId", requestId)
		put("type", type)
		put("tmdbId", tmdbId)
		put("combined", combined)
		put("state", requireNotNull(requestState))
		if (ticket != null) put("ticket", ticket)
	}
}

// Keep only public score values in memory. Never cache request rights or credentials.
internal data class MovieRatings(val tmdb: Double?, val critics: Int?, val imdb: Double?, val audience: Int?, val certifiedFresh: Boolean = false)
internal class RecentRatings {
	data class Key(val profile: String, val isSeries: Boolean, val id: Int, val year: Int)
	// A worker can populate this shared cache while Home is still inside its first snapshot.
	// Keep the data outside Compose and collect it in each visible screen.
	private val cache = MutableStateFlow<Map<Key, MovieRatings>>(emptyMap())
	val updates = cache.asStateFlow()

	@Synchronized
	fun record(profile: String, title: RequestTitle) {
		val year = title.year ?: return
		if (title.id != null) return
		val key = Key(profile, title.isSeries, title.tmdbId, year)
		val values = LinkedHashMap(cache.value)
		val old = values.remove(key)
		values[key] = MovieRatings(title.rating ?: old?.tmdb, title.criticsScore ?: old?.critics,
			title.imdbRating ?: old?.imdb, title.audienceScore ?: old?.audience,
			if (title.criticsScore != null) title.certifiedFresh else old?.certifiedFresh == true)
		if (values.size > 64) values.remove(values.keys.first())
		cache.value = values
	}

	fun find(
		profile: String, tmdbId: Int, year: Int?, isSeries: Boolean = false,
		values: Map<Key, MovieRatings> = updates.value,
	) = year?.let { values[Key(profile, isSeries, tmdbId, it)] }
}

private val recentRatings = RecentRatings()
private val recentEpisodes = MutableStateFlow<Map<Pair<String, java.util.UUID>, DetailScores>>(emptyMap())

internal class RequestsClient(
	private val api: ApiClient,
	private val sessions: SessionRepository,
	private val session: Session,
) {
	// The shared Jellyfin API client is rebound on sign-in. Discard work from a previous user or server.
	val listKey get() = savedTitlesKey(session)
	@Composable
	fun ratings(id: Int, year: Int?, isSeries: Boolean = false) =
		recentRatings.find(listKey, id, year, isSeries, recentRatings.updates.collectAsState().value)

	@Composable
	fun episodeRatings(item: BaseItemDto) = recentEpisodes.collectAsState().value[listKey to item.id]

	fun rememberEpisodes(episodes: List<BaseItemDto>, guide: List<SeasonEpisode>, imdb: Map<String, Double>): Map<java.util.UUID, DetailScores> {
		val scores = episodes.associate { it.id to it.episodeScores(guide, imdb) }
		val values = LinkedHashMap(recentEpisodes.value)
		for ((id, score) in scores) {
			if (!score.imdb && score.tmdb == null) continue
			val key = listKey to id
			values.remove(key)
			values[key] = score
		}
		while (values.size > 256) values.remove(values.keys.first())
		recentEpisodes.value = values
		return scores
	}

	internal fun acceptsPreviewFrom(other: RequestsClient): Boolean =
		session === other.session && sessions.state.value == SessionRepositoryState.READY && sessions.currentSession.value === session

	private fun verifySession() {
		check(sessions.state.value == SessionRepositoryState.READY && sessions.currentSession.value === session)
	}

	private suspend fun call(
		path: String,
		params: Map<String, String> = emptyMap(),
		method: HttpMethod = HttpMethod.GET,
		body: JsonObject? = null,
	): JsonObject = withContext(Dispatchers.IO) {
		verifySession()
		val result = api.request(method, "/Silkfin/$path", emptyMap(), params, body)
		verifySession()
		check(result.status in 200..299)
		Json.parseToJsonElement(result.body.decodeToString()).jsonObject
	}

	private var imdbRatings = false
	var advancedFilters = false
		private set
	var libraryTools = false
		private set
	var filtersAvailable = false
		private set

	suspend fun available(): Boolean {
		val result = call("Capabilities")
		imdbRatings = result["imdbRatings"]?.jsonPrimitive?.booleanOrNull == true
		advancedFilters = result["advancedFilters"]?.jsonPrimitive?.booleanOrNull == true
		libraryTools = result["libraryTools"]?.jsonPrimitive?.booleanOrNull == true
		filtersAvailable = result["filters"]?.jsonPrimitive?.booleanOrNull == true
		return result["requests"]?.jsonPrimitive?.booleanOrNull == true
	}

	suspend fun browse(filter: CatalogFilter, page: Int): DiscoveryShelf {
		require(page in 1..500 && filtersAvailable)
		val row = call("Browse", filter.params + ("page" to page.toString()))
		check(row["key"]?.jsonPrimitive?.content == "browse" && row["page"]?.jsonPrimitive?.intOrNull == page)
		val items = row.getValue("items").jsonArray.mapNotNull { (it as? JsonObject)?.requestTitle() }
			.filter { it.type == filter.type && it.id == null }.distinctBy { it.key }
		return DiscoveryShelf("browse", "Browse", page, page < 500 && row["hasMore"]?.jsonPrimitive?.booleanOrNull == true, items)
	}

	suspend fun progress(origin: RequestPage) = call("Progress", origin.params).requestProgress()

	suspend fun cleanup(item: RequestTitle, combined: Boolean, step: String, ticket: String? = null): CleanupReply {
		val body = item.cleanupBody(combined, step, ticket)
		val result = call("Cleanup/$step", method = HttpMethod.POST, body = body)
		if (result["ok"]?.jsonPrimitive?.booleanOrNull == false) {
			val reason = result["reason"]?.jsonPrimitive?.contentOrNull?.takeIf { it.length in 1..240 }
			if (reason != null) throw CleanupFailure(reason)
		}
		check(result["ok"]?.jsonPrimitive?.booleanOrNull == true)
		if (step == "Execute") return CleanupReply(null, false)
		check(result["requestId"]?.jsonPrimitive?.intOrNull == item.id &&
			result["tmdbId"]?.jsonPrimitive?.intOrNull == item.tmdbId &&
			result["type"]?.jsonPrimitive?.contentOrNull == item.type &&
			result["combined"]?.jsonPrimitive?.booleanOrNull == combined)
		return CleanupReply(
			result.getValue("ticket").jsonPrimitive.content,
			checkNotNull(result["downloading"]?.jsonPrimitive?.booleanOrNull),
		)
	}

	// Load lightweight artwork and identifiers only from the signed-in user's Jellyfin views.
	// An explicit search always goes to the server, even when the preview sample is small.
	suspend fun library(query: String? = null) = withContext(Dispatchers.IO) {
		verifySession()
		val titles = api.itemsApi.getItems(
			searchTerm = query, recursive = true, enableTotalRecordCount = false,
			limit = if (query == null) 250 else 50, imageTypeLimit = 1,
			includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
			fields = setOf(ItemFields.GENRES, ItemFields.PROVIDER_IDS, ItemFields.ORIGINAL_TITLE, ItemFields.TAGS),
		).content.items
		verifySession()
		titles
	}

	suspend fun collection(tmdbMovieId: Int): List<RequestTitle> {
		require(tmdbMovieId > 0)
		if (!libraryTools) return emptyList()
		val data = call("Collection", mapOf("tmdbId" to tmdbMovieId.toString()))
		val movies = data.getValue("items").jsonArray.mapNotNull { (it as? JsonObject)?.requestTitle() }
			.filter { !it.isSeries && it.id == null }.distinctBy { it.tmdbId }
		return movies.takeIf { list -> list.any { it.tmdbId == tmdbMovieId } }.orEmpty()
	}

	suspend fun imdbScores(episodes: List<BaseItemDto>): Map<String, Double> {
		if (!imdbRatings) return emptyMap()
		val scores = mutableMapOf<String, Double>()
		for (ids in episodes.mapNotNull { it.episodeImdbId() }.distinct().chunked(64)) {
			val reply = call("Imdb", mapOf("ids" to ids.joinToString(",")))["scores"] as? JsonObject ?: continue
			for (id in ids) {
				val score = (reply[id] as? JsonPrimitive)?.doubleOrNull ?: continue
				if (score > 0 && score <= 10) scores[id] = score
			}
		}
		return scores
	}

	suspend fun episodeGuide(item: BaseItemDto): List<SeasonEpisode> {
		val parent = item.seriesId ?: return emptyList()
		val season = item.parentIndexNumber?.takeIf { it in 1..9999 } ?: return emptyList()
		if (!libraryTools || item.tmdbNumber() == null) return emptyList()
		verifySession()
		val series = api.itemsApi.getItems(ids = listOf(parent), fields = setOf(ItemFields.PROVIDER_IDS),
			includeItemTypes = setOf(BaseItemKind.SERIES), recursive = true, enableTotalRecordCount = false)
			.content.items.singleOrNull { it.id == parent && it.type == BaseItemKind.SERIES }
		verifySession()
		return episodes(series?.tmdbNumber() ?: return emptyList(), season)
	}

	suspend fun episodes(tmdbShowId: Int, season: Int): List<SeasonEpisode> {
		require(tmdbShowId > 0 && season in 1..9999)
		if (!libraryTools) return emptyList()
		return call("Episodes", mapOf("tmdbId" to tmdbShowId.toString(), "season" to season.toString())).seasonEpisodes()
	}

	// Home is a small preview. My Library pages through completed requests and considers
	// older imports too. Both require a live response from the paired companion.
	suspend fun completedTitles() = readyPage(1, emptyList(), preview = true).titles.map { it.item }

	suspend fun readyPage(page: Int, saved: List<RequestTitle>, preview: Boolean = false): ReadyPage = withContext(Dispatchers.IO) {
		val requests = items(null, RequestPage(page, filter = "completed".takeIf { libraryTools }))
		val years = requests.items.filter { it.status == "Available" }.mapNotNull { it.year }.toSet()
		if (years.isEmpty()) return@withContext ReadyPage(emptyList(), requests.hasMore)
		val catalog = mutableListOf<BaseItemDto>()
		do {
			verifySession()
			val result = api.itemsApi.getItems(
				recursive = true, enableTotalRecordCount = !preview, collapseBoxSetItems = false, years = years,
				startIndex = catalog.size, limit = 250, imageTypeLimit = 1,
				includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
				fields = setOf(ItemFields.PROVIDER_IDS),
				sortBy = setOf(ItemSortBy.DATE_CREATED), sortOrder = setOf(SortOrder.DESCENDING),
			).content
			verifySession()
			catalog.addAll(result.items)
		} while (!preview && result.items.isNotEmpty() && catalog.size < result.totalRecordCount)
		val titles = readyTitles(requests.items, catalog, saved, if (preview) 12 else Int.MAX_VALUE) { id ->
			verifySession()
			val episodes = api.tvShowsApi.getEpisodes(seriesId = id, enableImages = false, enableUserData = false).content.items
			verifySession()
			episodes
		}
		verifySession()
		ReadyPage(titles, requests.hasMore)
	}

	suspend fun librarySeries(page: Int) = withContext(Dispatchers.IO) {
		verifySession()
		val titles = api.itemsApi.getItems(
			startIndex = (page - 1) * SeasonPageSize, limit = SeasonPageSize + 1,
			recursive = true, enableTotalRecordCount = false, enableImages = false,
			includeItemTypes = setOf(BaseItemKind.SERIES), fields = setOf(ItemFields.PROVIDER_IDS),
			sortBy = setOf(org.jellyfin.sdk.model.api.ItemSortBy.SORT_NAME),
		).content.items
		verifySession()
		titles
	}

	// Only cache the read-only preview. Opening a poster always reloads the full title and permissions.
	private val previews = linkedMapOf<Int, Pair<Long, RequestTitle>>()

	suspend fun seasonPreview(id: Int, year: Int): RequestTitle? {
		verifySession()
		require(id > 0 && advancedFilters)
		val cached = previews[id]
		val now = android.os.SystemClock.elapsedRealtime()
		if (cached != null && now - cached.first < 300_000) return cached.second.takeIf { it.year == year }
		val params = mapOf("type" to "tv", "tmdbId" to id.toString(), "seasonsOnly" to "true")
		val item = requireNotNull(call("Title", params).requestTitle())
		check(item.id == null && item.isSeries && item.tmdbId == id)
		if (previews.size >= 60) previews.remove(previews.keys.first())
		previews[id] = now to item
		return item.takeIf { it.year == year }
	}

	suspend fun watched() = withContext(Dispatchers.IO) {
		verifySession()
		val history = api.watchedHistory()
		verifySession()
		history
	}

	suspend fun discover(section: String? = null, page: Int = 1): List<DiscoveryShelf> {
		require(page in 1..500 && (section != null || page == 1))
		val params = if (section == null) emptyMap() else mapOf("section" to section, "page" to page.toString())
		return withContext(Dispatchers.IO) { call("Discover", params).discoveryShelves(section, page) }
	}

	suspend fun items(query: String?, origin: RequestPage): RequestList {
		if (query == null) return call("Requests", origin.params).historyPage(origin)
		require(query.isNotBlank() && query.length <= 150)
		val result = call("Search", mapOf("query" to query))
		val titles = result.getValue("items").jsonArray.mapNotNull { (it as? JsonObject)?.requestTitle() }
			.filter { it.id == null }
			.distinctBy { it.type to it.tmdbId }
		return RequestList(titles, null)
	}

	suspend fun details(item: RequestTitle, ratings: Boolean = true): RequestTitle {
		if (item.id != null) {
			// A stale card cannot confer access or silently open another request for the same title.
			return items(null, item.origin).items.singleOrNull(item::sameRequest)
				?: throw RequestChanged()
		}
		val title = requireNotNull(call("Title", item.detailParameters(ratings)).requestTitle())
		check(title.id == null && title.type == item.type && title.tmdbId == item.tmdbId)
		if (ratings) recentRatings.record(listKey, title)
		return title
	}

	suspend fun submit(item: RequestTitle, action: RequestAction, seasons: Set<Int>, profileId: Int?) {
		require(item.permits(action))
		val result = if (action == RequestAction.Create) {
			call("Request", item.requestParameters(seasons, profileId), HttpMethod.POST)
		} else {
			call("Requests/${requireNotNull(item.id)}/${action.name.lowercase()}", method = HttpMethod.POST)
		}
		check(result["ok"]?.jsonPrimitive?.booleanOrNull == true)
		if (item.isSeries) previews.remove(item.tmdbId)
	}
}
