package org.jellyfin.androidtv.ui.home

import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.requests.RequestTitle
import org.jellyfin.androidtv.ui.requests.rememberRequestAccess
import org.jellyfin.androidtv.ui.requests.requestShortcut
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.requests.LocalRequestAccess
import org.jellyfin.androidtv.ui.itemdetail.tmdbNumber
import org.jellyfin.androidtv.ui.itemdetail.RatingBadges
import org.jellyfin.androidtv.ui.itemdetail.audioBadge
import org.jellyfin.androidtv.ui.itemdetail.detailScores
import org.jellyfin.androidtv.ui.itemdetail.DetailMetadataRow
import org.jellyfin.androidtv.ui.itemdetail.DetailScores
import org.jellyfin.androidtv.ui.itemdetail.FocusedEpisodeMetadata
import org.jellyfin.androidtv.ui.itemdetail.forDisplay
import org.jellyfin.androidtv.ui.itemdetail.videoBadge
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.parentImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject

internal fun cinemaRuntime(minutes: Long?): String? = when {
	minutes == null || minutes < 1 -> null
	minutes < 60 -> "${minutes}m"
	minutes % 60 == 0L -> "${minutes / 60}h"
	else -> "${minutes / 60}h ${minutes % 60}m"
}

internal fun BaseItemDto.cinemaLogo() = itemImages[ImageType.LOGO]
	?: if (type == BaseItemKind.EPISODE || type == BaseItemKind.SEASON) parentImages[ImageType.LOGO] else null

@Composable
internal fun CinemaTitle(title: String, item: BaseItemDto?, modifier: Modifier) {
	val logo = item?.cinemaLogo()
	if (logo != null) {
		val painter = rememberAsyncImagePainter(
			model = logo.getUrl(koinInject<ApiClient>(), maxWidth = 1440, maxHeight = 440),
			imageLoader = koinInject<ImageLoader>(),
		)
		val state by painter.state.collectAsState()
		// A cached painter can draw immediately, before its first Success notification.
		// Avoid flashing a generated title for a single frame while a real logo decodes.
		var slow by remember(logo) { mutableStateOf(false) }
		LaunchedEffect(logo, state is AsyncImagePainter.State.Loading) {
			if (state is AsyncImagePainter.State.Loading) {
				kotlinx.coroutines.delay(170)
				slow = true
			}
		}
		if (state is AsyncImagePainter.State.Success || state is AsyncImagePainter.State.Empty ||
			(state is AsyncImagePainter.State.Loading && !slow)) {
			Image(painter, title, modifier, alignment = Alignment.CenterStart, contentScale = ContentScale.Fit)
			return
		}
	}
	TitleWordmark(title, item, modifier)
}

internal fun cinemaRange(range: VideoRangeType?) = when (range) {
	VideoRangeType.DOVI, VideoRangeType.DOVI_WITH_HDR10, VideoRangeType.DOVI_WITH_HLG,
	VideoRangeType.DOVI_WITH_SDR, VideoRangeType.DOVI_WITH_EL, VideoRangeType.DOVI_WITH_HDR10_PLUS,
	VideoRangeType.DOVI_WITH_ELHDR10_PLUS -> "Dolby Vision"
	VideoRangeType.HDR10 -> "HDR10"
	VideoRangeType.HDR10_PLUS -> "HDR10+"
	VideoRangeType.HLG -> "HLG"
	else -> null
}

private data class MetadataBadge(val text: String, val filled: Boolean = false, val audio: Boolean = false)

private fun BaseItemDto.badges(details: Boolean, compact: Boolean) = buildList {
	if (compact && type == BaseItemKind.MOVIE) return@buildList
	officialRating?.takeIf { it.isNotBlank() && it.length <= 10 }?.let { add(MetadataBadge(it)) }
	if (compact) return@buildList
	val source = mediaSources?.firstOrNull()
	val streams = source?.mediaStreams?.takeIf { it.isNotEmpty() } ?: mediaStreams.orEmpty()
	val video = streams.firstOrNull { it.type == MediaStreamType.VIDEO }
	videoBadge(video?.width ?: width, video?.height ?: height)?.let { add(MetadataBadge(it, filled = true)) }
	cinemaRange(video?.videoRangeType)?.let { add(MetadataBadge(it)) }
	if (details) {
		val audio = streams.filter { it.type == MediaStreamType.AUDIO }
		val track = audio.firstOrNull { it.index == source?.defaultAudioStreamIndex } ?: audio.firstOrNull()
		track?.audioBadge()?.let { add(MetadataBadge(it, audio = true)) }
	}
}

