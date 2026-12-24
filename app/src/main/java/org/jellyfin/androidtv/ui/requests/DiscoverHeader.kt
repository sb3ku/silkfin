package org.jellyfin.androidtv.ui.requests

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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

internal enum class DiscoverySection(val label: String) {
	ForYou("For You"), Movies("Movies"), Shows("TV Shows"), Streaming("Streaming"), Seasons("My seasons"), Calendar("Calendar"), Filters("Filters"), Saved("My List");

	fun shelves(rows: List<DiscoveryShelf>) = when (this) {
		ForYou -> rows.sortedBy { it.key != "movies" }
		Movies -> rows.filter { it.key in setOf("movies", "upcoming", "topmovies") }
		Saved, Filters, Calendar, Streaming, Seasons -> emptyList()
		Shows -> rows.filter { it.key == "series" || it.key == "topseries" }
	}
}

@Composable
internal fun DiscoverHeader(
	section: DiscoverySection, tab: FocusRequester, menu: FocusRequester,
	onSection: (DiscoverySection) -> Unit, onSearch: () -> Unit, onRequests: () -> Unit, onActivity: () -> Unit,
) {
	val search = remember { FocusRequester() }
	val genres = remember { FocusRequester() }
	var choosingGenre by remember { mutableStateOf(false) }
	Row(
		Modifier.fillMaxWidth().height(41.dp), verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(8.5.dp),
	) {
		Text("Discover", Modifier.weight(1f), color = CinemaText, fontSize = 34.5.sp, fontWeight = FontWeight.SemiBold,
			lineHeight = 41.sp, letterSpacing = (-1.6).sp)
		DiscoverAction(
			"Search library & Seerr", Modifier.focusRequester(search).focusProperties { left = menu; down = tab },
			icon = R.drawable.wave_search, onClick = onSearch,
		)
		DiscoverAction("Activity", Modifier.focusProperties { down = tab }, icon = R.drawable.wave_download, onClick = onActivity)
		DiscoverAction("Requests", Modifier.focusProperties { down = tab }, icon = R.drawable.wave_request, onClick = onRequests)
	}
	Spacer(Modifier.height(17.5.dp))
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
		DiscoverySection.entries.forEach { entry ->
			if (entry == DiscoverySection.Seasons && LocalRequestAccess.current.client?.advancedFilters != true) return@forEach
			if ((entry == DiscoverySection.Calendar || entry == DiscoverySection.Filters || entry == DiscoverySection.Streaming) &&
				LocalRequestAccess.current.client?.filtersAvailable != true) return@forEach
			val active = section == entry
			DiscoverAction(
				entry.label, Modifier.then(if (active) Modifier.focusRequester(tab) else Modifier)
					.semantics { selected = active }.focusProperties {
						up = search
						if (entry == DiscoverySection.ForYou) left = menu
					},
				active = active,
			) { onSection(entry) }
		}
		DiscoverAction("Genres", Modifier.focusRequester(genres).focusProperties { up = search }, dropdown = true) {
			choosingGenre = true
		}
	}
	Spacer(Modifier.height(21.dp))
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
	val search = icon == R.drawable.wave_search
	val color = when {
		focused -> CinemaNight
		active || icon == R.drawable.wave_request -> CinemaText
		search -> Color(0xFFC5C6CF)
		else -> Color(0xFFCCCED4)
	}
	val fill = when {
		focused -> CinemaText
		active -> Color(0x25FFFFFF)
		icon != null -> Color(0x0DFFFFFF)
		else -> Color.Transparent
	}
	ButtonBase(
		onClick = onClick,
		modifier = modifier.height(if (icon != null) 31.5.dp else 29.5.dp)
			.then(if (search) Modifier.width(181.5.dp) else Modifier)
			.onFocusChanged { focused = it.isFocused }
			.then(if (icon == null) Modifier else Modifier.border(.7.dp, Color(0x18FFFFFF), CircleShape)),
		colors = ButtonDefaults.colors(containerColor = fill, focusedContainerColor = CinemaText),
	) {
		Row(
			Modifier.fillMaxHeight().padding(horizontal = if (icon == null) 12.dp else 13.5.dp),
			verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (dropdown) 4.5.dp else 7.dp),
		) {
			if (icon != null) Icon(painterResource(icon), null, Modifier.size(15.dp), color)
			Text(label, color = color, fontWeight = if (search) FontWeight.Normal else FontWeight.SemiBold,
				fontSize = if (search) 12.sp else if (icon != null) 12.5.sp else 13.sp,
				letterSpacing = (-.25).sp, maxLines = 1)
			if (dropdown) Icon(painterResource(R.drawable.wave_down), null, Modifier.size(11.dp), color)
		}
	}
}
