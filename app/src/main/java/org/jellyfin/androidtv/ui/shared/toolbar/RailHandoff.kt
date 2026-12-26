package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.home.DrawerPreview
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.sdk.model.api.BaseItemDto

// Only the visible shelf travels across the fragment swap. Never save it in fragment history.
internal class RailFrame(
	val target: RailTarget,
	val genre: String?,
	val titles: List<BaseItemDto>?,
	val libraries: List<BaseItemDto>,
) {
	var ready by mutableStateOf(false)
	fun matches(page: CinemaPage, libraryId: String?, genre: String?) =
		!target.needsPreview(page, libraryId) && this.genre == genre
}

// Right/OK can arrive before the debounce ends. Never carry the previous section into this one.
internal fun RailFrame?.forSelection(target: RailTarget, genre: String?, libraries: List<BaseItemDto>) =
	if (this != null && this.target == target && this.genre == genre) this
	else RailFrame(target, genre, null, libraries)

internal class RailHandoff {
	var current by mutableStateOf<RailFrame?>(null)
		private set

	fun show(frame: RailFrame) { current = frame }

	fun arrived(page: CinemaPage, libraryId: String?, genre: String?) {
		current?.takeIf { it.matches(page, libraryId, genre) }?.ready = true
	}

	fun dismiss(frame: RailFrame? = current) {
		if (current === frame) current = null
	}

	// The outgoing fragment loses focus before its replacement can bind the first card.
	// Keep the preview above both fragments without creating another focus target.
	@Composable
	fun Overlay() {
		val frame = current ?: return
		key(frame) {
			val context = LocalContext.current
			val reduced = SilkfinPrefs.reduceMotion(context)
			val alpha = remember { Animatable(1f) }
			val start = if (frame.genre == null) 242.5f else 441f
			val inset = remember { Animatable(if (reduced) 87f else start) }
			LaunchedEffect(frame) {
				if (!reduced) inset.animateTo(87f, tween(195))
				// This overlay owns the only transition. Reveal the destination as soon as it binds.
				withTimeoutOrNull(1800) { snapshotFlow { frame.ready }.first { it } }
				withFrameNanos { }
				withFrameNanos { }
				if (!reduced) alpha.animateTo(0f, tween(180))
				dismiss(frame)
			}
			Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }
				.background(CinemaNight).clearAndSetSemantics { }) {
				DrawerPreview(frame.titles, frame.target, frame.genre, frame.libraries, 87.dp) { inset.value - 87f }
			}
		}
	}
}
