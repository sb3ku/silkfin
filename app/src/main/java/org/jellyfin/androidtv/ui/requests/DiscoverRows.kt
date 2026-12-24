package org.jellyfin.androidtv.ui.requests

import org.jellyfin.androidtv.ui.base.LoadingShelf
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.sdk.model.api.BaseItemDto

@Composable
internal fun DiscoverRows(
	client: RequestsClient, tab: FocusRequester, menu: FocusRequester,
	onSearch: () -> Unit, onRequests: () -> Unit, onActivity: () -> Unit, onSelect: (RequestTitle) -> Unit,
) {
	val saved = rememberSavedTitles(client)
	var history by remember(client) { mutableStateOf(emptyList<BaseItemDto>()) }
	LaunchedEffect(client) {
		try {
			history = client.watched()
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			// A missing history should leave the trending fallback usable.
		}
	}
	var section by rememberSaveable { mutableStateOf(DiscoverySection.ForYou) }
	var retry by remember { mutableIntStateOf(0) }
	var shelves by remember(client, retry) { mutableStateOf<List<DiscoveryShelf>?>(null) }
	var error by remember(client, retry) { mutableStateOf<String?>(null) }
	var library by remember(client, retry) { mutableStateOf<List<BaseItemDto>?>(null) }
	LaunchedEffect(client, retry) {
		try {
			shelves = client.discover().filter { it.items.isNotEmpty() }
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (failure: Exception) {
			error = requestError(failure)
		}
	}
	// The two sources are independent. Collections are usable even if Seerr is offline.
	LaunchedEffect(client, retry) {
		library = try {
			client.library()
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			emptyList()
		}
	}
	val collections = remember(library) { discoveryCollections(library.orEmpty()) }
	val local = rememberLibraryOpener()
	val open = rememberDiscoverPlayer(client, onSelect)
	fun select(item: RequestTitle) {
		open(item, library.orEmpty().availableVersions(item))
	}
	DiscoverHeader(
		section, tab, menu,
		onSection = {
			if (it == section) retry++ else section = it
		},
		onSearch = onSearch, onRequests = onRequests, onActivity = onActivity,
	)
	if (section == DiscoverySection.Seasons) {
		key(retry) { LibrarySeasons(client, tab, menu, onSelect) }
		return
	}
	if (section == DiscoverySection.Calendar || section == DiscoverySection.Filters || section == DiscoverySection.Streaming) {
		key(section, retry) { BrowseCatalog(client, section == DiscoverySection.Calendar,
			shelves?.firstOrNull { it.key == "upcoming" }, tab, menu, ::select, streaming = section == DiscoverySection.Streaming) }
		return
	}
	if (section == DiscoverySection.Saved) {
		if (saved.titles.isEmpty()) {
			LaunchedEffect(Unit) { tab.requestFocus() }
			Text("No saved titles yet", color = CinemaText, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
			Text("Open a title and select Add to My List. Your list stays on this TV for this profile.",
				Modifier.padding(top = 8.dp), color = CinemaMuted, fontSize = 14.sp)
		} else {
			val titles = saved.titles
			LazyVerticalGrid(
				columns = GridCells.Fixed(5),
				horizontalArrangement = Arrangement.spacedBy(11.dp),
				verticalArrangement = Arrangement.spacedBy(12.dp),
				contentPadding = PaddingValues(bottom = 26.dp),
			) {
				items(titles.size, key = { index -> "${titles[index].type}-${titles[index].tmdbId}" }) { index ->
					val item = titles[index]
					val matches = library.orEmpty().matchingVersions(item)
					val modifier = Modifier.focusProperties {
						if (index % 5 == 0) left = menu
						if (index < 5) up = tab
					}
					if (matches.isEmpty()) RequestTile(item, modifier) { onSelect(item) }
					else LibraryTile(matches, modifier) { local(matches) }
				}
			}
		}
		return
	}
	val rows = remember(section, shelves) { section.shelves(shelves.orEmpty()) }
	val previews = remember(rows) {
		rows.previews().mapIndexed { index, shelf ->
			if (shelf.key == "trending") rows[index].copy(title = "Trending Top 10", items = rows[index].items.take(10), hasMore = false)
			else shelf
		}
	}
	val picks = remember(rows, library, history) { featurePicks(rows, library.orEmpty(), history) }
	val feature = remember { FocusRequester() }
	val above = if (picks.isNotEmpty()) feature else tab
	var expanded by remember { mutableStateOf<DiscoveryShelf?>(null) }
	// Keep each shelf's place when moving between rows and visiting the full category grid.
	key(section, retry) {
		Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
			val hasCollections = section == DiscoverySection.ForYou && (library == null || collections.isNotEmpty())
			val height = if (hasCollections) 221.dp else 164.dp
			if (picks.isNotEmpty()) DiscoveryFeature(picks, tab, menu, feature, height, ::select)
			else if (shelves == null && error == null) LoadingShelf(height, 1)
			if (section == DiscoverySection.ForYou) {
				if (library == null) LoadingShelf(146.5.dp, 3)
				else if (collections.isNotEmpty()) CollectionStrip(collections, menu, above)
			}
			if (rows.isEmpty() && (shelves != null || error != null)) {
				Text(
					error ?: "No titles available.",
					color = CinemaMuted, fontSize = 15.sp,
				)
				RequestButton("Try again", Modifier.padding(top = 12.dp)) {
					tab.requestFocus()
					retry++
				}
			}
			// A focused card must move to the next shelf even when adjacent posters
			// have different sizes or the next row is below the visible viewport.
			val headings = remember(previews.size) { List(previews.size) { FocusRequester() } }
			previews.forEachIndexed { index, shelf ->
				key(shelf.key) {
					PagedShelf(client, shelf) { page, status, onFocus ->
						val top = above.takeIf { index == 0 && (section != DiscoverySection.ForYou || collections.isEmpty()) }
						DiscoverRow(
							page, status, top, menu, headings[index], headings.getOrNull(index + 1),
							onExpand = { expanded = rows[index] }, onFocus = onFocus, onSelect = ::select,
						)
					}
				}
			}
		}
	}
	expanded?.let { category ->
		DialogBase(visible = true, onDismissRequest = { expanded = null }) {
			val back = remember { FocusRequester() }
			PagedShelf(client, category) { page, status, onFocus ->
				Column(Modifier.fillMaxSize().background(CinemaNight).padding(start = 44.dp, end = 44.dp, top = 27.dp)) {
					Row(
						Modifier.fillMaxWidth().padding(bottom = 16.dp),
						verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(17.dp),
					) {
						RequestButton("Back", Modifier.focusRequester(back)) { expanded = null }
						Text(page.title, Modifier.weight(1f), color = CinemaText, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
						if (status != null) Text(status, color = CinemaMuted, fontSize = 13.sp)
					}
					RequestPosterGrid(page.items, back, onFocus = onFocus, onSelect = ::select)
				}
			}
		}
	}
}

@Composable
private fun PagedShelf(
	client: RequestsClient, first: DiscoveryShelf,
	content: @Composable (DiscoveryShelf, String?, (Int) -> Unit) -> Unit,
) {
	var index by remember { mutableIntStateOf(-1) }
	var shelf by remember { mutableStateOf(first) }
	var failed by remember { mutableStateOf(false) }
	var loading by remember { mutableStateOf(false) }

	val nearEnd = index >= 0 && shelf.hasMore && index >= shelf.items.size - 5
	LaunchedEffect(nearEnd, shelf.page) {
		if (!nearEnd || failed) return@LaunchedEffect
		loading = true
		try {
			val next = client.discover(shelf.key, shelf.page + 1).single()
			shelf = shelf.append(next)
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			failed = true
		} finally {
			loading = false
		}
	}
	val status = when {
		failed -> "Select the active tab to reload."
		loading -> "Loading more…"
		else -> null
	}
	content(shelf, status) { index = it }
}

@Composable
private fun DiscoverRow(
	shelf: DiscoveryShelf, status: String?, top: FocusRequester?, menu: FocusRequester,
	heading: FocusRequester, nextHeading: FocusRequester?,
	onExpand: () -> Unit, onFocus: (Int) -> Unit, onSelect: (RequestTitle) -> Unit,
) {
	val reveal = remember { BringIntoViewRequester() }
	var focused by remember { mutableStateOf(false) }
	var poster by remember { mutableStateOf<RequestTitle?>(null) }
	LaunchedEffect(focused) {
		// Scroll the heading and captions into view, not only the focusable poster.
		if (focused) reveal.bringIntoView()
	}

	Column(
		Modifier.fillMaxWidth().bringIntoViewRequester(reveal)
			.onFocusChanged { focused = it.hasFocus }.focusGroup().padding(bottom = 43.dp),
	) {
		Row(
			Modifier.fillMaxWidth().height(22.5.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			ButtonBase(
				onClick = onExpand,
				modifier = Modifier.focusRequester(heading).focusProperties {
					left = menu
					if (top != null) up = top
				},
				shape = RoundedCornerShape(4.dp),
				colors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = CinemaText),
			) {
				Row(Modifier.fillMaxHeight().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
					Text(
						shelf.title.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) },
						fontSize = 17.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp,
						letterSpacing = (-0.65).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
					)
					Icon(painterResource(R.drawable.wave_right), "View all", Modifier.padding(start = 5.dp).size(14.dp))
				}
			}
			Spacer(Modifier.width(18.dp))
			if (focused) poster?.let { item ->
				val badge = LocalRequestProgress.current.resolve(item)
				val caption = listOf(item.title, item.metadata, releaseLabel(item.releaseDate).orEmpty(), badge.status, etaLabel(badge.etaSeconds).orEmpty()).filter(String::isNotBlank).joinToString("  ·  ")
				Text(
					caption, Modifier.weight(1f), color = CinemaMuted,
					fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
			}
			if (status != null) Text(status, color = CinemaMuted, fontSize = 13.sp)
		}
		Spacer(Modifier.height(12.dp))
		BoxWithConstraints(Modifier.fillMaxWidth()) {
			val posterWidth = (maxWidth - 72.dp) / 7f
			LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
				itemsIndexed(shelf.items, key = { _, item -> "${item.type}-${item.tmdbId}" }) { position, item ->
					Row(verticalAlignment = Alignment.Bottom) {
						if (shelf.key == "trending") Text(
							(position + 1).toString(), Modifier.padding(end = 4.dp), color = Color(0xFFB8B8BE),
							fontSize = 66.sp, fontWeight = FontWeight.Bold, letterSpacing = (-4).sp, lineHeight = 72.sp,
						)
						DiscoveryTile(
							item, Modifier.width(posterWidth).onFocusChanged {
								if (it.isFocused) {
									poster = item
									onFocus(position)
								} else if (poster == item) poster = null
							}.focusProperties {
								if (position == 0) left = menu
								up = heading
								down = nextHeading ?: FocusRequester.Cancel
							},
						) { onSelect(item) }
					}
				}
			}
		}
	}
}