// Only query the authenticated companion while a movie or series detail page is open.
@Composable
private fun companionRating(item: BaseItemDto): RequestTitle? {
	val kind = when (item.type) {
		BaseItemKind.MOVIE -> "movie"
		BaseItemKind.SERIES -> "tv"
		else -> return null
	}
	val id = item.providerIds?.entries?.firstOrNull { it.key.equals("Tmdb", true) }?.value?.toIntOrNull() ?: return null
	val year = item.productionYear ?: return null
	val user by koinInject<UserRepository>().currentUser.collectAsState()
	val client = rememberRequestAccess(koinInject<ApiClient>(), koinInject<SessionRepository>(), user).client ?: return null
	// produceState restarts its producer on key changes but otherwise retains the last title's value.
	return key(client, item.id, kind, id, year) {
		produceState<RequestTitle?>(null) {
			val ref = requestShortcut(item.name, kind, id) ?: return@produceState
			value = try {
				client.details(ref).takeIf { it.year == year }
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (_: Exception) { null }
		}.value
	}
}

@Composable
private fun episodeRatings(item: BaseItemDto, details: Boolean): DetailScores? {
	if (SilkfinPrefs.hideEpisode(LocalContext.current, item)) return null
	val client = if (details) {
		val user by koinInject<UserRepository>().currentUser.collectAsState()
		rememberRequestAccess(koinInject<ApiClient>(), koinInject<SessionRepository>(), user).client
	} else LocalRequestAccess.current.client
	if (details && client != null) androidx.compose.runtime.LaunchedEffect(client, item.id) {
		val episodes = listOf(item)
		val imdb = try {
			client.imdbScores(episodes)
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) { emptyMap() }
		if (imdb.isNotEmpty()) client.rememberEpisodes(episodes, emptyList(), imdb)
		val guide = try {
			client.episodeGuide(item)
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) { emptyList() }
		if (guide.isNotEmpty()) client.rememberEpisodes(episodes, guide, imdb)
	}
	return client?.episodeRatings(item) ?: item.detailScores().forDisplay()
}

@Composable
internal fun CinemaMetadata(
	item: BaseItemDto, details: Boolean = false, compact: Boolean = false,
	focusedEpisode: Pair<BaseItemDto, DetailScores>? = null,
) {
	val runtime = cinemaRuntime(item.runTimeTicks?.ticks?.inWholeSeconds?.let { (it + 30) / 60 })
	val genres = item.genres.orEmpty().filter(String::isNotBlank).take(2).joinToString(", ").ifBlank { null }
	val local = remember(item, details) {
		if (details || item.type == BaseItemKind.MOVIE || item.type == BaseItemKind.SERIES) item.detailScores() else null
	}
	val remote = if (details && local != null) companionRating(item) else null
	val saved = if (item.type == BaseItemKind.MOVIE || item.type == BaseItemKind.SERIES) item.tmdbNumber()?.let {
		LocalRequestAccess.current.client?.ratings(it, item.productionYear, item.type == BaseItemKind.SERIES)
	} else null
	if (focusedEpisode != null) {
		FocusedEpisodeMetadata(focusedEpisode.first, focusedEpisode.second)
		return
	}
	val scores = if (item.type == BaseItemKind.EPISODE) episodeRatings(item, details) else local?.forDisplay(remote?.rating ?: saved?.tmdb, remote?.criticsScore ?: saved?.critics,
		remote?.imdbRating ?: saved?.imdb, remote?.audienceScore ?: saved?.audience,
		if (remote?.criticsScore != null) remote.certifiedFresh else saved?.certifiedFresh == true)
	val dense = !details && scores?.tmdb != null && (scores.imdb || scores.popcorn != null)
	val facts = listOfNotNull(item.productionYear?.toString(), runtime, genres.takeUnless { dense }).joinToString("  ·  ")
	val badges = item.badges(details, compact).let { if (dense) it.filter { badge -> badge.filled } else it }
	if (details) {
		DetailMetadataRow(facts, scores, badges.map { it.text })
		return
	}
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
		if (scores != null) RatingBadges(scores)
		// Keep badges visible and truncate long genre names first.
		if (facts.isNotEmpty()) Text(
			facts, Modifier.weight(1f, fill = false).widthIn(max = 255.dp), color = Color(0xFFEEEFF1),
			fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp,
			maxLines = 1, overflow = TextOverflow.Ellipsis,
		)
		if (badges.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			badges.forEach { (label, filled, audio) ->
				val shape = RoundedCornerShape(3.dp)
				Row(
					modifier = (if (filled) Modifier.background(Color(0xFFE8E8E6), shape)
						else Modifier.background(Color(0xB2141518), shape).border(0.75.dp, Color(0x80FFFFFF), shape))
						.padding(horizontal = 4.dp).height(15.dp),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(2.dp),
				) {
					if (label.startsWith("Dolby ")) Icon(ImageVector.vectorResource(R.drawable.wave_vision), "Dolby", Modifier.size(10.dp), CinemaIvory)
					else if (audio) Icon(ImageVector.vectorResource(R.drawable.wave_audio), "Audio", Modifier.size(11.dp), CinemaIvory)
					Text(
						label.removePrefix("Dolby "),
						color = if (filled) CinemaNight else CinemaText, maxLines = 1,
						fontSize = 9.5.sp, letterSpacing = (-0.1).sp, fontWeight = if (filled) FontWeight.Bold else FontWeight.SemiBold,
					)
				}
			}
		}
	}
}

