package org.jellyfin.androidtv.ui.itemdetail

import android.view.ViewGroup
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.androidtv.ui.requests.RequestTitle
import org.jellyfin.androidtv.ui.requests.RequestsFragment
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.koin.compose.koinInject
import java.time.LocalDate

internal data class Franchise(
	val title: String,
	val releases: List<BaseItemDto>,
	val missing: List<RequestTitle> = emptyList(),
) {
	init { require(releases.isNotEmpty()) }

	val watched = releases.count { it.userData?.played == true }
	val count = releases.size + missing.size
	val progress = watched.toFloat() / count
	val summary = "$watched of $count watched" + if (missing.isEmpty()) "" else "   ·   ${missing.size} outside library"
	val next = releases.indices.minBy { index ->
		val film = releases[index]
		when {
			!film.canPlayFromCollection -> 3
			film.watched -> 2
			film.resumePosition > 0L -> 0
			else -> 1
		}
	}
	fun containsLibraryGroup(anchor: BaseItemDto) = releases.any { it.id == anchor.id } &&
		releases.any { it.id != anchor.id && it.canPlayFromCollection }
	val years = (releases.mapNotNull { it.releaseYear } + missing.mapNotNull { it.year }).sorted().let { years ->
		listOfNotNull(years.firstOrNull(), years.lastOrNull()).distinct().joinToString(" – ")
	}
}

private val BaseItemDto.canPlayFromCollection get() = type == BaseItemKind.MOVIE && canPlay() &&
	locationType != LocationType.OFFLINE && locationType != LocationType.VIRTUAL

private val BaseItemDto.releaseYear get() = premiereDate?.year ?: productionYear
private val BaseItemDto.resumePosition get() = userData?.playbackPositionTicks ?: 0L
private val BaseItemDto.watched get() = userData?.played == true
private val BaseItemDto.statusLabel get() = when {
	watched -> "Watched"
	resumePosition > 0 -> "In progress"
	else -> null
}

private val softGold = Color(0xFFE4C9A1)
private val tileShape = RoundedCornerShape(9.dp)

@Composable
private fun Artwork(item: BaseItemDto, modifier: Modifier, width: Int) {
	AsyncImage(
		model = item.cinemaCardImage(true)?.getUrl(koinInject<ApiClient>(), maxWidth = width),
		imageLoader = koinInject<ImageLoader>(), contentDescription = null,
		contentScale = ContentScale.Crop, modifier = modifier,
	)
}

@Composable
private fun Artwork(item: CollectionEntry, modifier: Modifier, width: Int) {
	if (item.local != null) return Artwork(item.local, modifier, width)
	AsyncImage(
		model = item.remote?.backdrop ?: item.remote?.poster, imageLoader = koinInject<ImageLoader>(),
		contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier,
	)
}

@Composable
private fun ProgressLine(fraction: Float, modifier: Modifier) {
	Box(modifier.height(3.dp).clip(CircleShape).background(Color(0x44FFFFFF))) {
		Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(CinemaIvory))
	}
}

internal class FranchisePresenter : DetailCardPresenter<Franchise>() {
	override fun bind(item: Any?) = item as? Franchise

	@Composable
	override fun Card(item: Franchise, focused: Boolean) {
		Box(Modifier.size(228.dp, 138.5.dp).clip(tileShape).background(CinemaNight)
			.border(if (focused) 2.dp else .8.dp, if (focused) CinemaIvory else Color(0x60FFFFFF), tileShape)) {
			Artwork(item.releases[item.next], Modifier.fillMaxSize(), 810)
			Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x8508090C), Color(0xF308090C))))
				.padding(14.dp)) {
				Row(verticalAlignment = Alignment.CenterVertically) {
					Text("OPEN COLLECTION", color = softGold, fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
					Spacer(Modifier.weight(1f))
					Icon(painterResource(R.drawable.wave_right), null, Modifier.size(15.dp), CinemaIvory)
				}
				Spacer(Modifier.weight(1f))
				Text(item.title, color = CinemaIvory, fontSize = 20.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.65).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
				Text(item.summary, color = CinemaMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Spacer(Modifier.height(9.dp))
				ProgressLine(item.progress, Modifier.fillMaxWidth())
			}
		}
	}
}

