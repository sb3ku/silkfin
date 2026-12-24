package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.home.CinemaTitle
import org.jellyfin.androidtv.ui.home.cinemaRuntime
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.getTimeFormatter
import org.jellyfin.androidtv.util.sdk.buildChapterItems
import org.jellyfin.androidtv.util.sdk.getDisplayName
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject
import java.time.LocalDateTime
import kotlin.math.roundToLong

internal enum class TransportButton(val title: String, val icon: Int, val glyph: Float) {
	BACK("Go back", R.drawable.wave_back, 15.5f),
	CHAPTERS("Chapters", R.drawable.wave_chapters, 17.5f),
	REWIND("Back 10 seconds", R.drawable.wave_prev10, 24.5f),
	PLAY("Play", R.drawable.wave_play, 23f),
	FORWARD("Forward 10 seconds", R.drawable.wave_next10, 24.5f),
	CC("Subtitles", R.drawable.wave_cc, 18.5f),
	AUDIO("Audio", R.drawable.wave_audio, 17.5f),
	QUALITY("Playback quality", R.drawable.wave_quality, 18f),
	MORE("More", R.drawable.wave_dots, 16.5f),
	TIMELINE("Timeline", 0, 0f),
}

internal class TransportMedia(
	context: Context,
	val item: BaseItemDto,
	sourceId: String?,
	val showEnd: Boolean,
	hasSubs: Boolean,
	hasAudio: Boolean,
) {
	val name = if (item.type == BaseItemKind.EPISODE) {
		listOfNotNull(item.seriesName, item.getDisplayName(context)).joinToString("   ·   ")
	} else item.name.orEmpty()
	var details by mutableStateOf(item.takeUnless { it.overview.isNullOrBlank() })
	val preview = PreviewSource(item, sourceId)
	val chapters = item.buildChapterItems()
	val starts = chapters.map { it.startPositionTicks / 10_000 }
	fun hasStrip(position: Long) = preview.layout != null ||
		chapters.getOrNull(chapterAt(starts, position))?.image != null
	val buttons = buildList {
		if (chapters.isNotEmpty()) add(TransportButton.CHAPTERS)
		add(TransportButton.REWIND)
		add(TransportButton.PLAY)
		add(TransportButton.FORWARD)
		if (hasSubs) add(TransportButton.CC)
		if (hasAudio) add(TransportButton.AUDIO)
		add(TransportButton.QUALITY)
		add(TransportButton.MORE)
	}
}

internal fun playerTime(millis: Long): String = TimeUtils.formatMillis(millis).padStart(5, '0')

internal data class TransportPosition(val time: Long, val duration: Long, val paused: Boolean, val speed: Float) {
	val remaining get() = (duration - time).coerceAtLeast(0)
	val realRemaining get() = (remaining / speed.toDouble().coerceAtLeast(.1)).roundToLong()
}

