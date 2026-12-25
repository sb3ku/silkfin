package org.jellyfin.androidtv.ui.presentation

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalContext
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.ui.settings.spacing
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.item.ItemCard
import org.jellyfin.androidtv.ui.home.LocalHomeTint
import org.jellyfin.androidtv.ui.home.cinemaLogo
import org.jellyfin.androidtv.ui.home.TitleWordmark
import org.jellyfin.androidtv.util.apiclient.*
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject
import kotlin.math.roundToLong

internal fun BaseItemDto.isCinemaVideo() = when (type) {
	BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.SEASON, BaseItemKind.SERIES, BaseItemKind.VIDEO -> true
	else -> false
}

internal fun BaseItemDto.cinemaCardImage(landscape: Boolean, hideEpisode: Boolean = false): JellyfinImage? {
	if (hideEpisode && type == BaseItemKind.EPISODE) return if (landscape)
		parentBackdropImages.firstOrNull() ?: seriesThumbImage ?: parentImages[ImageType.THUMB]
	else seriesPrimaryImage ?: parentImages[ImageType.PRIMARY]
	val episode = type == BaseItemKind.EPISODE
	val primary = itemImages[ImageType.PRIMARY]
	if (!landscape) {
		val poster = if (episode) seriesPrimaryImage ?: parentImages[ImageType.PRIMARY] ?: primary
		else primary ?: seriesPrimaryImage ?: parentImages[ImageType.PRIMARY]
		return poster ?: itemBackdropImages.firstOrNull() ?: parentBackdropImages.firstOrNull()
			?: itemImages[ImageType.THUMB] ?: seriesThumbImage
	}

	// Prefer a still without embedded lettering so we can place the series or movie logo exactly once.
	return itemBackdropImages.firstOrNull()
		?: parentBackdropImages.firstOrNull()
		?: primary?.takeIf { episode }
		?: itemImages[ImageType.THUMB] ?: seriesThumbImage ?: parentImages[ImageType.THUMB] ?: primary
}

internal fun cinemaShelfCaption(episode: String?, total: Long?, progress: Float): String {
	val left = total?.takeIf { it > 0 && progress.isFinite() && progress > 0f && progress < 1f }?.let {
		val seconds = (it.ticks.inWholeSeconds * (1.0 - progress)).roundToLong()
		val minutes = ((seconds + 59) / 60).coerceAtLeast(1)
		when {
			minutes < 60 -> "${minutes} min left"
			minutes % 60 == 0L -> "${minutes / 60}h left"
			else -> "${minutes / 60}h ${minutes % 60}m left"
		}
	}
	return listOfNotNull(episode, left).joinToString("  ·  ")
}

private fun BaseItemDto.progressFraction(): Float {
	val ticks = runTimeTicks
	val position = userData?.playbackPositionTicks
	if (ticks != null && ticks > 0 && position != null && position > 0) return (position.toFloat() / ticks).coerceIn(0f, 1f)
	return userData?.playedPercentage?.toFloat()?.takeIf(Float::isFinite)?.div(100f)?.coerceIn(0f, 1f) ?: 0f
}

internal fun movieCaption(name: String): String {
	if (name.length <= 31) return name
	return name.substringAfter(": ").substringAfter(" and the ").trim().takeIf { it.length >= 5 } ?: name
}

private val shade = Brush.verticalGradient(
	0.35f to Color.Transparent, 1f to Color(0xDA050508),
)

