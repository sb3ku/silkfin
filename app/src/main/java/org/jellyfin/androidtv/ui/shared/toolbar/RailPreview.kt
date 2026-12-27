package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.activity.compose.LocalActivity
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.util.speech.rememberSpeechRecognizerAvailability
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.home.DrawerPreview
import org.jellyfin.androidtv.ui.home.drawerFrame
import org.jellyfin.androidtv.ui.home.DrawerBackdrop
import org.jellyfin.androidtv.ui.requests.DiscoverPreview
import org.jellyfin.androidtv.ui.requests.LocalRequestAccess
import org.jellyfin.androidtv.ui.search.composable.SearchTextInput
import org.jellyfin.sdk.model.api.BaseItemDto

internal fun RailFrame.visibleWhileLoading(previous: RailFrame?, expired: Boolean): RailFrame =
	if (titles == null && !expired && previous != null) previous else this

internal fun visiblePreview(shown: Pair<RailTarget, String?>?, personal: Boolean) =
	if (personal) RailTarget(CinemaPage.Personal) to null else shown

@Composable
internal fun RailPreview(
	target: RailTarget, libraries: List<BaseItemDto>, genre: String?, reduced: Boolean,
	personal: Boolean, onFrame: (RailFrame?) -> Unit, libraryPanel: @Composable () -> Unit,
) {
	// Keep the last preview mounted while the D-pad repeats. Only the settled
	// destination gets a new composition, and Right/OK still use live focus.
	var shown by remember { mutableStateOf<Pair<RailTarget, String?>?>(null) }
	LaunchedEffect(target, genre, personal) {
		if (!personal) delay(125)
		shown = target to genre
	}
	val visible = visiblePreview(shown, personal) ?: return
	val fade = remember { Animatable(if (reduced) 1f else 0f) }
	LaunchedEffect(reduced) {
		if (reduced) fade.snapTo(1f) else fade.animateTo(1f, tween(145))
	}
	// Switching libraries used to remove the old artwork, draw a loading screen,
	// then immediately replace it with a new cover. Retain the old frame only
	// during a short fetch. The live menu selection still owns Right and OK.
	val library = if (visible.first.page == CinemaPage.Library) {
		val next = key(visible) { drawerFrame(visible.first, visible.second, libraries) }
		var previous by remember(libraries) { mutableStateOf<RailFrame?>(null) }
		var expired by remember(next) { mutableStateOf(false) }
		LaunchedEffect(next) {
			if (next.titles == null) {
				delay(180)
				expired = true
			} else previous = next
		}
		if (next.titles == null && previous == null && !expired) return
		next.visibleWhileLoading(previous, expired)
	} else null
	// Keep the current page visible for a fast first response instead of
	// inserting a one-frame loading panel before each library preview.
	val displayed = library?.target ?: visible.first
	key(displayed, visible.second) {
		if (displayed.page == CinemaPage.Personal) {
			val inset = animateFloatAsState(if (personal) 0f else 201f,
				tween(if (reduced) 0 else 195, easing = LinearOutSlowInEasing), label = "My Library")
			Box(Modifier.fillMaxSize().zIndex(1f)
				.graphicsLayer { alpha = fade.value }.drawWithContent {
					clipRect(left = inset.value.dp.toPx()) { this@drawWithContent.drawContent() }
				}.background(CinemaNight)) {
				Box(Modifier.fillMaxSize().pageInset { inset.value }) { libraryPanel() }
			}
		} else RailPreviewContent(displayed, libraries, visible.second, library, { fade.value }, onFrame)
	}
}

@Composable
private fun RailPreviewContent(
	target: RailTarget, libraries: List<BaseItemDto>, genre: String?, library: RailFrame?, opacity: () -> Float,
	onFrame: (RailFrame?) -> Unit,
) {
	val client = LocalRequestAccess.current.client
	val handoff = (LocalActivity.current as? org.jellyfin.androidtv.ui.browsing.MainActivity)?.railHandoff
	val frame = when (target.page) {
		CinemaPage.Requests, CinemaPage.Search -> remember(target, client) {
			RailFrame(target, null, null, libraries,
				discover = client?.takeIf { target.page == CinemaPage.Requests }?.let { DiscoverPreview(it) },
				searchAll = client != null)
		}
		else -> library ?: drawerFrame(target, genre, libraries)
	}
	DisposableEffect(frame) {
		onFrame(frame)
		onDispose { onFrame(null) }
	}
	val staged = frame.fullPage || (frame.libraryPreview != null && !frame.titles.isNullOrEmpty())
	if (handoff != null && staged) {
		// The same read-only layer survives fragment replacement.
		LifecycleResumeEffect(frame, handoff) {
			handoff.stage(frame)
			onPauseOrDispose { handoff.unstage(frame) }
		}
		return
	}
	Box(Modifier.fillMaxSize().graphicsLayer { alpha = opacity() }.background(CinemaNight)
		.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup().clearAndSetSemantics { }) {
		DrawerBackdrop(frame)
		DrawerPreview(frame, frame.startInset)
		Box(Modifier.matchParentSize().pointerInput(Unit) {
			awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
		})
	}
}

internal fun Modifier.pageInset(inset: () -> Float) = graphicsLayer {
	transformOrigin = TransformOrigin(0f, .5f)
	translationX = inset().dp.toPx()
	scaleX = 1f - translationX / size.width.coerceAtLeast(1f)
	scaleY = scaleX
}

@Composable
internal fun SearchPreview(searchAll: Boolean) {
	Column(Modifier.fillMaxSize().padding(start = 88.dp, top = 32.dp, end = 56.dp)) {
		Text("Search", color = CinemaText, fontSize = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.6).sp)
		Spacer(Modifier.height(20.dp))
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
			// Reserve the same space without creating a speech recognizer during hover.
			if (rememberSpeechRecognizerAvailability()) Icon(ImageVector.vectorResource(R.drawable.ic_microphone),
				null, Modifier.size(48.dp).padding(13.dp), CinemaText)
			SearchTextInput("", {}, {}, Modifier.weight(1f),
				placeholder = if (searchAll) "Search library & Seerr" else "Search your library")
		}
		if (searchAll) Text("Type to browse your library. Submit a title to include Seerr results.",
			Modifier.padding(top = 20.dp), color = CinemaMuted, fontSize = 14.sp)
	}
}
