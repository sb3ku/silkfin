package org.jellyfin.androidtv.ui.itemdetail

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaStream
import java.util.Locale
import kotlin.math.roundToInt

internal data class DetailScores(
	val audience: String? = null, val imdb: Boolean = false,
	val critics: String? = null, val tomatoes: Boolean = false,
	val tmdb: String? = null, val popcorn: Int? = null,
	val certifiedFresh: Boolean = false,
) {
	val criticMark: CriticMark? get() = critics?.takeIf { tomatoes }?.removeSuffix("%")?.toIntOrNull()?.let {
		when {
			it !in 0..100 -> null
			it < 60 -> CriticMark.Rotten
			certifiedFresh -> CriticMark.Certified
			else -> CriticMark.Fresh
		}
	}
	val upright get() = popcorn?.let { it >= 60 }
}

internal enum class CriticMark { Rotten, Fresh, Certified }

private fun Double?.tenPointScore() = this?.takeIf { it > 0 && it <= 10 }
	?.let { String.format(Locale.ENGLISH, "%.1f", it) }

// Only suppress the unlabelled community average. Each named service has its own scale.
internal fun DetailScores.forDisplay(
	tmdbRating: Double? = null, criticsScore: Int? = null, imdbRating: Double? = null, audienceScore: Int? = null,
	certifiedFresh: Boolean = false,
): DetailScores {
	val catalog = tmdb ?: tmdbRating.tenPointScore()
	val named = audience.takeIf { imdb } ?: imdbRating.tenPointScore()
	val verified = criticsScore?.takeIf { it in 0..100 }?.let { "$it%" }
	val critic = critics.takeIf { tomatoes } ?: verified ?: critics
	return copy(
		audience = named ?: audience.takeIf { catalog == null }, imdb = named != null, tmdb = catalog,
		critics = critic, tomatoes = tomatoes || verified != null,
		certifiedFresh = certifiedFresh && verified != null && verified == critic,
		popcorn = popcorn ?: audienceScore?.takeIf { it in 0..100 },
	)
}

private val tmdbTag = Regex("""TMDB(?:\s*Rating)?\s*[:=]\s*(\d{1,2}(?:\.\d+)?)\s*(?:/10)?""", RegexOption.IGNORE_CASE)
private val imdbTag = Regex("""IMDb(?:\s*Rating)?\s*[:=]\s*(\d{1,2}(?:\.\d+)?)\s*(?:/10)?""", RegexOption.IGNORE_CASE)
private val tomatoesTag = Regex("""(?:Rotten\s*Tomatoes(?:\s*Rating)?|Tomatometer)\s*[:=]\s*(\d{1,3}(?:\.\d+)?)\s*%?""", RegexOption.IGNORE_CASE)

private val audienceTag = Regex("""(?:(?:RT|Rotten\s*Tomatoes)\s*Audience|Popcornmeter)\s*[:=]\s*(\d{1,3})\s*%?""", RegexOption.IGNORE_CASE)

// An IMDb provider ID identifies the item. It says nothing about who supplied its score.
internal fun BaseItemDto.detailScores(): DetailScores {
	val ratings = tags.orEmpty().asSequence().map { it.trim() } + providerIds.orEmpty().asSequence()
		.filter { it.key.equals("TMDBRating", true) || it.key.equals("IMDbRating", true) || it.key.equals("RottenTomatoesRating", true) }
		.map { it.key + ":" + it.value }
	fun attributed(pattern: Regex, max: Float) = ratings.firstNotNullOfOrNull {
		pattern.matchEntire(it)?.groupValues?.get(1)?.toFloatOrNull()?.takeIf { value -> value in 0f..max }
	}
	val imdb = attributed(imdbTag, 10f)
	val tomatoes = attributed(tomatoesTag, 100f)
	val audience = imdb ?: communityRating?.takeIf { it > 0f && it <= 10f }
	val critics = tomatoes ?: criticRating?.takeIf { it in 0f..100f }
	return DetailScores(
		audience?.let { String.format(Locale.ENGLISH, "%.1f", it) }, imdb != null,
		critics?.let { it.roundToInt().toString() + "%" }, tomatoes != null,
		attributed(tmdbTag, 10f)?.let { String.format(Locale.ENGLISH, "%.1f", it) },
		attributed(audienceTag, 100f)?.toInt(),
	)
}

internal fun videoBadge(width: Int?, height: Int?): String? = when {
	(width ?: 0) >= 7600 || (height ?: 0) >= 4320 -> "8K"
	(width ?: 0) >= 3800 || (height ?: 0) >= 2160 -> "4K"
	(width ?: 0) >= 1900 || (height ?: 0) >= 1080 -> "FHD"
	(width ?: 0) >= 1280 || (height ?: 0) >= 720 -> "HD"
	(height ?: 0) > 0 -> "SD"
	else -> null
}

internal fun MediaStream.audioBadge(): String? {
	val format = listOfNotNull(profile, displayTitle, title).joinToString(" ")
	return when {
		format.contains("Atmos", true) -> "Dolby Atmos"
		format.contains("DTS:X", true) -> "DTS:X"
		channelLayout?.startsWith("7.1") == true -> "7.1"
		channelLayout?.startsWith("5.1") == true -> "5.1"
		channels == 2 -> "Stereo"
		channels == 1 -> "Mono"
		(channels ?: 0) > 2 -> channels.toString() + " ch"
		else -> null
	}
}
