// Modified for Silkfin on 2026-12-25. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.NextUpBehavior
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.availableForQueue
import org.jellyfin.androidtv.ui.playback.episodeGap
import org.jellyfin.androidtv.ui.playback.nextup.CreditsCountdown
import org.jellyfin.androidtv.ui.playback.nextup.EpisodeEndCard
import org.jellyfin.androidtv.ui.playback.nextup.EpisodePlayAction
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.koin.compose.koinInject
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.androidtv.ui.playback.segment.SkipPrompt

class SkipOverlayView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
	defStyle: Int = 0
) : AbstractComposeView(context, attrs, defStyle) {
	private var prompts = emptyList<SkipPrompt>()
	private var current: SkipPrompt? by mutableStateOf(null)
	private var dismissed by mutableStateOf(false)
	var skipUiEnabled by mutableStateOf(true)
	val visible get() = skipUiEnabled && current != null && !dismissed
	private var offer by mutableStateOf<CreditsCountdown?>(null)
	private var player: PlaybackController? = null

	internal fun replacePrompts(items: List<SkipPrompt>) {
		prompts = items
		offer = null
		player = null
		current = null
		dismissed = false
	}

	// Track the actual player position, including resume and seek into or out of an intro.
	fun setCurrentPositionMs(position: Long, controller: PlaybackController?) {
		player = controller
		val next = prompts.firstOrNull {
			it.contains(position) || (offer != null && it == current && position in it.startMs until it.endMs)
		}
		val timer = if (next?.type == MediaSegmentType.OUTRO) controller?.creditsFor(next.endMs) else null
		if (current != next || offer !== timer) {
			current = next
			offer = timer
			dismissed = timer?.dismissed == true
		}
	}

	fun dismissPrompt() {
		offer?.dismiss()
		dismissed = true
	}

	fun confirmPrompt(controller: PlaybackController) {
		val action = current ?: return
		if (!visible || player !== controller) return
		val timer = offer
		if (timer != null) {
			if (controller.playFromCredits(timer, action.startMs, action.endMs)) dismissed = true
		} else if (controller.duration > 0) {
			dismissed = true
			controller.seek(action.endMs, true)
		}
	}

	@Composable
	override fun Content() {
		val action = current
		val timer = offer
		val lifecycle = LocalLifecycleOwner.current.lifecycle
		// Sidecar subtitles share this corner with chapter prompts and the end card.
		LaunchedEffect(visible, player) {
			player?.fragment?.takeIf { it.view != null }?.updateSubtitleClearance()
		}
		LaunchedEffect(action, visible, timer, lifecycle) {
			if (!visible || action == null) return@LaunchedEffect
			if (timer == null) {
				delay(MediaSegmentRepository.AskToSkipAutoHideDuration)
				if (current == action) dismissed = true
				return@LaunchedEffect
			}
			lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				var previous = SystemClock.elapsedRealtime()
				while (timer.remainingMs > 0) {
					delay(40)
					val controller = player ?: break
					if (!visible || offer !== timer || current != action) break
					val now = SystemClock.elapsedRealtime()
					val ready = controller.canAdvanceCredits(timer, action.startMs, action.endMs)
					if (timer.elapse((now - previous).coerceIn(0, 200).toInt(), ready)) {
						confirmPrompt(controller)
						break
					}
					previous = now
				}
			}
		}
		Box(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 38.dp), contentAlignment = Alignment.BottomEnd) {
			val reduced = remember { SilkfinPrefs.reduceMotion(context) }
			val distance = with(LocalDensity.current) { 12.dp.roundToPx() }
			val enter = if (reduced) EnterTransition.None else fadeIn(tween(160)) + slideInHorizontally(tween(190)) { distance }
			val exit = if (reduced) ExitTransition.None else fadeOut(tween(120)) + slideOutHorizontally(tween(120)) { distance / 2 }
			AnimatedVisibility(visible, enter = enter, exit = exit) {
				if (timer != null) {
					val next = timer.next
					val extended = koinInject<UserPreferences>()[UserPreferences.nextUpBehavior] == NextUpBehavior.EXTENDED
					val image = if (extended) next.itemImages[ImageType.PRIMARY] ?: next.cinemaCardImage(true) else null
					EpisodeEndCard(next, image, SilkfinPrefs.hideEpisode(context, next), backHint = true) {
						EpisodePlayAction(progress = { timer.progress })
					}
				} else if (action != null) SkipLabel(action.label)
			}
		}
	}
}

// Never advertise a different series or an episode after a gap during the credits.
internal fun creditsEpisode(current: BaseItemDto?, next: BaseItemDto?): BaseItemDto? {
	if (current?.type != BaseItemKind.EPISODE || next?.type != BaseItemKind.EPISODE ||
		current.seriesId == null || current.seriesId != next.seriesId || episodeGap(current, next) != null ||
		current.id == next.id || !next.availableForQueue()) return null
	val season = current.parentIndexNumber?.takeIf { it > 0 } ?: return null
	val last = current.indexNumber?.takeIf { it > 0 } ?: return null
	return next.takeIf {
		(it.parentIndexNumber == season && it.indexNumber == maxOf(last, current.indexNumberEnd ?: last) + 1) ||
			(it.parentIndexNumber == season + 1 && it.indexNumber == 1)
	}
}

@Composable
private fun SkipLabel(label: String) {
	val ink = Color(0xff141416)
	Row(
		modifier = Modifier.shadow(7.dp, CircleShape)
			.background(CinemaIvory, CircleShape)
			.padding(horizontal = 18.dp, vertical = 10.dp),
		horizontalArrangement = Arrangement.spacedBy(9.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Icon(painterResource(R.drawable.btr_skip), null, Modifier.size(17.dp), tint = ink)
		Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
	}
}
