package org.jellyfin.androidtv.ui.playback

import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.data.compat.StreamInfo
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.koin.android.ext.android.inject

/** PlaybackManager may fall back to a different edition. Never reuse an index across files. */
private fun StreamInfo.matchesPlayback(previous: StreamInfo, audio: Int): Boolean {
	if (itemId == null || itemId != previous.itemId || mediaSourceId.isNullOrBlank() ||
		mediaSourceId != previous.mediaSourceId || mediaUrl.isNullOrBlank()) return false
	val tracks = mediaSource?.mediaStreams ?: return false
	if (audio >= 0 && tracks.none { it.type == MediaStreamType.AUDIO && it.index == audio }) return false
	if (playMethod == PlayMethod.TRANSCODE && audio >= 0 && mediaSource.defaultAudioStreamIndex != audio) return false
	if (tracks.any { it.type == MediaStreamType.SUBTITLE && it.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL &&
			(it.deliveryUrl.isNullOrBlank() || it.codec.isNullOrBlank()) }) return false
	return true
}

internal fun StreamInfo.canRestoreCaption(previous: StreamInfo, index: Int, audio: Int): Boolean {
	if (!matchesPlayback(previous, audio)) return false
	if (index < 0) return (mediaSource.defaultSubtitleStreamIndex ?: -1) < 0
	if (mediaSource.defaultSubtitleStreamIndex != index) return false
	return subtitleDeliveryMethod != SubtitleDeliveryMethod.DROP &&
		(subtitleDeliveryMethod != SubtitleDeliveryMethod.ENCODE || playMethod == PlayMethod.TRANSCODE)
}

internal fun StreamInfo.canDeliverCaption(previous: StreamInfo, index: Int, audio: Int): Boolean {
	if (index < 0 || !matchesPlayback(previous, audio)) return false
	val tracks = mediaSource.mediaStreams.orEmpty()
	val caption = tracks.singleOrNull { it.type == MediaStreamType.SUBTITLE && it.index == index && it.isExternal }
		?: return false
	return when (caption.deliveryMethod) {
		SubtitleDeliveryMethod.EXTERNAL, SubtitleDeliveryMethod.HLS -> true
		SubtitleDeliveryMethod.ENCODE -> playMethod == PlayMethod.TRANSCODE && mediaSource.defaultSubtitleStreamIndex == index
		else -> false
	}
}

// A selector override is a request. Only a later observation of the exact selected group confirms it.
internal class CaptionSelection(private val complete: (Boolean) -> Unit) {
	private var requested = false
	private var finished = false

	fun update(current: Boolean, found: Boolean, selected: Boolean, select: () -> Unit) {
		if (finished) return
		when {
			!current -> finish(false)
			found && selected -> finish(true)
			found && !requested -> {
				requested = true
				select()
			}
		}
	}

	fun finish(success: Boolean) {
		if (finished) return
		finished = true
		complete(success)
	}
}

internal class CaptionActivation(
	val original: StreamInfo, val current: () -> Boolean, ownsStream: () -> Boolean, complete: (Boolean) -> Unit,
) {
	var replacement: StreamInfo? = null
	var index = -1
	var ready = false
	var restore: (() -> Unit)? = null
	var timeout: Job? = null
	val selection = CaptionSelection { selected ->
		timeout?.cancel()
		val success = selected && current()
		if (!success && replacement != null && ownsStream()) restore?.invoke()
		complete(success)
	}
}

internal fun PlaybackController.isCaptionStream(original: StreamInfo): Boolean =
	currentStreamInfo === original || pendingCaption?.let {
		it.original === original && it.replacement != null && currentStreamInfo === it.replacement
	} == true

@MainThread
@JvmOverloads
internal fun PlaybackController.cancelDownloadedCaption(stopping: Boolean = false) {
	val pending = pendingCaption ?: return
	if (stopping) pendingCaption = null
	pending.selection.finish(false)
}

