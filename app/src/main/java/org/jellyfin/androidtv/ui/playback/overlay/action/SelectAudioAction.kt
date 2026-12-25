// Modified for Silkfin on 2026-12-25. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.trackChoices
import org.jellyfin.sdk.model.api.MediaStreamType
import org.koin.android.ext.android.inject

internal class SelectAudioAction(context: Context, glue: CustomPlaybackTransportControlGlue) :
	PlaybackMenuAction(context, glue, R.drawable.ic_select_audio, "Audio") {
	override fun menu(controller: PlaybackController, context: Context) = audioMenu(controller)
}

internal fun audioMenu(controller: PlaybackController): PlaybackMenu? {
	val source = controller.currentStreamInfo ?: return null
	val active = controller.audioStreamIndex
	val queue by controller.fragment.inject<VideoQueueManager>()
	val tracks = source.mediaSource?.mediaStreams.orEmpty().filter { it.type == MediaStreamType.AUDIO }
	val choices = tracks.trackChoices(active) { index ->
		if (controller.currentStreamInfo === source) {
			queue.rememberAudioTrack(tracks.first { it.index == index })
			if (controller.audioStreamIndex != index) controller.switchAudioStream(index)
		}
	}
	return PlaybackMenu("Audio", choices, if (queue.savesSeriesTracks) "Your choice is saved for this series." else null)
}
