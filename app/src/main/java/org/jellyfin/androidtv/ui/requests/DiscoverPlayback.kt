package org.jellyfin.androidtv.ui.requests

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.home.CinemaVersionPicker
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject

@Composable
internal fun rememberDiscoverPlayer(client: RequestsClient, fallback: (RequestTitle) -> Unit): (RequestTitle, List<BaseItemDto>) -> Unit {
	val context = LocalContext.current
	val player = koinInject<PlaybackHelper>()
	val api = koinInject<ApiClient>()
	val navigation = koinInject<NavigationRepository>()
	val scope = rememberCoroutineScope()
	var versions by remember(client) { mutableStateOf(emptyList<BaseItemDto>()) }
	var lookup by remember(client) { mutableStateOf<Job?>(null) }
	DisposableEffect(client) { onDispose { lookup?.cancel() } }
	if (versions.size > 1) CinemaVersionPicker(versions, dismiss = { versions = emptyList() }) { id ->
		versions = versions.filter { it.id == id }
	}
	versions.singleOrNull()?.let { title ->
		val series = title.type == BaseItemKind.SERIES
		val playable by produceState<BaseItemDto?>(if (series) null else title, title.id) {
			if (series) value = try {
				api.tvShowsApi.getNextUp(seriesId = title.id, enableResumable = true, limit = 1).content.items.firstOrNull {
					it.seriesId == title.id && it.canPlay()
				}
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (_: Exception) { null }
		}
		DialogBase(true, { versions = emptyList() }) {
			Column(Modifier.width(470.dp).background(CinemaNight, RoundedCornerShape(18.dp)).padding(24.dp)) {
				Text(title.name.orEmpty(), color = CinemaText, fontSize = 23.sp, maxLines = 2)
				Spacer(Modifier.height(18.dp))
				Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
					playable?.let { item ->
						val label = when {
							(item.userData?.playbackPositionTicks ?: 0L) > 0L -> "Resume"
							series -> "Play episode"
							else -> "Play"
						}
						RequestButton(label) {
							versions = emptyList()
							player.retrieveAndPlay(item.id, false, context)
						}
					}
					RequestButton("View details") {
						versions = emptyList()
						navigation.navigate(Destinations.itemDetails(title.id))
					}
					RequestButton("Cancel") { versions = emptyList() }
				}
			}
		}
	}
	return { item, known ->
		lookup?.cancel()
		when {
			item.status != "Available" -> fallback(item)
			known.isNotEmpty() -> versions = known
			else -> lookup = scope.launch {
				val matches = try {
					client.library(item.title).availableVersions(item)
				} catch (cancelled: CancellationException) {
					throw cancelled
				} catch (_: Exception) { emptyList() }
				if (matches.isEmpty()) fallback(item) else versions = matches
			}
		}
	}
}
