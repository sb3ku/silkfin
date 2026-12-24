package org.jellyfin.androidtv.ui.requests

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.OkHold
import org.jellyfin.androidtv.ui.base.Text

internal val RequestActionPadding = 25.dp

internal enum class CleanupScope(val label: String) {
	RequestOnly("Delete request only"),
	WithRadarr("Remove from Seerr + Radarr"),
}

// One press owns its own tickets. A late reply cannot arm another button or a later press.
internal class CleanupHold(val target: CleanupScope, key: Int, device: Int, val downTime: Long) {
	private val hold = OkHold(key, device, downTime)
	private var ticket: String? = null
	val ready get() = ticket != null

	suspend fun verify(call: suspend (step: String, ticket: String?) -> CleanupReply) {
		val preview = call("Preview", null)
		check(!preview.ticket.isNullOrBlank())
		if (hold.closed) return
		val result = if (target == CleanupScope.WithRadarr) {
			val next = call("Confirm", preview.ticket)
			check(!next.ticket.isNullOrBlank() && next.ticket != preview.ticket && next.downloading == preview.downloading)
			next
		} else preview
		if (!hold.closed) ticket = result.ticket
	}

	fun cancel() {
		hold.cancel()
		ticket = null
	}

	fun release(target: CleanupScope, key: Int, device: Int, downTime: Long, eventTime: Long, canceled: Boolean): String? {
		val valid = hold.release(key, device, downTime, eventTime, canceled) && target == this.target
		val result = if (valid) ticket else null
		cancel()
		return result
	}
}

@Composable
internal fun RequestCleanupActions(
	item: RequestTitle,
	client: RequestsClient,
	safe: FocusRequester,
	onCancel: () -> Unit,
	onCommit: (CleanupScope, String) -> Unit,
	onFailure: (String) -> Unit,
) = key(item.id, client) {
	val owner = LocalLifecycleOwner.current
	val window = LocalWindowInfo.current
	var focused by remember { mutableStateOf<CleanupScope?>(null) }
	var hold by remember { mutableStateOf<CleanupHold?>(null) }
	val fill = remember { mutableFloatStateOf(0f) }
	var full by remember { mutableStateOf(false) }
	var waiting by remember { mutableStateOf(false) }
	fun reset() {
		hold?.cancel()
		hold = null
		full = false
		waiting = false
		fill.floatValue = 0f
	}
	LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { reset() }
	val inWindow = window.isWindowFocused
	LaunchedEffect(inWindow) { if (!inWindow) reset() }
	DisposableEffect(Unit) { onDispose { hold?.cancel() } }

	val current = hold
	if (current != null) {
		// Network checks run during the gesture. They cannot execute a removal on their own.
		LaunchedEffect(current) {
			delay(180)
			try {
				current.verify { step, ticket ->
					client.cleanup(item, current.target == CleanupScope.WithRadarr, step, ticket)
				}
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (error: Exception) {
				if (hold === current) {
					reset()
					onFailure((error as? CleanupFailure)?.message ?: "Couldn’t verify this request. Nothing was removed.")
				}
			}
		}
		LaunchedEffect(current) {
			while (hold === current) {
				withFrameNanos {
					if (hold !== current) return@withFrameNanos
					val elapsed = SystemClock.uptimeMillis() - current.downTime
					if (elapsed !in 0L until OkHold.ExpireMs || !window.isWindowFocused) {
						reset()
						return@withFrameNanos
					}
					full = elapsed >= OkHold.DurationMs && current.ready
					waiting = elapsed >= OkHold.DurationMs && !current.ready
					fill.floatValue = (elapsed.toFloat() / OkHold.DurationMs).coerceIn(0f, if (current.ready) 1f else 0.94f)
				}
			}
		}
	}

	fun keyInput(target: CleanupScope, event: KeyEvent): Boolean {
		val ok = OkHold.accepts(event.keyCode)
		if (!ok || focused != target || !window.isWindowFocused || owner.lifecycle.currentState != Lifecycle.State.RESUMED ||
			event.isCanceled || SystemClock.uptimeMillis() - event.downTime !in 0L until OkHold.ExpireMs) {
			reset()
			return ok
		}
		when (event.action) {
			KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
				reset()
				hold = CleanupHold(target, event.keyCode, event.deviceId, event.downTime)
			}
			KeyEvent.ACTION_UP -> {
				val ticket = hold?.release(target, event.keyCode, event.deviceId, event.downTime, event.eventTime, event.isCanceled)
				reset()
				if (ticket != null) onCommit(target, ticket)
			}
			else -> reset()
		}
		return true
	}

	val warning = when (focused) {
		CleanupScope.WithRadarr -> "Stops any download and deletes unfinished files"
		CleanupScope.RequestOnly -> "Downloads and library files stay untouched"
		null -> null
	}
	val instruction = when {
		waiting -> "Checking request…"
		full -> if (focused == CleanupScope.WithRadarr) "Release OK to remove" else "Release OK to delete"
		else -> "Press and hold OK for 3 seconds"
	}
	Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
		Row(Modifier.fillMaxWidth().heightIn(min = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
			if (warning != null) Text(warning, Modifier.weight(1f), color = CinemaMuted, fontSize = 12.sp)
			if (focused != null) Text(instruction, color = CinemaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
		}
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			RequestButton("Cancel", Modifier.focusRequester(safe), onClick = onCancel)
			Spacer(Modifier.weight(1f))
			for (target in CleanupScope.entries) {
				if (target == CleanupScope.WithRadarr && (item.isSeries || !item.canRemoveFromRadarr)) continue
				RequestButton(
					target.label,
					modifier = Modifier.onFocusChanged {
						if (it.isFocused) focused = target
						else if (focused == target) focused = null
						if (!it.isFocused && hold?.target == target) reset()
					}.onPreviewKeyEvent { keyInput(target, it.nativeKeyEvent) }
						.semantics { stateDescription = listOfNotNull(instruction, warning).joinToString(". ") },
					icon = if (target == CleanupScope.RequestOnly) R.drawable.btr_status_deleted else R.drawable.btr_unlink,
					holdProgress = { if (hold?.target == target) fill.floatValue else 0f },
					// Ordinary clicks never delete, including synthetic accessibility clicks.
					onClick = {},
				)
			}
		}
	}
}
