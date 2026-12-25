// Modified for Silkfin on 2026-12-25. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback

import androidx.annotation.OptIn
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.HlsManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentAction
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.androidtv.ui.playback.segment.SkipPrompt
import org.jellyfin.androidtv.ui.playback.segment.chapterPrompts
import org.jellyfin.androidtv.util.sdk.end
import org.jellyfin.androidtv.util.sdk.start
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.util.UUID

fun PlaybackController.getLiveTvChannel(
	id: UUID,
	callback: (channel: BaseItemDto) -> Unit,
) {
	val api by fragment.inject<ApiClient>()

	fragment.lifecycleScope.launch {
		runCatching {
			withContext(Dispatchers.IO) {
				api.liveTvApi.getChannel(id).content
			}
		}.onSuccess { channel ->
			callback(channel)
		}
	}
}

@OptIn(UnstableApi::class)
fun PlaybackController.disableDefaultSubtitles() {
	Timber.i("Disabling non-baked subtitles")

	with(mVideoManager.mExoPlayer.trackSelector!!) {
		parameters = parameters.buildUpon()
			.clearOverridesOfType(C.TRACK_TYPE_TEXT)
			.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
			.build()
	}
}

// Media3 may prefix a merged sidecar's format ID with one or more source ordinals.
private val externalCaptionId = Regex("""(?:[0-9]+:)*JF_EXTERNAL:([0-9]+)""")
internal fun externalCaptionIndex(id: String?) = id?.let { externalCaptionId.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }

internal fun matchesHlsCaption(path: String?, source: String, index: Int) =
	source.isNotBlank() && path?.endsWith("/$source/Subtitles/$index/subtitles.m3u8", ignoreCase = true) == true

@OptIn(UnstableApi::class)
internal fun PlaybackController.captionGroup(stream: MediaStream): Tracks.Group? {
	val groups = mVideoManager.mExoPlayer.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
	if (stream.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL) {
		return groups.singleOrNull { it.length == 1 && externalCaptionIndex(it.getTrackFormat(0).id) == stream.index }
	}
	if (stream.deliveryMethod == SubtitleDeliveryMethod.HLS) {
		// Track order can change as renditions arrive. Match the playlist URI and its unique format ID.
		val manifest = mVideoManager.mExoPlayer.currentManifest as? HlsManifest ?: return null
		val renditions = manifest.multivariantPlaylist.subtitles
		val source = currentMediaSource.id ?: return null
		val id = renditions.singleOrNull { matchesHlsCaption(it.url?.path, source, stream.index) }
			?.format?.id?.takeIf { it.isNotBlank() } ?: return null
		if (renditions.count { it.format.id == id } != 1) return null
		return groups.singleOrNull { it.length == 1 && it.getTrackFormat(0).id == id }
	}
	// Jellyfin may burn in a container track that ExoPlayer still enumerates. Count it for embedded tracks.
	val ordinal = currentMediaSource.mediaStreams.orEmpty()
		.filter { it.type == MediaStreamType.SUBTITLE && !it.isExternal }.indexOf(stream)
	return groups.filterNot { it.length == 1 && externalCaptionIndex(it.getTrackFormat(0).id) != null }.getOrNull(ordinal)
}

@OptIn(UnstableApi::class)
internal fun PlaybackController.selectCaptionGroup(group: Tracks.Group) {
	with(mVideoManager.mExoPlayer.trackSelector!!) {
		parameters = parameters.buildUpon()
			.clearOverridesOfType(C.TRACK_TYPE_TEXT)
			.addOverride(TrackSelectionOverride(group.mediaTrackGroup, 0))
			.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
			.build()
	}
}