// Host the full-screen dialog in the existing fragment's view tree. Removing the
// view disposes its composition and returns control to the selected timeline card.
internal fun FullDetailsFragment.showFranchise(container: ViewGroup, franchise: Franchise, onNavigate: () -> Unit) {
	if (!isResumed || container.childCount != 1) return
	// This view lives inside a pooled Leanback row. The default disposal policy
	// can keep the separate dialog window alive after its host has been removed.
	val overlay = ComposeView(container.context).apply {
		setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
	}
	fun close() {
		if (overlay.parent !== container) return
		overlay.disposeComposition()
		container.removeView(overlay)
	}
	overlay.setContent {
		JellyfinTheme {
			DialogBase(true, ::close) {
				FranchiseScreen(franchise, ::close) { item, play ->
					if (!isResumed || overlay.parent == null) return@FranchiseScreen
					close()
					if (play && item.canPlayFromCollection) {
						onNavigate()
						playbackHelper.value.retrieveAndPlay(item.id, false, requireContext())
					} else if (item.id != mBaseItem.id) {
						onNavigate()
						navigationRepository.value.navigate(Destinations.itemDetails(item.id))
					}
				}
			}
		}
	}
	container.addView(overlay, 0, 0)
}

@Composable
internal fun FranchiseScreen(franchise: Franchise, close: () -> Unit, open: (BaseItemDto, Boolean) -> Unit) {
	val navigation = koinInject<NavigationRepository>()
	val context = LocalContext.current
	val original = remember(franchise) { franchise.releaseOrder() }
	val chronology = remember(franchise) { original.chronology() }
	var byStory by remember(franchise) { mutableStateOf(false) }
	val releases = if (byStory && chronology != null) chronology else original
	val next = franchise.releases[franchise.next]
	var selectedKey by remember(franchise.title) { mutableStateOf(next.id.toString()) }
	val selected = releases.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
	val feature = releases[selected]
	fun view(entry: CollectionEntry, play: Boolean) {
		val remote = entry.remote ?: return open(requireNotNull(entry.local), play)
		if (SilkfinPrefs.kids(context)) return
		close()
		navigation.navigate(fragmentDestination<RequestsFragment> {
			putString(RequestsFragment.EXTRA_QUERY, remote.title)
			putString(RequestsFragment.EXTRA_TYPE, "movie")
			putInt(RequestsFragment.EXTRA_TMDB_ID, remote.tmdbId)
		})
	}
	val action = remember { FocusRequester() }
	val cards = remember(franchise) { List(releases.size) { FocusRequester() } }
	val rail = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 1).coerceAtLeast(0))
	val reduceMotion = SilkfinPrefs.reduceMotion(LocalContext.current)
	LaunchedEffect(Unit) { action.requestFocus() }
	LaunchedEffect(byStory, franchise) { rail.scrollToItem((selected - 1).coerceAtLeast(0)) }
	val playable = feature.local?.canPlayFromCollection == true
	val label = when {
		feature.remote != null -> if (feature.remote.status in listOf("", "Deleted", "Failed")) "Review request" else "Request details"
		!playable -> "View details"
		(feature.local?.resumePosition ?: 0L) > 0L -> "Resume"
		feature.local?.watched == true -> "Play again"
		feature.local?.id == next.id && franchise.watched > 0 -> "Play next"
		else -> "Play"
	}
	Box(Modifier.fillMaxSize().background(CinemaNight)) {
		Crossfade(feature, Modifier.fillMaxSize(), animationSpec = tween(if (reduceMotion) 0 else 250), label = "Release artwork") { item ->
			Artwork(item, Modifier.fillMaxSize(), 1920)
		}
		Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
			0f to CinemaNight, .4f to Color(0xCA08090C), .79f to Color.Transparent,
		)).background(Brush.verticalGradient(
			.2f to Color.Transparent, .59f to Color(0xBB08090C), .82f to CinemaNight,
		)))
		Column(Modifier.fillMaxSize().padding(top = 40.dp, bottom = 23.dp)) {
			Column(Modifier.padding(horizontal = 47.dp).weight(1f), verticalArrangement = Arrangement.Center) {
				Text(listOf("COLLECTION", franchise.years).filter { it.isNotBlank() }.joinToString("    ·    "),
					color = softGold, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
				val longTitle = franchise.title.length > 23
				Text(franchise.title, Modifier.width(530.dp), color = CinemaIvory,
					fontSize = if (longTitle) 29.sp else 38.sp, lineHeight = if (longTitle) 32.sp else 48.sp,
					fontWeight = FontWeight.Bold, maxLines = 2, letterSpacing = (-1.15).sp, overflow = TextOverflow.Ellipsis)
				Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
					ProgressLine(franchise.progress, Modifier.width(128.dp))
					Text(franchise.summary, Modifier.padding(start = 11.dp),
						fontSize = 12.sp, color = CinemaMuted, fontWeight = FontWeight.SemiBold)
				}
				Spacer(Modifier.height(20.dp))
				Text(feature.title, Modifier.width(465.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
					color = CinemaIvory, maxLines = 2, lineHeight = 22.sp, overflow = TextOverflow.Ellipsis)
				feature.availability(LocalDate.now())?.let {
					Text(it, Modifier.padding(top = 3.dp), color = softGold, fontSize = 12.sp)
				}
				Row(Modifier.padding(top = 13.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
					Button({ view(feature, playable) }, Modifier.focusRequester(action).focusProperties { down = cards[selected] }) {
						Icon(painterResource(if (playable) R.drawable.wave_play else if (feature.remote != null) R.drawable.wave_request else R.drawable.wave_info), null, Modifier.size(15.dp))
						Spacer(Modifier.width(7.dp))
						Text(label, fontWeight = FontWeight.SemiBold)
					}
					if (chronology != null) Button({ byStory = !byStory }, Modifier.focusProperties { down = cards[selected] }) {
						Text(if (byStory) "Release order" else "Chronological")
					}
					Button(close, Modifier.focusProperties { down = cards[selected] }) { Text("Back") }
				}
			}
			Text(if (byStory) "Chronological order" else "Release order", Modifier.padding(start = 47.dp, bottom = 12.dp), color = CinemaIvory,
				fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.3).sp)
			LazyRow(state = rail, contentPadding = PaddingValues(horizontal = 47.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
				itemsIndexed(releases, key = { _, item -> item.key }) { index, item ->
					ReleaseCard(item, index + 1, Modifier.focusRequester(cards[index]).focusProperties { up = action }
						.onFocusChanged { if (it.isFocused) selectedKey = item.key }) { view(item, false) }
				}
			}
		}
	}
}

