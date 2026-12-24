package org.jellyfin.androidtv.ui.itemdetail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.requests.SeasonEpisode
import org.jellyfin.androidtv.ui.requests.SeasonPremiere
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.LocationType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val historyDate = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

internal fun BaseItemDto.viewingHistory(): String? {
	val data = userData ?: return null
	val day = data.lastPlayedDate?.toLocalDate()
	val last = if (data.played) "Last watched" else "Last played"
	return listOfNotNull(
		day?.let { "$last ${it.format(historyDate)}" },
		data.playCount.takeIf { it > 1 }?.let { "$it plays" },
	).joinToString("   ·   ").ifBlank { null }
}

internal data class EpisodeNotice(
	val start: Int,
	val end: Int = start,
	val date: LocalDate? = null,
	val review: Boolean = false,
	val premiere: Int? = null,
) {
	val episodes = when {
		premiere != null -> "Season $premiere premiere"
		start == end -> "Episode $start"
		else -> "Episodes $start–$end"
	}
	fun heading(today: LocalDate) = when (val days = date?.let { ChronoUnit.DAYS.between(today, it) }) {
		null -> "Missing"
		0L -> "Airs today"
		1L -> "Airs tomorrow"
		else -> if (days > 0) "Airs in $days days" else "Check availability"
	}
	val caption = date?.format(historyDate) ?: if (review) "Review season in Seerr" else "Not in this library"
}

// Count combined files once and cover every episode in their range. Infer only
// internal holes from numbering. A trailing gap requires an actual air date.
internal fun episodeNotices(
	season: Int?,
	episodes: List<BaseItemDto>,
	schedule: List<SeasonEpisode>,
	today: LocalDate,
	review: Boolean,
	nextSeason: SeasonPremiere? = null,
): List<EpisodeNotice> {
	if (season == null || season <= 0) return emptyList()
	val present = mutableSetOf<Int>()
	val known = mutableMapOf<Int, LocalDate>()
	for (episode in episodes) {
		if (episode.parentIndexNumber != null && episode.parentIndexNumber != season) continue
		val start = episode.indexNumber?.takeIf { it in 1..10000 } ?: continue
		if (episode.locationType == LocationType.VIRTUAL) {
			episode.premiereDate?.toLocalDate()?.let { known[start] = it }
			continue
		}
		val end = episode.indexNumberEnd?.takeIf { it in start..10000 } ?: start
		present.addAll(start..end)
	}
	for (entry in schedule) if (entry.number in 1..10000 && entry.date != null) known[entry.number] = entry.date
	// Shows with absolute numbering can start a season at E25, for example.
	val first = present.minOrNull() ?: 1
	val latest = present.maxOrNull() ?: 0
	val candidates = ((first..latest).toSet() + known.keys - present).sorted()
	val result = mutableListOf<EpisodeNotice>()
	var next: EpisodeNotice? = null
	for (number in candidates) {
		val date = known[number]
		if (date != null && date >= today) {
			if (date < (next?.date ?: LocalDate.MAX)) next = EpisodeNotice(number, date = date)
		} else {
			val previous = result.lastOrNull()
			if (previous != null && previous.end == number - 1) result[result.lastIndex] = previous.copy(end = number)
			else result.add(EpisodeNotice(number, review = review))
		}
	}
	next?.let(result::add)
	if (nextSeason != null && nextSeason.number > season && nextSeason.airDate >= today) {
		result.add(EpisodeNotice(Int.MAX_VALUE, date = nextSeason.airDate, premiere = nextSeason.number))
	}
	return result.sortedBy { it.start }
}

@Composable
internal fun EpisodeNoticeCard(notice: EpisodeNotice, focused: Boolean) {
	val shape = RoundedCornerShape(8.dp)
	val tone = if (notice.date == null) Color(0xFFE6C9A5) else Color(0xFFB5D6CE)
	Column(Modifier.width(207.dp).height(138.dp)) {
		Column(
			Modifier.fillMaxWidth().height(114.dp)
				.background(Brush.linearGradient(listOf(Color(0xFF29292C), Color(0xFF171719))), shape)
				.border(if (focused) 2.dp else .7.dp, if (focused) CinemaIvory else Color(0x30FFFFFF), shape)
				.padding(15.dp),
			verticalArrangement = Arrangement.Center,
		) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
				Icon(painterResource(if (notice.review) R.drawable.wave_request else R.drawable.wave_info), null, Modifier.size(14.dp), tone)
				Text(notice.heading(LocalDate.now()), color = tone, fontSize = 12.sp, fontWeight = FontWeight.Medium)
			}
			Text(notice.episodes, Modifier.padding(top = 9.dp), color = CinemaIvory, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
		}
		Text(notice.caption, Modifier.padding(top = 5.dp), color = if (focused) CinemaIvory else CinemaMuted, fontSize = 12.sp)
	}
}
