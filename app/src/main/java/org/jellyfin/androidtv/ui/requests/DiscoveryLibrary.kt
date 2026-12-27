package org.jellyfin.androidtv.ui.requests

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
			if (items.isEmpty()) return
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
				if (cinemaGroups(group).size < 2) return@forEach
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
	var expanded by remember { mutableStateOf<DiscoveryCollection?>(null) }
	var all by remember { mutableStateOf(false) }
	Row(Modifier.fillMaxWidth().padding(bottom = 25.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
		collections.take(3).forEachIndexed { index, collection ->
			CollectionTile(collection, Modifier.weight(1f).height(146.5.dp).focusProperties {
				if (index == 0) left = menu
				up = tab
			}) { expanded = collection }
		}
		ViewAllTile(Modifier.width(100.dp).height(146.5.dp).focusProperties { up = tab }) { all = true }
	}
	if (all) DialogBase(true, { all = false }) {
		val back = remember { FocusRequester() }
		Column(Modifier.fillMaxSize().background(CinemaNight).padding(horizontal = 44.dp, vertical = 26.dp)) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
				RequestButton("Back", Modifier.focusRequester(back)) { all = false }
				Text("Collections", color = CinemaText, fontSize = 29.sp, fontWeight = FontWeight.SemiBold)
			}
			LazyColumn(contentPadding = PaddingValues(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
				posterRows(collections, { it.items.first().id.toString() + it.title }, columns = 3, gap = 14.dp) { index, collection ->
					CollectionTile(collection, Modifier.fillMaxWidth().height(156.dp)
						.focusProperties { if (index < 3) up = back }) { expanded = collection }
				}
			}
		}
	}
	expanded?.let { collection ->
		DialogBase(visible = true, onDismissRequest = { expanded = null }) {
			if (collection.franchise) DiscoverFranchise(collection) { expanded = null }
			else CollectionPage(collection) { expanded = null }
		}
	}
}

@Composable
private fun CollectionTile(collection: DiscoveryCollection, modifier: Modifier, open: () -> Unit) {
	val api = koinInject<ApiClient>()
	val loader = koinInject<ImageLoader>()
	var focused by remember(collection.title) { mutableStateOf(false) }
	val hero = collection.cover.cinemaCardImage(true)
	ButtonBase(
		onClick = open,
		modifier = modifier.discoveryFocus(focused, collectionShape).onFocusChanged { focused = it.isFocused }
			.border(if (focused) 2.dp else .7.dp, if (focused) org.jellyfin.androidtv.ui.base.CinemaIvory else Color(0x13FFFFFF), collectionShape),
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
				collection.label, color = Color(0xDAFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold,
				fontSize = 10.sp, letterSpacing = 1.3.sp, lineHeight = 13.sp,
			)
			Spacer(Modifier.height(6.dp))
			Text(
				collection.title, color = CinemaText, fontWeight = FontWeight.Bold,
				fontSize = 20.sp, lineHeight = 25.sp, letterSpacing = (-.85).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
			)
		}
	}
}

// Keep all cuts together. A completed cut counts for its film, and unfinished films lead.
internal fun collectionGroups(items: List<BaseItemDto>) = cinemaGroups(items).sortedBy { cuts ->
	when {
		cuts.any { it.userData?.played == true } -> 2
		cuts.any { (it.userData?.playbackPositionTicks ?: 0L) > 0L } -> 0
		else -> 1
	}
}

@Composable
private fun CollectionPage(collection: DiscoveryCollection, close: () -> Unit) {
	val back = remember { FocusRequester() }
	val groups = remember(collection) { collectionGroups(collection.items) }
	val open = rememberLibraryOpener()
	val api = koinInject<ApiClient>()
	val loader = koinInject<ImageLoader>()
	var featured by remember(collection) { mutableStateOf(groups.first().first()) }
	Box(Modifier.fillMaxSize().background(CinemaNight)) {
		Crossfade(featured, Modifier.align(Alignment.TopEnd).fillMaxWidth(.77f).height(315.dp),
			tween(motionDuration(220)), label = "Collection backdrop") { item ->
			AsyncImage(
				model = (item.cinemaCardImage(true) ?: collection.cover.cinemaCardImage(true))?.getUrl(api, maxWidth = 1600),
				contentDescription = null, imageLoader = loader, contentScale = ContentScale.Crop,
				modifier = Modifier.fillMaxSize(),
			)
		}
		Box(Modifier.fillMaxWidth().height(315.dp).background(Brush.horizontalGradient(
			.24f to CinemaNight, .5f to CinemaNight.copy(alpha = .8f), .86f to Color.Transparent,
		)).background(Brush.verticalGradient(.14f to Color.Transparent, .85f to CinemaNight)))
		Column(Modifier.fillMaxSize().padding(horizontal = 44.dp)) {
			Column(Modifier.fillMaxWidth(.58f).height(190.dp), verticalArrangement = Arrangement.Center) {
				Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
					RequestButton("Back", Modifier.focusRequester(back), onClick = close)
					val count = if (groups.size == 1) "1 TITLE" else "${groups.size} TITLES"
					Text("${collection.label}    ·    $count", color = CinemaMuted, fontSize = 10.5.sp,
						fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)
				}
				Text(collection.title, Modifier.padding(top = 14.dp), color = CinemaText, fontSize = 33.sp,
					lineHeight = 39.sp, letterSpacing = (-1).sp, fontWeight = FontWeight.Bold,
					maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(featured.name.orEmpty(), Modifier.padding(top = 7.dp), color = CinemaText, fontSize = 18.sp,
					fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
				val kind = if (featured.type == BaseItemKind.SERIES) "TV Show" else "Movie"
				val facts = listOfNotNull(kind, featured.productionYear?.toString()) + featured.genres.orEmpty().take(3)
				Text(facts.joinToString("  ·  "), Modifier.padding(top = 5.dp), color = CinemaMuted, fontSize = 13.sp,
					maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
			PosterGrid { cell ->
				posterRows(groups, { it.first().id }) { index, group ->
					LibraryTile(group, cell.focusProperties { if (index < 5) up = back }
						.onFocusChanged { if (it.isFocused) featured = group.first() }) { open(group) }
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
	val kind = if (item.type == BaseItemKind.SERIES) "TV Show" else "Movie"
	val metadata = listOfNotNull(kind, item.productionYear?.toString(), "${items.size} versions".takeIf { items.size > 1 })
	var holding by remember(item.id) { mutableStateOf(false) }
	if (holding) org.jellyfin.androidtv.ui.home.TitleActions({ holding = false }, onClick, local = item)
	PosterCell(title, metadata.joinToString("  ·  "), modifier, onClick, onHold = { holding = true }) {
		Text(title, Modifier.align(Alignment.Center).padding(12.dp), color = CinemaText, maxLines = 5, overflow = TextOverflow.Ellipsis)
		AsyncImage(
			model = item.cinemaCardImage(false)?.getUrl(koinInject<ApiClient>(), maxWidth = 450),
			imageLoader = koinInject<ImageLoader>(), contentDescription = null,
			modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
		)
	}
}
