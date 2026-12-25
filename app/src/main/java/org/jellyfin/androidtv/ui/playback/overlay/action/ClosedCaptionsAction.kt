// Modified for Silkfin on 2026-12-25. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.captionAppearanceMenu
import org.jellyfin.androidtv.ui.playback.canSearchSubtitles
import org.jellyfin.androidtv.ui.playback.showSubtitleSearch
import org.jellyfin.androidtv.ui.playback.lastSubtitleLanguage
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.setSubtitleIndex
import org.jellyfin.androidtv.ui.playback.timingChoice
import org.jellyfin.androidtv.ui.playback.trackChoices
import org.jellyfin.sdk.model.api.MediaStreamType
import org.koin.android.ext.android.inject

internal class ClosedCaptionsAction(context: Context, glue: CustomPlaybackTransportControlGlue) :
	PlaybackMenuAction(context, glue, R.drawable.ic_select_subtitle, "Subtitles") {
	override fun menu(controller: PlaybackController, context: Context) = captionMenu(controller, context)
}

internal fun captionMenu(controller: PlaybackController, context: Context): PlaybackMenu? {
	val source = controller.currentStreamInfo ?: return null
	val active = controller.subtitleStreamIndex
	val queue by controller.fragment.inject<VideoQueueManager>()
	val tracks = source.mediaSource?.mediaStreams.orEmpty().filter { it.type == MediaStreamType.SUBTITLE }
	val canSearch = controller.canSearchSubtitles()
	val recent = if (canSearch) lastSubtitleLanguage(context) else null
	val ordered = tracks.sortedByDescending { track ->
		recent != null && track.language?.lowercase() in recent.aliases
	}
	val installed = ordered.trackChoices(active) { index ->
		if (controller.currentStreamInfo === source) {
			queue.rememberSubtitles(tracks.first { it.index == index })
			controller.setSubtitleIndex(index)
		}
	}
	val choices = buildList {
		add(PlaybackChoice("Off", selected = active == -1) {
			if (controller.currentStreamInfo === source) {
				queue.rememberSubtitles(null)
				controller.setSubtitleIndex(-1)
			}
		})
		// Keep the most relevant local choices and online search within one screen on large discs.
		addAll(installed.take(3))
		if (canSearch) {
			if (recent != null) add(PlaybackChoice("Find ${recent.name}", "Search online") {
				if (controller.currentStreamInfo === source) controller.showSubtitleSearch(recent.code)
			})
			add(PlaybackChoice(if (recent != null) "Other languages" else "Search online", "Browse all languages") {
				if (controller.currentStreamInfo === source) controller.showSubtitleSearch()
			})
		}
		addAll(installed.drop(3))
		controller.timingChoice()?.let { add(it) }
		add(PlaybackChoice("Appearance", "Size, color, position and weight", page = controller.captionAppearanceMenu()))
	}
	return PlaybackMenu("Subtitles", choices, if (queue.savesSeriesTracks) "Your choice is saved for this series." else null,
		preferredFocus = 1.takeIf { active < 0 && (tracks.isNotEmpty() || canSearch) })
}
