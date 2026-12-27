package org.jellyfin.androidtv.ui.requests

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaGenres
import org.koin.compose.koinInject

internal enum class DiscoverySection(val label: String, val more: Boolean = false) {
	ForYou("For You"), Movies("Movies"), Shows("TV Shows"), Streaming("Streaming"), Saved("My List"),
	Calendar("Calendar", true), Filters("Filters", true), Seasons("My seasons", true);

	fun shelves(rows: List<DiscoveryShelf>) = when (this) {
		ForYou -> rows.sortedBy { it.key != "movies" }
		Movies -> rows.filter { it.key in setOf("movies", "upcoming", "topmovies") }
		Saved, Filters, Calendar, Streaming, Seasons -> emptyList()
		Shows -> rows.filter { it.key == "series" || it.key == "topseries" }
	}
}

internal fun discoverySections(filters: Boolean, advanced: Boolean) = DiscoverySection.entries.filter {
	when (it) {
		DiscoverySection.Streaming, DiscoverySection.Filters, DiscoverySection.Calendar -> filters
		DiscoverySection.Seasons -> advanced
		else -> true
	}
}

@Composable
internal fun DiscoverHeader(
	section: DiscoverySection, sections: List<DiscoverySection>, tab: FocusRequester, menu: FocusRequester,
	onSection: (DiscoverySection) -> Unit, onSearch: () -> Unit, onRequests: () -> Unit,
) {
	val search = remember { FocusRequester() }
	val genres = remember { FocusRequester() }
	var choosingGenre by remember { mutableStateOf(false) }
	var choosingMore by remember { mutableStateOf(false) }
	val more = sections.filter { it.more }
	Row(
		Modifier.fillMaxWidth().height(41.dp), verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(8.5.dp),
	) {
		Text("Discover", Modifier.weight(1f), color = CinemaText, fontSize = 34.5.sp, fontWeight = FontWeight.SemiBold,
			lineHeight = 41.sp, letterSpacing = (-1.6).sp)
		// The title absorbs the width of the read-only status. Both buttons stay anchored.
		val downloads = LocalRequestProgress.current.activeDownloads()
		if (downloads.isNotEmpty()) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
				Icon(painterResource(R.drawable.wave_download), "Downloading", Modifier.size(15.dp), CinemaText)
				val more = if (downloads.size == 1) "" else "  +${downloads.size - 1}"
				Text("${downloads.first()}%$more", color = CinemaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
			}
		}
		DiscoverAction(
			"Requests", Modifier.focusProperties { left = menu; down = tab },
			icon = R.drawable.wave_request, onClick = onRequests,
		)
		DiscoverAction(
			"Search", Modifier.focusRequester(search).focusProperties { down = tab },
			icon = R.drawable.wave_search, onClick = onSearch,
		)
	}
	Spacer(Modifier.height(17.5.dp))
	Row(
		Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(5.dp),
	) {
		sections.filterNot { it.more }.forEach { entry ->
			val active = section == entry
			DiscoverAction(
				entry.label, Modifier.then(if (active) Modifier.focusRequester(tab) else Modifier)
					.semantics { selected = active }.focusProperties {
						up = search
						if (entry == DiscoverySection.ForYou) left = menu
					},
				active = active,
			) { onSection(entry) }
			if (entry == DiscoverySection.ForYou) {
				Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(15.dp).background(Color(0x33FFFFFF)))
			}
		}
		Spacer(Modifier.weight(1f))
		DiscoverAction("Genres", Modifier.focusRequester(genres).focusProperties { up = search }, dropdown = true) {
			choosingGenre = true
		}
		if (more.isNotEmpty()) {
			DiscoverAction(
				if (section.more) section.label else "More",
				Modifier.then(if (section.more) Modifier.focusRequester(tab) else Modifier)
					.semantics { selected = section.more }.focusProperties { up = search },
				active = section.more, dropdown = true,
			) { choosingMore = true }
		}
	}
	Spacer(Modifier.height(21.dp))
	if (choosingMore) {
		DialogBase(visible = true, onDismissRequest = { choosingMore = false }) {
			Column(Modifier.width(288.dp).background(Color(0xFF202124), RoundedCornerShape(16.dp)).padding(24.dp),
				verticalArrangement = Arrangement.spacedBy(10.dp)) {
				Text("More in Discover", Modifier.padding(bottom = 6.dp), color = CinemaText,
					fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
				more.forEach { entry ->
					RequestButton(entry.label, Modifier.fillMaxWidth().semantics { selected = section == entry }, active = section == entry) {
						choosingMore = false
						onSection(entry)
					}
				}
			}
		}
	}
	if (choosingGenre) {
		val navigation = koinInject<NavigationRepository>()
		DialogBase(visible = true, onDismissRequest = { choosingGenre = false }, contentAlignment = Alignment.CenterStart) {
			CinemaGenres(
				visible = true, selectedGenre = null, genreTrigger = genres,
				onDismiss = { choosingGenre = false }, onPreview = {},
				onSelect = {
					choosingGenre = false
					navigation.navigate(Destinations.cinemaBrowse(it))
				},
			)
		}
	}
}

@Composable
internal fun DiscoverAction(
	label: String, modifier: Modifier, active: Boolean = false, icon: Int? = null, dropdown: Boolean = false, onClick: () -> Unit,
) {
	var focused by remember { mutableStateOf(false) }
	val color = when {
		focused -> CinemaNight
		active || icon != null -> CinemaText
		else -> Color(0xFFCCCED4)
	}
	val fill = when {
		focused -> CinemaIvory
		active -> Color(0xEB35363B)
		icon != null -> Color(0xB32B2C2F)
		else -> Color.Transparent
	}
	ButtonBase(
		onClick = onClick,
		modifier = modifier.heightIn(min = if (icon != null) 31.5.dp else 29.5.dp)
			.onFocusChanged { focused = it.isFocused }
			.then(if (icon == null) Modifier else Modifier.border(.7.dp, Color(0x18FFFFFF), CircleShape)),
		colors = ButtonDefaults.colors(containerColor = fill, focusedContainerColor = CinemaIvory),
	) {
		Row(
			Modifier.align(Alignment.Center).padding(horizontal = if (icon == null) 12.dp else 13.5.dp, vertical = 5.dp),
			verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (dropdown) 4.5.dp else 7.dp),
		) {
			if (icon != null) Icon(painterResource(icon), null, Modifier.size(15.dp), color)
			Text(label, color = color, fontWeight = FontWeight.SemiBold,
				fontSize = 13.sp,
				letterSpacing = (-.25).sp, maxLines = 1)
			if (dropdown) Icon(painterResource(R.drawable.wave_down), null, Modifier.size(11.dp), color)
		}
	}
}
