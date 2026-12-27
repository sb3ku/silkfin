package org.jellyfin.androidtv.ui.requests

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.Fragment
import kotlinx.serialization.json.*
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.android.ext.android.inject

internal fun savedTitlesKey(session: Session) = "${session.serverId}/${session.userId}"

// Keep only enough public catalog data to render a saved title. Never cache request rights or status.
internal fun encodeSavedTitles(items: List<RequestTitle>) = buildJsonArray {
	for (item in items) addJsonObject {
		put("type", item.type)
		put("tmdbId", item.tmdbId)
		put("title", item.title)
		item.year?.let { put("year", it) }
		item.rating?.let { put("rating", it) }
		if (item.certifiedFresh) put("certifiedFresh", true)
		item.criticsScore?.let { put("criticsScore", it) }
		item.audienceScore?.let { put("audienceScore", it) }
		item.imdbRating?.let { put("imdbRating", it) }
		item.poster?.let { put("poster", "/" + it.substringAfterLast('/')) }
		item.releaseDate?.let { put("releaseDate", it.toString()) }
	}
}.toString()

internal fun decodeSavedTitles(text: String?): List<RequestTitle> {
	if (text.isNullOrBlank()) return emptyList()
	val values = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonArray ?: return emptyList()
	return values.mapNotNull { (it as? JsonObject)?.requestTitle() }.distinctBy { it.key }
}

internal fun List<RequestTitle>.toggleSaved(item: RequestTitle) =
	if (any { it.key == item.key }) filterNot { it.key == item.key } else listOf(item) + this

internal class SavedTitles(context: Context, private val key: String) {
	private val preferences = context.getSharedPreferences("discover_my_list", Context.MODE_PRIVATE)
	private fun read() = decodeSavedTitles(preferences.getString(key, null))
	var titles by mutableStateOf(read())
		private set

	private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
		if (changed == key) titles = read()
	}

	fun attach() {
		preferences.registerOnSharedPreferenceChangeListener(listener)
		titles = read()
	}

	fun detach() = preferences.unregisterOnSharedPreferenceChangeListener(listener)

	fun toggle(item: RequestTitle) {
		val encoded = encodeSavedTitles(read().toggleSaved(item))
		preferences.edit().putString(key, encoded).apply()
		titles = decodeSavedTitles(encoded)
	}
}

@Composable
internal fun rememberSavedTitles(client: RequestsClient): SavedTitles {
	val context = LocalContext.current
	val saved = remember(client) { SavedTitles(context, client.listKey) }
	DisposableEffect(saved) {
		saved.attach()
		onDispose { saved.detach() }
	}
	return saved
}

internal fun Fragment.myListAction(media: BaseItemDto, ready: (saved: Boolean, toggle: () -> Unit) -> Unit) {
	if (org.jellyfin.androidtv.ui.settings.SilkfinPrefs.kids(requireContext())) return
	val sessions by inject<SessionRepository>()
	val session = sessions.currentSession.value ?: return
	if (sessions.state.value != SessionRepositoryState.READY) return
	val item = media.savedTitle() ?: return
	val list = SavedTitles(requireContext(), savedTitlesKey(session))
	ready(list.titles.any { it.key == item.key }) {
		if (sessions.currentSession.value === session && sessions.state.value == SessionRepositoryState.READY) list.toggle(item)
	}
}

internal fun BaseItemDto.savedTitle(): RequestTitle? {
	val tmdb = providerIds?.entries?.firstOrNull { it.key.equals("tmdb", true) }?.value?.toIntOrNull() ?: return null
	val kind = when (type) {
		BaseItemKind.MOVIE -> "movie"
		BaseItemKind.SERIES -> "tv"
		else -> return null
	}
	return requestShortcut(name, kind, tmdb)?.copy(year = productionYear)
}
