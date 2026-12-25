package org.jellyfin.androidtv.ui.home

import java.time.LocalDate
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.browsing.BrowseRowDef
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.*
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber

// Jellyfin already sorts resume entries by last playback. Keep its first entry per series.
internal fun continueTitles(items: List<BaseItemDto>) = items.distinctBy {
	if (it.type == BaseItemKind.EPISODE) it.seriesId ?: it.id else it.id
}

internal fun interestScores(catalog: List<BaseItemDto>, seeds: List<BaseItemDto>, scores: Map<UUID, Int>): Map<String, Int> {
	val favorites = catalog.filter { it.userData?.isFavorite == true }
	val interests = mutableMapOf<String, Int>()
	fun weight(item: BaseItemDto, value: Int) {
		for (genre in item.genres.orEmpty()) interests[genre] = (interests[genre] ?: 0) + value
	}
	(seeds + favorites.take(12)).distinctBy { it.id }.forEachIndexed { index, item ->
		if ((scores[item.id] ?: 3) >= 3)
			weight(item, (8 - index).coerceAtLeast(1) + if (item.userData?.isFavorite == true) 6 else 0)
	}
	for (item in (catalog + seeds).distinctBy { it.id }) {
		val score = scores[item.id] ?: continue
		weight(item, (score - 3) * 7)
	}
	return interests
}

internal fun recommendations(
	catalog: List<BaseItemDto>, history: List<BaseItemDto>, day: Long, unfinished: List<BaseItemDto> = emptyList(),
	scores: Map<UUID, Int> = emptyMap(), ignored: Set<String> = emptySet(),
): List<Pair<String, List<BaseItemDto>>> {
	fun BaseItemDto.root() = if (type == BaseItemKind.EPISODE) seriesId ?: id else id
	val watched = history.map { it.root() }.distinct()
	val exclude = watched.toSet() + unfinished.map { it.root() }
	val byId = catalog.associateBy { it.id }
	val seeds = watched.mapNotNull { id -> byId[id] ?: history.firstOrNull { it.id == id } }.filter { it.id.toString() !in ignored && (scores[it.id] ?: 3) >= 3 }.take(8)
	// Recent titles and explicitly saved favorites count more than older views.
	val interests = interestScores(catalog.filterNot { it.id.toString() in ignored }, seeds, scores)
	fun affinity(item: BaseItemDto) = item.genres.orEmpty().sumOf { interests[it] ?: 0 } / 8.0
	// Watching one edition also rules out recommending another cut of the same film.
	val fresh = cinemaGroups(catalog).mapNotNull { editions ->
		if (editions.any { it.id.toString() in ignored || (scores[it.id] ?: 3) < 3 || it.id in exclude || it.userData?.played == true || (it.userData?.playbackPositionTicks ?: 0L) > 0L })
			return@mapNotNull null
		editions.firstOrNull {
			it.locationType != LocationType.VIRTUAL && it.locationType != LocationType.OFFLINE && !it.name.isNullOrBlank() &&
				(it.type == BaseItemKind.SERIES || it.type == BaseItemKind.MOVIE && it.canPlay())
		}
	}
	fun overlap(item: BaseItemDto, seed: BaseItemDto) = item.genres.orEmpty().count { it in seed.genres.orEmpty() }
	val anchor = seeds.firstOrNull { seed -> fresh.any { overlap(it, seed) > 0 } }
	val similar = if (anchor == null || fresh.size < 3) emptyList() else fresh
		.filter { overlap(it, anchor) > 0 }
		.sortedWith(compareByDescending<BaseItemDto> { overlap(it, anchor) }.thenByDescending { affinity(it) })
		.take(minOf(10, fresh.size / 2))
	// Vary ties each day while keeping recommendations stable throughout a browsing session.
	val tonight = fresh.filterNot { it in similar }.shuffled(Random(day))
		.sortedByDescending { item ->
			affinity(item) + (item.communityRating?.toDouble() ?: 0.0) / 3.0
		}.take(12)
	val movies = fresh.filter { it.type == BaseItemKind.MOVIE }
	val minute = 600_000_000L
	// Rotate weekly (Monday through Sunday). Give less familiar titles a turn in the first slots.
	val weekly = movies.shuffled(Random((day + 3L) / 7L))
	val year = LocalDate.ofEpochDay(day).year
	return buildList<Pair<String, List<BaseItemDto>>> {
		fun shelf(name: String, candidates: List<BaseItemDto>) {
			// Small libraries often match several criteria with exactly the same few titles.
			val shown = flatMap { it.second }.mapTo(mutableSetOf()) { it.id }
			val picks = candidates.sortedBy { it.id in shown }.take(12)
			val ids = picks.map { it.id }.toSet()
			if (ids.size >= 2 && none { row -> row.second.size == ids.size && row.second.all { it.id in ids } })
				add(name to picks)
		}
		if (tonight.isNotEmpty()) add("Tonight’s Picks" to tonight)
		if (anchor != null && similar.isNotEmpty()) add("Because You Watched ${anchor.name}" to similar)
		shelf("90-Minute Movies", weekly.filter { (it.runTimeTicks ?: 0L) in 1L..(90 * minute) })
		shelf("Critically Acclaimed", fresh.filter { (it.criticRating ?: 0f) >= 80f }.sortedByDescending { it.criticRating })
		// The catalog is newest-added first. Surface well-liked older films buried further back.
		shelf("Hidden Gems", movies.asReversed().filter {
			(it.productionYear ?: year) <= year - 3 && (it.communityRating ?: 0f) >= 7f
		}.sortedByDescending { affinity(it) })
		shelf("Weekend Picks", weekly.filter { (it.runTimeTicks ?: 0L) in (90 * minute + 1)..(180 * minute) }
			.sortedByDescending { item -> affinity(item) })
	}
}

