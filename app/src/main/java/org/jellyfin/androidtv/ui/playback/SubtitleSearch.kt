package org.jellyfin.androidtv.ui.playback

import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.base.*
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.requests.RequestButton
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.ui.settings.rememberAdminGuard
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStream
import org.koin.android.ext.android.inject
import org.koin.compose.koinInject
import java.util.UUID

private const val LANGUAGE = "lastSubtitleSearch"

internal fun sameSubtitleSource(id: UUID, source: String?) =
	source.equals(id.toString(), true) || source.equals(id.toString().replace("-", ""), true)

internal fun PlaybackController.canSearchSubtitles(): Boolean {
	val owner = fragment ?: return false
	val context = owner.context ?: return false
	val item = currentlyPlayingItem ?: return false
	if (item.type != BaseItemKind.MOVIE && item.type != BaseItemKind.EPISODE) return false
	val stream = currentStreamInfo ?: return false
	if (stream.itemId != item.id || !sameSubtitleSource(item.id, stream.mediaSourceId) || SilkfinPrefs.kids(context)) return false
	val users by owner.inject<UserRepository>()
	val sessions by owner.inject<SessionRepository>()
	val user = users.currentUser.value ?: return false
	val policy = user.policy ?: return false
	return sessions.state.value == SessionRepositoryState.READY && sessions.currentSession.value?.userId == user.id &&
		(policy.isAdministrator || policy.enableSubtitleManagement)
}

// Use the fragment view's lifetime. Never let a queued episode or profile switch inherit a search.
internal fun PlaybackController.showSubtitleSearch() {
	if (!canSearchSubtitles()) return
	val owner = fragment ?: return
	val container = owner.view as? ViewGroup ?: return
	val item = currentlyPlayingItem ?: return
	val stream = currentStreamInfo ?: return
	val profile = SilkfinPrefs.current() ?: return
	val lifecycle = owner.viewLifecycleOwner.lifecycle
	if (container.findViewWithTag<ComposeView>("silkfin.subtitles") != null) return
	val overlay = ComposeView(container.context).apply {
		tag = "silkfin.subtitles"
		setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
	}
	fun current() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
		fragment === owner && currentStreamInfo === stream && currentlyPlayingItem?.id == item.id &&
		SilkfinPrefs.current() == profile && canSearchSubtitles()
	lateinit var observer: LifecycleEventObserver
	fun close() {
		if (overlay.parent !== container) return
		lifecycle.removeObserver(observer)
		overlay.disposeComposition()
		container.removeView(overlay)
	}
	observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) close() }
	lifecycle.addObserver(observer)
	val title = if (item.type == BaseItemKind.EPISODE) listOfNotNull(item.seriesName,
		item.indexNumber?.let { "S${item.parentIndexNumber ?: 0} E$it" }).joinToString("   ·   ")
	else item.name.orEmpty()
	overlay.setContent {
		JellyfinTheme {
			LaunchedEffect(Unit) {
				while (current()) delay(500)
				close()
			}
			SubtitleSearch(item.id, stream.mediaSourceId, title, ::current, ::close) { index ->
				if (current()) {
					val started = index != null && activateDownloadedCaption(index)
					Toast.makeText(container.context, if (started) "Subtitle saved. Applying track…"
						else "Subtitle saved. Reopen this video to select it.", Toast.LENGTH_SHORT).show()
				}
				close()
			}
		}
	}
	container.addView(overlay, 0, 0)
}

// Compare sidecar paths when available. Jellyfin can renumber every external stream after a refresh.
internal fun downloadedIndex(before: List<MediaStream>, after: List<MediaStream>, language: SubtitleLanguage): Int? {
	fun matches(track: MediaStream) = track.isExternal && track.language?.lowercase() in language.aliases
	val existing = before.filter(::matches)
	val updated = after.filter(::matches)
	if (updated.size != existing.size + 1) return null
	if (existing.isEmpty()) return updated.single().index
	if (existing.any { it.path.isNullOrBlank() } || updated.any { it.path.isNullOrBlank() }) return null
	val known = existing.map { it.path }.toSet()
	if (!updated.map { it.path }.containsAll(known)) return null
	return updated.singleOrNull { it.path !in known }?.index
}

