package org.jellyfin.androidtv.ui.requests

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.home.CinemaVersionPicker
import org.jellyfin.androidtv.ui.home.cinemaGroups
import org.jellyfin.androidtv.ui.itemdetail.Franchise
import org.jellyfin.androidtv.ui.itemdetail.FranchiseScreen
import org.jellyfin.androidtv.ui.itemdetail.collectionReleases
import org.jellyfin.androidtv.ui.itemdetail.completeFranchise
import org.jellyfin.androidtv.ui.itemdetail.tmdbNumber
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject

internal data class DiscoveryCollection(
	val title: String,
	val label: String,
	val items: List<BaseItemDto>,
	val cover: BaseItemDto,
	val franchise: Boolean = false,
)

private val officeShows = setOf("The Office", "Severance", "Parks and Recreation", "Superstore", "The IT Crowd", "30 Rock")
private fun BaseItemDto.named(test: (String) -> Boolean) = listOfNotNull(name, originalTitle).any(test)
private fun BaseItemDto.hasGenre(genre: String) = genres.orEmpty().any { it.equals(genre, ignoreCase = true) }

// Curated shelves only contain actual files from this library. A missing featured
// title falls back to another member's artwork, never to bundled sample art.
internal fun discoveryCollections(library: List<BaseItemDto>): List<DiscoveryCollection> {
	val movies = library.filter { it.type == BaseItemKind.MOVIE }
	val series = library.filter { it.type == BaseItemKind.SERIES }
	return buildList {
		fun collection(title: String, label: String, items: List<BaseItemDto>, preferred: String? = null, franchise: Boolean = false) {
			if (items.isEmpty() || size >= 3) return
			val featured = items.firstOrNull { it.named { name -> name.equals(preferred, ignoreCase = true) } }
			val cover = featured?.takeIf { !it.backdropImageTags.isNullOrEmpty() }
				?: items.firstOrNull { !it.backdropImageTags.isNullOrEmpty() } ?: items.first()
			add(DiscoveryCollection(title, label, items, cover, franchise))
		}
		collection("Middle-earth", "FILM COLLECTION", movies.filter { movie ->
			movie.named { it.startsWith("The Lord of the Rings:", true) || it.startsWith("The Hobbit:", true) }
		}, "The Hobbit: An Unexpected Journey", franchise = true)
		val featured = flatMap { it.items }.mapTo(mutableSetOf()) { it.id }
		movies.filter { it.id !in featured }.groupBy { it.providerIds?.get("TmdbCollection")?.toIntOrNull() }
			.filterKeys { it != null && it > 0 }.values.sortedByDescending { it.size }.forEach { group ->
				if (size >= 3 || cinemaGroups(group).size < 2) return@forEach
				val first = group.minBy { it.productionYear ?: Int.MAX_VALUE }
				val name = first.name?.substringBefore(':')?.trim()?.takeIf(String::isNotEmpty) ?: return@forEach
				val seriesName = name.substringBefore(" and the ").takeIf { prefix ->
					prefix.isNotBlank() && group.all { it.name?.startsWith("$prefix and the ", ignoreCase = true) == true }
				}
				collection(seriesName ?: name, "FILM COLLECTION", group, first.name, franchise = true)
			}
		collection("Action Comedies", "GENRE SPOTLIGHT", movies.filter { it.hasGenre("Action") && it.hasGenre("Comedy") }, "Bullet Train")
		collection("At the Office", "TV COLLECTION", series.filter { show ->
			show.named { name -> officeShows.any { it.equals(name, ignoreCase = true) } }
		}, "Severance")
		if (size < 3) collection("Mysteries", "TV COLLECTION", series.filter { it.hasGenre("Mystery") })
		if (size < 3) collection("Adventures", "FILM COLLECTION", movies.filter { it.hasGenre("Adventure") })
		if (size < 3) collection("Drama", "GENRE SPOTLIGHT", library.filter { it.hasGenre("Drama") })
	}
}

