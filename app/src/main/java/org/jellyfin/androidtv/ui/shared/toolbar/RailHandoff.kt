package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import org.jellyfin.androidtv.ui.requests.DiscoverPreview
import org.jellyfin.androidtv.ui.requests.DiscoverRows
import org.jellyfin.androidtv.ui.requests.LocalRequestAccess
import org.jellyfin.androidtv.ui.requests.RequestAccess
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.home.DrawerBackdrop
import org.jellyfin.androidtv.ui.home.DrawerPreview
import org.jellyfin.androidtv.ui.home.LibraryPreview
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.sdk.model.api.BaseItemDto

// One temporary page, scoped to this selection. Never save it in fragment history.
internal class RailFrame(
	val target: RailTarget,
	val genre: String?,
	val titles: List<BaseItemDto>?,
	val libraries: List<BaseItemDto>,
	val libraryPreview: LibraryPreview? = null,
	val discover: DiscoverPreview? = null,
	val searchAll: Boolean = false,
) {
	val fullPage get() = discover != null || target.page == CinemaPage.Search
	val startInset get() = if (genre == null) 242.5.dp else 441.dp
	var attached by mutableStateOf(false)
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

	fun enterPage(frame: RailFrame?, target: RailTarget) {
		if (frame != null && staged === frame && frame.fullPage && frame.target == target) show(frame)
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

	fun attached(page: CinemaPage, libraryId: String?, genre: String?) {
		current?.takeIf { it.matches(page, libraryId, genre) }?.attached = true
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
			val reduced = SilkfinPrefs.reduceMotion(LocalContext.current)
			val alpha = remember { Animatable(if (entering || reduced) 1f else 0f) }
			LaunchedEffect(entering, reduced) {
				if (entering || reduced) alpha.snapTo(1f) else alpha.animateTo(1f, tween(145))
			}
			val inset = remember { Animatable(1f) }
			val live = liveShelf === frame
			if (entering) LaunchedEffect(frame) {
				// Don't start the motion clock while the destination is still binding.
				withTimeoutOrNull(1800) { snapshotFlow { frame.ready }.first { it } }
				withFrameNanos { }
				if (!live && !reduced) {
					if (frame.fullPage || !frame.titles.isNullOrEmpty()) {
						inset.animateTo(0f, tween(195, easing = LinearOutSlowInEasing))
					}
					if (!frame.fullPage) alpha.animateTo(0f, tween(105))
				}
				dismiss(frame)
			}
			Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }
				.drawWithContent {
					// Keep the menu visible until its replacement draws. Data and
					// artwork can finish loading independently of the compact controls.
					val left = if (frame.attached) 66.5.dp else 201.dp
					clipRect(left = left.toPx()) { this@drawWithContent.drawContent() }
				}.background(CinemaNight).clearAndSetSemantics { }
				.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()) {
				if (frame.fullPage) Box(Modifier.fillMaxSize().pageInset { 148f * inset.value }) {
					val preview = frame.discover
					if (preview == null) SearchPreview(frame.searchAll)
					else CompositionLocalProvider(LocalRequestAccess provides RequestAccess(preview.client)) {
						DiscoverRows(preview.client, remember { FocusRequester() }, FocusRequester.Cancel,
							{}, {}, {}, preview = preview)
					}
				} else {
					DrawerBackdrop(frame)
					Box(Modifier.fillMaxSize().graphicsLayer {
						translationX = (frame.startInset - 87.dp).toPx() * inset.value
					}) { DrawerPreview(frame, 87.dp) }
				}
				// Only the preview is read-only. Keep mouse and touch remotes usable on the rail.
				Box(Modifier.matchParentSize().padding(start = if (entering) 0.dp else 201.dp)
					.pointerInput(Unit) {
						awaitPointerEventScope {
							while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
						}
					})
			}
		}
	}
}
