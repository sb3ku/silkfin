package org.jellyfin.androidtv.ui.home

import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import android.view.TextureView
import android.view.View
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.BackdropBehavior
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaProtocol
import org.koin.compose.koinInject
import java.net.URI

// Only consider responses from Jellyfin's local trailers endpoint. Never fall back to the main film.
internal fun BaseItemDto.isPreviewFor(movie: BaseItemDto): Boolean =
	id != movie.id && (type == BaseItemKind.TRAILER || type == BaseItemKind.VIDEO) && canPlay() &&
		(locationType == null || locationType == LocationType.FILE_SYSTEM) &&
		mediaSources.orEmpty().none { it.isRemote || it.protocol != MediaProtocol.FILE }

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun CinemaTrailer(movie: BaseItemDto, modifier: Modifier, onComplete: (() -> Unit)? = null) {
	// Playback before a feature is explicit and audible. Decorative previews
	// stay muted, obey preview settings, and stop whenever the window loses focus.
	val feature = onComplete != null
	val complete by rememberUpdatedState(onComplete)
	if (!feature && (movie.localTrailerCount == 0 || !LocalWindowInfo.current.isWindowFocused)) return
	val owner = LocalLifecycleOwner.current
	val context = LocalContext.current
	val preferences = koinInject<UserPreferences>()
	val api = koinInject<ApiClient>()
	val factory = koinInject<OkHttpFactory>()
	val options = koinInject<HttpClientOptions>()
	var player by remember { mutableStateOf<ExoPlayer?>(null) }
	var visible by remember { mutableStateOf(false) }
	var aspect by remember { mutableFloatStateOf(16f / 9f) }
	val opacity = animateFloatAsState(if (visible) 1f else 0f, tween(480), label = "Trailer fade")
	LaunchedEffect(owner, movie.id, feature) {
		owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			if (!feature) {
				if (SilkfinPrefs.reduceMotion(context) || !SilkfinPrefs.store(context).getBoolean("trailer_previews", false) ||
					preferences[UserPreferences.backdropBehavior] != BackdropBehavior.BACKDROP_WITHOUT_BLUR) return@repeatOnLifecycle
				delay(5_000)
			}
			try {
				val server = api.baseUrl?.trimEnd('/') ?: return@repeatOnLifecycle
				val token = api.accessToken ?: return@repeatOnLifecycle
				val source = withTimeoutOrNull(if (feature) 3_000L else 8_000L) {
					withContext(Dispatchers.IO) {
						val base = URI(server)
						if (base.scheme !in listOf("https", "http") || base.host == null || base.userInfo != null ||
							base.query != null || base.fragment != null) return@withContext null
						val trailer = api.userLibraryApi.getLocalTrailers(movie.id).content
							.firstOrNull { it.isPreviewFor(movie) } ?: return@withContext null
						val auth = AuthorizationHeaderBuilder.buildHeader(
							api.clientInfo.name, api.clientInfo.version, api.deviceInfo.id, api.deviceInfo.name, token,
						)
						// Fixed Jellyfin path, no token in the URL, no redirects or external playlists.
						val client = factory.createClient(options).newBuilder().followRedirects(false).followSslRedirects(false).build()
						val data = OkHttpDataSource.Factory(client).setDefaultRequestProperties(mapOf("Authorization" to auth))
						ProgressiveMediaSource.Factory(data).createMediaSource(
							MediaItem.fromUri("$server/Videos/${trailer.id}/stream?static=true"),
						)
					}
				} ?: return@repeatOnLifecycle
				if (server != api.baseUrl?.trimEnd('/') || token != api.accessToken) return@repeatOnLifecycle
				// No playback session, queue, audio focus, or progress reports for decorative previews.
				val preview = ExoPlayer.Builder(context).build()
				try {
					val ended = CompletableDeferred<Unit>()
					val started = CompletableDeferred<Unit>()
					ended.invokeOnCompletion { started.complete(Unit) }
					preview.addListener(object : Player.Listener {
						override fun onVideoSizeChanged(videoSize: VideoSize) {
							if (videoSize.width > 0 && videoSize.height > 0)
								aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
						}
						override fun onRenderedFirstFrame() {
							started.complete(Unit)
							if (!ended.isCompleted) visible = true
						}
						override fun onPlayerError(error: PlaybackException) { ended.complete(Unit) }
						override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended.complete(Unit) }
					})
					if (feature) preview.setAudioAttributes(AudioAttributes.DEFAULT, true)
					else preview.volume = 0f
					preview.trackSelectionParameters = preview.trackSelectionParameters.buildUpon()
						.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !feature)
						.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
					player = preview
					preview.setMediaSource(source)
					preview.prepare()
					preview.play()
					if (feature) {
						if (withTimeoutOrNull(4_000) { started.await() } != null) {
							withTimeoutOrNull(240_000) { ended.await() }
						}
					} else withTimeoutOrNull(22_000) { ended.await() }
					ended.complete(Unit)
					if (visible) {
						visible = false
						delay(500)
					}
				} finally {
					visible = false
					player = null
					preview.release()
				}
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (_: Exception) {
				// Missing trailers never block the feature.
			} finally {
				if (currentCoroutineContext().isActive) complete?.invoke()
			}
		}
	}
	player?.let { active ->
		Box(modifier.clipToBounds()) {
			AndroidView(
				factory = { ctx ->
					TextureView(ctx).apply {
						isFocusable = false
						isOpaque = false
						importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
						active.setVideoTextureView(this)
					}
				},
				modifier = Modifier.fillMaxSize().graphicsLayer {
					alpha = opacity.value
					val ratio = aspect / (16f / 9f)
					scaleX = if (feature) minOf(1f, ratio) else maxOf(1f, ratio)
					scaleY = if (feature) minOf(1f, 1f / ratio) else maxOf(1f, 1f / ratio)
				},
			)
		}
	}
}
