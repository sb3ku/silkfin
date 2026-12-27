package org.jellyfin.androidtv.ui.requests

import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.PlayAccess
import java.util.UUID

internal data class ReadyPage(val titles: List<ReadyTitle>, val hasMore: Boolean)

// Keep the library identities, never a request's management permissions or requester.
internal data class ReadyTitle(val versions: List<BaseItemDto>, val seasons: List<Int>, val saved: Boolean) {
	val item get() = versions.first()
	val caption get() = listOfNotNull(
		"On My List".takeIf { saved },
		when {
			seasons.isNotEmpty() -> seasonLabel(seasons)
			versions.size > 1 -> "${versions.size} versions"
			else -> item.productionYear?.toString()
		},
	).joinToString("   ·   ")
}

private fun BaseItemDto.imported() = canPlay() && isFolder != true &&
	locationType != LocationType.VIRTUAL && locationType != LocationType.OFFLINE && (runTimeTicks ?: 0L) > 0L

internal suspend fun readyTitles(
	requests: List<RequestTitle>,
	library: List<BaseItemDto>,
	saved: List<RequestTitle>,
	limit: Int,
	episodes: suspend (UUID) -> List<BaseItemDto>,
): List<ReadyTitle> {
	val titles = mutableListOf<ReadyTitle>()
	// A show can have separate requests for different seasons. Validate each request
	// independently and never let an earlier season stand in for a missing import.
	val available = requests.filter { it.id != null && it.status == "Available" && it.year != null }
	for ((_, group) in available.groupBy { it.key to it.year }) {
		val request = group.first()
		val matches = library.matchingVersions(request.copy(id = null))
		if (matches.isEmpty()) continue
		val seasons = if (request.isSeries) {
			val show = matches.single()
			if (show.playAccess == PlayAccess.NONE || show.isPlaceHolder == true ||
				show.locationType == LocationType.OFFLINE || show.locationType == LocationType.VIRTUAL) continue
			val playable = episodes(show.id).filter {
				it.seriesId == show.id && it.type == BaseItemKind.EPISODE && (it.indexNumber ?: 0) > 0 && it.imported()
			}.mapNotNull { it.parentIndexNumber?.takeIf { season -> season > 0 } }.toSet()
			if (playable.isEmpty()) continue
			val confirmed = group.filter { playable.containsAll(it.seasons) }
			if (confirmed.isEmpty()) continue
			confirmed.flatMap { it.seasons }.distinct().sorted()
		} else emptyList()
		val versions = if (request.isSeries) matches else matches.filter { it.imported() }
		if (versions.isEmpty()) continue
		titles += ReadyTitle(versions, seasons, saved.any { it.key == request.key && it.year == request.year })
		if (titles.size == limit) break
	}
	return titles.sortedByDescending { it.saved }
}
