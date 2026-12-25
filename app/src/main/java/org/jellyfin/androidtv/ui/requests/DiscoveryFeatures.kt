package org.jellyfin.androidtv.ui.requests

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.home.cinemaRuntime
import org.jellyfin.androidtv.ui.home.movieIntro
import org.jellyfin.androidtv.ui.home.continueTitles
import org.jellyfin.androidtv.ui.itemdetail.DetailScores
import org.jellyfin.androidtv.ui.itemdetail.RatingBadges
import org.jellyfin.androidtv.ui.itemdetail.detailScores
import org.jellyfin.androidtv.ui.itemdetail.forDisplay
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

// Seerr's Discover routes send numeric TMDB genres, while Jellyfin returns names.
internal val tmdbGenres = mapOf(
	28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime", 99 to "Documentary",
	18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music",
	9648 to "Mystery", 10749 to "Romance", 878 to "Science Fiction", 10770 to "TV Movie", 53 to "Thriller",
	10752 to "War", 37 to "Western", 10759 to "Action & Adventure", 10762 to "Kids", 10763 to "News",
	10764 to "Reality", 10765 to "Sci-Fi & Fantasy", 10766 to "Soap", 10767 to "Talk", 10768 to "War & Politics",
)

internal fun releaseLabel(date: LocalDate?, today: LocalDate = LocalDate.now()): String? {
	if (date == null) return null
	return when (val days = ChronoUnit.DAYS.between(today, date)) {
		0L -> "Today"
		1L -> "Tomorrow"
		in 2L..Long.MAX_VALUE -> "In $days days"
		else -> null
	}
}

internal val RequestTitle.tmdbScore get() = rating?.let { String.format(Locale.ENGLISH, "TMDB %.1f/10", it) }

// Never query a provider while moving between posters. Match the TMDB ID, year and type locally.
internal fun RequestTitle.previewScores(library: List<BaseItemDto>, saved: MovieRatings? = null): DetailScores {
	val local = if (library.isEmpty()) null else library.matchingVersions(this).firstOrNull()?.detailScores()
	return (local ?: DetailScores()).forDisplay(rating ?: saved?.tmdb, criticsScore ?: saved?.critics,
		imdbRating ?: saved?.imdb, audienceScore ?: saved?.audience,
		if (criticsScore != null) certifiedFresh else saved?.certifiedFresh == true)
}

@Composable
internal fun RequestTitle.visibleScores(library: List<BaseItemDto>): DetailScores {
	val saved = LocalRequestAccess.current.client?.ratings(tmdbId, year, isSeries)
	return remember(this, library, saved) { previewScores(library, saved) }
}

internal val RequestTitle.facts get() = listOfNotNull(
	kind, year?.toString(), genres.take(3).joinToString(", ").ifBlank { null },
	cinemaRuntime(runtime?.toLong()), releaseLabel(releaseDate),
).joinToString("   ·   ")

@Composable
internal fun DiscoverFacts(title: RequestTitle, library: List<BaseItemDto> = emptyList(), details: Boolean = false) {
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
		RatingBadges(title.visibleScores(library))
		Text(title.facts, Modifier.weight(1f), color = CinemaText, fontSize = if (details) 14.sp else 12.sp,
			maxLines = if (details) 2 else 1, overflow = TextOverflow.Ellipsis)
	}
}

internal data class FeaturePick(val item: RequestTitle, val reason: String)

internal fun featurePicks(
	rows: List<DiscoveryShelf>, library: List<BaseItemDto>, history: List<BaseItemDto>,
): List<FeaturePick> {
	// One vote per series and film so a binge never dominates. All matching happens on this TV.
	val recent = continueTitles(history).take(12).map { watched ->
		library.firstOrNull { it.id == (watched.seriesId ?: watched.id) } ?: watched
	}
	val candidates = rows.flatMap { it.items }.distinctBy { it.key }.filter { it.status.isBlank() || it.status == "Deleted" }
	val art = candidates.filter { it.backdrop != null }.ifEmpty { candidates }
	return art.map { title ->
		val overlaps = recent.map { seed ->
			seed.genres.orEmpty().count { name -> title.genres.any { it.equals(name, ignoreCase = true) } }
		}
		val score = overlaps.sum()
		val seed = overlaps.indices.maxByOrNull { overlaps[it] }?.takeIf { score > 0 }?.let { recent[it] }
		val label = (seed?.seriesName ?: seed?.name)?.let { "Because you watched $it" } ?: "In the spotlight"
		score to FeaturePick(title, label)
	}.sortedByDescending { it.first }.take(5).map { it.second }
}

