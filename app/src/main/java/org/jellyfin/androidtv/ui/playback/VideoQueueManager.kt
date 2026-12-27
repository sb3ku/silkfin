// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback

import android.content.SharedPreferences
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import java.util.UUID

internal fun BaseItemDto.availableForQueue() = type != BaseItemKind.EPISODE ||
	(canPlay() && locationType != LocationType.OFFLINE && (mediaSourceCount ?: mediaSources?.size ?: 1) > 0)

// The player advances the index before handing off to Next Up or Still Watching.
// A remote play request can replace the entire queue while the end card is visible.
internal class QueueTarget(private val queue: VideoQueueManager, private val id: UUID) {
	private val items = queue.getCurrentVideoQueue()
	private val position = queue.getCurrentMediaPosition()

	fun canStart(loaded: BaseItemDto?): Boolean {
		val target = items.getOrNull(position) ?: return false
		return target.id == id && loaded?.id == id && queue.getCurrentVideoQueue() === items &&
			queue.getCurrentMediaPosition() == position && target.availableForQueue() &&
			loaded.availableForQueue() && !queue.sleepTimer.stopAfterItem()
	}
}

class VideoQueueManager {
	val sleepTimer = SleepTimer()
	var shuffled = false
		private set
	private var _currentVideoQueue: List<BaseItemDto> = emptyList()
	private var _currentMediaPosition = -1
	private var preferences: SharedPreferences? = null
	private var seriesKey: String? = null
	private var audio: String? = null
	private var subtitles: String? = null

	internal val savesSeriesTracks get() = seriesKey != null
	internal val hasSeriesTracks get() = savesSeriesTracks && (audio != null || subtitles != null)

	internal fun forgetSeriesTracks() {
		preferences?.edit()?.remove("$seriesKey/audio")?.remove("$seriesKey/subtitles")?.apply()
		audio = null
		subtitles = null
	}

	internal fun bindTracks(store: SharedPreferences?, key: String?) {
		preferences = store
		seriesKey = key
		audio = store?.getString("$key/audio", null)
		subtitles = store?.getString("$key/subtitles", null)
	}

	fun setCurrentVideoQueue(items: List<BaseItemDto>?, shuffled: Boolean = false) {
		sleepTimer.clear()
		this.shuffled = shuffled
		if (items.isNullOrEmpty()) return clearVideoQueue()

		_currentVideoQueue = items.toMutableList()
		_currentMediaPosition = 0
	}

	fun getCurrentVideoQueue(): List<BaseItemDto> = _currentVideoQueue

	fun setCurrentMediaPosition(currentMediaPosition: Int) {
		if (currentMediaPosition !in 0.._currentVideoQueue.size) return

		_currentMediaPosition = currentMediaPosition
	}

	fun getCurrentMediaPosition() = _currentMediaPosition

	fun rememberAudioTrack(track: MediaStream) {
		audio = track.trackSignature()
		preferences?.edit()?.putString("$seriesKey/audio", audio)?.apply()
	}

	fun rememberSubtitles(track: MediaStream?) {
		subtitles = if (track == null) "off" else track.trackSignature()
		preferences?.edit()?.putString("$seriesKey/subtitles", subtitles)?.apply()
	}

	fun matchingAudioIndex(streams: List<MediaStream>?, defaultIndex: Int? = null): Int? =
		preferredAudioIndex(streams, defaultIndex, audio)

	fun matchingSubtitleIndex(streams: List<MediaStream>?, defaultIndex: Int?): Int? {
		val signature = subtitles ?: return null
		if (signature == "off") return -1
		val matches = streams.orEmpty().filter {
			it.type == MediaStreamType.SUBTITLE && it.trackSignature() == signature
		}
		return (matches.firstOrNull { it.index == defaultIndex } ?: matches.firstOrNull())?.index
	}

	fun clearVideoQueue() {
		sleepTimer.clear()
		shuffled = false
		_currentVideoQueue = emptyList()
		_currentMediaPosition = -1
		bindTracks(null, null)
	}
}
