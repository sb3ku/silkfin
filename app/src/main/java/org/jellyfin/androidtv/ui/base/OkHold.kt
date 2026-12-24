package org.jellyfin.androidtv.ui.base

import android.view.KeyEvent

/** Only the original key on the same remote can complete a hold. Time alone never confirms. */
internal class OkHold(private val key: Int, private val device: Int, val downTime: Long) {
	var closed = false
		private set

	fun cancel() {
		closed = true
	}

	fun release(key: Int, device: Int, downTime: Long, eventTime: Long, canceled: Boolean): Boolean {
		val valid = !closed && !canceled && key == this.key && device == this.device &&
			downTime == this.downTime && eventTime - downTime in DurationMs until ExpireMs
		cancel()
		return valid
	}

	companion object {
		const val DurationMs = 3_000L
		const val ExpireMs = 10_000L

		fun accepts(key: Int) = when (key) {
			KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> true
			else -> false
		}
	}
}
