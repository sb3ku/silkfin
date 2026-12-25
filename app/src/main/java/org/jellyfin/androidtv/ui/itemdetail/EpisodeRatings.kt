package org.jellyfin.androidtv.ui.itemdetail

import org.jellyfin.androidtv.ui.requests.SeasonEpisode
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

private val imdbIdPattern = Regex("tt[0-9]{7,10}")

private fun BaseItemDto.singleEpisode() =
	type == BaseItemKind.EPISODE && (indexNumberEnd == null || indexNumberEnd == indexNumber)

internal fun BaseItemDto.episodeImdbId(): String? {
	if (!singleEpisode()) return null
	return providerIds?.entries?.singleOrNull { it.key.equals("Imdb", true) }?.value?.takeIf(imdbIdPattern::matches)
}

// Episode order can vary between providers. A number alone cannot identify an episode.
internal fun BaseItemDto.episodeScores(guide: List<SeasonEpisode>, imdb: Map<String, Double>): DetailScores {
	if (!singleEpisode()) return DetailScores()
	val tmdb = tmdbNumber()?.let { id ->
		guide.singleOrNull { it.number == indexNumber && it.tmdbId == id }?.rating
	}
	return detailScores().forDisplay(tmdbRating = tmdb, imdbRating = episodeImdbId()?.let(imdb::get))
}
