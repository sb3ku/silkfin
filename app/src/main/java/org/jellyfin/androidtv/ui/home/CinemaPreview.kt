package org.jellyfin.androidtv.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import java.util.Locale
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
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
		if (state is AsyncImagePainter.State.Success) {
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

private fun BaseItemDto.badges(details: Boolean, compact: Boolean) = buildList {
	if (compact && type == BaseItemKind.MOVIE) return@buildList
	officialRating?.takeIf { it.isNotBlank() && it.length <= 10 }?.let { add(it) }
	if (compact) return@buildList
	val streams = mediaSources?.firstOrNull()?.mediaStreams?.takeIf { it.isNotEmpty() } ?: mediaStreams.orEmpty()
	val video = streams.firstOrNull { it.type == MediaStreamType.VIDEO }
	if ((video?.width ?: 0) >= 3800 || (video?.height ?: 0) >= 2160) add("4K")
	cinemaRange(video?.videoRangeType)?.let { add(it) }
	if (details && streams.any { it.type == MediaStreamType.AUDIO && it.profile?.contains("Dolby Atmos", ignoreCase = true) == true }) {
		add("Dolby Atmos")
	}
}

@Composable
internal fun CinemaMetadata(item: BaseItemDto, details: Boolean = false, compact: Boolean = false) {
	val runtime = cinemaRuntime(item.runTimeTicks?.ticks?.inWholeSeconds?.let { (it + 30) / 60 })
	val genres = item.genres.orEmpty().filter(String::isNotBlank).take(2).joinToString(", ").ifBlank { null }
	val score = item.communityRating?.takeIf { details && it.isFinite() && it > 0 }
	val facts = listOfNotNull(item.productionYear?.toString(), genres, runtime)
	val badges = item.badges(details, compact)
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.5.dp)) {
		if (score != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.5.dp)) {
			Icon(ImageVector.vectorResource(R.drawable.wave_star), null, Modifier.size(12.5.dp), Color(0xFFF4D18C))
			Text(String.format(Locale.ENGLISH, "%.1f", score), color = CinemaIvory, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
		}
		facts.forEachIndexed { index, fact ->
			if (index > 0 || score != null) Box(Modifier.size(2.5.dp).background(Color(0xB8C9C8CE), CircleShape))
			Text(
				fact, Modifier.widthIn(max = if (details) 115.dp else 132.dp), color = Color(0xFFEEEFF1),
				fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp,
				maxLines = 1, overflow = TextOverflow.Ellipsis,
			)
		}
		Row(horizontalArrangement = Arrangement.spacedBy(4.5.dp)) {
			badges.forEach { label ->
				val filled = label == "4K"
				val shape = RoundedCornerShape(3.dp)
				Row(
					modifier = (if (filled) Modifier.background(Color(0xFFE8E8E6), shape)
						else Modifier.border(0.75.dp, Color(0x80FFFFFF), shape))
						.padding(horizontal = 4.dp).height(15.dp),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(2.dp),
				) {
					if (label == "Dolby Vision") Icon(ImageVector.vectorResource(R.drawable.wave_vision), "Dolby", Modifier.size(10.dp), CinemaIvory)
					Text(
						if (label == "Dolby Vision") "Vision" else label,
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
	val episode = item?.takeIf { it.type == BaseItemKind.EPISODE }
	val title = episode?.seriesName?.replace(Regex("(?i) +S[0-9]{1,2}$"), "") ?: item?.name ?: row?.getName(context) ?: row?.getCardName(context).orEmpty()
	val summary = episode?.let {
		val label = listOfNotNull(it.parentIndexNumber?.let { n -> "S$n" }, it.indexNumber?.let { n -> "E$n" }).joinToString(" ")
		val name = it.name?.takeUnless { text -> Regex("(?i)(1080p|2160p|720p|x26[45]|bluray|s[0-9]+e[0-9]+)").containsMatchIn(text) }
		listOfNotNull(label.takeIf(String::isNotEmpty), name).joinToString("  ·  ")
	} ?: item?.overview?.trim()?.takeIf(String::isNotBlank)
		?: if (spotlight == null) row?.getSummary(context)?.trim() else null
	AnimatedContent(
		targetState = Triple(item, title, summary),
		contentKey = { it.first?.id ?: it.second },
		transitionSpec = { fadeIn(tween(190, 65)) togetherWith fadeOut(tween(95)) },
		label = "Title preview",
	) { (media, name, synopsis) ->
		Column(Modifier.width(399.dp)) {
			CinemaTitle(name, media, Modifier.size(if (feature) 368.dp else 333.dp, if (feature) 102.5.dp else 71.dp))
			if (media != null) {
				Spacer(Modifier.height(if (feature) 16.dp else 10.dp))
				CinemaMetadata(media)
			}
			if (!synopsis.isNullOrBlank()) {
				Spacer(Modifier.height(if (feature) 12.dp else 9.dp))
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