// A Seerr card can open a local file only when identity is unambiguous. Partial shows
// and unmatched titles keep the server's request/season review instead.
internal fun List<BaseItemDto>.availableVersions(item: RequestTitle): List<BaseItemDto> {
	if (item.status != "Available") return emptyList()
	return matchingVersions(item)
}

internal fun List<BaseItemDto>.matchingVersions(item: RequestTitle): List<BaseItemDto> {
	if (item.year == null || item.id != null) return emptyList()
	val kind = if (item.isSeries) BaseItemKind.SERIES else BaseItemKind.MOVIE
	val matches = filter {
		it.type == kind && it.productionYear == item.year && it.providerIds?.get("Tmdb")?.toIntOrNull() == item.tmdbId
	}
	return cinemaGroups(matches).singleOrNull().orEmpty()
}

@Composable
internal fun rememberLibraryOpener(): (List<BaseItemDto>) -> Unit {
	val navigation = koinInject<NavigationRepository>()
	var versions by remember { mutableStateOf(emptyList<BaseItemDto>()) }
	if (versions.isNotEmpty()) CinemaVersionPicker(versions, dismiss = { versions = emptyList() }) {
		versions = emptyList()
		navigation.navigate(Destinations.itemDetails(it))
	}
	return { items ->
		if (items.size == 1) navigation.navigate(Destinations.itemDetails(items.first().id))
		else versions = items
	}
}

private val collectionShape = RoundedCornerShape(10.dp)

@Composable
internal fun CollectionStrip(
	collections: List<DiscoveryCollection>, menu: FocusRequester, tab: FocusRequester,
) {
	val api = koinInject<ApiClient>()
	val loader = koinInject<ImageLoader>()
	var expanded by remember { mutableStateOf<DiscoveryCollection?>(null) }
	Row(Modifier.fillMaxWidth().padding(bottom = 25.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
		collections.forEachIndexed { index, collection ->
			var focused by remember(collection.title) { mutableStateOf(false) }
			val hero = collection.cover.cinemaCardImage(true)
			ButtonBase(
				onClick = { expanded = collection },
				modifier = Modifier.weight(1f).height(146.5.dp).onFocusChanged { focused = it.isFocused }
					.focusProperties { if (index == 0) left = menu; up = tab }
					.border(if (focused) 2.dp else .7.dp, if (focused) CinemaText else Color(0x13FFFFFF), collectionShape),
				shape = collectionShape,
				colors = ButtonDefaults.colors(containerColor = Color(0xFF24262A), focusedContainerColor = Color(0xFF24262A)),
			) {
				AsyncImage(
					model = hero?.getUrl(api, maxWidth = 1080), contentDescription = null, imageLoader = loader,
					modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
				)
				Box(Modifier.matchParentSize().background(Brush.verticalGradient(
					.24f to Color.Transparent, .83f to Color(0x8806070B), 1f to Color(0xC906070B),
				)))
				Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 15.5.dp, vertical = 13.dp)) {
					Text(
						collection.label, color = Color(0xDAFFFFFF), fontWeight = FontWeight.Bold,
						fontSize = 8.5.sp, letterSpacing = 1.6.sp, lineHeight = 11.sp,
					)
					Spacer(Modifier.height(3.dp))
					Text(
						collection.title, color = CinemaText, fontWeight = FontWeight.Bold,
						fontSize = 22.sp, lineHeight = 25.sp, letterSpacing = (-.85).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
					)
				}
			}
		}
	}
	expanded?.let { collection ->
		DialogBase(visible = true, onDismissRequest = { expanded = null }) {
			if (collection.franchise) {
				DiscoverFranchise(collection) { expanded = null }
				return@DialogBase
			}
			val back = remember { FocusRequester() }
			val groups = remember(collection) { cinemaGroups(collection.items).toList() }
			val open = rememberLibraryOpener()
			Column(Modifier.fillMaxSize().background(CinemaNight).padding(start = 44.dp, end = 44.dp, top = 27.dp)) {
				Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
					RequestButton("Back", Modifier.focusRequester(back)) { expanded = null }
					Text(collection.title, Modifier.padding(start = 17.dp), color = CinemaText, fontSize = 23.sp, letterSpacing = (-.7).sp, fontWeight = FontWeight.Bold)
				}
				LazyVerticalGrid(
					columns = GridCells.Fixed(5), horizontalArrangement = Arrangement.spacedBy(11.dp),
					verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 26.dp),
				) {
					itemsIndexed(groups, key = { _, group -> group.first().id }) { index, group ->
						LibraryTile(group, Modifier.focusProperties { if (index < 5) up = back }) { open(group) }
					}
				}
			}
		}
	}
}

