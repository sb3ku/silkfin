package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.home.CinemaTitle
import org.jellyfin.androidtv.ui.home.cinemaRuntime
import org.jellyfin.androidtv.ui.itemdetail.detailNumber
import org.jellyfin.androidtv.ui.playback.playbackChapters
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.getTimeFormatter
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
	RESTART("Restart", R.drawable.wave_restart, 21f),
	REWIND("Back 10 seconds", R.drawable.wave_prev10, 26f),
	PLAY("Play", R.drawable.wave_play, 26f),
	FORWARD("Forward 10 seconds", R.drawable.wave_next10, 26f),
	NEXT("Next episode", R.drawable.btr_skip, 21f),
	CC("Subtitles", R.drawable.wave_cc, 20f),
	AUDIO("Audio", R.drawable.wave_audio, 19f),
	QUALITY("Playback quality", R.drawable.wave_quality, 19.5f),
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
	private val hideEpisode = SilkfinPrefs.hideEpisode(context, item)
	val name = if (hideEpisode) listOfNotNull(item.seriesName, item.detailNumber()).joinToString("   ·   ")
	else if (item.type == BaseItemKind.EPISODE) {
		listOfNotNull(item.seriesName, item.getDisplayName(context)).joinToString("   ·   ")
	} else item.name.orEmpty()
	var details by mutableStateOf(item.takeUnless { it.overview.isNullOrBlank() })
	val preview = PreviewSource(item, sourceId)
	val chapters = item.playbackChapters(hideEpisode)
	val starts = chapters.map { it.startPositionTicks / 10_000 }
	fun hasStrip(position: Long) = !hideEpisode && (preview.layout != null ||
		chapters.getOrNull(chapterAt(starts, position))?.image != null)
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

internal data class TransportPosition(
	val time: Long,
	val duration: Long,
	val paused: Boolean,
	val speed: Float,
	val restart: Boolean = false,
	val next: BaseItemDto? = null,
) {
	fun controls(base: List<TransportButton>): List<TransportButton> {
		if (!restart && next == null) return base
		return buildList {
			for (button in base) {
				if (button == TransportButton.REWIND && restart) add(TransportButton.RESTART)
				add(button)
				if (button == TransportButton.FORWARD && next != null) add(TransportButton.NEXT)
			}
		}
	}

	val remaining get() = (duration - time).coerceAtLeast(0)
	val realRemaining get() = (remaining / speed.toDouble().coerceAtLeast(.1)).roundToLong()
}

// Do not repeat “Chapter 02” below “Chapter 2 of 4” for generated chapter names.
private val generatedChapter = Regex("""(?:(?:chapter|capitolo|chapitre|kapitel|rozdział|capítulo)\s*)?0*\d+""", RegexOption.IGNORE_CASE)
internal fun chapterHeading(number: Int, total: Int, name: String?): Pair<String, String> {
	val title = name?.trim()?.takeUnless { it.isBlank() || generatedChapter.matches(it) }
	if (number !in 1..total) return "CHAPTERS" to "Browse chapters"
	return if (title != null) "CHAPTER $number OF $total" to title else "CHAPTERS" to "$number of $total"
}

internal fun nextEpisodeLabel(next: BaseItemDto, hidden: Boolean): String =
	listOfNotNull("Next episode", next.detailNumber(), next.name?.takeIf { !hidden && it.isNotBlank() })
		.joinToString("   ·   ")

