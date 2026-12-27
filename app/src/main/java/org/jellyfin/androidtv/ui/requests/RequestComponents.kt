package org.jellyfin.androidtv.ui.requests

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.koin.compose.koinInject

@Composable
internal fun RequestButton(
	label: String,
	modifier: Modifier = Modifier,
	active: Boolean = false,
	icon: Int? = null,
	enabled: Boolean = true,
	holdProgress: (() -> Float)? = null,
	onClick: () -> Unit,
) {
	var focused by remember { mutableStateOf(false) }
	val destructive = holdProgress != null
	val border = when {
		destructive -> Color(0x75F39AA0)
		active -> Color(0x28FFFFFF)
		else -> Color(0x20FFFFFF)
	}
	val palette = if (destructive) ButtonDefaults.colors(
		containerColor = Color(0xFF66363B), contentColor = Color(0xFFFFE6E5),
		focusedContainerColor = Color.Transparent, focusedContentColor = Color(0xFF361216),
	) else ButtonDefaults.colors(containerColor = if (active) Color(0xFF35363B) else Color(0x18FFFFFF))
	val fill = if (focused && holdProgress != null) Modifier.clip(CircleShape).drawBehind {
		drawRect(Color(0xFFE6A5AB))
		drawRect(Color(0xFFFFECE4), size = Size(size.width * holdProgress(), size.height))
	} else Modifier
	Button(
		onClick = onClick, enabled = enabled,
		modifier = modifier.onFocusChanged { focused = it.isFocused }.border(0.7.dp, border, CircleShape).then(fill),
		// Dialog focus can arrive before ButtonBase starts collecting interactions.
		colors = if (focused) palette.copy(
			containerColor = palette.focusedContainerColor, contentColor = palette.focusedContentColor,
		) else palette,
		contentPadding = PaddingValues(horizontal = if (destructive) 13.dp else 16.dp, vertical = 7.dp),
	) {
		if (icon != null) {
			Icon(painterResource(icon), null, Modifier.size(15.dp))
			Spacer(Modifier.width(6.dp))
		}
		Text(label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = (-0.25).sp, maxLines = 1)
	}
}

internal data class RequestBadgeStyle(val fill: Color, @DrawableRes val icon: Int)

// Opaque fills keep ivory labels legible over both light and dark poster artwork.
internal val requestBadges = mapOf(
	"Available" to RequestBadgeStyle(Color(0xFF2A5B46), R.drawable.cinema_check),
	"Processing" to RequestBadgeStyle(Color(0xFF484F88), R.drawable.btr_status_processing),
	"Pending" to RequestBadgeStyle(Color(0xFF714C1F), R.drawable.btr_status_pending),
	"Partial" to RequestBadgeStyle(Color(0xFF235957), R.drawable.btr_status_partial),
	"Declined" to RequestBadgeStyle(Color(0xFF724456), R.drawable.btr_status_declined),
	"Failed" to RequestBadgeStyle(Color(0xFF813B41), R.drawable.btr_status_failed),
	"Blocked" to RequestBadgeStyle(Color(0xFF723B36), R.drawable.btr_status_blocked),
	"Deleted" to RequestBadgeStyle(Color(0xFF644958), R.drawable.btr_status_deleted),
)

@Composable
internal fun RequestPoster(item: RequestTitle, modifier: Modifier, showBadge: Boolean = true) {
	Box(
		modifier.aspectRatio(2f / 3).clip(RoundedCornerShape(8.dp))
			.background(Brush.linearGradient(listOf(Color(0xFF363641), Color(0xFF17171A)))),
		contentAlignment = Alignment.Center,
	) {
		Text(
			item.title, Modifier.padding(12.dp), color = CinemaText, fontWeight = FontWeight.SemiBold,
			fontSize = 15.sp, maxLines = 5, overflow = TextOverflow.Ellipsis,
		)
		if (item.poster != null) AsyncImage(
			model = item.poster, imageLoader = koinInject<ImageLoader>(), contentDescription = null,
			modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
		)
		if (showBadge) RequestStatusBadge(
			LocalRequestProgress.current.resolve(item), Modifier.align(Alignment.BottomStart).padding(8.dp),
		)
	}
}

@Composable
internal fun motionDuration(ms: Int) =
	if (org.jellyfin.androidtv.ui.settings.SilkfinPrefs.reduceMotion(androidx.compose.ui.platform.LocalContext.current)) 0 else ms