@Composable
private fun DiscoverFranchise(collection: DiscoveryCollection, close: () -> Unit) {
	val context = LocalContext.current
	val api = koinInject<ApiClient>()
	val player = koinInject<PlaybackHelper>()
	val navigation = koinInject<NavigationRepository>()
	val client = LocalRequestAccess.current.client
	val anchor = collection.items.firstOrNull { it.tmdbNumber() != null } ?: collection.cover
	val local = remember(collection) {
		val members = collectionReleases(anchor.id, collection.items).ifEmpty { listOf(anchor) }
		Franchise(collection.title, members)
	}
	val franchise by produceState(local, collection, client) {
		value = api.completeFranchise(anchor, local, client) ?: local
	}
	val versions = remember(collection) { cinemaGroups(collection.items) }
	var picker by remember { mutableStateOf(emptyList<BaseItemDto>()) }
	var autoplay by remember { mutableStateOf(false) }
	fun open(item: BaseItemDto, play: Boolean) {
		close()
		if (play) player.retrieveAndPlay(item.id, false, context)
		else navigation.navigate(Destinations.itemDetails(item.id))
	}
	FranchiseScreen(franchise, close) { item, play ->
		val editions = versions.firstOrNull { group -> group.any { it.id == item.id } }.orEmpty()
		if (editions.size <= 1) open(item, play) else {
			autoplay = play
			picker = editions
		}
	}
	if (picker.isNotEmpty()) CinemaVersionPicker(picker, dismiss = { picker = emptyList() }) { id ->
		picker.firstOrNull { it.id == id }?.let { open(it, autoplay) }
	}
}

@Composable
internal fun LibraryTile(items: List<BaseItemDto>, modifier: Modifier, onClick: () -> Unit) {
	val item = items.first()
	val title = item.name.orEmpty()
	val shape = RoundedCornerShape(11.dp)
	var focused by remember { mutableStateOf(false) }
	Column {
		ButtonBase(
			onClick = onClick,
			modifier = modifier.fillMaxWidth().discoveryFocus(focused, shape).onFocusChanged { focused = it.isFocused }
				.border(2.dp, if (focused) CinemaText else Color.Transparent, shape),
			shape = shape,
			colors = ButtonDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
		) {
			Box(Modifier.padding(4.dp).fillMaxWidth().aspectRatio(2f / 3), contentAlignment = Alignment.Center) {
				Text(title, Modifier.padding(12.dp), color = CinemaText, maxLines = 5, overflow = TextOverflow.Ellipsis)
				AsyncImage(
					model = item.cinemaCardImage(false)?.getUrl(koinInject<ApiClient>(), maxWidth = 450),
					imageLoader = koinInject<ImageLoader>(), contentDescription = null,
					modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
				)
			}
		}
		val kind = if (item.type == BaseItemKind.SERIES) "TV Show" else "Movie"
		val metadata = listOfNotNull(kind, item.productionYear?.toString(), "${items.size} versions".takeIf { items.size > 1 })
		Text(title, Modifier.padding(start = 5.dp, top = 4.dp), color = CinemaText, fontSize = 13.sp,
			fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
		Text(metadata.joinToString("  ·  "), Modifier.padding(start = 5.dp, top = 2.dp), color = CinemaMuted, fontSize = 11.5.sp)
	}
}