// A sidecar can be inserted at index zero. The order of tracks inside the file stays the same,
// but every absolute stream index (including audio and embedded subtitles) may have moved.
private fun remapTrack(before: List<MediaStream>, after: List<MediaStream>, old: MediaStream): Int? {
	val candidates = after.filter { it.type == old.type && it.isExternal == old.isExternal && it.index >= 0 }
	if (old.isExternal) {
		val path = old.path
		if (!path.isNullOrBlank()) candidates.singleOrNull { it.path == path }?.let { return it.index }
		val language = old.language?.takeIf { it.isNotBlank() && !it.equals("und", true) } ?: return null
		val sameLanguage = candidates.singleOrNull { it.language.equals(language, ignoreCase = true) } ?: return null
		// Some playback responses suppress paths. Never accept two different nonempty paths.
		return sameLanguage.index.takeIf { path.isNullOrBlank() || sameLanguage.path.isNullOrBlank() }
	}
	val ordinal = before.filter { it.type == old.type && !it.isExternal }.sortedBy { it.index }
		.indexOfFirst { it.index == old.index }
	val next = candidates.sortedBy { it.index }.getOrNull(ordinal) ?: return null
	if (!old.codec.equals(next.codec, ignoreCase = true) || !old.language.equals(next.language, ignoreCase = true) ||
		old.channels != next.channels || old.title != next.title) return null
	return next.index
}

internal data class CaptionIndices(val audio: Int, val subtitle: Int)

internal fun resolveCaptionIndices(
	before: List<MediaStream>, after: List<MediaStream>, audio: Int, target: MediaStream,
): CaptionIndices? {
	if (target.type != MediaStreamType.SUBTITLE || !target.isExternal || target.index < 0) return null
	val caption = remapTrack(before, after, target) ?: return null
	if (audio < 0) return CaptionIndices(-1, caption)
	val old = before.singleOrNull { it.type == MediaStreamType.AUDIO && it.index == audio } ?: return null
	return CaptionIndices(remapTrack(before, after, old) ?: return null, caption)
}

internal fun StreamInfo.previousCaptionIndex(original: StreamInfo, oldIndex: Int): Int {
	if (oldIndex < 0) return -1
	val before = original.mediaSource?.mediaStreams.orEmpty()
	val old = before.singleOrNull { it.type == MediaStreamType.SUBTITLE && it.index == oldIndex } ?: return -1
	return remapTrack(before, mediaSource?.mediaStreams.orEmpty(), old) ?: -1
}

@OptIn(UnstableApi::class)
@MainThread
internal fun PlaybackController.onCaptionTracksChanged() {
	val pending = pendingCaption ?: return
	if (!pending.ready) return
	if (!pending.current()) return pending.selection.finish(false)
	val target = currentMediaSource.mediaStreams?.singleOrNull {
		it.type == MediaStreamType.SUBTITLE && it.index == pending.index && it.isExternal
	} ?: return pending.selection.finish(false)
	if (burningSubs) {
		// Burned captions have no selectable text group. Wait for playable video at the negotiated index.
		if (isPlaying || isPaused) pending.selection.finish(isTranscoding && currentMediaSource.defaultSubtitleStreamIndex == pending.index)
		return
	}
	val group = captionGroup(target)
	pending.selection.update(true, group != null, group?.isTrackSelected(0) == true) {
		selectCaptionGroup(requireNotNull(group))
	}
}

