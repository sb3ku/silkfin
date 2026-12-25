package org.jellyfin.androidtv.ui.playback.nextup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID
import kotlin.math.abs

// Use the same end tolerance as a seek to the end. Earlier markers may precede another scene.
internal fun finalCredits(durationMs: Long, endMs: Long) =
	durationMs > 0 && endMs > 0 && abs(durationMs - endMs) <= 100L

/** One clock per pair of queue items, independent of controls being shown and hidden. */
class CreditsCountdown(
	private val from: UUID,
	val next: BaseItemDto,
	val timeoutMs: Int,
) {
	var remainingMs by mutableIntStateOf(timeoutMs)
		private set
	val progress get() = if (timeoutMs > 0) countdownStart(timeoutMs, remainingMs) else 1f
	var dismissed = false
		private set

	fun matches(current: UUID, following: UUID) = current == from && following == next.id

	fun dismiss() { dismissed = true }

	fun elapse(ms: Int, playing: Boolean): Boolean {
		if (!playing || dismissed || remainingMs <= 0 || ms <= 0) return false
		remainingMs = (remainingMs - ms).coerceAtLeast(0)
		return remainingMs == 0
	}
}