@OptIn(UnstableApi::class)
@JvmOverloads
fun PlaybackController.setSubtitleIndex(index: Int, force: Boolean = false) {
	if (!force) {
		trackRevision++
		cancelDownloadedCaption()
	}
	clearReplay()
	Timber.i("Switching subtitles from index ${mCurrentOptions.subtitleStreamIndex} to $index")

	// Already using this subtitle index
	if (mCurrentOptions.subtitleStreamIndex == index && !force) return

	// Disable subtitles
	if (index == -1) {
		mCurrentOptions.subtitleStreamIndex = -1

		if (burningSubs) {
			Timber.i("Disabling subtitle baking")

			stop()
			burningSubs = false
			play(mCurrentPosition, -1)
		} else {
			disableDefaultSubtitles()
		}
	} else if (burningSubs) {
		Timber.i("Restarting playback to disable subtitle baking")

		// If we're currently burning subs and want to switch streams we need some special behavior
		// to stop the current baked subs. We can just stop & start with the new subtitle index for that
		stop()
		burningSubs = false
		mCurrentOptions.subtitleStreamIndex = index
		play(mCurrentPosition, index)
	} else {
		val mediaSource = currentMediaSource
		val stream = mediaSource.mediaStreams?.firstOrNull { it.type == MediaStreamType.SUBTITLE && it.index == index }
		if (stream == null) {
			Timber.w("Failed to find correct media stream")
			return setSubtitleIndex(-1)
		}

		when {
			stream.deliveryMethod == SubtitleDeliveryMethod.ENCODE || shouldBurnInSubtitles(currentStreamInfo.playMethod) -> {
				Timber.i("Restarting playback for subtitle baking")

				stop()
				burningSubs = true
				mCurrentOptions.subtitleStreamIndex = index
				play(mCurrentPosition, index)
			}

			stream.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL ||
				stream.deliveryMethod == SubtitleDeliveryMethod.EMBED ||
				stream.deliveryMethod == SubtitleDeliveryMethod.HLS -> {
				val group = captionGroup(stream)

				if (group == null) {
					Timber.w("Failed to find correct subtitle group for method ${stream.deliveryMethod}")
					return setSubtitleIndex(-1)
				}

				Timber.i("Enabling subtitle group $index via method ${stream.deliveryMethod}")
				mCurrentOptions.subtitleStreamIndex = index
				selectCaptionGroup(group)
			}

			stream.deliveryMethod == SubtitleDeliveryMethod.DROP || stream.deliveryMethod == null -> {
				Timber.i("Dropping subtitles")
				setSubtitleIndex(-1)
			}
		}
	}
}

fun PlaybackController.applyMediaSegments(
	item: BaseItemDto,
	callback: () -> Unit,
) {
	val mediaSegmentRepository by fragment.inject<MediaSegmentRepository>()

	fragment?.viewLifecycleOwnerLiveData?.value?.lifecycleScope?.launch {
		fragment?.binding?.skipOverlay?.replacePrompts(emptyList())
		val mediaSegments = runCatching {
			mediaSegmentRepository.getSegmentsForItem(item)
		}.getOrNull().orEmpty()

		ensureActive()
		// Playback may have ended while the media segments were loading
		if (!hasFragment() || currentlyPlayingItem?.id != item.id) return@launch

		val prompts = mutableListOf<SkipPrompt>()
		for (mediaSegment in mediaSegments) {
			if (mediaSegment.startTicks < 0 || mediaSegment.endTicks <= mediaSegment.startTicks) continue
			val action = mediaSegmentRepository.getMediaSegmentAction(mediaSegment)

			when (action) {
				MediaSegmentAction.SKIP -> addSkipAction(mediaSegment)
				MediaSegmentAction.ASK_TO_SKIP -> prompts.add(SkipPrompt(
					mediaSegment.type, mediaSegment.start.inWholeMilliseconds, mediaSegment.end.inWholeMilliseconds
				))
				MediaSegmentAction.NOTHING -> Unit
			}
		}

		prompts += chapterPrompts(
			item.chapters.orEmpty(), item.runTimeTicks?.ticks?.inWholeMilliseconds ?: 0L,
			mediaSegments.map { it.type }.toSet(),
		).filter { mediaSegmentRepository.getDefaultSegmentTypeAction(it.type) != MediaSegmentAction.NOTHING }
		fragment?.binding?.skipOverlay?.replacePrompts(prompts)
		callback()
	}
}

@OptIn(UnstableApi::class)
private fun PlaybackController.addSkipAction(mediaSegment: MediaSegmentDto) {
	mVideoManager.mExoPlayer
		.createMessage { _, _ ->
			// We can't seek directly on the ExoPlayer instance as not all media is seekable
			// the seek function in the PlaybackController checks this and optionally starts a transcode
			// at the requested position
			fragment.lifecycleScope.launch(Dispatchers.Main) {
				seek(mediaSegment.end.inWholeMilliseconds, true)
			}
		}
		// Segments at position 0 will never be hit by ExoPlayer so we need to add a minimum value
		.setPosition(mediaSegment.start.inWholeMilliseconds.coerceAtLeast(1))
		.setDeleteAfterDelivery(false)
		.send()
}
