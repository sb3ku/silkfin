// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.trackChoices
import org.jellyfin.sdk.model.api.MediaStreamType

internal class SelectAudioAction(context: Context, glue: CustomPlaybackTransportControlGlue) :
	PlaybackMenuAction(context, glue, R.drawable.ic_select_audio, "Audio") {
	override fun menu(controller: PlaybackController, context: Context): PlaybackMenu? {
		val source = controller.currentStreamInfo ?: return null
		val active = controller.audioStreamIndex
		val tracks = source.mediaSource?.mediaStreams.orEmpty().filter { it.type == MediaStreamType.AUDIO }
		return PlaybackMenu("Audio", tracks.trackChoices(active) { index ->
			if (controller.currentStreamInfo === source && controller.audioStreamIndex != index) controller.switchAudioStream(index)
		})
	}
}
