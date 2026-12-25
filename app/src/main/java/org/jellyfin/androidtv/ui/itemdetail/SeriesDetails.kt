package org.jellyfin.androidtv.ui.itemdetail

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.leanback.widget.Row
import androidx.lifecycle.lifecycleScope
import coil3.ImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.BrowsingUtils
import org.jellyfin.androidtv.ui.home.cinemaRuntime
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.android.ext.android.inject
import org.koin.compose.koinInject
import timber.log.Timber
import java.util.UUID

internal fun episodeProgress(position: Long?, duration: Long?, played: Boolean): Float = when {
	position != null && position > 0 && duration != null && duration > 0 -> (position.toFloat() / duration).coerceAtMost(1f)
	played -> 1f
	else -> 0f
}

internal fun BaseItemDto.seasonLabel() = when (val number = indexNumber) {
	0 -> "Specials"
	null -> name?.takeIf(String::isNotBlank) ?: "Episodes"
	else -> "Season $number"
}

fun FullDetailsFragment.installSeriesOverview(
	row: MyDetailsOverviewRow, parent: MutableObjectAdapter<Row>, selection: MovieTabSelection,
) {
	val api by inject<ApiClient>()
	val series = row.item.id
	val sections = MutableObjectAdapter<Row>()
	addAdditionalRows(sections)
	viewLifecycleOwner.lifecycleScope.launch {
		val next = async { getNextUpEpisode() }
		val seasons = try {
			withContext(Dispatchers.IO) {
				api.tvShowsApi.getSeasons(seriesId = series, fields = ItemRepository.browseFields).content.items
			}
		} catch (error: ApiClientException) {
			Timber.w(error, "Unable to load seasons")
			emptyList()
		}
		val episode = next.await()
		if (series != mBaseItem.id) return@launch
		applyNextUpLabel(episode)
		// Retain the full season browser and its management controls, including on a failed lookup.
		val browser = if (seasons.isEmpty()) {
			ItemRowAdapter(requireContext(), BrowsingUtils.createSeasonsRequest(series), MovieExtraPresenter(), sections)
		} else ItemRowAdapter(requireContext(), seasons, MovieExtraPresenter(), sections, true)
		addItemRow(sections, browser, 6, getString(R.string.series_all_seasons))
		row.movieTabs = MovieTabs(this@installSeriesOverview, sections, selection, seasons)
		parent.add(row)
	}
}

class EpisodePresenter : DetailCardPresenter<Any>() {
	// The focused header reads the same state as the cards. A late score must never rebind the playback row.
	internal val ratings = mutableStateMapOf<UUID, DetailScores>()
	internal fun scores(item: BaseItemDto) = ratings[item.id] ?: item.episodeScores(emptyList(), emptyMap())

	override fun bind(item: Any?) = if (item is EpisodeNotice) item else (item as? BaseRowItem)?.baseItem

	@Composable
	override fun Card(item: Any, focused: Boolean) {
		if (item is EpisodeNotice) return EpisodeNoticeCard(item, focused)
		if (item !is BaseItemDto) return
		val hidden = org.jellyfin.androidtv.ui.settings.SilkfinPrefs.hideEpisode(androidx.compose.ui.platform.LocalContext.current, item)
		val still = if (hidden) null else item.itemImages[ImageType.PRIMARY] ?: item.cinemaCardImage(true)
		val image = rememberAsyncImagePainter(still?.getUrl(koinInject<ApiClient>(), maxWidth = 720), koinInject<ImageLoader>())
		val state by image.state.collectAsState()
		val progress = episodeProgress(item.userData?.playbackPositionTicks, item.runTimeTicks, item.userData?.played == true)
		val shape = RoundedCornerShape(8.dp)
		val scores = if (hidden) null else remember(item, ratings[item.id]) { scores(item) }
		val duration = cinemaRuntime(item.runTimeTicks?.ticks?.inWholeSeconds?.let { (it + 30) / 60 })
		val title = if (hidden) "Episode ${item.indexNumber ?: ""}" else listOfNotNull(item.indexNumber?.let { "E$it" }, item.name).joinToString("  ")
		Column(Modifier.width(207.dp).height(138.dp)) {
			Box(Modifier.fillMaxWidth().height(114.dp).clip(shape).background(Color(0xff202126))
				.border(if (focused) 2.dp else .7.dp, if (focused) CinemaIvory else Color(0x20ffffff), shape)) {
				if (hidden) {
					Text("Unwatched", Modifier.align(Alignment.Center), fontSize = 14.sp, color = CinemaIvory)
				} else if (state is AsyncImagePainter.State.Success) {
					Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
				} else if (state is AsyncImagePainter.State.Error) {
					Text(item.detailNumber().orEmpty(), Modifier.align(Alignment.Center), fontSize = 20.sp, color = CinemaIvory)
				}
				Box(Modifier.fillMaxSize().background(episodeShade))
				EpisodeCaption(scores, duration)
				if (progress > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
					.height(2.5.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x50ffffff))) {
					Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(CinemaIvory))
				}
			}
			Text(title, Modifier.padding(top = 5.dp).then(if (focused) Modifier.basicMarquee() else Modifier),
				fontSize = 12.sp, color = if (focused) CinemaIvory else Color(0xffc7c7cf), fontWeight = FontWeight.SemiBold,
				letterSpacing = (-.2).sp, overflow = TextOverflow.Ellipsis, maxLines = 1)
		}
	}
}

@Composable
private fun BoxScope.EpisodeCaption(scores: DetailScores?, duration: String?) {
	Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 10.dp, vertical = 13.dp),
		verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
			if (scores != null) {
				// Public text labels need more room than the numeric scores.
				if (scores.tmdb != null || scores.audience != null) {
					Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
						RatingBadges(scores.copy(critics = null, popcorn = null))
					}
				}
				if (scores.critics != null) Row {
					RatingBadges(scores.copy(tmdb = null, audience = null, popcorn = null))
				}
				if (scores.popcorn != null) Row { RatingBadges(DetailScores(popcorn = scores.popcorn)) }
			}
		}
		Text(duration.orEmpty(), color = CinemaIvory, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
	}
}

private val episodeShade = Brush.verticalGradient(.38f to Color.Transparent, .65f to Color(0x8c060608), 1f to Color(0xdd060608))
