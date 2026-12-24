package org.jellyfin.androidtv.ui.playback

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.media3.common.Player
import timber.log.Timber

internal fun videoSessionState(state: Int, playing: Boolean, requested: Boolean) = when {
	state == Player.STATE_ENDED || state == Player.STATE_IDLE -> PlaybackState.STATE_STOPPED
	playing -> PlaybackState.STATE_PLAYING
	state == Player.STATE_BUFFERING && requested -> PlaybackState.STATE_BUFFERING
	else -> PlaybackState.STATE_PAUSED
}

// The default TV player is separate from the music and experimental Media3 service.
// Use only the active video player's state. No file paths, titles or URLs leave the app.
internal class VideoMediaSession private constructor(
	context: Context,
	private val player: Player,
	private val controller: PlaybackController,
) : Player.Listener {
	private val session = MediaSession(context.applicationContext, "Silkfin video")
	private var released = false
	private var duration = 0L

	companion object {
		@JvmStatic
		fun attach(context: Context, player: Player, controller: PlaybackController): VideoMediaSession? {
			val bridge = try { VideoMediaSession(context, player, controller) } catch (_: RuntimeException) {
				Timber.w("Video controls unavailable on this TV")
				return null
			}
			return try {
				bridge.start()
				bridge
			} catch (_: RuntimeException) {
				bridge.release()
				null
			}
		}
	}

	private fun start() {
		session.setCallback(object : MediaSession.Callback() {
			override fun onPlay() {
				if (!released && controller.isPaused) controller.play(controller.currentPosition)
			}
			override fun onPause() {
				if (!released && player.playWhenReady) {
					controller.pause()
					controller.fragment?.show()
				}
			}
			override fun onStop() {
				if (!released && controller.hasFragment()) controller.endPlayback(true)
			}
			override fun onSeekTo(pos: Long) {
				if (!released && controller.canSeek() && pos in 0..player.duration) controller.seek(pos)
			}
			override fun onRewind() {
				if (!released && controller.canSeek()) controller.rewind()
			}
			override fun onFastForward() {
				if (!released && controller.canSeek()) controller.fastForward()
			}
		})
		player.addListener(this)
	}

	override fun onEvents(player: Player, events: Player.Events) {
		if (released) return
		try {
			val state = videoSessionState(player.playbackState, player.isPlaying, player.playWhenReady)
			if (state == PlaybackState.STATE_STOPPED) {
				if (session.isActive) session.isActive = false
				return
			}
			val length = player.duration.coerceAtLeast(0)
			if (duration != length) {
				duration = length
				session.setMetadata(MediaMetadata.Builder().putLong(MediaMetadata.METADATA_KEY_DURATION, length).build())
			}
			var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
				PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
			if (controller.canSeek()) actions = actions or PlaybackState.ACTION_SEEK_TO or
				PlaybackState.ACTION_REWIND or PlaybackState.ACTION_FAST_FORWARD
			session.setPlaybackState(PlaybackState.Builder().setActions(actions)
				.setState(state, player.currentPosition.coerceAtLeast(0), if (player.isPlaying) player.playbackParameters.speed else 0f)
				.setBufferedPosition(player.bufferedPosition.coerceAtLeast(0)).build())
			if (!session.isActive) session.isActive = true
		} catch (_: RuntimeException) {
			Timber.w("Unable to publish video state")
			release()
		}
	}

	fun release() {
		if (released) return
		released = true
		player.removeListener(this)
		runCatching { session.setCallback(null) }
		runCatching { session.release() }
	}
}