@Composable
internal fun CinemaPlayer(
	media: TransportMedia,
	position: TransportPosition,
	focus: TransportButton,
	showStrip: Boolean,
	seeking: Boolean,
	choose: (TransportButton) -> Unit,
) {
	val current = chapterAt(media.starts, position.time)
	val isTimeline = focus == TransportButton.TIMELINE
	val back = TransportButton.BACK
	val play = TransportButton.PLAY
	val chapters = TransportButton.CHAPTERS
	val bottom = Color(0xff040508)
	val backdrop = if (showStrip) Brush.verticalGradient(
		.0f to Color(0x9a000000), .18f to Color.Transparent, .37f to Color.Transparent, .50f to Color(0x22020204),
		.69f to Color(0xcc040507), .86f to bottom, 1f to bottom,
	) else Brush.verticalGradient(
		.0f to Color(0xad000000), .18f to Color.Transparent, .56f to Color.Transparent,
		.76f to Color(0xb6040507), 1f to Color(0xfa040508),
	)
	Box(Modifier.fillMaxSize().background(backdrop)) {
		val paused = position.paused && !seeking
		if (paused) PauseDetails(media, position)
		Row(Modifier.fillMaxWidth().padding(start = 38.5.dp, end = 40.dp, top = 22.dp),
			verticalAlignment = Alignment.CenterVertically) {
			PlayerButton(back, focus, position.paused, choose)
			val header = if (paused) "Paused" else media.name
			Text(header, Modifier.weight(1f).padding(start = 13.dp, end = 24.dp),
				color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 16.5.sp,
				letterSpacing = (-.4).sp, overflow = TextOverflow.Ellipsis, maxLines = 1)
			if (media.showEnd && position.duration > 0) {
				val context = LocalContext.current
				val formatter = remember(context) { context.getTimeFormatter() }
				var now by remember { mutableStateOf(LocalDateTime.now()) }
				LaunchedEffect(Unit) {
					while (true) {
						delay(1000)
						now = LocalDateTime.now()
					}
				}
				val ends = formatter.format(now.plusSeconds(position.realRemaining / 1000))
				Text("Ends at  ", color = Color(0xffc5c6cb), fontSize = 13.sp)
				Text(ends, color = CinemaIvory, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
			}
		}

		if (showStrip) SeekStrip(media.preview, media.chapters, current, position.time, position.duration,
			Modifier.align(Alignment.BottomCenter).padding(bottom = 139.dp).height(88.dp).fillMaxWidth())
		if (position.duration > 0) {
			Timeline(position, media.starts, isTimeline, Modifier.align(Alignment.BottomCenter)
				.padding(start = 40.dp, end = 40.dp, bottom = 102.dp).fillMaxWidth().height(20.dp))
		}

		Box(Modifier.align(Alignment.BottomCenter).padding(start = 40.dp, end = 40.dp, bottom = 32.5.dp)
			.fillMaxWidth().height(51.5.dp)) {
			if (media.chapters.isNotEmpty()) {
				Row(Modifier.align(Alignment.CenterStart).width(283.dp),
					verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
					PlayerButton(chapters, focus, position.paused, choose)
					Column {
						val chapter = media.chapters.getOrNull(current)
						val count = if (chapter == null) "Chapters" else "Chapter ${current + 1} of ${media.chapters.size}"
						Text(count, fontSize = 11.5.sp, color = Color(0xffbfc1c8))
						val title = chapter?.name?.takeIf { it.isNotBlank() } ?: "Browse chapters"
						Text(title, Modifier.padding(top = 1.5.dp), color = CinemaIvory, fontWeight = FontWeight.SemiBold,
							fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
					}
				}
			}
			Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(17.dp)) {
				for (button in listOf(TransportButton.REWIND, play, TransportButton.FORWARD)) {
					PlayerButton(button, focus, position.paused, choose)
				}
			}
			Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
				for (button in media.buttons.dropWhile { it != TransportButton.FORWARD }.drop(1)) {
					PlayerButton(button, focus, position.paused, choose)
				}
			}
		}
		if (!isTimeline && focus != back) {
			val label = if (focus == play && !position.paused) "Pause" else focus.title
			Text(label, Modifier.align(Alignment.BottomCenter).padding(bottom = 141.dp)
				.background(Color(0xc5202125), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 5.dp),
				color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
		}
	}
}

internal fun remainingLabel(milliseconds: Long): String? = when {
	milliseconds <= 0L -> null
	milliseconds < 60_000L -> "Under a minute left"
	else -> cinemaRuntime((milliseconds - 1) / 60_000L + 1)?.let { "$it left" }
}

@Composable
private fun PauseDetails(media: TransportMedia, position: TransportPosition) {
	val item = media.item
	val api = koinInject<ApiClient>()
	// Queue entries can omit the synopsis. Fetch it only on pause and keep it for
	// this transport binding, so repeated pauses don't trigger extra library calls.
	LaunchedEffect(media) {
		if (media.details == null) {
			media.details = runCatching { api.userLibraryApi.getItem(itemId = item.id).content }.getOrNull() ?: item
		}
	}
	val details = media.details ?: item
	val episode = details.type == BaseItemKind.EPISODE
	val title = if (episode) details.seriesName ?: media.name else media.name
	val subtitle = if (episode) details.getDisplayName(LocalContext.current) else details.productionYear?.toString()
	val caption = listOfNotNull(subtitle, remainingLabel(position.realRemaining)).joinToString("   ·   ")
	Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
		0f to Color(0xe008090b), .34f to Color(0xb508090b), .69f to Color.Transparent,
	)))
	Column(Modifier.padding(start = 40.dp, top = 77.dp).width(370.dp),
		verticalArrangement = Arrangement.spacedBy(8.dp)) {
		CinemaTitle(title, details, Modifier.width(285.dp).height(66.dp))
		if (caption.isNotBlank()) Text(caption, color = CinemaIvory,
			fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
		val summary = details.overview?.trim()
		if (!summary.isNullOrBlank()) Text(summary, color = Color(0xffdeddd8),
			fontSize = 13.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
private fun PlayerButton(button: TransportButton, focus: TransportButton, paused: Boolean, choose: (TransportButton) -> Unit) {
	val play = button == TransportButton.PLAY
	val active = button == focus
	val glyph = if (play && !paused) R.drawable.wave_pause else button.icon
	val title = if (play && !paused) "Pause" else button.title
	val size = when {
		play -> 46.dp
		button == TransportButton.BACK -> 30.dp
		else -> 35.dp
	}
	val fill = when {
		active -> CinemaIvory
		play -> Color(0x1cffffff)
		button == TransportButton.REWIND || button == TransportButton.FORWARD -> Color.Transparent
		button == TransportButton.BACK -> Color(0x1affffff)
		else -> Color(0x12ffffff)
	}
	val scale by animateFloatAsState(if (active) 1.08f else 1f, tween(145), label = "Control focus")
	Box(Modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).background(fill)
		.semantics { selected = active }.clickable(role = Role.Button) { choose(button) }, contentAlignment = Alignment.Center) {
		Icon(painterResource(glyph), title, Modifier.size(button.glyph.dp), tint = if (active) Color(0xff111215) else CinemaIvory)
	}
}

@Composable
private fun Timeline(position: TransportPosition, starts: List<Long>, focused: Boolean, modifier: Modifier) {
	Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
		Text(playerTime(position.time), fontWeight = FontWeight.SemiBold, color = CinemaIvory, fontSize = 13.sp)
		Canvas(Modifier.weight(1f).fillMaxHeight()) {
			val y = size.height / 2
			val radius = if (focused) 6.dp.toPx() else 3.5.dp.toPx()
			val height = if (focused) 4.5.dp.toPx() else 3.dp.toPx()
			val end = size.width
			val ratio = end / position.duration.toFloat()
			val pointer = (position.time * ratio).coerceIn(0f, end)
			drawLine(Color(0x43ffffff), Offset(0f, y), Offset(end, y), height, StrokeCap.Round)
			drawLine(CinemaIvory, Offset(0f, y), Offset(pointer, y), height, StrokeCap.Round)
			for (start in starts) {
				val x = start * ratio
				if (x in height..(end - height)) drawLine(Color(0xc4040508),
					Offset(x, y - height / 2), Offset(x, y + height / 2), 1.5.dp.toPx())
			}
			drawCircle(CinemaIvory, radius, Offset(pointer, y))
		}
		Text("−" + playerTime(position.remaining), fontWeight = FontWeight.SemiBold,
			color = Color(0xffd1d1d6), fontSize = 13.sp)
	}
}
