package org.jellyfin.androidtv.ui.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.data.model.ChapterItemInfo
import org.jellyfin.androidtv.ui.home.cinemaRange
import org.jellyfin.androidtv.ui.itemdetail.formatMbps
import org.jellyfin.androidtv.ui.playback.overlay.action.PlaybackChoice
import org.jellyfin.androidtv.ui.playback.overlay.action.PlaybackMenu
import org.jellyfin.androidtv.util.sdk.buildChapterItems
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import java.util.Locale

// Keep every seek target, but never bind episode stills or reveal chapter names in spoiler mode.
internal fun BaseItemDto.playbackChapters(hidden: Boolean): List<ChapterItemInfo> =
	if (!hidden) buildChapterItems() else chapters.orEmpty().mapIndexed { index, chapter ->
		ChapterItemInfo(id, "Chapter ${index + 1}", chapter.startPositionTicks, null)
	}

internal fun replayStart(position: Long) = (position - 10_000L).coerceAtLeast(0L)

internal fun replayCaption(
	streams: List<MediaStream>, audio: Int, active: Int = -1, supported: (MediaStream) -> Boolean = { true },
): MediaStream? {
	if (active != -1) return null
	val language = streams.firstOrNull { it.type == MediaStreamType.AUDIO && it.index == audio }?.language
	return streams.filter {
		it.type == MediaStreamType.SUBTITLE && !it.isForced && !it.isCommentary() &&
			when (it.deliveryMethod) {
				SubtitleDeliveryMethod.EMBED, SubtitleDeliveryMethod.EXTERNAL, SubtitleDeliveryMethod.HLS -> supported(it)
				else -> false
			}
	}.maxByOrNull {
		when {
			language != null && it.language.equals(language, ignoreCase = true) -> 3
			it.isDefault -> 2
			it.language in listOf("eng", "en") -> 1
			else -> 0
		}
	}
}

// Use the existing track mapping, but keep the reported and remembered selection unchanged.
// The end point is on the media clock so pauses, buffering and playback speed all work.
@OptIn(UnstableApi::class)
internal fun PlaybackController.replayDialogue() {
	val source = currentStreamInfo ?: return
	if (!canReplay()) return
	val end = currentPosition
	val caption = if (end > 0L && pendingCaption == null && mVideoManager.isSeekable && !burningSubs &&
		!shouldBurnInSubtitles(source.playMethod)) {
		replayCaption(source.mediaSource?.mediaStreams.orEmpty(), audioStreamIndex, subtitleStreamIndex) {
			captionGroup(it)?.isTrackSupported(0) == true
		}
	} else null
	seek(replayStart(end))
	fragment?.hide()
	// A paused player often enters buffering immediately after the seek. Use the
	// renderer directly so this never changes the reported index or series settings.
	if (caption != null && !isPaused && currentStreamInfo === source) {
		val group = captionGroup(caption)?.takeIf { it.isTrackSupported(0) } ?: return
		replayUntil = end
		selectCaptionGroup(group)
	}
}

internal fun PlaybackController.clearReplay() {
	if (replayUntil < 0L) return
	replayUntil = -1L
	if (hasInitializedVideoManager()) disableDefaultSubtitles()
}

/** One timer per queue. A new play session must never inherit an old deadline. */
class SleepTimer {
	private val deadline = MutableStateFlow(0L)
	var minutes = 0
		private set

	fun set(minutes: Int, now: Long) {
		this.minutes = minutes
		deadline.value = if (minutes > 0) now + minutes * 60_000L else 0L
	}

	fun clear() = set(0, 0)
	fun expired(now: Long) = deadline.value > 0 && now >= deadline.value
	fun stopAfterItem() = minutes == -1 || (minutes > 0 && expired(SystemClock.elapsedRealtime()))