internal suspend fun ApiClient.watchedHistory(): List<BaseItemDto> = itemsApi.getItems(
		recursive = true, includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
		limit = 50, fields = setOf(ItemFields.GENRES), enableImages = false, sortBy = setOf(ItemSortBy.DATE_PLAYED), sortOrder = setOf(SortOrder.DESCENDING),
	).content.items.filter { it.userData?.lastPlayedDate != null || it.userData?.played == true || (it.userData?.playbackPositionTicks ?: 0L) > 0L }

internal fun episodePicks(episodes: List<BaseItemDto>, followed: Set<java.util.UUID>) =
	episodes.filter {
		it.seriesId in followed && it.type == BaseItemKind.EPISODE && it.canPlay() &&
			it.locationType != LocationType.OFFLINE && it.userData?.played != true &&
			(it.userData?.playbackPositionTicks ?: 0L) == 0L
	}.distinctBy { it.seriesId }.take(12)

internal fun rediscover(movies: List<BaseItemDto>, today: LocalDate): List<BaseItemDto> =
	cinemaGroups(movies).mapNotNull { group ->
		group.firstOrNull {
			it.type == BaseItemKind.MOVIE && it.locationType != LocationType.OFFLINE &&
				it.locationType != LocationType.VIRTUAL && it.canPlay() && it.userData?.played == true &&
				(it.userData?.playbackPositionTicks ?: 0L) == 0L &&
				it.userData?.lastPlayedDate?.isBefore(today.minusMonths(6).atStartOfDay()) == true
		}
	}.shuffled(Random(today.toEpochDay())).take(12)

private suspend fun optionalPicks(load: suspend () -> List<BaseItemDto>) = try {
	load()
} catch (cancelled: CancellationException) {
	throw cancelled
} catch (failure: Exception) {
	Timber.w("Optional Home shelf unavailable (%s)", failure.javaClass.simpleName)
	emptyList()
}