@Composable
private fun ReleaseCard(item: CollectionEntry, number: Int, modifier: Modifier, open: () -> Unit) {
	var focused by remember { mutableStateOf(false) }
	Column(Modifier.width(198.dp)) {
		ButtonBase(open, modifier.fillMaxWidth().height(111.dp).onFocusChanged { focused = it.isFocused }
			.border(if (focused) 2.dp else .7.dp, if (focused) CinemaIvory else Color(0x30FFFFFF), tileShape),
			shape = tileShape, colors = ButtonDefaults.colors(containerColor = Color(0xFF232327), focusedContainerColor = Color(0xFF232327))) {
			Artwork(item, Modifier.fillMaxSize(), 670)
			Box(Modifier.padding(9.dp).size(27.dp).background(Color(0xD408090C), CircleShape), contentAlignment = Alignment.Center) {
				Text(number.toString().padStart(2, '0'), color = CinemaIvory, fontSize = 11.sp, fontWeight = FontWeight.Bold)
			}
			if (item.local?.watched == true) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(23.dp)
				.background(CinemaIvory, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(R.drawable.wave_check), "Watched", Modifier.size(14.dp), CinemaNight)
			}
			val duration = item.local?.runTimeTicks ?: 0L
			if (duration > 0 && item.local != null && item.local.resumePosition > 0 && !item.local.watched) {
				ProgressLine((item.local.resumePosition.toFloat() / duration).coerceIn(0f, 1f),
					Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp))
			}
		}
		Text(item.title, Modifier.padding(top = 7.dp).then(if (focused) Modifier.basicMarquee() else Modifier),
			fontSize = 12.sp, color = CinemaIvory, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
		Text(listOfNotNull(item.year, item.local?.statusLabel ?: item.availability(LocalDate.now())).joinToString("  ·  "), Modifier.padding(top = 3.dp),
			color = CinemaMuted, fontSize = 11.sp, maxLines = 1)
	}
}
