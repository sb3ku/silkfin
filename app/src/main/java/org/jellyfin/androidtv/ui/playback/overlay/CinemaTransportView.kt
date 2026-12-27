package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.KeyEvent.*
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ClockBehavior
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.canSearchSubtitles
import org.jellyfin.androidtv.ui.playback.replayDialogue
import org.jellyfin.androidtv.ui.playback.overlay.TransportButton.*
import org.jellyfin.androidtv.util.apiclient.StreamHelper
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.java.KoinJavaComponent

internal fun hiddenVerticalTarget(down: Boolean, buttons: List<TransportButton>): TransportButton = when {
	!down -> TIMELINE
	CC in buttons -> CC
	AUDIO in buttons -> AUDIO
	else -> TIMELINE
}

internal fun stepPreview(position: Long, duration: Long, direction: Int, repeat: Int): Long {
	val multiplier = when {
		repeat >= 30 -> 6
		repeat >= 10 -> 3
		else -> 1
	}
	return (position + direction * multiplier * SCRUB_STEP).coerceIn(0, (duration - 1).coerceAtLeast(0))
}

// Only Rewind defers its short action. Repeats, delayed key-up and the timer
// all belong to a single press, even when the TV produces no key repeats.
internal class RewindPress(private val key: Int, private val deadline: Long) {
	private var finished = false

	fun finish(code: Int = key, time: Long = deadline, cancelled: Boolean = false): Boolean? {
		if (finished || key != code) return null
		finished = true
		return if (cancelled) null else time >= deadline
	}
}

/** A single Android focus target keeps D-pad navigation independent of the hidden Leanback row.
 * Live TV, the chapter browser and the track dialogs retain their own focus and key handling.
 */
