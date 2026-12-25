package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.InteractionTrackerViewModel
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject

internal val LocalCinemaAmbient = compositionLocalOf { false }

internal class HomeAmbient {
	val interactions = MutableStateFlow(0L)
	var visible by mutableStateOf(false)
	var feature by mutableStateOf<BaseItemDto?>(null)
	var ready = false
	private var wakeKey: Key? = null

	fun wake() {
		visible = false
		ready = false
		interactions.value++
	}

	fun handle(event: KeyEvent, activate: (BaseItemDto) -> Unit): Boolean {
		// The click fires on key-up in several Android TV controls. Eat the
		// complete gesture, including long-press repeats, without moving focus.
		if (event.key == wakeKey) {
			if (event.type == KeyEventType.KeyUp) wakeKey = null
			wake()
			return true
		}
		val consumed = visible
		val selection = feature.takeIf {
			consumed && ready && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0 &&
				(event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter)
		}
		if (consumed && event.type == KeyEventType.KeyDown) wakeKey = event.key
		wake()
		if (selection != null) activate(selection)
		return consumed
	}
}

@Composable
internal fun rememberHomeAmbient(item: BaseItemDto?, artworkOnly: Boolean): HomeAmbient? {
	if ((item == null && !artworkOnly) || !LocalWindowInfo.current.isWindowFocused) return null
	val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
	if (lifecycle != Lifecycle.State.RESUMED) return null
	val screensaver by koinInject<InteractionTrackerViewModel>().visible.collectAsState()
	val service = koinInject<BackgroundService>()
	val home by service.homeVisible.collectAsState()
	val backdrops by service.enabled.collectAsState()
	if (screensaver || !home || !backdrops) return null
	val state = remember { HomeAmbient() }
	val current by rememberUpdatedState(item)
	LaunchedEffect(state, item != null, artworkOnly) {
		state.interactions.collectLatest {
			val spotlight = current != null
			delay(if (spotlight) SPOTLIGHT_DELAY_MS else AMBIENT_DELAY_MS)
			service.currentBackground.filterNotNull().first()
			state.feature = current
			state.visible = true
			if (spotlight) {
				// Wake only during the fade. A key held from the browser cannot accidentally play.
				delay(950)
				state.ready = true
				if (artworkOnly) {
					delay(AMBIENT_DELAY_MS - SPOTLIGHT_DELAY_MS - 950)
					state.ready = false
					state.feature = null
				}
			}
		}
	}
	LaunchedEffect(item?.id) {
		if (state.visible && state.feature != null && item?.id != state.feature?.id) state.wake()
	}
	BackHandler(enabled = state.visible) { state.wake() }
	return state
}

@Composable
internal fun CinemaAmbient(state: HomeAmbient, reduced: Boolean, activate: (BaseItemDto) -> Unit) {
	AnimatedVisibility(
		visible = state.visible,
		enter = fadeIn(tween(if (reduced) 0 else 950)),
		exit = fadeOut(tween(if (reduced) 0 else 240)),
	) {
		val service = koinInject<BackgroundService>()
		val artwork by service.currentBackground.collectAsState()
		val blurred by service.blurBackground.collectAsState()
		LaunchedEffect(artwork) { if (artwork == null) state.wake() }
		Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(state) {
			detectTapGestures(onTap = { state.wake() })
		}) {
			Crossfade(artwork, animationSpec = tween(if (reduced) 0 else 1_100), label = "Ambient artwork") { image ->
				if (image != null) {
					val pan = if (reduced) null else rememberInfiniteTransition(label = "Ambient motion").animateFloat(
						initialValue = 0f, targetValue = 1f,
						animationSpec = infiniteRepeatable(tween(42_000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
						label = "Backdrop drift",
					)
					Image(image, null, contentScale = ContentScale.Crop,
						modifier = Modifier.fillMaxSize().graphicsLayer {
							val progress = pan?.value ?: 0f
							scaleX = 1f + .075f * progress
							scaleY = scaleX
							translationX = size.width * .018f * progress
							translationY = -size.height * .01f * progress
						}.then(if (blurred) Modifier.blur(10.dp) else Modifier),
					)
				}
			}
			Box(Modifier.fillMaxSize().background(Color(0x23000000)))
			Crossfade(state.feature, animationSpec = tween(if (reduced) 0 else 480), label = "Spotlight text") { item ->
				if (item != null) SpotlightTitle(item) {
					if (state.ready && state.visible && state.feature?.id == item.id) {
						state.wake()
						activate(item)
					}
				}
			}
		}
	}
}
