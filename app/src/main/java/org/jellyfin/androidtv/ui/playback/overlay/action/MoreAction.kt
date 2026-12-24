package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.VideoSpeedController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue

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
		return PlaybackMenu("More", buildList {
			for (page in listOf(speedPage, size)) {
				add(PlaybackChoice(page.title, page.choices.firstOrNull { it.selected }?.title, page = page))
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
