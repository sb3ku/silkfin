package org.jellyfin.androidtv.ui.base

import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent

// Never turn a previous screen's key-up, a held key or an interrupted press into an immediate download.
internal class FreshOk {
	private var press: Triple<Int, Int, Long>? = null

	fun down(key: Int, device: Int, time: Long, repeat: Boolean) {
		press = if (repeat) null else Triple(key, device, time)
	}

	fun reset() { press = null }

	fun release(key: Int, device: Int, time: Long, cancelled: Boolean): Boolean {
		val valid = !cancelled && press == Triple(key, device, time)
		reset()
		return valid
	}
}

@Composable
internal fun Modifier.freshOk(enabled: Boolean = true, onClick: () -> Unit): Modifier {
	val press = remember { FreshOk() }
	return this.onFocusChanged { if (!it.isFocused) press.reset() }.onPreviewKeyEvent {
		val key = it.nativeKeyEvent
		if (!OkHold.accepts(key.keyCode)) {
			press.reset()
			return@onPreviewKeyEvent false
		}
		when (key.action) {
			AndroidKeyEvent.ACTION_DOWN -> press.down(key.keyCode, key.deviceId, key.downTime, key.repeatCount != 0 || !enabled)
			AndroidKeyEvent.ACTION_UP -> {
				val elapsed = key.eventTime - key.downTime
				val cancelled = !enabled || key.isCanceled || elapsed !in 0L until ViewConfiguration.getLongPressTimeout().toLong()
				if (press.release(key.keyCode, key.deviceId, key.downTime, cancelled)) onClick()
			}
			else -> press.reset()
		}
		true
	}
}
