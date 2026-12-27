package org.jellyfin.androidtv.ui.shared.toolbar

import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnPreDraw
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.home.DrawerBackdrop
import org.jellyfin.androidtv.ui.home.DrawerPreview
import org.jellyfin.androidtv.ui.home.LibraryPreview
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.sdk.model.api.BaseItemDto

private const val SLIDE_MS = 165L

// One temporary page, scoped to this selection. Never save it in fragment history.
internal class RailFrame(
	val target: RailTarget,
	val genre: String?,
	val titles: List<BaseItemDto>?,
	val libraries: List<BaseItemDto>,
	val libraryPreview: LibraryPreview? = null,
) {
	val startInset get() = if (genre == null) 242.5.dp else 441.dp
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

	private var staged by mutableStateOf<RailFrame?>(null)
	val overlay get() = current ?: staged
	// A mounted preview and the first live shelf use the same geometry. Leave
	// the former still while Leanback binds, then move only the focused shelf.
	private var mounted = false
	val liveShelf get() = current?.takeIf { mounted }

	fun stage(frame: RailFrame) {
		if (current == null) staged = frame
	}

	fun unstage(frame: RailFrame) {
		if (staged === frame) staged = null
	}

	fun show(frame: RailFrame, profile: String? = null) {
		mounted = staged === frame && frame.libraryPreview?.freshFor(profile) == true
		current = frame
		staged = null
	}

	fun clear() {
		staged = null
		current = null
	}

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
		val frame = overlay ?: return
		val entering = current === frame
		key(frame) {
			val context = LocalContext.current
			val reduced = SilkfinPrefs.reduceMotion(context)
			val alpha = remember { Animatable(1f) }
			val live = liveShelf === frame
			val slide = entering && !live && !reduced && !frame.titles.isNullOrEmpty()
			val distance = with(LocalDensity.current) { (frame.startInset - 87.dp).toPx() }
			val started = remember { CompletableDeferred<Unit>() }
			if (entering) LaunchedEffect(frame) {
				withTimeoutOrNull(1800) {
					if (slide) {
						started.await()
						delay(SLIDE_MS)
					}
					snapshotFlow { frame.ready }.first { it }
				}
				withFrameNanos { }
				if (!live && !reduced) alpha.animateTo(0f, tween(105))
				dismiss(frame)
			}
			Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }
				.drawWithContent {
					// Leave the live sidebar uncovered until Right or OK commits the page.
					if (entering) drawContent()
					else clipRect(left = 201.dp.toPx()) { this@drawWithContent.drawContent() }
				}.background(CinemaNight).clearAndSetSemantics { }) {
				DrawerBackdrop(frame)
				if (!slide) DrawerPreview(frame, if (entering && (!live || reduced)) 87.dp else frame.startInset)
				else AndroidView(
					modifier = Modifier.fillMaxSize(),
					factory = { host ->
						// A single native transform can run on RenderThread while the main
						// thread binds Leanback. No per-frame layout or animator callbacks.
						ComposeView(host).apply {
							importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
							descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
							translationX = distance
							setContent { Box(Modifier.fillMaxSize()) { DrawerPreview(frame, 87.dp) } }
						}
					},
					update = { view ->
						if (entering && !started.isCompleted) {
							fun startSlide() {
								if (!started.complete(Unit)) return
								view.animate().translationX(0f).setDuration(SLIDE_MS)
									.setInterpolator(DecelerateInterpolator()).start()
							}
							if (view.isLaidOut) startSlide() else view.doOnPreDraw { startSlide() }
						}
					},
					onRelease = { it.animate().cancel(); it.disposeComposition() },
				)
			}
		}
	}
}
