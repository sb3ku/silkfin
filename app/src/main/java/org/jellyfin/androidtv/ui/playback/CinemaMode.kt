package org.jellyfin.androidtv.ui.playback

import android.content.Context
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.home.CinemaTitle
import org.jellyfin.androidtv.ui.home.CinemaTrailer
import org.jellyfin.androidtv.ui.home.cinemaRange
import org.jellyfin.androidtv.ui.itemdetail.audioBadge
import org.jellyfin.androidtv.ui.itemdetail.videoBadge
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.getActivity
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType

internal fun isCinemaStart(item: BaseItemDto, position: Int?) =
	item.type == BaseItemKind.MOVIE && (position ?: 0) == 0 && (item.userData?.playbackPositionTicks ?: 0L) == 0L

// Don't queue the movie or report a start to Jellyfin until the feature begins.
// Dismissal, leaving the activity or switching profiles must never start playback.
internal fun showCinemaMode(context: Context, movie: BaseItemDto, start: () -> Unit): Boolean {
	val prefs = SilkfinPrefs.store(context)
	if (!prefs.getBoolean("cinema_mode", false)) return false
	val activity = context.getActivity() as? ComponentActivity ?: return false
	val container = activity.findViewById<ViewGroup>(android.R.id.content) ?: return false
	if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return false
	val profile = SilkfinPrefs.current() ?: return false
	if (container.findViewWithTag<ComposeView>("silkfin.cinema") != null) return true
	val overlay = ComposeView(activity).apply {
		tag = "silkfin.cinema"
		setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
	}
	val trailer = prefs.getBoolean("cinema_trailer", false) && movie.localTrailerCount != 0
	val reduced = SilkfinPrefs.reduceMotion(context)
	lateinit var observer: LifecycleEventObserver
	fun finish(play: Boolean) {
		if (overlay.parent !== container) return
		activity.lifecycle.removeObserver(observer)
		overlay.disposeComposition()
		container.removeView(overlay)
		if (play && profile == SilkfinPrefs.current() && activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
	}
	observer = LifecycleEventObserver { _, event ->
		if (event == Lifecycle.Event.ON_PAUSE) finish(false)
	}
	activity.lifecycle.addObserver(observer)
	overlay.setContent {
		JellyfinTheme {
			DialogBase(
				visible = true, onDismissRequest = { finish(false) }, scrimColor = Color.Black,
				enterTransition = if (reduced) EnterTransition.None else fadeIn(tween(420)),
			) {
				CinemaIntroduction(movie, trailer, reduced) { finish(true) }
			}
		}
	}
	container.addView(overlay, 0, 0)
	return true
}

@Composable
private fun CinemaIntroduction(movie: BaseItemDto, trailer: Boolean, reduced: Boolean, play: () -> Unit) {
	var preview by remember { mutableStateOf(false) }
	LaunchedEffect(movie.id) {
		delay(if (reduced) 1_200L else 2_400L)
		if (trailer) preview = true else play()
	}
	Box(Modifier.fillMaxSize().background(Color.Black)) {
		Column(
			modifier = Modifier.align(Alignment.CenterStart).padding(start = 90.dp),
			verticalArrangement = Arrangement.spacedBy(19.dp),
		) {
			Text("SILKFIN    /    NOW SHOWING", letterSpacing = 3.sp, fontSize = 11.sp, color = CinemaIvory.copy(.66f))
			CinemaTitle(movie.name.orEmpty(), movie, Modifier.size(488.dp, 138.dp))
			Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				remember(movie.id) { featureFormats(movie) }.forEach { format ->
					Box(Modifier.border(1.dp, CinemaIvory.copy(.3f), RoundedCornerShape(5.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
						Text(format, color = CinemaIvory.copy(.86f), fontSize = 12.sp)
					}
				}
			}
		}
		if (preview) CinemaTrailer(movie, Modifier.fillMaxSize().background(Color.Black), onComplete = play)
		Button(onClick = play, modifier = Modifier.align(Alignment.BottomEnd).padding(38.dp)) {
			Text(if (preview) "Skip trailer" else "Play now")
		}
	}
}

private fun featureFormats(movie: BaseItemDto): List<String> {
	val source = movie.mediaSources?.firstOrNull()
	val streams = source?.mediaStreams?.takeIf { it.isNotEmpty() } ?: movie.mediaStreams.orEmpty()
	val video = streams.firstOrNull { it.type == MediaStreamType.VIDEO }
	val audio = streams.filter { it.type == MediaStreamType.AUDIO }
	val track = audio.firstOrNull { it.index == source?.defaultAudioStreamIndex } ?: audio.firstOrNull()
	return listOfNotNull(videoBadge(video?.width ?: movie.width, video?.height ?: movie.height),
		cinemaRange(video?.videoRangeType), track?.audioBadge())
}
