// Modified for Silkfin on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.captionAppearanceMenu
import org.jellyfin.androidtv.ui.playback.canSearchSubtitles
import org.jellyfin.androidtv.ui.playback.showSubtitleSearch
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.setSubtitleIndex
import org.jellyfin.androidtv.ui.playback.timingChoice
import org.jellyfin.androidtv.ui.playback.trackChoices
import org.jellyfin.sdk.model.api.MediaStreamType
import org.koin.android.ext.android.inject

internal class ClosedCaptionsAction(context: Context, glue: CustomPlaybackTransportControlGlue) :
	PlaybackMenuAction(context, glue, R.drawable.ic_select_subtitle, "Subtitles") {
	override fun menu(controller: PlaybackController, context: Context): PlaybackMenu? {
		val source = controller.currentStreamInfo ?: return null
		val active = controller.subtitleStreamIndex
		val queue by controller.fragment.inject<VideoQueueManager>()
		val choices = buildList {
			add(PlaybackChoice("Off", selected = active == -1) {
				if (controller.currentStreamInfo === source) {
					queue.rememberSubtitles(null)
					controller.setSubtitleIndex(-1)
				}
			})
			if (controller.canSearchSubtitles()) {
				add(PlaybackChoice("Search online", "Find subtitles in another language") {
					if (controller.currentStreamInfo === source) controller.showSubtitleSearch()
				})
			}
			val tracks = source.mediaSource?.mediaStreams.orEmpty().filter { it.type == MediaStreamType.SUBTITLE }
			addAll(tracks.trackChoices(active) { index ->
				if (controller.currentStreamInfo === source) {
					queue.rememberSubtitles(tracks.first { it.index == index })
					controller.setSubtitleIndex(index)
				}
			})
			controller.timingChoice()?.let { add(it) }
			add(PlaybackChoice("Appearance", "Size, color, position and weight", page = controller.captionAppearanceMenu()))
		}
		return PlaybackMenu("Subtitles", choices, if (queue.savesSeriesTracks) "Your choice is saved for this series." else null)
	}
}