@Composable
internal fun CinemaPlayer(
	media: TransportMedia,
	position: TransportPosition,
	focus: TransportButton,
	showStrip: Boolean,
	seeking: Boolean,
	replay: () -> Unit,
	choose: (TransportButton) -> Unit,
) {
	val context = LocalContext.current
	val reduced = remember(context) { SilkfinPrefs.reduceMotion(context) }
	val current = chapterAt(media.starts, position.time)
	val isTimeline = focus == TransportButton.TIMELINE
	val back = TransportButton.BACK
	val play = TransportButton.PLAY
	val chapters = TransportButton.CHAPTERS
	val bottom = Color(0xef090a0b)
	val backdrop = if (showStrip) Brush.verticalGradient(
		.0f to Color(0x9a000000), .18f to Color.Transparent, .54f to Color.Transparent, .57f to Color(0x14020204),
		.69f to Color(0x9c080909), .82f to Color(0xd809090a), 1f to bottom,
	) else Brush.verticalGradient(
		.0f to Color(0xad000000), .18f to Color.Transparent, .675f to Color.Transparent,
		.76f to Color(0x9a080909), .86f to Color(0xcf09090a), 1f to bottom,
	)
	Box(Modifier.fillMaxSize().background(backdrop)) {
		val paused = position.paused && !seeking
		if (paused) PauseDetails(media, showStrip, reduced)
		Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, top = 22.dp),
			verticalAlignment = Alignment.CenterVertically) {
			PlayerButton(back, focus, position.paused, reduced, choose)
			if (paused) {
				Icon(painterResource(R.drawable.wave_pause), null,
					Modifier.padding(start = 17.dp, end = 7.dp).size(12.dp), tint = CinemaIvory)
				Text("PAUSED", Modifier.weight(1f), color = CinemaIvory, fontWeight = FontWeight.SemiBold,
					fontSize = 11.sp, letterSpacing = 1.6.sp)
				remainingLabel(position.realRemaining)?.let {
					Text(it, Modifier.padding(end = if (media.showEnd) 22.dp else 0.dp),
						color = CinemaIvory, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
				}
			} else {
				Text(media.name, Modifier.weight(1f).padding(start = 13.dp, end = 24.dp),
					color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 16.5.sp,
					letterSpacing = (-.4).sp, overflow = TextOverflow.Ellipsis, maxLines = 1)
			}
			if (media.showEnd && position.duration > 0) {
				val formatter = remember(context) { context.getTimeFormatter() }
				var now by remember { mutableStateOf(LocalDateTime.now()) }
				LaunchedEffect(Unit) {
					while (true) {
						delay(1000)
						now = LocalDateTime.now()
					}
				}
				val ends = formatter.format(now.plusSeconds(position.realRemaining / 1000))
				Text("Ends at  ", color = Color(0xffdbdbd8), fontSize = 13.sp)
				Text(ends, color = CinemaIvory, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
			}
		}

		if (showStrip) SeekStrip(media.preview, media.chapters, current, position.time, position.duration,
			Modifier.align(Alignment.BottomCenter).padding(bottom = 133.dp).height(101.dp).fillMaxWidth().reveal(reduced))
		if (position.duration > 0) {
			Timeline(position, media.starts, isTimeline, seeking, reduced, Modifier.align(Alignment.BottomCenter)
				.padding(start = 40.dp, end = 40.dp, bottom = 104.dp).fillMaxWidth().height(20.dp))
		}

		Box(Modifier.align(Alignment.BottomCenter).padding(start = 40.dp, end = 40.dp, bottom = 27.dp)
			.fillMaxWidth().height(60.dp)) {
			if (media.chapters.isNotEmpty()) {
				Row(Modifier.align(Alignment.CenterStart).fillMaxWidth(.32f),
					verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
					PlayerButton(chapters, focus, position.paused, reduced, choose)
					Column {
						val (count, title) = chapterHeading(current + 1, media.chapters.size,
							media.chapters.getOrNull(current)?.name)
						Text(count, fontSize = 10.5.sp, color = CinemaMuted, letterSpacing = 1.15.sp,
							fontWeight = FontWeight.SemiBold, maxLines = 1)
						Text(title, Modifier.padding(top = 3.dp), color = CinemaIvory, fontWeight = FontWeight.SemiBold,
							fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
					}
				}
			}
			// Balance the outer slots so Play stays centered even at a series finale.
			Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(16.dp)) {
				if (position.restart) PlayerButton(TransportButton.RESTART, focus, true, reduced, choose)
				else Spacer(Modifier.size(38.dp))
				PlayerButton(TransportButton.REWIND, focus, position.paused, reduced, choose, replay)
				PlayerButton(play, focus, position.paused, reduced, choose)
				PlayerButton(TransportButton.FORWARD, focus, position.paused, reduced, choose)
				if (position.next != null) PlayerButton(TransportButton.NEXT, focus, true, reduced, choose)
				else Spacer(Modifier.size(38.dp))
			}
			Row(Modifier.align(Alignment.CenterEnd).floatingControls().padding(horizontal = 7.dp, vertical = 6.dp),
				horizontalArrangement = Arrangement.spacedBy(10.dp)) {
				for (button in media.buttons.dropWhile { it != TransportButton.FORWARD }.drop(1)) {
					PlayerButton(button, focus, position.paused, reduced, choose)
				}
			}
		}
		if ((!isTimeline && focus != back) || (seeking && !showStrip)) {
			val label = when {
				seeking -> playerTime(position.time)
				focus == play && !position.paused -> "Pause"
				focus == TransportButton.REWIND -> "Back 10 seconds   ·   Hold OK to replay with captions"
				focus == TransportButton.NEXT && position.next != null ->
					nextEpisodeLabel(position.next, SilkfinPrefs.hideEpisode(context, position.next))
				else -> focus.title
			}
			Text(label, Modifier.align(Alignment.BottomCenter).padding(start = 48.dp, end = 48.dp, bottom = 137.dp)
				.background(Color(0xe71a1b1d), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 5.dp),
				color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

private fun Modifier.floatingControls() = background(Brush.verticalGradient(
	listOf(Color(0xcd343535), Color(0xb61b1b1a)),
), CircleShape).border(.75.dp, CinemaIvory.copy(alpha = .16f), CircleShape)

// Keep the controller and subtitle insets synchronous. Animate only the incoming artwork.
@Composable
private fun Modifier.reveal(reduced: Boolean): Modifier {
	if (reduced) return this
	val progress = remember { Animatable(0f) }
	LaunchedEffect(Unit) { progress.animateTo(1f, tween(190)) }
	return graphicsLayer {
		alpha = progress.value
		translationY = (1f - progress.value) * 7.dp.toPx()
	}
}

internal fun remainingLabel(milliseconds: Long): String? = when {
	milliseconds <= 0L -> null
	milliseconds < 60_000L -> "Under a minute left"
	else -> cinemaRuntime((milliseconds - 1) / 60_000L + 1)?.let { "$it left" }
}

@Composable
private fun PauseDetails(media: TransportMedia, showStrip: Boolean, reduced: Boolean) {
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
	val hidden = SilkfinPrefs.hideEpisode(LocalContext.current, item)
	val caption = when {
		hidden -> details.detailNumber()
		episode -> details.getDisplayName(LocalContext.current)
		else -> details.productionYear?.toString()
	}
	// Media3 draws text below this view. End the scrim above its caption band,
	// including three-line cues wrapped to the side of the audio picker.
	Box(Modifier.fillMaxWidth().height(if (showStrip) 193.dp else 266.dp)
		.background(Brush.verticalGradient(
			0f to Color(0x96080909), .67f to Color(0xA9080909), 1f to Color.Transparent,
		)))
	Column(Modifier.padding(start = 40.dp, top = 72.dp).width(370.dp).reveal(reduced),
		verticalArrangement = Arrangement.spacedBy(8.dp)) {
		CinemaTitle(title, details, Modifier.width(318.dp).height(if (showStrip) 54.dp else 66.dp))
		if (!caption.isNullOrBlank()) Text(caption, color = CinemaIvory,
			fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
		val summary = details.overview?.trim()
		if (!showStrip && !hidden && !summary.isNullOrBlank()) Text(summary, color = Color(0xffe6e5e0),
			fontSize = 13.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
	}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerButton(
	button: TransportButton, focus: TransportButton, paused: Boolean, reduced: Boolean, choose: (TransportButton) -> Unit,
	replay: (() -> Unit)? = null,
) {
	val play = button == TransportButton.PLAY
	val active = button == focus
	val glyph = if (play && !paused) R.drawable.wave_pause else button.icon
	val title = if (play && !paused) "Pause" else button.title
	val size = when {
		play -> 52.dp
		button == TransportButton.BACK -> 32.dp
		else -> 38.dp
	}
	val surface = when {
		active -> Modifier.background(CinemaIvory)
		play -> Modifier.background(CinemaIvory.copy(alpha = .19f))
			.border(1.dp, CinemaIvory.copy(alpha = .34f), CircleShape)
		button == TransportButton.BACK || button == TransportButton.CHAPTERS -> Modifier.floatingControls()
		else -> Modifier
	}
	val scale by animateFloatAsState(if (active && !reduced) 1.07f else 1f, tween(if (reduced) 0 else 145), label = "Control focus")
	Box(Modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape).then(surface)
		.semantics { selected = active }.combinedClickable(
			role = Role.Button, onLongClick = replay, onLongClickLabel = replay?.let { "Replay with captions" },
			onClick = { choose(button) },
		), contentAlignment = Alignment.Center) {
		Icon(painterResource(glyph), title, Modifier.size(button.glyph.dp), tint = if (active) Color(0xff111215) else CinemaIvory)
	}
}

// Dense chapter lists still navigate at full precision. Only omit ticks too close to distinguish.
internal inline fun forEachChapterMarker(
	starts: List<Long>, duration: Long, width: Float, spacing: Float, draw: (Float) -> Unit,
) {
	if (duration <= 0) return
	val ratio = width / duration
	var last = 0f
	for (start in starts) {
		val x = start * ratio
		if (x - last < spacing || width - x < spacing) continue
		draw(x)
		last = x
	}
}

@Composable
private fun Timeline(
	position: TransportPosition, starts: List<Long>, focused: Boolean, seeking: Boolean, reduced: Boolean, modifier: Modifier,
) {
	val focus by animateFloatAsState(if (focused) 1f else 0f, tween(if (reduced) 0 else 140), label = "Timeline focus")
	val progress by animateFloatAsState(
		(position.time / position.duration.toFloat()).coerceIn(0f, 1f),
		tween(if (seeking && !reduced) 115 else 0), label = "Seek position",
	)
	Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
		Text(playerTime(position.time), fontWeight = FontWeight.SemiBold, color = CinemaIvory, fontSize = 13.5.sp,
			maxLines = 1, letterSpacing = .15.sp)
		Canvas(Modifier.weight(1f).fillMaxHeight()) {
			val y = size.height / 2
			val radius = (3.25f + 2.25f * focus).dp.toPx()
			val height = (2.25f + 1.25f * focus).dp.toPx()
			val thumb = Offset(progress * size.width, y)
			drawLine(CinemaIvory.copy(alpha = .33f), Offset(0f, y), Offset(size.width, y), height, StrokeCap.Round)
			drawLine(CinemaIvory, Offset(0f, y), thumb, height, StrokeCap.Round)
			val tick = (2.6f + 1.2f * focus).dp.toPx()
			forEachChapterMarker(starts, position.duration, size.width, 7.dp.toPx()) { x ->
				val top = Offset(x, y - tick)
				val bottom = Offset(x, y + tick)
				drawLine(Color(0xc9080909), top, bottom, 3.5.dp.toPx(), StrokeCap.Round)
				drawLine(CinemaIvory.copy(alpha = if (x < thumb.x) 1f else .72f), top, bottom, 1.4.dp.toPx(), StrokeCap.Round)
			}
			drawCircle(CinemaIvory.copy(alpha = .21f * focus), radius + 4.dp.toPx(), thumb)
			drawCircle(Color(0xb5080909), radius + 1.dp.toPx(), thumb)
			drawCircle(CinemaIvory, radius, thumb)
		}
		Text("−" + playerTime(position.remaining), fontWeight = FontWeight.SemiBold,
			color = Color(0xffdededc), fontSize = 13.5.sp, maxLines = 1, letterSpacing = .15.sp)
	}
}