// Short editorial copy for the two opening features. The full overview stays available.
internal fun movieIntro(title: String?, year: Int?, overview: String): String {
	if (year == 2011 && title == "Drive")
		return "A Hollywood stuntman takes a dangerous getaway job to protect his neighbor and her young son."
	if (year == 2016 && title == "La La Land")
		return "A jazz pianist and an aspiring actress fall in love in Los Angeles as their dreams pull them in different directions."
	val text = overview.trim().replace(Regex("\\s+"), " ")
	if (text.length <= 96) return text
	val end = Regex("[.!?](?= )").findAll(text.take(97)).lastOrNull {
		it.range.last >= 38 && !Regex("(?i)\\b(Dr|Mrs?|Ms|Prof|St|Jr|Sr|[a-z])\\.$").containsMatchIn(text.take(it.range.last + 1))
	}
	if (end != null) return text.take(end.range.last + 1)
	val cut = text.lastIndexOf(' ', startIndex = 95)
	return if (cut < 1) text else text.take(cut).trimEnd(',', ':', ';', '–', '—') + "…"
}

// A focused shelf uses the selected item. The spotlight buttons keep their own stable focus.
@Composable
internal fun CinemaPreview(row: BaseRowItem?, spotlight: BaseItemDto?, feature: Boolean) {
	val item = spotlight ?: row?.baseItem
	val context = LocalContext.current
	val reduced = SilkfinPrefs.reduceMotion(context)
	val hide = item?.let { SilkfinPrefs.hideEpisode(context, it) } == true
	val episode = item?.takeIf { it.type == BaseItemKind.EPISODE }
	val title = episode?.seriesName?.replace(Regex("(?i) +S[0-9]{1,2}$"), "") ?: "Episode".takeIf { hide } ?: item?.name ?: row?.getName(context) ?: row?.getCardName(context).orEmpty()
	val summary = episode?.let {
		val label = listOfNotNull(it.parentIndexNumber?.let { n -> "S$n" }, it.indexNumber?.let { n -> "E$n" }).joinToString(" ")
		val name = if (hide) "Unwatched episode" else it.name?.takeUnless { text -> Regex("(?i)(1080p|2160p|720p|x26[45]|bluray|s[0-9]+e[0-9]+)").containsMatchIn(text) }
		listOfNotNull(label.takeIf(String::isNotEmpty), name).joinToString("  ·  ")
	} ?: item?.overview?.trim()?.takeIf(String::isNotBlank)
		?: if (spotlight == null) row?.getSummary(context)?.trim() else null
	AnimatedContent(
		targetState = Triple(item, title, summary),
		contentKey = { it.first?.id ?: it.second },
		transitionSpec = {
			(if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
			else if (feature) {
				(fadeIn(tween(160, 50)) + slideInVertically(tween(180, 30)) { it / 40 }) togetherWith
					(fadeOut(tween(90)) + slideOutVertically(tween(100)) { -it / 48 })
			} else fadeIn(tween(135, 45)) togetherWith fadeOut(tween(85))).using(null)
		},
		label = "Title preview",
	) { (media, name, synopsis) ->
		Column(Modifier.width(399.dp)) {
			CinemaTitle(name, media, Modifier.size(if (feature) 391.dp else 348.dp, if (feature) 113.dp else 75.dp))
			if (media != null) {
				Spacer(Modifier.height(if (feature) 16.dp else 14.dp))
				CinemaMetadata(media)
			}
			if (!synopsis.isNullOrBlank()) {
				Spacer(Modifier.height(12.dp))
				Text(
					if (media?.type == BaseItemKind.MOVIE) movieIntro(media.originalTitle ?: name, media.productionYear, synopsis) else synopsis,
					color = Color(0xFFEBEAF0), fontSize = 14.5.sp, lineHeight = 20.5.sp,
					letterSpacing = (-0.24).sp, maxLines = 2,
					overflow = TextOverflow.Ellipsis, modifier = Modifier.width(388.5.dp),
				)
			}
		}
	}
}