	internal suspend fun watch(onExpiry: () -> Unit): Unit = deadline.collectLatest { at ->
		if (at == 0L) return@collectLatest
		delay((at - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
		if (expired(SystemClock.elapsedRealtime())) onExpiry()
	}

	internal fun menu(episode: Boolean): PlaybackChoice {
		val now = SystemClock.elapsedRealtime()
		val options = listOf(0, -1, 15, 30, 45, 60, 90).map { length ->
			val name = when (length) {
				0 -> "Off"
				-1 -> if (episode) "End of episode" else "End of video"
				else -> "$length minutes"
			}
			PlaybackChoice(name, selected = length == minutes) { set(length, SystemClock.elapsedRealtime()) }
		}
		val status = if (minutes > 0) "${((deadline.value - now + 59_999) / 60_000).coerceAtLeast(0)} min left"
		else options.firstOrNull { it.selected }?.title
		val page = PlaybackMenu("Sleep timer", options, "Stops playback and returns to your library.")
		return PlaybackChoice(page.title, status, page = page)
	}
}

internal fun PlaybackController.watchSleepTimer(timer: SleepTimer) {
	fragment.viewLifecycleOwner.lifecycleScope.launch {
		timer.watch {
			if (hasFragment()) {
				timer.clear()
				endPlayback(true)
			}
		}
	}
}

internal fun PlaybackController.infoMenu() = PlaybackMenu(
	"Playback info", playbackStats(), "Live  ·  Refreshes every second", refresh = { playbackStats() },
)

@OptIn(UnstableApi::class)
private fun PlaybackController.playbackStats(): List<PlaybackChoice> {
	val source = currentStreamInfo
	val video = source?.mediaSource?.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO }
	val player = mVideoManager?.mExoPlayer
	val track = player?.videoFormat
	val method = when (source?.playMethod) {
		PlayMethod.DIRECT_PLAY -> "Direct play"
		PlayMethod.DIRECT_STREAM -> "Direct stream"
		PlayMethod.TRANSCODE -> "Transcoding"
		else -> "Unknown"
	}
	val dimensions = if (track != null && track.width > 0 && track.height > 0) "${track.width} × ${track.height}"
	else if (video?.width != null && video.height != null) "File  ${video.width} × ${video.height}" else null
	val codec = track?.sampleMimeType?.substringAfter('/')?.uppercase(Locale.ROOT) ?: video?.codec?.uppercase(Locale.ROOT)
	val bitrate = formatMbps(track?.bitrate)
	val sourceRate = formatMbps(source?.mediaSource?.bitrate) ?: formatMbps(video?.bitRate)
	val range = cinemaRange(video?.videoRangeType) ?: video?.videoRangeType?.name
	val ahead = player?.totalBufferedDuration?.let { String.format(Locale.ENGLISH, "%.1f seconds ahead", it / 1000.0) }
	val frames = player?.videoDecoderCounters?.let { "${it.renderedOutputBufferCount} shown   ·   ${it.droppedBufferCount} dropped" }
	val audio = player?.audioFormat
	val sound = listOfNotNull(audio?.sampleMimeType?.substringAfter('/')?.uppercase(Locale.ROOT),
		audio?.channelCount?.takeIf { it > 0 }?.let { "$it channels" }).joinToString("   ·   ")
	return listOf(
		PlaybackChoice("Delivery", method),
		PlaybackChoice("Picture", listOfNotNull(dimensions, codec).joinToString("  ·  ").ifBlank { "Unknown" }),
		PlaybackChoice("Source range", range ?: "Unknown"),
		PlaybackChoice(if (bitrate == null) "Source bitrate" else "Video bitrate", bitrate ?: sourceRate ?: "Unknown"),
		PlaybackChoice("Buffer", ahead ?: "Unknown"),
		PlaybackChoice("Frames", frames ?: "Unknown"),
		PlaybackChoice("Audio", sound.ifBlank { "Unknown" }),
	)
}

internal fun episodeGap(current: BaseItemDto?, next: BaseItemDto?): String? {
	if (current?.type != BaseItemKind.EPISODE || next?.type != BaseItemKind.EPISODE ||
		current.seriesId == null || current.seriesId != next.seriesId) return null
	val before = current.parentIndexNumber?.takeIf { it > 0 } ?: return null
	val after = next.parentIndexNumber?.takeIf { it >= before } ?: return null
	val start = current.indexNumber?.takeIf { it > 0 } ?: return null
	val end = maxOf(start, current.indexNumberEnd ?: start)
	val target = next.indexNumber?.takeIf { it > 0 } ?: return null
	val missing = if (after > before) 1 else end + 1
	return when {
		after > before + 1 -> "Season ${before + 1} is missing from this queue"
		target <= missing -> null
		target == missing + 1 -> "S$after E$missing is missing from this queue"
		else -> "S$after E$missing–${target - 1} are missing from this queue"
	}
}