internal fun subtitleError(status: Int?, saving: Boolean) = when (status) {
	401, 403 -> "Jellyfin denied access. Check this profile’s subtitle permissions."
	404 -> "This video or subtitle is no longer available."
	429 -> "The provider’s request limit was reached. Try again later."
	503 -> "The subtitle provider is unavailable. Check its sign-in or try later."
	else -> if (saving) "Couldn’t confirm the download. Check the subtitle list before trying again."
		else "Couldn’t reach the subtitle service. Check your server or try again."
}

internal sealed interface SubtitleSave {
	data class Saved(val index: Int?) : SubtitleSave
	data class Failed(val message: String) : SubtitleSave
}

internal suspend fun OnlineSubtitleService.saveSubtitle(
	item: UUID, sourceId: String, track: OnlineSubtitle, choice: SubtitleLanguage, current: () -> Boolean,
): SubtitleSave {
	val notStarted = SubtitleSave.Failed("Couldn’t verify existing tracks. No download started.")
	if (!current() || !sameSubtitleSource(item, sourceId) || track.language !in choice.aliases) return notStarted
	val before = try {
		withTimeoutOrNull(10_000) { tracks(item, sourceId) } ?: return notStarted
	} catch (cancelled: CancellationException) { throw cancelled }
	catch (_: Exception) { return notStarted }
	if (!current()) return notStarted
	// A repeated OK or a slow library refresh must never issue a second POST.
	try {
		if (withTimeoutOrNull(35_000) { download(item, track); true } != true)
			return SubtitleSave.Failed(subtitleError(null, true))
	} catch (cancelled: CancellationException) { throw cancelled }
	catch (failure: Exception) { return SubtitleSave.Failed(subtitleError((failure as? InvalidStatusException)?.status, true)) }
	val index = withTimeoutOrNull(12_000) {
		for (wait in listOf(250L, 500L, 1000L, 1800L, 3000L, 4000L)) {
			delay(wait)
			if (!current()) break
			val updated = try { tracks(item, sourceId) }
			catch (cancelled: CancellationException) { throw cancelled }
			catch (_: Exception) { continue }
			val added = downloadedIndex(before, updated, choice)
			if (added != null) return@withTimeoutOrNull added
		}
		null
	}
	return SubtitleSave.Saved(index)
}

