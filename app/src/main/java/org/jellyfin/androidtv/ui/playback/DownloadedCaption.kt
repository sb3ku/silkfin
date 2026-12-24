package org.jellyfin.androidtv.ui.playback

import androidx.annotation.MainThread
import org.jellyfin.androidtv.data.compat.StreamInfo
import org.jellyfin.androidtv.util.Utils
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.koin.android.ext.android.inject

/** PlaybackManager may fall back to a different edition. Never reuse an index across files. */
internal fun StreamInfo.canDeliverCaption(previous: StreamInfo, index: Int, audio: Int): Boolean {
	if (index < 0 || itemId == null || itemId != previous.itemId || mediaSourceId.isNullOrBlank() ||
		mediaSourceId != previous.mediaSourceId || mediaUrl.isNullOrBlank()) return false
	val tracks = mediaSource?.mediaStreams ?: return false
	if (audio >= 0 && tracks.none { it.type == MediaStreamType.AUDIO && it.index == audio }) return false
	if (playMethod == PlayMethod.TRANSCODE && audio >= 0 && mediaSource.defaultAudioStreamIndex != audio) return false
	val caption = tracks.singleOrNull { it.type == MediaStreamType.SUBTITLE && it.index == index && it.isExternal }
		?: return false
	if (tracks.any { it.type == MediaStreamType.SUBTITLE && it.deliveryMethod == SubtitleDeliveryMethod.EXTERNAL &&
			(it.deliveryUrl.isNullOrBlank() || it.codec.isNullOrBlank()) }) return false
	return when (caption.deliveryMethod) {
		SubtitleDeliveryMethod.EXTERNAL, SubtitleDeliveryMethod.HLS -> true
		SubtitleDeliveryMethod.ENCODE -> playMethod == PlayMethod.TRANSCODE && mediaSource.defaultSubtitleStreamIndex == index
		else -> false
	}
}

/** Resolve delivery URLs with the actual player profile before touching the current session. */
@MainThread
internal fun PlaybackController.activateDownloadedCaption(index: Int): Boolean {
	val owner = fragment ?: return false
	val previous = currentStreamInfo ?: return false
	val item = currentlyPlayingItem ?: return false
	if (index < 0 || previous.mediaSourceId.isNullOrBlank() || previous.itemId != item.id ||
		(item.type != BaseItemKind.EPISODE && item.type != BaseItemKind.MOVIE) ||
		!hasInitializedVideoManager() || !mVideoManager.isSeekable || (!isPlaying && !isPaused)) return false
	val oldIndex = subtitleStreamIndex
	val audio = audioStreamIndex
	val options = buildExoPlayerOptions(index, item).apply {
		mediaSourceId = previous.mediaSourceId
		if (audio >= 0) audioStreamIndex = audio
	}
	val manager by owner.inject<PlaybackManager>()
	manager.getVideoStreamInfo(owner, options, currentPosition * 10_000L, object : Response<StreamInfo>(owner.lifecycle) {
		fun current() = isActive && fragment === owner && currentStreamInfo === previous &&
			currentlyPlayingItem?.id == item.id && hasInitializedVideoManager() &&
			subtitleStreamIndex == oldIndex && audioStreamIndex == audio

		fun fallback() = Utils.showToast(owner.context, "Subtitle saved. Reopen this video to select it.")

		override fun onResponse(response: StreamInfo) {
			if (!current()) return
			if ((!isPlaying && !isPaused) || !mVideoManager.isSeekable || !response.canDeliverCaption(previous, index, audio)) {
				fallback()
				return
			}
			reloadCaption(options, response)
		}

		override fun onError(exception: Exception) {
			if (current()) fallback()
		}
	})
	return true
}
