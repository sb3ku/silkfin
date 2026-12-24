// Modified for Silkfin on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback

import android.content.Context
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Utility class to launch the playback UI for an item.
 */
class PlaybackLauncher(
	private val mediaManager: MediaManager,
	private val videoQueueManager: VideoQueueManager,
	private val navigationRepository: NavigationRepository,
	private val userPreferences: UserPreferences,
) {
	private val BaseItemDto.supportsExternalPlayer
		get() = when (type) {
			BaseItemKind.MOVIE,
			BaseItemKind.EPISODE,
			BaseItemKind.VIDEO,
			BaseItemKind.SERIES,
			BaseItemKind.SEASON,
			BaseItemKind.RECORDING,
			BaseItemKind.TV_CHANNEL,
			BaseItemKind.PROGRAM,
				-> true

			else -> false
		}

	@JvmOverloads
	fun launch(
		context: Context,
		items: List<BaseItemDto>,
		position: Int? = null,
		replace: Boolean = false,
		itemsPosition: Int = 0,
		shuffle: Boolean = false,
	) {
		val isAudio = items.any { it.mediaType == MediaType.AUDIO }

		if (isAudio) {
			mediaManager.playNow(context, items, itemsPosition, shuffle)
			navigationRepository.navigate(Destinations.nowPlaying)
		} else {
			val queue = if (shuffle) items.shuffled() else items
			if (queue.isEmpty()) return
			val begin = { beginVideo(context, queue, position, replace, itemsPosition, shuffle) }
			if (!replace && !shuffle && itemsPosition == 0 && isCinemaStart(queue.first(), position) &&
				showCinemaMode(context, queue.first(), begin)) return
			begin()
		}
	}

	private fun beginVideo(
		context: Context,
		items: List<BaseItemDto>,
		position: Int?,
		replace: Boolean,
		itemsPosition: Int,
		shuffle: Boolean,
	) {
		videoQueueManager.setCurrentVideoQueue(items.toList(), shuffle)
		videoQueueManager.setCurrentMediaPosition(itemsPosition)

		if (userPreferences[UserPreferences.useExternalPlayer] && items.all { it.supportsExternalPlayer }) {
			context.startActivity(ActivityDestinations.externalPlayer(context, position?.milliseconds ?: Duration.ZERO))
		} else if (userPreferences[UserPreferences.playbackRewriteVideoEnabled]) {
			val destination = Destinations.videoPlayerNew(position)
			navigationRepository.navigate(destination, replace)
		} else {
			val destination = Destinations.videoPlayer(position)
			navigationRepository.navigate(destination, replace)
		}
	}
}
