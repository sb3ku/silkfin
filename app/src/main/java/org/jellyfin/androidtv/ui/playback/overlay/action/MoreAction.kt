package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.VideoSpeedController
import org.jellyfin.androidtv.ui.playback.infoMenu
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentAction
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.koin.android.ext.android.inject

internal fun restartMenu(restart: () -> Unit) = PlaybackMenu("Start over?", listOf(
	PlaybackChoice("Cancel"),
	PlaybackChoice("Restart", "Play from the beginning", select = restart),
))

internal class RestartAction(context: Context, glue: CustomPlaybackTransportControlGlue) :
	PlaybackMenuAction(context, glue, R.drawable.wave_restart, "Restart") {
	override fun menu(controller: PlaybackController, context: Context): PlaybackMenu? {
		val source = controller.currentStreamInfo ?: return null
		if (!controller.canRestart()) return null
		return restartMenu {
			if (controller.hasFragment() && controller.currentStreamInfo === source && controller.canRestart()) {
				controller.fragment?.hide()
				controller.seek(0L)
			}
		}
	}
}

internal class MoreAction(
	context: Context,
	private val glue: CustomPlaybackTransportControlGlue,
	controller: PlaybackController,
) : PlaybackMenuAction(context, glue, R.drawable.ic_more, "More") {
	private val speed = VideoSpeedController(controller)

	override fun menu(controller: PlaybackController, context: Context): PlaybackMenu {
		val size = PlaybackMenu("Picture size", ZoomMode.entries.map { mode ->
			val detail = when (mode) {
				ZoomMode.FIT -> "Keep the original proportions"
				ZoomMode.AUTO_CROP -> "May cut off edges or captions"
				ZoomMode.STRETCH -> "Fill the screen by changing proportions"
			}
			PlaybackChoice(context.getString(mode.nameRes), detail, controller.zoomMode == mode) {
				controller.setZoom(mode)
			}
		})
		if (controller.isLiveTv) return size
		val speedPage = speedMenu(controller.playbackSpeed) {
			speed.currentSpeed = it
			glue.speedChanged()
		}
		val segments by controller.fragment.inject<MediaSegmentRepository>()
		val queue by controller.fragment.inject<VideoQueueManager>()
		val source = controller.currentStreamInfo
		return PlaybackMenu("More", buildList {
			add(queue.sleepTimer.menu(controller.currentlyPlayingItem?.type == BaseItemKind.EPISODE))
			val info = controller.infoMenu()
			add(PlaybackChoice(info.title, info.choices.first().detail, page = info))
			for (page in listOf(speedPage, size, skipMenu(segments, MediaSegmentType.INTRO), skipMenu(segments, MediaSegmentType.OUTRO))) {
				add(PlaybackChoice(page.title, page.choices.firstOrNull { it.selected }?.title, page = page))
			}
			if (queue.hasSeriesTracks) {
				add(PlaybackChoice("Reset series tracks", "Use default audio and subtitles next time") {
					if (controller.currentStreamInfo === source) queue.forgetSeriesTracks()
				})
			}
			if (controller.hasPreviousItem()) add(PlaybackChoice("Previous item") { controller.prev() })
			if (controller.hasNextItem()) add(PlaybackChoice("Next item") { controller.next() })
		})
	}
}

internal fun speedMenu(active: Float, choose: (VideoSpeedController.SpeedSteps) -> Unit): PlaybackMenu {
	val speeds = VideoSpeedController.SpeedSteps.entries.map { step ->
		val label = if (step.speed == 1f) "Normal  ·  1×" else step.speed.toString().removeSuffix(".0") + "×"
		PlaybackChoice(label, selected = step.speed == active) { choose(step) }
	}
	return PlaybackMenu("Playback speed", speeds)
}

internal fun skipMenu(repository: MediaSegmentRepository, type: MediaSegmentType): PlaybackMenu {
	val active = repository.getDefaultSegmentTypeAction(type)
	val modes = listOf(
		MediaSegmentAction.NOTHING to "Keep playing",
		MediaSegmentAction.ASK_TO_SKIP to "Show skip button",
		MediaSegmentAction.SKIP to "Skip automatically",
	)
	return PlaybackMenu(
		title = if (type == MediaSegmentType.INTRO) "Intros" else "Credits",
		subtitle = "From the next video. Chapter names alone never trigger automatic skips.",
		choices = modes.map { (action, label) ->
			PlaybackChoice(label, selected = active == action) { repository.setDefaultSegmentTypeAction(type, action) }
		},
	)
}