@Composable
private fun SubtitleSearch(
	item: UUID, sourceId: String, title: String, current: () -> Boolean,
	close: () -> Unit, saved: (Int?) -> Unit,
) {
	val api = koinInject<ApiClient>()
	val service = remember(api) { OnlineSubtitleService(api) }
	val profile = SilkfinPrefs.store(LocalContext.current)
	val guard = rememberAdminGuard()
	val scope = rememberCoroutineScope()
	val languages by produceState<List<SubtitleLanguage>?>(null, api) { value = api.subtitleLanguages() }
	var selected by remember { mutableStateOf<SubtitleLanguage?>(null) }
	var review by remember { mutableStateOf<OnlineSubtitle?>(null) }
	var results by remember { mutableStateOf<List<OnlineSubtitle>?>(null) }
	var error by remember { mutableStateOf<String?>(null) }
	var attempt by remember { mutableIntStateOf(0) }
	var saving by remember { mutableStateOf(false) }
	val language = selected
	val candidate = review
	// An empty list has no layout yet. Waiting for scrollToItem here would block the first request.
	val list = key(language, attempt) { rememberLazyListState() }
	LaunchedEffect(language, attempt) {
		if (language == null || !current()) return@LaunchedEffect
		results = null
		error = null
		try {
			results = withTimeoutOrNull(25_000) { service.search(item, language.code, language.aliases) }
			if (results == null) error = subtitleError(null, false)
		} catch (cancelled: CancellationException) { throw cancelled }
		catch (failure: Exception) { error = subtitleError((failure as? InvalidStatusException)?.status, false) }
	}
	fun back() {
		when {
			saving -> return
			candidate != null -> review = null
			language != null -> { selected = null; results = null; error = null }
			else -> close()
		}
	}
	fun download(track: OnlineSubtitle, choice: SubtitleLanguage) {
		if (saving || !current() || review !== track) return
		saving = true
		scope.launch {
			when (val outcome = service.saveSubtitle(item, sourceId, track, choice, current)) {
				is SubtitleSave.Saved -> saved(outcome.index)
				is SubtitleSave.Failed -> {
					saving = false
					review = null
					error = outcome.message
				}
			}
		}
	}
	DialogBase(true, ::back) {
		Column(Modifier.width(598.dp).silkPanel().padding(24.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
			Text(title.uppercase(), color = CinemaMuted, fontWeight = FontWeight.Medium, fontSize = 11.sp,
				letterSpacing = 1.4.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
				Text(when {
					language == null -> "Search online"
					saving -> "Saving subtitle…"
					candidate != null -> "Download subtitle?"
					else -> language.name + " subtitles"
				}, Modifier.weight(1f), color = CinemaIvory, fontWeight = FontWeight.SemiBold,
					fontSize = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
				if (language != null && candidate == null) RequestButton("Language", onClick = ::back)
			}
			when {
				saving -> Text("Waiting for Jellyfin to update this video’s tracks.", color = CinemaMuted)
				language == null -> {
					val catalog = languages
					if (catalog == null) Text("Loading languages…", color = CinemaMuted)
					else Box(Modifier.fillMaxWidth().height(300.dp)) {
						SubtitleLanguagePicker(catalog, profile.getString(LANGUAGE, null)) {
							profile.edit().putString(LANGUAGE, it.code).apply()
							selected = it
						}
					}
				}
				candidate != null -> {
					Text(candidate.name, color = CinemaIvory, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
					Text(language.name + "   ·   " + subtitleDetails(candidate), color = CinemaMuted, fontSize = 13.sp)
					Text("Jellyfin will save this track for everyone with access to this video. Silkfin will try to switch to it now.",
						color = CinemaMuted, fontSize = 14.sp)
					Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
						RequestButton("Cancel", onClick = ::back)
						RequestButton("Download & use") { guard { download(candidate, language) } }
					}
				}
				error != null || results?.isEmpty() == true -> {
					Text(error ?: "No matches for this language. Try another language or check the provider in Jellyfin.",
						color = CinemaMuted, fontSize = 15.sp)
					Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
						RequestButton("Search again") { attempt++ }
						RequestButton("Close", onClick = close)
					}
				}
				results == null -> Text("Searching your server’s subtitle providers…", color = CinemaMuted, fontSize = 14.sp)
				else -> {
					Text("Exact file matches appear first. Choose a release to review.", color = CinemaMuted, fontSize = 13.sp)
					LazyColumn(Modifier.fillMaxWidth().heightIn(max = 265.dp), state = list,
						verticalArrangement = Arrangement.spacedBy(7.dp)) {
						items(results.orEmpty(), key = { it.id }) { result ->
							SubtitleResult(result) { review = result }
						}
					}
				}
			}
		}
	}
}

internal fun subtitleDetails(track: OnlineSubtitle) = listOfNotNull(
	track.provider, track.format.ifEmpty { null },
	track.frameRate?.let { "$it fps" },
	"SDH".takeIf { track.hearingImpaired }, "Forced".takeIf { track.forced },
	if (track.aiTranslated) "AI translated" else if (track.machineTranslated) "Machine translated" else null,
).joinToString("   ·   ")

@Composable
private fun SubtitleResult(track: OnlineSubtitle, onSelect: () -> Unit) {
	var focused by remember { mutableStateOf(false) }
	ButtonBase(modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus },
		shape = RoundedCornerShape(12.dp), onClick = onSelect,
		colors = ButtonDefaults.colors(containerColor = Color(0x18FFFFFF))) {
		Row(Modifier.padding(horizontal = 15.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(12.dp)) {
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
				Text(track.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(subtitleDetails(track), fontSize = 12.sp, color = if (focused) Color(0xFF404143) else CinemaMuted,
					maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
			if (track.perfect) Text("File match", Modifier.background(Color(0xFF305347), RoundedCornerShape(8.dp))
				.padding(horizontal = 9.dp, vertical = 5.dp), color = CinemaIvory, fontSize = 12.sp, fontWeight = FontWeight.Medium)
		}
	}
}
