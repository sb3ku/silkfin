package org.jellyfin.androidtv.ui.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.RenderersFactory
import org.jellyfin.androidtv.ui.playback.overlay.action.PlaybackChoice
import org.jellyfin.androidtv.ui.playback.overlay.action.PlaybackMenu
import java.util.Locale
import java.util.UUID

/** Positive delay displays captions later. Only the text renderer sees the shifted clock. */
internal class CaptionTiming {
	private var owner: UUID? = null
	@Volatile var delayMs = 0
		private set

	fun bind(item: UUID?) {
		if (owner != item) delayMs = 0
		owner = item
	}

	fun adjust(amount: Int) {
		delayMs = if (amount == 0) 0 else (delayMs + amount).coerceIn(-10_000, 10_000)
	}

	fun renderTimeUs(positionUs: Long) = positionUs - delayMs * 1_000L

	@OptIn(UnstableApi::class)
	fun wrap(factory: RenderersFactory) = RenderersFactory { handler, video, audio, text, metadata ->
		factory.createRenderers(handler, video, audio, text, metadata).also { outputs ->
			for ((index, output) in outputs.withIndex()) {
				if (output.trackType != C.TRACK_TYPE_TEXT) continue
				outputs[index] = object : ForwardingRenderer(output) {
					override fun render(positionUs: Long, elapsedRealtimeUs: Long) =
						super.render(renderTimeUs(positionUs), elapsedRealtimeUs)

					override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long) =
						super.getDurationToProgressUs(renderTimeUs(positionUs), elapsedRealtimeUs)
				}
			}
		}
	}
}

internal fun timingLabel(delayMs: Int) = when (delayMs) {
	0 -> "In sync"
	else -> String.format(Locale.ENGLISH, "%.1f s %s", kotlin.math.abs(delayMs) / 1000f, if (delayMs < 0) "earlier" else "later")
}

internal fun CaptionTiming.menu(current: () -> Boolean): PlaybackMenu {
	val choices = listOf("Earlier   −0.1 s" to -100, "Later   +0.1 s" to 100,
		"Earlier   −1 s" to -1000, "Later   +1 s" to 1000, "Reset" to 0)
	return PlaybackMenu(
		title = "Subtitle timing",
		subtitle = "${timingLabel(delayMs)}   ·   This video only",
		choices = choices.map { (label, amount) ->
			PlaybackChoice(label, adjust = {
				if (current()) adjust(amount)
				menu(current)
			})
		},
	)
}

internal fun PlaybackController.timingChoice(): PlaybackChoice? {
	val source = currentStreamInfo ?: return null
	if (burningSubs || shouldBurnInSubtitles(source.playMethod)) return null
	val timing = mVideoManager?.captionTiming ?: return null
	return PlaybackChoice("Subtitle timing", timingLabel(timing.delayMs), page = timing.menu { currentStreamInfo === source })
}
