package org.jellyfin.androidtv.ui.home

import java.time.LocalDate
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
	val fresh = cinemaGroups(catalog.filter {
		it.id !in exclude && !it.name.isNullOrBlank() && it.userData?.played != true &&
			(it.userData?.playbackPositionTicks ?: 0L) == 0L &&
			(it.type == BaseItemKind.SERIES || it.type == BaseItemKind.MOVIE && it.canPlay())
	}).map { it.first() }
	fun overlap(item: BaseItemDto, seed: BaseItemDto) = item.genres.orEmpty().count { it in seed.genres.orEmpty() }
	val anchor = seeds.firstOrNull { seed -> fresh.any { overlap(it, seed) > 0 } }
	val similar = if (anchor == null || fresh.size < 3) emptyList() else fresh
		.filter { overlap(it, anchor) > 0 }
		.sortedByDescending { overlap(it, anchor) }
		.take(minOf(10, fresh.size / 2))
	// Vary ties each day while keeping recommendations stable throughout a browsing session.
	val tonight = fresh.filterNot { it in similar }.shuffled(kotlin.random.Random(day))
		.sortedByDescending { item ->
			seeds.sumOf { overlap(item, it) } + (item.communityRating?.toDouble() ?: 0.0) / 3.0
		}.take(12)
	return buildList {
		if (tonight.isNotEmpty()) add("Tonight’s Picks" to tonight)
		if (anchor != null && similar.isNotEmpty()) add("Because You Watched ${anchor.name}" to similar)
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
	recommendations(catalog, history, LocalDate.now().toEpochDay(), unfinished).map { (heading, picks) ->
		val query = GetItemsRequest(
			ids = picks.map { it.id }, imageTypeLimit = 1, fields = ItemRepository.browseFields,
			recursive = true, isPlayed = false,
		)
		HomeFragmentBrowseRowDefRow(BrowseRowDef(heading, query, picks.size,
			arrayOf(ChangeTriggerType.MoviePlayback, ChangeTriggerType.TvPlayback, ChangeTriggerType.LibraryUpdated)))
	}
} catch (cancelled: CancellationException) {
	throw cancelled
} catch (failure: Exception) {
	Timber.w("Personalized shelves unavailable (%s)", failure.javaClass.simpleName)
	emptyList()
}
