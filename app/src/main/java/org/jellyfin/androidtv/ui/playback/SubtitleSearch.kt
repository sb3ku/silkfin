package org.jellyfin.androidtv.ui.playback

import android.content.Context
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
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
private const val LANGUAGE_NAME = "lastSubtitleName"

internal fun lastSubtitleLanguage(context: Context): SubtitleLanguage? {
	val profile = SilkfinPrefs.store(context)
	val code = profile.getString(LANGUAGE, null) ?: return null
	val name = profile.getString(LANGUAGE_NAME, null)
	return if (name.isNullOrBlank()) subtitleLanguages().savedLanguage(code)
	else SubtitleLanguage(code, name)
}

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
internal fun PlaybackController.showSubtitleSearch(quickCode: String? = null) {
	if (!canSearchSubtitles()) return
	val owner = fragment ?: return
	val container = owner.view as? ViewGroup ?: return
	val item = currentlyPlayingItem ?: return
	var stream = currentStreamInfo ?: return
	val profile = SilkfinPrefs.current() ?: return
	val revision = trackRevision
	val lifecycle = owner.viewLifecycleOwner.lifecycle
	if (container.findViewWithTag<ComposeView>("silkfin.subtitles") != null) return
	val overlay = ComposeView(container.context).apply {
		tag = "silkfin.subtitles"
		setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
	}
	fun current() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
		trackRevision == revision && fragment === owner && isCaptionStream(stream) && currentlyPlayingItem?.id == item.id &&
		SilkfinPrefs.current() == profile && canSearchSubtitles()
	lateinit var observer: LifecycleEventObserver
	fun close() {
		if (overlay.parent !== container) return
		lifecycle.removeObserver(observer)
		cancelDownloadedCaption()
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
			SubtitleSearch(item.id, stream.mediaSourceId, title, stream.mediaSource?.mediaStreams.orEmpty().externalSubtitles(), quickCode, subtitleReceipts, ::current, ::close) { track, done ->
				if (current()) activateDownloadedCaption(track) { applied ->
					if (overlay.parent === container && current()) {
						currentStreamInfo?.let { stream = it }
						if (applied) {
							Toast.makeText(container.context, "Subtitles on", Toast.LENGTH_SHORT).show()
							close()
						} else done()
					}
				}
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
	data class Saved(val track: MediaStream) : SubtitleSave
	data class Unconfirmed(val before: List<MediaStream>, val matches: List<MediaStream> = emptyList()) : SubtitleSave
	data class Failed(val message: String) : SubtitleSave
}

// Retain the pre-save snapshot through Back, timeouts and retries within this playback session.
internal class SubtitleReceipts {
	val submitted = mutableMapOf<Pair<UUID, String>, List<MediaStream>>()
}

internal fun OnlineSubtitle.canFocusDownload(hasSaved: Boolean) = perfect && !hasSaved

internal suspend fun OnlineSubtitleService.saveSubtitle(
	item: UUID, sourceId: String, track: OnlineSubtitle, choice: SubtitleLanguage,
	displayed: List<MediaStream> = emptyList(), receipts: SubtitleReceipts = SubtitleReceipts(), current: () -> Boolean,
): SubtitleSave {
	val notStarted = SubtitleSave.Failed("Couldn’t verify existing tracks. No download started.")
	if (!current() || !sameSubtitleSource(item, sourceId) || track.language !in choice.aliases) return notStarted
	val key = item to track.id
	receipts.submitted[key]?.let { return checkSubtitle(item, sourceId, it, choice, current) }
	val before = try {
		withTimeoutOrNull(10_000) { tracks(item, sourceId) } ?: return notStarted
	} catch (cancelled: CancellationException) { throw cancelled }
	catch (_: Exception) { return notStarted }
	if (!current()) return notStarted
	// A late save can appear after the search panel closed. Offer it before writing again.
	val saved = before.filter { it.language?.lowercase() in choice.aliases }
	if (saved.size > displayed.count { it.language?.lowercase() in choice.aliases })
		return SubtitleSave.Unconfirmed(displayed, saved)
	receipts.submitted[key] = before
	try {
		if (withTimeoutOrNull(35_000) { download(item, track); true } != true)
			return SubtitleSave.Unconfirmed(before)
	} catch (cancelled: CancellationException) { throw cancelled }
	catch (failure: Exception) {
		val status = (failure as? InvalidStatusException)?.status
		return if (status == null || status >= 500) SubtitleSave.Unconfirmed(before)
			else {
			receipts.submitted.remove(key)
			SubtitleSave.Failed(subtitleError(status, true))
		}
	}
	return checkSubtitle(item, sourceId, before, choice, current)
}

// Jellyfin can acknowledge a failed disk write. A subsequent read is the only evidence of a saved track.
internal suspend fun OnlineSubtitleService.checkSubtitle(
	item: UUID, sourceId: String, before: List<MediaStream>, choice: SubtitleLanguage, current: () -> Boolean,
): SubtitleSave {
	var matches = emptyList<MediaStream>()
	val addedTrack = withTimeoutOrNull(12_000) {
		for (wait in listOf(250L, 500L, 1000L, 1800L, 3000L, 4000L)) {
			delay(wait)
			if (!current()) break
			val updated = try { tracks(item, sourceId) }
			catch (cancelled: CancellationException) { throw cancelled }
			catch (_: Exception) { continue }
			matches = updated.filter { it.isExternal && it.language?.lowercase() in choice.aliases }
			val added = downloadedIndex(before, updated, choice)
			if (added != null) return@withTimeoutOrNull matches.singleOrNull { it.index == added }
		}
		null
	}
	return if (addedTrack != null) SubtitleSave.Saved(addedTrack) else SubtitleSave.Unconfirmed(before, matches)
}

@Composable
private fun SubtitleSearch(
	item: UUID, sourceId: String, title: String, available: List<MediaStream>, quickCode: String?,
	receipts: SubtitleReceipts, current: () -> Boolean,
	close: () -> Unit, applyTrack: (MediaStream, () -> Unit) -> Unit,
) {
	val api = koinInject<ApiClient>()
	val service = remember(api) { OnlineSubtitleService(api) }
	val profile = SilkfinPrefs.store(LocalContext.current)
	val guard = rememberAdminGuard()
	val scope = rememberCoroutineScope()
	val languages by produceState<List<SubtitleLanguage>?>(null, api) { value = api.subtitleLanguages() }
	var selected by remember { mutableStateOf<SubtitleLanguage?>(null) }
	var jumpTo by remember { mutableStateOf(quickCode) }
	LaunchedEffect(languages, jumpTo) {
		val ready = languages ?: return@LaunchedEffect
		if (jumpTo != null) {
			selected = ready.savedLanguage(jumpTo)
			jumpTo = null
		}
	}
	var results by remember { mutableStateOf<List<OnlineSubtitle>?>(null) }
	var error by remember { mutableStateOf<String?>(null) }
	var attempt by remember { mutableIntStateOf(0) }
	var saving by remember { mutableStateOf(false) }
	var uncertain by remember { mutableStateOf<SubtitleSave.Unconfirmed?>(null) }
	var applying by remember { mutableStateOf(false) }
	var retryTrack by remember { mutableStateOf<MediaStream?>(null) }
	val language = selected
	val firstResult = remember(language, attempt) { FocusRequester() }
	val safe = remember { FocusRequester() }
	var moveToResult by remember(language, attempt) { mutableStateOf(true) }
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
			saving || applying || retryTrack != null || uncertain != null -> close()
			quickCode != null && language != null -> close()
			language != null -> { selected = null; results = null; error = null }
			else -> close()
		}
	}
	fun apply(track: MediaStream) {
		if (applying || !current()) return
		applying = true
		uncertain = null
		retryTrack = track
		applyTrack(track) { applying = false }
	}
	fun finish(result: SubtitleSave) {
		if (!current()) return
		saving = false
		when (result) {
			is SubtitleSave.Saved -> apply(result.track)
			is SubtitleSave.Unconfirmed -> uncertain = result
			is SubtitleSave.Failed -> error = result.message
		}
	}
	fun download(track: OnlineSubtitle, choice: SubtitleLanguage) {
		if (saving || applying || uncertain != null || retryTrack != null || !current() || selected != choice || results?.any { it === track } != true) return
		saving = true
		scope.launch { finish(service.saveSubtitle(item, sourceId, track, choice, available, receipts, current)) }
	}
	val check = uncertain
	val retry = retryTrack
	DialogBase(true, ::back) {
		Column(Modifier.width(630.dp).silkPanel().padding(24.dp).onPreviewKeyEvent {
			if (it.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN && results == null && language != null)
				moveToResult = false
			false
		}, verticalArrangement = Arrangement.spacedBy(13.dp)) {
			Text(title.uppercase(), color = CinemaMuted, fontWeight = FontWeight.Medium, fontSize = 11.sp,
				letterSpacing = 1.4.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
				Text(when {
					language == null -> "Search online"
					applying -> "Applying subtitle…"
					retry != null -> "Couldn’t switch tracks"
					saving -> if (check == null) "Saving subtitle…" else "Checking subtitle…"
					check != null -> "Couldn’t verify this subtitle"
					else -> language.name + " subtitles"
				}, Modifier.weight(1f), color = CinemaIvory, fontWeight = FontWeight.SemiBold,
					fontSize = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
				if (language != null && !saving && retry == null && check == null) {
					RequestButton("Language", Modifier.focusRequester(safe)) { selected = null; results = null; error = null }
					LaunchedEffect(language, attempt) { safe.requestFocus() }
				}
			}
			when {
				applying -> Text("Waiting for the player to select the track.", color = CinemaMuted)
				saving -> Text("Waiting for Jellyfin to update this video’s tracks.", color = CinemaMuted)
				retry != null -> {
					Text("This track is available in Jellyfin. Retry without downloading again.", color = CinemaMuted)
					Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
						RequestButton("Retry applying", Modifier.focusRequester(safe)) { apply(retry) }
						LaunchedEffect(retry) { safe.requestFocus() }
						RequestButton("Close", onClick = close)
					}
				}
				check != null && language != null -> {
					Text("Check again without another download, or check Jellyfin’s subtitle storage settings.",
						color = CinemaMuted, fontSize = 14.sp)
					Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
						LaunchedEffect(check) { safe.requestFocus() }
						RequestButton("Check again", Modifier.focusRequester(safe)) {
							if (!saving && current()) {
								saving = true
								scope.launch { finish(service.checkSubtitle(item, sourceId, check.before, language, current)) }
							}
						}
						RequestButton("Close", onClick = close)
					}
					if (check.matches.size > 1 && check.matches.any { it.path.isNullOrBlank() }) {
						Text("Several tracks match. Reopen this video and choose one in Subtitles.", color = CinemaMuted, fontSize = 14.sp)
					} else if (check.matches.isNotEmpty()) {
						Text("Available tracks", color = CinemaMuted, fontSize = 13.sp)
						LazyColumn(Modifier.heightIn(max = 170.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
							items(check.matches.trackChoices(-1) { id -> check.matches.singleOrNull { it.index == id }?.let(::apply) }) { entry ->
								RequestButton(listOfNotNull(entry.title, entry.detail).joinToString("  ·  "), onClick = entry.select)
							}
						}
					}
				}
				language == null -> {
					val catalog = languages
					if (catalog == null || jumpTo != null) Text("Loading languages…", color = CinemaMuted)
					else Box(Modifier.fillMaxWidth().height(300.dp)) {
						SubtitleLanguagePicker(catalog, profile.getString(LANGUAGE, null)) {
							profile.edit().putString(LANGUAGE, it.code).putString(LANGUAGE_NAME, it.name).apply()
							selected = it
						}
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
					val local = available.filter { it.language?.lowercase() in language.aliases }
					val usable = if (local.size > 1 && local.any { it.path.isNullOrBlank() }) {
						Text("Choose between saved tracks in Subtitles.", color = CinemaMuted, fontSize = 13.sp)
						emptyList()
					} else local
					Text("Downloads are saved for everyone who can watch this video.", color = CinemaMuted, fontSize = 13.sp)
					LazyColumn(Modifier.fillMaxWidth().heightIn(max = 265.dp), state = list,
						verticalArrangement = Arrangement.spacedBy(7.dp)) {
						itemsIndexed(usable.trackChoices(-1) { id -> local.singleOrNull { it.index == id }?.let(::apply) }) { i, entry ->
							RequestButton("Use saved ${entry.title}" + (entry.detail?.let { "  ·  $it" } ?: ""),
								if (i == 0) Modifier.focusRequester(firstResult) else Modifier, onClick = entry.select)
							if (i == 0 && moveToResult) LaunchedEffect(firstResult) {
								firstResult.requestFocus()
								moveToResult = false
							}
						}
						itemsIndexed(results.orEmpty(), key = { _, row -> row.id }) { index, result ->
							val first = index == 0 && result.canFocusDownload(local.isNotEmpty())
							SubtitleResult(result, if (first) Modifier.focusRequester(firstResult) else Modifier) {
								guard { download(result, language) }
							}
							if (first && moveToResult) LaunchedEffect(firstResult) {
								firstResult.requestFocus()
								moveToResult = false
							}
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
private fun SubtitleResult(track: OnlineSubtitle, modifier: Modifier, onSelect: () -> Unit) {
	var focused by remember { mutableStateOf(false) }
	ButtonBase(modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus }.freshOk(onClick = onSelect),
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
			Text("Download & use", color = if (focused) Color(0xFF202022) else CinemaIvory, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
		}
	}
}
