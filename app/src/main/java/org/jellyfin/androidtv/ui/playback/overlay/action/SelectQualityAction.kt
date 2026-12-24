// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.getQualityProfiles
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.VideoQualityController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod

internal class SelectQualityAction(
	context: Context,
	glue: CustomPlaybackTransportControlGlue,
	userPreferences: UserPreferences,
) : PlaybackMenuAction(context, glue, R.drawable.ic_select_quality, "Playback quality") {
	private val qualityController = VideoQualityController(userPreferences[UserPreferences.maxBitrate], userPreferences)
	private val profiles = getQualityProfiles(context)

	override fun menu(controller: PlaybackController, context: Context): PlaybackMenu {
		val stream = controller.currentStreamInfo
		val video = stream?.mediaSource?.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO }
		val method = when (stream?.playMethod) {
			PlayMethod.DIRECT_PLAY -> "Direct play"
			PlayMethod.DIRECT_STREAM -> "Direct stream"
			PlayMethod.TRANSCODE -> "Transcoding"
			else -> null
		}
		val resolution = if (video?.width != null && video.height != null) "File  ${video.width} × ${video.height}" else null
		val subtitle = listOfNotNull(resolution, method).joinToString("  ·  ").takeIf { it.isNotBlank() }
		return qualityMenu(profiles, qualityController.currentQuality, subtitle) { bitrate ->
			if (qualityController.currentQuality != bitrate && controller.currentStreamInfo === stream) {
				qualityController.currentQuality = bitrate
				controller.refreshStream()
			}
		}
	}
}

internal fun qualityMenu(
	profiles: Map<String, String>,
	active: String,
	subtitle: String?,
	choose: (String) -> Unit,
): PlaybackMenu {
	val choices = profiles.mapValues { (rate, label) ->
		PlaybackChoice(label, selected = rate == active) { choose(rate) }
	}
	val advanced = PlaybackMenu("All bitrate limits", choices.values.toList(), "Applies to this TV until changed.")
	val common = choices.filterKeys { it in setOf("200", "100", "20", "5", active) }
	val options = common.values + PlaybackChoice("Advanced", "All bitrate limits", page = advanced)
	return PlaybackMenu("Playback quality", options, listOfNotNull(subtitle, "Bitrate limit for this TV").joinToString("\n"))
}