internal suspend fun ApiClient.homePicks(
	hidden: Set<String>, profile: android.content.SharedPreferences, completed: suspend () -> List<BaseItemDto>,
): List<HomeFragmentBrowseRowDefRow> = try {
	coroutineScope {
		val today = LocalDate.now()
		val muted = profile.members(MUTED)
		val ready = async {
			if (READY_TO_WATCH in hidden) emptyList() else optionalPicks(completed).filterNot {
				it.id.toString() in muted || it.userData?.played == true || (it.userData?.playbackPositionTicks ?: 0L) > 0
			}
		}
		val recentEpisodes = async {
			if (NEW_EPISODES in hidden) emptyList() else optionalPicks {
				itemsApi.getItems(
					recursive = true, includeItemTypes = setOf(BaseItemKind.EPISODE), enableImages = false, limit = 150,
					minPremiereDate = today.minusMonths(3).atStartOfDay(), maxPremiereDate = today.atTime(23, 59, 59),
					isPlayed = false, sortBy = setOf(ItemSortBy.PREMIERE_DATE), sortOrder = setOf(SortOrder.DESCENDING),
				).content.items
			}
		}
		val older = async {
			if (REDISCOVER in hidden) emptyList() else optionalPicks {
				val movies = itemsApi.getItems(
					recursive = true, includeItemTypes = setOf(BaseItemKind.MOVIE), enableImages = false, limit = 80,
					fields = setOf(ItemFields.PROVIDER_IDS), isPlayed = true,
					sortBy = setOf(ItemSortBy.DATE_PLAYED), sortOrder = setOf(SortOrder.ASCENDING),
				).content.items
				rediscover(movies.filterNot { it.id.toString() in muted }, today)
			}
		}
		val catalog = itemsApi.getItems(
			recursive = true, includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
			fields = setOf(ItemFields.GENRES, ItemFields.PROVIDER_IDS), limit = 250, enableImages = false,
			sortBy = setOf(ItemSortBy.DATE_CREATED), sortOrder = setOf(SortOrder.DESCENDING),
		).content.items
		val history = watchedHistory()
		val unfinished = itemsApi.getResumeItems(mediaTypes = listOf(MediaType.VIDEO), limit = 50).content.items
		val followed = (history + unfinished).mapNotNull { it.seriesId }.toSet() +
			catalog.filter { it.type == BaseItemKind.SERIES && it.userData?.isFavorite == true }.map { it.id }
		val episodes = episodePicks(recentEpisodes.await(), followed.filterNot { it.toString() in muted }.toSet())
		val triggers = arrayOf(ChangeTriggerType.MoviePlayback, ChangeTriggerType.TvPlayback, ChangeTriggerType.LibraryUpdated)
		// Ask the server for actual premiere dates across the entire library, independent of import order.
		val releases = GetItemsRequest(
			recursive = true, includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
			fields = ItemRepository.browseFields, imageTypeLimit = 1,
			minPremiereDate = today.minusYears(1).atStartOfDay(), maxPremiereDate = today.atTime(23, 59, 59),
			sortBy = setOf(ItemSortBy.PREMIERE_DATE), sortOrder = setOf(SortOrder.DESCENDING),
		)
		fun row(heading: String, picks: List<BaseItemDto>): HomeFragmentBrowseRowDefRow {
			val query = GetItemsRequest(
				ids = picks.map { it.id }, imageTypeLimit = 1, fields = ItemRepository.browseFields,
				recursive = true, isPlayed = heading == REDISCOVER,
			)
			return HomeFragmentBrowseRowDefRow(BrowseRowDef(heading, query, picks.size, triggers))
		}
		val rows = recommendations(catalog, history, today.toEpochDay(), unfinished, profile.scores(), muted)
			.map { (label, items) -> row(label, items) }
		buildList {
			val arrivals = ready.await()
			if (arrivals.isNotEmpty()) add(row(READY_TO_WATCH, arrivals))
			addAll(rows.take(2))
			if (episodes.isNotEmpty()) add(row(NEW_EPISODES, episodes))
			add(HomeFragmentBrowseRowDefRow(BrowseRowDef("Recently Released", releases, 12, triggers)))
			val revisits = older.await()
			if (revisits.isNotEmpty()) add(row(REDISCOVER, revisits))
			addAll(rows.drop(2))
		}.filterNot { it.shelf in hidden }
	}
} catch (cancelled: CancellationException) {
	throw cancelled
} catch (failure: Exception) {
	Timber.w("Personalized shelves unavailable (%s)", failure.javaClass.simpleName)
	emptyList()
}