@Composable
internal fun DiscoveryArt(item: RequestTitle, modifier: Modifier) {
	Box(modifier.background(Color(0xFF13151A))) {
		if (item.backdrop != null) {
			AsyncImage(
				model = item.backdrop, imageLoader = koinInject<ImageLoader>(), contentDescription = null,
				modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.73f), contentScale = ContentScale.Crop,
			)
		} else RequestPoster(
			item, Modifier.align(Alignment.CenterEnd).padding(vertical = 8.dp, horizontal = 42.dp).fillMaxHeight(.95f),
			showBadge = false,
		)
		Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
			0f to Color(0xFF101218), .3f to Color(0xFF101218), .5f to Color(0xCC101218),
			.8f to Color(0x10101218), 1f to Color.Transparent,
		)).background(Brush.verticalGradient(.4f to Color.Transparent, 1f to Color(0x9906080D))))
	}
}

@Composable
internal fun DiscoveryFeature(
	picks: List<FeaturePick>, tab: FocusRequester, menu: FocusRequester, focus: FocusRequester, height: Dp,
	onSelect: (RequestTitle) -> Unit, library: List<BaseItemDto> = emptyList(),
) {
	var index by remember(picks) { mutableIntStateOf(0) }
	var focused by remember { mutableStateOf(false) }
	val shape = RoundedCornerShape(13.dp)
	val pick = picks[index]
	ButtonBase(
		onClick = { onSelect(pick.item) },
		modifier = Modifier.fillMaxWidth().height(height).focusRequester(focus).onFocusChanged { focused = it.isFocused }
			.focusProperties { up = tab; left = menu }
			.onPreviewKeyEvent {
				if (it.type != KeyEventType.KeyDown) false
				else when {
					it.key == Key.DirectionRight && picks.size > 1 -> { index = (index + 1) % picks.size; true }
					it.key == Key.DirectionLeft && index > 0 -> { index--; true }
					else -> false
				}
			}
			.border(if (focused) 2.dp else .7.dp, if (focused) CinemaIvory else Color(0x17FFFFFF), shape),
		shape = shape,
		colors = ButtonDefaults.colors(containerColor = CinemaNight, focusedContainerColor = CinemaNight),
	) {
		Crossfade(pick, Modifier.fillMaxSize(), tween(motionDuration(240)), label = "Discover feature") { feature ->
			val title = feature.item
			DiscoveryArt(title, Modifier.fillMaxSize())
			Column(Modifier.fillMaxHeight().fillMaxWidth(.60f).padding(horizontal = 24.dp), verticalArrangement = Arrangement.Center) {
				Text(feature.reason.uppercase(Locale.ENGLISH), color = Color(0xFFCCD1DD), fontSize = 10.sp, letterSpacing = 1.2.sp,
					fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Spacer(Modifier.height(6.dp))
				Text(title.title, color = CinemaIvory, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 32.sp,
					letterSpacing = (-1).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
				Spacer(Modifier.height(6.dp))
				DiscoverFacts(title, library)
				if (title.overview.isNotBlank()) Text(movieIntro(null, null, title.overview), Modifier.padding(top = 8.dp), color = CinemaMuted,
					fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
			}
		}
		Row(Modifier.align(Alignment.BottomEnd).padding(17.dp), verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			picks.indices.forEach { i ->
				Box(Modifier.height(4.dp).width(if (index == i) 18.dp else 4.dp)
					.background(if (index == i) CinemaIvory else Color(0x66FFFFFF), CircleShape))
			}
			if (picks.size > 1) Icon(painterResource(R.drawable.wave_right), "Next feature", Modifier.size(13.dp), CinemaIvory)
		}
	}
	Spacer(Modifier.height(18.dp))
}