@Composable
internal fun CinemaShelfCard(item: BaseItemDto, focused: Boolean, landscape: Boolean, versions: Int = 1, hasOptions: Boolean = false) {
	val context = LocalContext.current
	val hide = SilkfinPrefs.hideEpisode(context, item)
	val reduced = SilkfinPrefs.reduceMotion(context)
	val still = remember(item, landscape, hide) { item.cinemaCardImage(landscape, hide) }
	val api = koinInject<ApiClient>()
	val loader = koinInject<ImageLoader>()
	val episode = item.type == BaseItemKind.EPISODE
	val title = if (episode) item.seriesName?.takeIf(String::isNotBlank) ?: if (hide) "Episode" else item.name else item.name
	val progress = item.progressFraction()
	val episodeNumber = if (episode && item.indexNumber != null) {
		listOfNotNull(item.parentIndexNumber?.let { "S$it" }, "E${item.indexNumber}").joinToString(" ")
	} else null
	val remaining = cinemaShelfCaption(null, item.runTimeTicks, progress)
	val showLogo = still?.type == ImageType.BACKDROP || (landscape && episode && still?.type == ImageType.PRIMARY)
	val posterFallback = landscape && !episode && still?.type == ImageType.PRIMARY
	val factor = when (context.spacing()) { 1 -> .88f; 2 -> 1.07f; else -> 1f }
	val width = (if (landscape) 199.5.dp else 126.dp) * factor
	val shape = RoundedCornerShape(if (landscape) 9.dp else 8.dp)
	val image = rememberAsyncImagePainter(still?.getUrl(api, maxWidth = if (landscape) 780 else 510), loader)
	val imageState by image.state.collectAsState()

	val ambient = LocalHomeTint.current
	val lift = animateFloatAsState(if (focused) 1f else 0f, tween(if (reduced) 0 else if (focused) 230 else 170, easing = FastOutSlowInEasing), label = "Card lift")
	// The Leanback holder clips its ComposeView. Animate the crop inside the border.
	Column(Modifier.width(width).semantics(mergeDescendants = true) { contentDescription = if (hasOptions) "${title.orEmpty()}. Hold OK for options" else title.orEmpty() }) {
		ItemCard(
			image = {
				if (still == null || imageState is AsyncImagePainter.State.Error) {
					Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF393A40), Color(0xFF15161A)))))
				} else if (!reduced && imageState is AsyncImagePainter.State.Loading) {
					val pulse = rememberInfiniteTransition(label = "Artwork loading")
					val light by pulse.animateFloat(.05f, .14f, infiniteRepeatable(tween(740), RepeatMode.Reverse), label = "Pulse")
					Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.White.copy(alpha = light)) })
				}
				Image(image, null, Modifier.fillMaxSize().graphicsLayer {
					// Leanback scales the entire tile. Keep this push-in inside the crop.
					scaleX = if (reduced || posterFallback) 1f else 1f + .026f * lift.value
					scaleY = scaleX
				}, contentScale = if (posterFallback) ContentScale.Fit else ContentScale.Crop)
			},
			shape = shape,
			modifier = Modifier
				.fillMaxWidth()
				.height((if (landscape) 112.5.dp else 189.dp) * factor)
				.drawBehind {
					if (lift.value > 0f) {
						val tint = ambient.value
						val light = Color(.22f + tint.red * 3f, .22f + tint.green * 3f, .22f + tint.blue * 3f)
						for (i in 1..7) {
							val radius = i.dp.toPx()
							drawRoundRect(light.copy(alpha = .26f * lift.value / i),
								Offset(-radius, -radius), Size(size.width + 2 * radius, size.height + 2 * radius),
								CornerRadius(8.dp.toPx() + radius), style = Stroke(1.3.dp.toPx()))
						}
					}
				}
				.border(if (focused) 1.4.dp else 0.6.dp, if (focused) CinemaIvory else Color(0x17FFFFFF), shape),
			overlay = {
				if (landscape) Box(Modifier.fillMaxSize().background(shade))
				if (showLogo || still == null || imageState is AsyncImagePainter.State.Error) {
					val logo = remember(item, hide) { if (hide) item.parentImages[ImageType.LOGO] else item.cinemaLogo() }
					val painter = rememberAsyncImagePainter(logo?.getUrl(api, maxWidth = 490, maxHeight = 160), loader)
					val logoState by painter.state.collectAsState()
					val align = Modifier.align(Alignment.BottomStart)
						.padding(start = 11.dp, end = 11.dp, bottom = if (landscape && progress > 0f) 17.5.dp else 11.dp)
					if (logoState is AsyncImagePainter.State.Success) {
						Image(painter, null, align.size(119.dp, if (episode) 29.dp else 39.dp), alignment = Alignment.BottomStart, contentScale = ContentScale.Fit)
					} else {
						TitleWordmark(title.orEmpty(), item, align.size(135.dp, 38.dp), compact = true)
					}
				}
				if (!landscape) {
					val badge = if (versions > 1) "$versions versions" else when (item.type) {
						BaseItemKind.SEASON -> item.indexNumber?.let { "Season $it" }
						BaseItemKind.SERIES -> item.productionYear?.toString()
						else -> null
					}
					if (badge != null) Text(badge, Modifier.align(Alignment.TopStart).padding(7.dp)
						.background(Color(0xE0141519), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
						fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = CinemaText)
				}
				if (landscape && progress > 0f) {
					Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 10.dp, vertical = 8.5.dp)
						.fillMaxWidth().height(2.dp).progressSemantics(progress).background(Color(0x49FFFFFF), CircleShape)) {
						Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(CinemaText, CircleShape))
					}
				}
			},
		)
		if (landscape) {
			val label = episodeNumber ?: when (item.type) {
				BaseItemKind.MOVIE -> "Movie"
				BaseItemKind.SERIES -> "TV show"
				else -> if (episode) "Episode" else "Video"
			}
			Row(Modifier.padding(start = 1.5.dp, top = 10.dp).heightIn(min = 16.dp),
				verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
				Text(label, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE9E9EB),
					letterSpacing = (-0.2).sp, maxLines = 1)
				if (remaining.isNotBlank()) {
					Box(Modifier.size(2.dp).background(Color(0xB8C9CBD1), CircleShape))
					Text(remaining, color = Color(0xFFBDBEC5), fontSize = 12.sp, lineHeight = 16.sp,
						letterSpacing = (-0.2).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
			val subtitle = when {
				hide -> "Unwatched episode"
				item.type == BaseItemKind.MOVIE -> movieCaption(title.orEmpty())
				else -> item.name?.takeIf { it.isNotBlank() } ?: title.orEmpty()
			}
			Text(subtitle, Modifier.width(width).padding(start = 1.5.dp, top = 6.dp).heightIn(min = 16.dp),
				fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = (-0.22).sp, color = if (focused) CinemaText else Color(0xFFA6A8B1),
				maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}
