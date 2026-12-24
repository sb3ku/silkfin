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
		displayTitle?.contains("audio description", ignoreCase = true) == true -> "description"
		else -> "main"
	}
	return "$code/$role"
}

// An explicit track choice always wins. Otherwise leave the server's language and
// accessibility decisions intact unless its default (or first track) is commentary.
internal fun preferredAudioIndex(streams: List<MediaStream>?, defaultIndex: Int?, remembered: String?): Int? {
	val tracks = streams.orEmpty().filter { it.type == MediaStreamType.AUDIO }
	val default = tracks.firstOrNull { it.index == defaultIndex } ?: tracks.firstOrNull() ?: return null
	if (remembered != null) {
		if (default.trackSignature() == remembered) return default.index
		tracks.firstOrNull { it.trackSignature() == remembered }?.let { return it.index }
	}
	if (!default.isCommentary()) return null
	val alternatives = tracks.filterNot { it.isCommentary() }
	return (alternatives.firstOrNull { it.language == default.language } ?: alternatives.firstOrNull())?.index
}
