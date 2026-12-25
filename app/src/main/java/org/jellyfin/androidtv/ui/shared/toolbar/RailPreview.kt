package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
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
import org.jellyfin.androidtv.ui.home.PersonalLibrary
import org.jellyfin.androidtv.ui.home.drawerItems
import org.jellyfin.androidtv.ui.requests.DiscoverRows
import org.jellyfin.androidtv.ui.requests.LocalRequestAccess
import org.jellyfin.androidtv.ui.search.composable.SearchTextInput
import org.jellyfin.sdk.model.api.BaseItemDto

@Composable
internal fun RailPreview(
	target: RailTarget, libraries: List<BaseItemDto>, genre: String?, reduced: Boolean,
	onFrame: (RailFrame?) -> Unit, shortcuts: @Composable () -> Unit,
) {
	// This composition is keyed by destination. Moving on cancels work for the old section.
	val fade = remember { Animatable(0f) }
	var settled by remember { mutableStateOf(false) }
	LaunchedEffect(Unit) {
		delay(125)
		settled = true
		if (reduced) fade.snapTo(1f) else fade.animateTo(1f, tween(145))
	}
	if (!settled) return
	val client = LocalRequestAccess.current.client
	val page = target.page
	val inset = when (page) {
		CinemaPage.Requests, CinemaPage.Search -> 148.dp
		CinemaPage.Personal -> 201.dp
		else -> 0.dp
	}
	Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }.background(CinemaNight)
		.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup().clearAndSetSemantics { }) {
		Box(Modifier.fillMaxSize().graphicsLayer {
			transformOrigin = TransformOrigin(0f, .5f)
			translationX = inset.toPx()
			scaleX = 1f - translationX / size.width.coerceAtLeast(1f)
			scaleY = scaleX
		}) {
			when (page) {
				CinemaPage.Personal -> PersonalLibrary(shortcuts, preview = true) {}
				CinemaPage.Search -> Column(Modifier.fillMaxSize().padding(start = 87.dp, top = 32.dp, end = 56.dp)) {
					Text("Search", color = CinemaText, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
					Spacer(Modifier.height(20.dp))
					SearchTextInput("", {}, {}, Modifier.fillMaxWidth(),
						placeholder = if (client == null) "Search your library" else "Search library & Seerr")
					if (client != null) Text("Type to browse your library. Submit a title to include Seerr results.",
						Modifier.padding(top = 18.dp), color = CinemaText, fontSize = 15.sp)
				}
				CinemaPage.Requests -> if (client != null) Column(
					Modifier.fillMaxSize().padding(start = 87.dp, end = 37.5.dp, top = 22.dp),
				) {
					DiscoverRows(client, remember { FocusRequester() }, FocusRequester.Cancel, {}, {}, {}, {})
				}
				else -> {
					val titles = drawerItems(target, genre)
					DisposableEffect(target, genre, titles, libraries) {
						onFrame(RailFrame(target, genre, titles, libraries))
						onDispose { onFrame(null) }
					}
					DrawerPreview(titles, target, genre, libraries)
				}
			}
		}
		// Previews are read-only even with a mouse or a touch remote.
		Box(Modifier.matchParentSize().pointerInput(Unit) {
			awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
		})
	}
}