/** Resolve delivery URLs with the actual player profile before touching the current session. */
@MainThread
internal fun PlaybackController.activateDownloadedCaption(track: MediaStream, onComplete: (Boolean) -> Unit) {
	val owner = fragment ?: return onComplete(false)
	val previous = currentStreamInfo ?: return onComplete(false)
	val item = currentlyPlayingItem ?: return onComplete(false)
	val profile = SilkfinPrefs.current() ?: return onComplete(false)
	if (track.index < 0 || !track.isExternal || track.type != MediaStreamType.SUBTITLE ||
		pendingCaption != null || previous.mediaSourceId.isNullOrBlank() || previous.itemId != item.id ||
		(item.type != BaseItemKind.EPISODE && item.type != BaseItemKind.MOVIE) || !canSearchSubtitles() ||
		!hasInitializedVideoManager() || !mVideoManager.isSeekable || (!isPlaying && !isPaused)) return onComplete(false)
	val oldIndex = subtitleStreamIndex
	val oldAudio = audioStreamIndex
	val before = previous.mediaSource?.mediaStreams ?: return onComplete(false)
	val api by owner.inject<ApiClient>()
	val manager by owner.inject<PlaybackManager>()
	val queue by owner.inject<VideoQueueManager>()
	val lifecycle = owner.viewLifecycleOwner
	lateinit var pending: CaptionActivation
	fun ownsStream() = pendingCaption === pending && fragment === owner &&
		currentStreamInfo === (pending.replacement ?: previous) && currentlyPlayingItem?.id == item.id &&
		hasInitializedVideoManager()
	fun sameSession() = ownsStream() && SilkfinPrefs.current() == profile && canSearchSubtitles()
	fun current() = lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && sameSession()
	pending = CaptionActivation(previous, ::current, ::ownsStream) { success ->
		if (success) {
			mCurrentOptions.subtitleStreamIndex = pending.index
			if (queue.savesSeriesTracks) currentMediaSource.mediaStreams?.singleOrNull {
				it.type == MediaStreamType.SUBTITLE && it.index == pending.index && it.isExternal
			}?.let(queue::rememberSubtitles)
		}
		try {
			onComplete(success)
		} finally {
			if (pendingCaption === pending) pendingCaption = null
		}
	}
	pendingCaption = pending
	pending.timeout = lifecycle.lifecycleScope.launch {
		delay(15_000)
		pending.selection.finish(false)
	}
	fun unchanged() = current() && subtitleStreamIndex == oldIndex && audioStreamIndex == oldAudio &&
		(isPlaying || isPaused) && mVideoManager.isSeekable
	lifecycle.lifecycleScope.launch {
		val refreshed = try {
			OnlineSubtitleService(api).refreshedStreams(item.id, previous.mediaSourceId)
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			return@launch pending.selection.finish(false)
		}
		if (!unchanged()) return@launch pending.selection.finish(false)
		val requested = resolveCaptionIndices(before, refreshed, oldAudio, track)
			?: return@launch pending.selection.finish(false)
		val options = buildExoPlayerOptions(requested.subtitle, item).apply {
			mediaSourceId = previous.mediaSourceId
			audioStreamIndex = requested.audio.takeIf { it >= 0 }
		}
		manager.getVideoStreamInfo(owner, options, currentPosition * 10_000L, object : Response<StreamInfo>(owner.lifecycle) {
			override fun onResponse(response: StreamInfo) {
				if (!unchanged() || !response.canDeliverCaption(previous, requested.subtitle, requested.audio) ||
					resolveCaptionIndices(before, response.mediaSource.mediaStreams.orEmpty(), oldAudio, track) != requested) {
					pending.selection.finish(false)
					return
				}
				val needsBurn = response.subtitleDeliveryMethod == SubtitleDeliveryMethod.ENCODE || shouldBurnInSubtitles(response.playMethod)
				if (needsBurn && (response.playMethod != PlayMethod.TRANSCODE || response.mediaSource.defaultSubtitleStreamIndex != requested.subtitle))
					return pending.selection.finish(false)
				val old = response.previousCaptionIndex(previous, oldIndex)
				if (oldIndex >= 0 && old < 0) return pending.selection.finish(false)
				fun replace(restoreVideo: (() -> Unit)? = null) {
					pending.restore = {
						if (!sameSession()) stop()
						else if (restoreVideo != null) restoreVideo()
						else if (pending.ready) setSubtitleIndex(old, force = true)
					}
					options.subtitleStreamIndex = old
					pending.index = requested.subtitle
					pending.replacement = response
					reloadCaption(options, response)
				}
				if (!needsBurn && !burningSubs) {
					replace()
					return
				}
				// Negotiate a fresh fallback before stopping playback. The original URL may now have stale indices.
				val fallback = buildExoPlayerOptions(old, item).apply {
					mediaSourceId = previous.mediaSourceId
					audioStreamIndex = options.audioStreamIndex
				}
				manager.getVideoStreamInfo(owner, fallback, currentPosition * 10_000L, object : Response<StreamInfo>(owner.lifecycle) {
					override fun onResponse(response: StreamInfo) {
						if (!unchanged() || !response.canRestoreCaption(previous, old, requested.audio) ||
							response.previousCaptionIndex(previous, oldIndex) != old ||
							resolveCaptionIndices(before, response.mediaSource.mediaStreams.orEmpty(), oldAudio, track) != requested
						) return pending.selection.finish(false)
						replace {
							pending.replacement = response
							reloadCaption(fallback, response)
						}
					}

					override fun onError(exception: Exception) = pending.selection.finish(false)
				})
			}

			override fun onError(exception: Exception) = pending.selection.finish(false)
		})
	}
}