@Composable
internal fun RequestStatusBadge(badgeItem: DownloadBadge, modifier: Modifier = Modifier) {
	requestBadges[badgeItem.status]?.let { badge ->
		val percent = badgeItem.downloadPercent?.takeIf {
			badgeItem.status == "Processing" || badgeItem.status == "Partial"
		}?.coerceIn(0, 100)
		val pill = if (percent != null) {
			val progress by animateFloatAsState(percent / 100f, tween(motionDuration(320)), label = "Download progress")
			val track = if (badgeItem.status == "Partial") Color(0xFF0C2020) else Color(0xFF15172B)
			modifier.width(94.dp).heightIn(min = 23.dp).clip(CircleShape)
				.drawBehind {
					drawRect(track)
					drawRect(badge.fill, size = Size(size.width * progress, size.height))
				}
				.clearAndSetSemantics { contentDescription = "Downloading, $percent percent" }
		} else {
			modifier.background(badge.fill, CircleShape)
				.padding(start = 8.dp, end = 10.dp, top = 5.dp, bottom = 5.dp)
		}
		Row(
			pill,
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
		) {
			val icon = if (percent != null) R.drawable.btr_status_processing else badge.icon
			Icon(painterResource(icon), null, Modifier.size(13.dp), CinemaIvory)
			Text(
				if (percent != null) "$percent%" else badgeItem.status,
				color = CinemaIvory, fontWeight = FontWeight.SemiBold,
				fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1,
			)
		}
	}
}

internal fun discoveryScale(lift: Float) = 1f - .018f * (1f - lift.coerceIn(0f, 1f))

@Composable
internal fun Modifier.discoveryFocus(focused: Boolean, shape: RoundedCornerShape): Modifier {
	val lift = animateFloatAsState(if (focused) 1f else 0f, tween(motionDuration(if (focused) 175 else 130)), label = "Discover focus")
	return graphicsLayer {
		this.shape = shape
		// Grow into the slot. The viewport clips even a few pixels of overshoot.
		scaleX = discoveryScale(lift.value)
		scaleY = scaleX
		shadowElevation = 7.dp.toPx() * lift.value
		ambientShadowColor = CinemaIvory.copy(alpha = .46f)
		spotShadowColor = CinemaIvory.copy(alpha = .34f)
	}
}

