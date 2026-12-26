// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.data.service

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.BackdropBehavior
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.parentBackdropImages
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

internal data class BackgroundFrame(val id: UUID?, val image: ImageBitmap?)

class BackgroundService(
	private val context: Context,
	private val jellyfin: Jellyfin,
	private val api: ApiClient,
	private val userPreferences: UserPreferences,
	private val imageLoader: ImageLoader,
) {
	companion object {
		val SLIDESHOW_DURATION = 30.seconds
		val TRANSITION_DURATION = 500.milliseconds
	}

	// Async
	private val scope = MainScope()
	private var loadBackgroundsJob: Job? = null
	private var requestedUrls = emptyList<String>()
	private var requestedId: UUID? = null
	private var currentUrl: String? = null

	// Current background data
	internal val homeVisible = MutableStateFlow(false)
	private val _detailsVisible = MutableStateFlow(false)
	internal val detailsVisible = _detailsVisible.asStateFlow()

	fun setDetailsVisible(visible: Boolean) {
		_detailsVisible.value = visible
	}

	private val _currentBackground = MutableStateFlow<ImageBitmap?>(null)
	private val _currentFrame = MutableStateFlow(BackgroundFrame(null, null))
	internal val currentFrame = _currentFrame.asStateFlow()

	// Keep the identity and decoded image together, including titles with no usable artwork.
	private fun display(id: UUID?, image: ImageBitmap?) {
		_currentFrame.value = BackgroundFrame(id, image)
		_currentBackground.value = image
	}

	// Details can open before the new card's backdrop has finished loading.
	// Retain a matching frame or request, never the previous card's image.
	fun prepareDetails(id: UUID?) {
		if (id == null || requestedId != id) return clearBackgrounds()
		if (currentFrame.value.id != id) {
			currentUrl = null
			display(null, null)
		}
	}

	private var _blurBackground = MutableStateFlow(false)
	private var _enabled = MutableStateFlow(true)
	val currentBackground get() = _currentBackground.asStateFlow()
	val blurBackground get() = _blurBackground.asStateFlow()
	val enabled get() = _enabled.asStateFlow()

	/**
	 * Use all available backdrops from [baseItem] as background.
	 */
	fun setBackground(baseItem: BaseItemDto?) {
		val backdropBehavior = userPreferences[UserPreferences.backdropBehavior]

		// Check if item is set and backgrounds are enabled
		if (baseItem == null || backdropBehavior == BackdropBehavior.DISABLED ||
			org.jellyfin.androidtv.ui.settings.SilkfinPrefs.hideEpisode(context, baseItem))
			return clearBackgrounds(baseItem?.id)

		// Enable blur for backdrops
		_blurBackground.value = backdropBehavior == BackdropBehavior.BACKDROP_WITH_BLUR

		// Get all backdrop urls
		val backdropUrls = (baseItem.itemBackdropImages + baseItem.parentBackdropImages)
			.ifEmpty {
				// Library views usually supply a landscape cover instead of fan art.
				if (baseItem.type == BaseItemKind.EPISODE) listOfNotNull(baseItem.itemImages[ImageType.PRIMARY])
				else if (homeVisible.value && baseItem.type in listOf(BaseItemKind.USER_VIEW, BaseItemKind.COLLECTION_FOLDER))
					listOfNotNull(baseItem.itemImages[ImageType.PRIMARY])
				else emptyList()
			}
			.map { it.getUrl(api, maxWidth = context.resources.displayMetrics.widthPixels.coerceIn(1280, 1920)) }
			.toSet()

		loadBackgrounds(backdropUrls, baseItem.id)
	}

	/**
	 * Use splashscreen from [server] as background.
	 */
	fun setBackground(server: Server) {
		// Discard the previous profile’s artwork before waiting for a splash image.
		clearBackgrounds()
		// Check if item is set and backgrounds are enabled
		if (userPreferences[UserPreferences.backdropBehavior] == BackdropBehavior.DISABLED)
			return clearBackgrounds()

		// Check if splashscreen is enabled in (cached) branding options
		if (!server.splashscreenEnabled)
			return clearBackgrounds()

		// Disable blur on splashscreen
		_blurBackground.value = false

		// Manually grab the backdrop URL
		val api = jellyfin.createApi(baseUrl = server.address)
		val splashscreenUrl = api.imageApi.getSplashscreenUrl()

		loadBackgrounds(setOf(splashscreenUrl))
	}

	private fun loadBackgrounds(backdropUrls: Set<String>, id: UUID? = null) {
		if (backdropUrls.isEmpty()) return clearBackgrounds(id)

		_enabled.value = true
		val urls = backdropUrls.toList()
		// The same item can be rebound after a metadata update or a focus change.
		// Compare ordered URL values, including the server and image tag.
		if (id == requestedId && urls == requestedUrls && (loadBackgroundsJob?.isActive == true ||
				(currentUrl != null && (homeVisible.value || urls.size == 1)))) return

		loadBackgroundsJob?.cancel()
		requestedUrls = urls
		requestedId = id
		loadBackgroundsJob = scope.launch {
			// Display the first frame immediately. Debounce only when replacing
			// an existing home image during rapid remote navigation.
			if (homeVisible.value && currentUrl != null && currentUrl != urls.first()) delay(85)
			val candidates = urls.toMutableList()
			var index = 0
			while (candidates.isNotEmpty()) {
				coroutineContext.ensureActive()
				if (index >= candidates.size) index = 0
				val url = candidates[index]
				if (url != currentUrl) {
					val result = imageLoader.execute(ImageRequest.Builder(context).data(url).build())
					coroutineContext.ensureActive()
					if (result !is SuccessResult) {
						candidates.removeAt(index)
						continue
					}
					val frame = result.image.toBitmap().asImageBitmap()
					coroutineContext.ensureActive()
					currentUrl = url
					display(id, frame)
				} else {
					// Different episodes and editions can share the same backdrop.
					display(id, _currentBackground.value)
				}
				// Home changes with focus. On other screens defer each slide
				// until needed and let Coil manage the decoded image cache.
				if (homeVisible.value || candidates.size == 1) return@launch
				delay(SLIDESHOW_DURATION)
				if (homeVisible.value) return@launch
				index++
			}
			// Every candidate failed. Allow a later selection to retry.
			currentUrl = null
			display(id, null)
			requestedUrls = emptyList()
		}
	}

	fun clearBackgrounds() = clearBackgrounds(null)

	private fun clearBackgrounds(id: UUID?) {
		requestedId = id
		loadBackgroundsJob?.cancel()
		loadBackgroundsJob = null
		requestedUrls = emptyList()
		currentUrl = null
		display(id, null)
		_enabled.value = true
	}

	/**
	 * Disable the showing of backgrounds until any function manipulating the backgrounds is called.
	 */
	fun disable() {
		requestedId = null
		loadBackgroundsJob?.cancel()
		requestedUrls = emptyList()
		_enabled.value = false
	}
}
