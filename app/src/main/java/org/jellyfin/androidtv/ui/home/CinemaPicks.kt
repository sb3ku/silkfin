package org.jellyfin.androidtv.ui.home

import java.time.LocalDate
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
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

internal fun recommendations(
	catalog: List<BaseItemDto>, history: List<BaseItemDto>, day: Long, unfinished: List<BaseItemDto> = emptyList(),
): List<Pair<String, List<BaseItemDto>>> {
	fun BaseItemDto.root() = if (type == BaseItemKind.EPISODE) seriesId ?: id else id
	val watched = history.map { it.root() }.distinct()
	val exclude = watched.toSet() + unfinished.map { it.root() }
	val seeds = watched.mapNotNull { id -> catalog.firstOrNull { it.id == id } }.take(8)
	// Watching one edition also rules out recommending another cut of the same film.
	val fresh = cinemaGroups(catalog).mapNotNull { editions ->
		if (editions.any { it.id in exclude || it.userData?.played == true || (it.userData?.playbackPositionTicks ?: 0L) > 0L })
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
		.sortedByDescending { overlap(it, anchor) }
		.take(minOf(10, fresh.size / 2))
	// Vary ties each day while keeping recommendations stable throughout a browsing session.
	val tonight = fresh.filterNot { it in similar }.shuffled(Random(day))
		.sortedByDescending { item ->
			seeds.sumOf { overlap(item, it) } + (item.communityRating?.toDouble() ?: 0.0) / 3.0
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
		})
		shelf("Weekend Picks", weekly.filter { (it.runTimeTicks ?: 0L) in (90 * minute + 1)..(180 * minute) }
			.sortedByDescending { item -> seeds.sumOf { overlap(item, it) } })
	}
}

internal suspend fun ApiClient.watchedHistory(): List<BaseItemDto> = itemsApi.getItems(
		recursive = true, includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
		limit = 50, enableImages = false, sortBy = setOf(ItemSortBy.DATE_PLAYED), sortOrder = setOf(SortOrder.DESCENDING),
	).content.items.filter { it.userData?.lastPlayedDate != null || it.userData?.played == true || (it.userData?.playbackPositionTicks ?: 0L) > 0L }

internal suspend fun ApiClient.homePicks(): List<HomeFragmentRow> = try {
	val catalog = itemsApi.getItems(
		recursive = true, includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
		fields = setOf(ItemFields.GENRES, ItemFields.PROVIDER_IDS), limit = 250, enableImages = false,
		sortBy = setOf(ItemSortBy.DATE_CREATED), sortOrder = setOf(SortOrder.DESCENDING),
	).content.items
	val history = watchedHistory()
	val unfinished = itemsApi.getResumeItems(mediaTypes = listOf(MediaType.VIDEO), limit = 50).content.items
	val today = LocalDate.now()
	val triggers = arrayOf(ChangeTriggerType.MoviePlayback, ChangeTriggerType.TvPlayback, ChangeTriggerType.LibraryUpdated)
	// Ask the server for actual premiere dates across the entire library, independent of import order.
	val releases = GetItemsRequest(
		recursive = true, includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
		fields = ItemRepository.browseFields, imageTypeLimit = 1,
		minPremiereDate = today.minusYears(1).atStartOfDay(), maxPremiereDate = today.atTime(23, 59, 59),
		sortBy = setOf(ItemSortBy.PREMIERE_DATE), sortOrder = setOf(SortOrder.DESCENDING),
	)
	val rows = recommendations(catalog, history, today.toEpochDay(), unfinished).map { (heading, picks) ->
		val query = GetItemsRequest(
			ids = picks.map { it.id }, imageTypeLimit = 1, fields = ItemRepository.browseFields,
			recursive = true, isPlayed = false,
		)
		HomeFragmentBrowseRowDefRow(BrowseRowDef(heading, query, picks.size, triggers))
	}
	rows.take(2) + HomeFragmentBrowseRowDefRow(BrowseRowDef("Recently Released", releases, 12, triggers)) + rows.drop(2)
} catch (cancelled: CancellationException) {
	throw cancelled
} catch (failure: Exception) {
	Timber.w("Personalized shelves unavailable (%s)", failure.javaClass.simpleName)
	emptyList()
}