@Composable
internal fun ReleasePill(item: RequestTitle, modifier: Modifier) {
	val label = releaseLabel(item.releaseDate) ?: return
	Text(label, modifier.background(Color(0xF2222120), CircleShape).padding(horizontal = 7.dp, vertical = 3.dp),
		color = Color(0xFFFFE6B9), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

// Align tall rows at the top so the preceding row's labels scroll away with its artwork.
internal object PosterGridScroll : BringIntoViewSpec {
	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
		if (size * 2 > containerSize + 1f) offset
		else offset - offset.coerceIn(0f, (containerSize - size).coerceAtLeast(0f))
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun PosterGrid(keepHeadings: Boolean = false, content: LazyListScope.(Modifier) -> Unit) {
	BoxWithConstraints(Modifier.fillMaxWidth()) {
		val cell = Modifier.heightIn(max = maxHeight)
		val scroll = if (keepHeadings) LocalBringIntoViewSpec.current else PosterGridScroll
		CompositionLocalProvider(LocalBringIntoViewSpec provides scroll) {
			LazyColumn(
				// Leave room for the final tall row to reach the same anchor as its predecessors.
				contentPadding = PaddingValues(bottom = if (keepHeadings) 26.dp else maxHeight / 2),
			) { content(cell) }
		}
	}
}

// Focus search beyond the viewport must see the whole row together. A lazy grid
// can expose just one extra cell and send Down to the first or Up to the last column.
internal fun <T> LazyListScope.posterRows(
	entries: List<T>, id: (T) -> Any, columns: Int = 5, gap: Dp = 11.dp, tile: @Composable (Int, T) -> Unit,
) {
	items((entries.size + columns - 1) / columns, key = { id(entries[it * columns]) }) { row ->
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
			repeat(columns) { column ->
				val index = row * columns + column
				Box(Modifier.weight(1f)) {
					if (index < entries.size) {
						val item = entries[index]
						key(id(item)) { tile(index, item) }
					}
				}
			}
		}
	}
}

// Include both captions in the focus bounds. Measure them first and fit the artwork
// to the remaining height when provider filters or a larger font reduce the viewport.
@Composable
internal fun PosterCell(
	title: String, caption: String, modifier: Modifier, onClick: () -> Unit, onHold: (() -> Unit)? = null, artwork: @Composable BoxScope.() -> Unit,
) {
	var focused by remember { mutableStateOf(false) }
	val shape = RoundedCornerShape(11.dp)
	ButtonBase(
		onClick = onClick, onLongClick = onHold, modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
		shape = RectangleShape,
		colors = ButtonDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
	) {
		Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp)) {
			Box(
				Modifier.align(Alignment.CenterHorizontally).weight(1f, fill = false)
					.discoveryFocus(focused, shape).border(2.dp, if (focused) CinemaIvory else Color.Transparent, shape)
					.padding(4.dp).aspectRatio(2f / 3).clip(RoundedCornerShape(8.dp)),
				content = artwork,
			)
			Text(title, Modifier.padding(start = 5.dp, top = 8.dp), color = CinemaText, fontSize = 13.sp,
				fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text(caption, Modifier.padding(start = 5.dp, top = 6.dp), color = CinemaMuted, fontSize = 11.5.sp,
				maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

@Composable
internal fun RequestTile(item: RequestTitle, modifier: Modifier, caption: String = item.metadata, onClick: () -> Unit) {
	PosterCell(item.title, caption, modifier, onClick, titleHold(item, onClick)) {
		RequestPoster(item, Modifier.fillMaxSize())
		ReleasePill(item, Modifier.align(Alignment.TopStart).padding(6.dp))
	}
}

// Discover uses a compact symbol over the poster. Keep the spoken status and
// show its full title and year beside the shelf heading when it receives focus.
@Composable
internal fun DiscoveryTile(item: RequestTitle, modifier: Modifier, onClick: () -> Unit) {
	val state = LocalRequestProgress.current.resolve(item)
	val status = state.downloadPercent?.let { "Downloading, $it percent" } ?: state.status.ifEmpty { "View details" }
	val shape = RoundedCornerShape(8.dp)
	var focused by remember { mutableStateOf(false) }
	ButtonBase(
		onClick = onClick, onLongClick = titleHold(item, onClick),
		modifier = modifier.discoveryFocus(focused, shape).onFocusChanged { focused = it.isFocused }
			.border(if (focused) 2.dp else .7.dp, if (focused) CinemaIvory else Color(0x18FFFFFF), shape)
			.semantics { contentDescription = listOfNotNull(item.title, item.metadata, releaseLabel(item.releaseDate), status).joinToString() },
		shape = shape,
		colors = ButtonDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
	) {
		RequestPoster(item, Modifier.fillMaxWidth(), showBadge = false)
		if (focused || state.status.isNotBlank() || state.downloadPercent != null) {
			DiscoveryBadge(state, Modifier.align(Alignment.TopEnd).padding(6.dp))
		}
		ReleasePill(item, Modifier.align(Alignment.BottomStart).padding(6.dp))
	}
}

@Composable
private fun DiscoveryBadge(state: DownloadBadge, modifier: Modifier) {
	val available = state.status == "Available"
	val percent = state.downloadPercent?.coerceIn(0, 100)
	val style = requestBadges[state.status]
	val outline = modifier.height(16.dp).border(.6.dp, Color(0x40FFFFFF), CircleShape).clip(CircleShape)
	if (percent != null) {
		val progress by animateFloatAsState(percent / 100f, tween(motionDuration(320)), label = "Discover download progress")
		Row(
			outline.widthIn(min = 43.dp).drawBehind {
				drawRect(Color(0xF21E2025))
				drawRect(Color(0xFF45536A), size = Size(size.width * progress, size.height))
				val height = 1.5.dp.toPx()
				drawRect(CinemaIvory, topLeft = Offset(0f, size.height - height),
					size = Size(size.width * progress, height))
			}.padding(horizontal = 5.dp),
			horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Icon(painterResource(R.drawable.wave_download), null, Modifier.size(10.dp), CinemaIvory)
			Text("$percent%", fontWeight = FontWeight.SemiBold, fontSize = 10.sp, color = CinemaIvory)
		}
	} else {
		val fill = if (available) Color(0xF218342C) else style?.fill ?: Color(0xF2212224)
		val icon = if (available) R.drawable.wave_check else style?.icon ?: R.drawable.wave_plus
		Box(outline.width(16.dp).background(fill), contentAlignment = Alignment.Center) {
			Icon(painterResource(icon), null, Modifier.size(11.dp), if (available) Color(0xFFA6E5C4) else CinemaIvory)
		}
	}
}

// Only catalog tiles use this shortcut. Existing requests keep their PIN-gated controls.
@Composable
internal fun titleHold(item: RequestTitle, details: () -> Unit): (() -> Unit)? {
	if (item.id != null) return null
	var showing by remember(item.key) { mutableStateOf(false) }
	if (showing) org.jellyfin.androidtv.ui.home.TitleActions({ showing = false }, details, catalog = item)
	return { showing = true }
}