class CinemaTransportView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
	private lateinit var controller: PlaybackController
	private lateinit var glue: CustomPlaybackTransportControlGlue
	private var media by mutableStateOf<TransportMedia?>(null)
	private var visible by mutableStateOf(false)
	private var focus by mutableStateOf(TIMELINE)
	private var position by mutableStateOf(TransportPosition(0, 0, false, 1f))
	private var pending by mutableStateOf<Long?>(null)
	private var rewindPress: RewindPress? = null
	private val replayHold = Runnable { if (rewindPress?.finish() == true) replay() }
	private var resumeOnCancel = false
	private var lastBoundId: String? = null
	private val owner get() = controller.fragment
	val hasPreview get() = visible && focus == TIMELINE && position.duration > 0 &&
		(position.paused || pending != null) && media?.hasStrip(position.time) == true

	init {
		isFocusable = true
		isFocusableInTouchMode = true
		descendantFocusability = FOCUS_BLOCK_DESCENDANTS
		addView(ComposeView(context).apply {
			setContent {
				val item = media
				if (visible && item != null) CinemaPlayer(item, position, focus, hasPreview, pending != null, ::replay, ::choose)
			}
		}, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
	}

	fun bind(controller: PlaybackController, glue: CustomPlaybackTransportControlGlue, item: BaseItemDto) {
		cancelRewind()
		this.controller = controller
		this.glue = glue
		val prefs = KoinJavaComponent.get<UserPreferences>(UserPreferences::class.java)
		val clock = prefs[UserPreferences.clockBehavior]
		val source = controller.currentMediaSource
		val id = "${item.id}/${source?.id}"
		if (lastBoundId != id) {
			lastBoundId = id
			pending = null
			resumeOnCancel = false
			focus = TIMELINE
		}
		media = TransportMedia(context, item, source?.id, clock == ClockBehavior.ALWAYS || clock == ClockBehavior.IN_VIDEO,
			StreamHelper.getSubtitleStreams(source).isNotEmpty() || controller.canSearchSubtitles(),
			StreamHelper.getAudioStreams(source).isNotEmpty())
		if (focus != TIMELINE && focus != BACK && focus !in position.controls(media?.buttons.orEmpty())) focus = TIMELINE
		visibility = View.VISIBLE
		requestFocus()
		refresh()
	}

	fun display(shown: Boolean) {
		if (!shown) {
			cancelRewind()
			cancelPreview()
			focus = TIMELINE
		}
		visible = shown
		if (shown) {
			requestFocus()
			refresh()
		}
	}

	fun refresh() {
		if (!visible || !controller.hasFragment()) return
		val before = hasPreview
		val time = pending ?: controller.currentPosition
		val duration = controller.duration.coerceAtLeast(0L)
		val paused = controller.isPaused && pending == null
		position = TransportPosition(time.coerceIn(0L, duration), duration, controller.isPaused, controller.playbackSpeed,
			restart = paused && controller.canRestart(),
			next = if (paused) controller.pausedNextEpisode else null)
		if ((focus == RESTART && !position.restart) || (focus == NEXT && position.next == null)) focus = PLAY
		if (before != hasPreview) owner.updateSubtitleClearance()
	}

	private fun setButton(button: TransportButton) {
		val before = hasPreview
		if (button != REWIND) cancelRewind()
		focus = button
		if (before != hasPreview) owner.updateSubtitleClearance()
	}

	// Do not seek on each key press. Only OK commits the target; Back cancels without
	// restarting a transcode or changing playback position.
	private fun beginPreview(direction: Int, repeat: Int) {
		if (controller.duration <= 0 || (!controller.isPlaying && !controller.isPaused)) return
		if (pending == null) {
			resumeOnCancel = controller.isPlaying
			if (resumeOnCancel) controller.pause()
		}
		pending = stepPreview(pending ?: controller.currentPosition, controller.duration, direction, repeat)
		refresh()
		owner.setFadingEnabled(true)
	}

	private fun cancelPreview() {
		if (pending == null) return
		pending = null
		if (resumeOnCancel && controller.hasFragment() && controller.isPaused) controller.playPause()
		resumeOnCancel = false
		refresh()
	}

	fun onBack(): Boolean {
		if (!visible) return false
		if (pending != null) cancelPreview() else owner.hide()
		return true
	}

	private fun cancelRewind() {
		removeCallbacks(replayHold)
		rewindPress = null
	}

	override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
		super.onWindowFocusChanged(hasWindowFocus)
		if (!hasWindowFocus) cancelRewind()
	}

	override fun onDetachedFromWindow() {
		cancelRewind()
		super.onDetachedFromWindow()
	}

	private fun replay() {
		cancelRewind()
		if (visible && controller.hasFragment() && owner.isResumed && pending == null &&
			media?.item?.id == controller.currentlyPlayingItem?.id) controller.replayDialogue()
	}

	private fun choose(button: TransportButton) {
		if (!controller.hasFragment()) return
		val target = pending
		if (target != null && button != TIMELINE && button != PLAY) cancelPreview()
		setButton(button)
		when (button) {
			BACK -> owner.closePlayer()
			CHAPTERS -> {
				owner.hide()
				owner.showChapterSelector()
			}
			PLAY, TIMELINE -> {
				if (target == null) controller.playPause()
				else {
					pending = null
					resumeOnCancel = false
					controller.seek(target)
				}
				refresh()
				owner.setFadingEnabled(true)
			}
			NEXT -> {
				val expected = position.next
				if (expected != null && controller.pausedNextEpisode?.id == expected.id &&
					media?.item?.id == controller.currentlyPlayingItem?.id) {
					owner.hide()
					controller.next()
				} else refresh()
			}
			REWIND, FORWARD -> {
				if (controller.duration > 0 && controller.canReplay()) {
					controller.seek(stepPreview(controller.currentPosition, controller.duration, if (button == REWIND) -1 else 1, 0))
					refresh()
				}
			}
			else -> glue.openCinemaMenu(button.icon, this)
		}
	}

	private fun move(code: Int, repeat: Int) {
		val controls = position.controls(media?.buttons ?: return)
		if (code == KEYCODE_DPAD_LEFT || code == KEYCODE_DPAD_RIGHT) {
			val direction = if (code == KEYCODE_DPAD_LEFT) -1 else 1
			if (focus == TIMELINE) beginPreview(direction, repeat)
			else if (focus != BACK) controls.getOrNull(controls.indexOf(focus) + direction)?.let(::setButton)
		} else {
			cancelPreview()
			setButton(when {
				focus == BACK -> TIMELINE
				focus == TIMELINE && code == KEYCODE_DPAD_UP -> BACK
				focus == TIMELINE -> PLAY
				else -> TIMELINE
			})
		}
	}

	override fun dispatchKeyEvent(event: KeyEvent): Boolean {
		if (!::controller.isInitialized || !controller.hasFragment()) return super.dispatchKeyEvent(event)
		val code = event.keyCode
		val down = event.action == ACTION_DOWN
		val first = down && event.repeatCount == 0
		if (first) cancelRewind()
		if (first && owner.handleTransientKey(event)) return true
		if (code == KEYCODE_BACK || code == KEYCODE_ESCAPE || code == KEYCODE_BUTTON_B) {
			if (first && !onBack()) owner.closePlayer()
			return true
		}
		if (code == KEYCODE_MEDIA_STOP) {
			if (first) owner.closePlayer()
			return true
		}
		val ok = code == KEYCODE_DPAD_CENTER || code == KEYCODE_ENTER || code == KEYCODE_NUMPAD_ENTER || code == KEYCODE_BUTTON_A
		val arrow = code == KEYCODE_DPAD_UP || code == KEYCODE_DPAD_DOWN || code == KEYCODE_DPAD_LEFT || code == KEYCODE_DPAD_RIGHT
		val rewind = code == KEYCODE_MEDIA_REWIND || code == KEYCODE_BUTTON_L1 || code == KEYCODE_BUTTON_L2
		val forward = code == KEYCODE_MEDIA_FAST_FORWARD || code == KEYCODE_BUTTON_R1 || code == KEYCODE_BUTTON_R2
		if (!ok && !arrow && !forward && !rewind && code !in listOf(KEYCODE_MEDIA_PLAY_PAUSE, KEYCODE_MEDIA_PAUSE,
				KEYCODE_MEDIA_PLAY, KEYCODE_CAPTIONS, KEYCODE_MEDIA_AUDIO_TRACK, KEYCODE_MENU, KEYCODE_MEDIA_NEXT, KEYCODE_MEDIA_PREVIOUS))
			return super.dispatchKeyEvent(event)
		if (ok && event.action == ACTION_UP) {
			val held = rewindPress?.finish(code, event.eventTime, event.isCanceled)
			cancelRewind()
			if (held != null && visible && focus == REWIND && owner.isResumed) {
				if (held) replay() else choose(REWIND)
			}
			return true
		}
		if (!down || (!first && !arrow && !rewind && !forward)) return true
		val wasVisible = visible
		owner.show()
		owner.setFadingEnabled(true)
		if (!ok && !arrow && pending != null) cancelPreview()
		when {
			ok && focus == REWIND -> {
				val timeout = ViewConfiguration.getLongPressTimeout().toLong()
				rewindPress = RewindPress(code, event.eventTime + timeout)
				postDelayed(replayHold, timeout)
			}
			ok -> choose(focus)
			!wasVisible && (code == KEYCODE_DPAD_UP || code == KEYCODE_DPAD_DOWN) -> {
				val target = hiddenVerticalTarget(code == KEYCODE_DPAD_DOWN, media?.buttons.orEmpty())
				if (target == TIMELINE || !first) setButton(TIMELINE) else choose(target)
			}
			arrow -> move(code, event.repeatCount)
			rewind -> controller.rewind()
			forward -> controller.fastForward()
			code == KEYCODE_MEDIA_NEXT -> if (controller.hasNextItem()) controller.next()
			code == KEYCODE_MEDIA_PREVIOUS -> if (controller.hasPreviousItem()) controller.prev()
			code == KEYCODE_MEDIA_PAUSE -> if (!controller.isPaused) choose(TIMELINE)
			code == KEYCODE_MEDIA_PLAY -> if (controller.isPaused) choose(TIMELINE)
			code == KEYCODE_MEDIA_PLAY_PAUSE -> choose(TIMELINE)
			code == KEYCODE_MENU -> choose(MORE)
			code == KEYCODE_CAPTIONS && media?.buttons?.contains(CC) == true -> choose(CC)
			code == KEYCODE_MEDIA_AUDIO_TRACK && media?.buttons?.contains(AUDIO) == true -> choose(AUDIO)
		}
		return true
	}
}
