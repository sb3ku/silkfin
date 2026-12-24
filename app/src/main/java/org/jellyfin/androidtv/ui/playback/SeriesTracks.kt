package org.jellyfin.androidtv.ui.playback

import android.content.Context
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.koin.android.ext.android.inject
import java.util.UUID

internal fun seriesTrackKey(server: UUID, user: UUID, series: UUID) = "$server/$user/$series"

// Only explicit choices are saved. A server default or a missing track on a special
// must never replace a viewer's normal language or their choice to turn subtitles off.
internal fun PlaybackController.bindSeriesTracks(item: BaseItemDto, queue: VideoQueueManager) {
	val sessions by fragment.inject<SessionRepository>()
	val session = sessions.currentSession.value
	val series = item.seriesId
	if (item.type != BaseItemKind.EPISODE || series == null || session == null ||
		sessions.state.value != SessionRepositoryState.READY) {
		queue.bindTracks(null, null)
		return
	}
	val key = seriesTrackKey(session.serverId, session.userId, series)
	queue.bindTracks(fragment.requireContext().getSharedPreferences("series_tracks", Context.MODE_PRIVATE), key)
}

internal fun MediaStream.trackSignature(): String? {
	val code = language?.trim()?.lowercase()?.takeIf { it.isNotBlank() && it != "und" } ?: return null
	val role = when {
		isCommentary() -> "commentary"
		isHearingImpaired -> "sdh"
		isForced -> "forced"
		isDescribedAudio() -> "description"
		else -> "main"
	}
	val signature = "$code/$role"
	if (type != MediaStreamType.AUDIO) return signature
	val mix = when {
		listOfNotNull(title, profile, displayTitle).any { it.contains("Atmos", true) } -> "atmos"
		listOfNotNull(title, profile, displayTitle).any { it.contains("DTS:X", true) } -> "dtsx"
		else -> "standard"
	}
	val layout = channelLayout?.lowercase()?.substringBefore('(')?.trim()?.takeIf(String::isNotBlank)
	val channels = this.channels?.takeIf { it > 0 }?.toString() ?: layout.orEmpty()
	return "$signature/$mix/$channels/${codec.orEmpty().lowercase()}"
}

// Keep a deliberate accessibility or commentary selection. When the default
// is a special track, prefer the main mix in the same language.
internal fun preferredAudioIndex(streams: List<MediaStream>?, defaultIndex: Int?, remembered: String?): Int? {
	val tracks = streams.orEmpty().filter { it.type == MediaStreamType.AUDIO }
	val default = tracks.firstOrNull { it.index == defaultIndex } ?: tracks.firstOrNull() ?: return null
	if (remembered != null) {
		// 2.0 stored only language and role. Prefer the selected format, then a
		// compatible mix, retaining the original choice for later episodes.
		val wanted = remembered.split('/')
		if (wanted.size >= 2) {
			val ranked = tracks.mapNotNull { track ->
				val actual = track.trackSignature()?.split('/') ?: return@mapNotNull null
				if (actual.take(2) != wanted.take(2)) return@mapNotNull null
				var score = if (track.index == default.index) 1 else 0
				if (wanted.size >= 5) {
					if (wanted[2] == actual[2]) score += if (wanted[2] == "standard") 4 else 16
					if (wanted[3].isNotEmpty() && wanted[3] == actual[3]) score += 8
					if (wanted[4].isNotEmpty() && wanted[4] == actual[4]) score += 2
				}
				track.index to score
			}
			ranked.maxByOrNull { it.second }?.let { return it.first }
		}
	}
	if (!default.isCommentary() && !default.isDescribedAudio()) return null
	val alternatives = tracks.filterNot { it.isCommentary() || it.isDescribedAudio() }
	return (alternatives.firstOrNull { it.language == default.language } ?: alternatives.firstOrNull())?.index
}
