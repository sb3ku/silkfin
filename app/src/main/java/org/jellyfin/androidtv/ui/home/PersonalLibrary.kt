package org.jellyfin.androidtv.ui.home

import android.content.SharedPreferences
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.base.*
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.presentation.CinemaShelfCard
import org.jellyfin.androidtv.ui.requests.LocalRequestAccess
import org.jellyfin.androidtv.ui.requests.PosterGridScroll
import org.jellyfin.androidtv.ui.requests.ReadyTitle
import org.jellyfin.androidtv.ui.requests.RequestsClient
import org.jellyfin.androidtv.ui.requests.rememberSavedTitles
import org.jellyfin.androidtv.ui.requests.posterRows
import org.jellyfin.androidtv.ui.requests.RequestButton
import org.jellyfin.androidtv.ui.search.composable.SearchTextInput
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.*
import org.koin.compose.koinInject
import java.time.format.DateTimeFormatter
import java.util.UUID

internal const val SHELVES = "lists"
internal const val MUTED = "ignored"
internal const val FEATURED = "featured"
internal const val STARS = "stars."
private val presets = listOf("Movie Night", "Watch with Family", "Weekend")
private val special = listOf("History", "Rated", "Featured", "Not interested")
// A pre-existing custom list can have the same name as a newly introduced section.
internal data class LibrarySection(val name: String, val arrivals: Boolean = false)
internal fun librarySections(custom: Set<String>, paired: Boolean) = buildList {
	add(LibrarySection(special.first()))
	if (paired) add(LibrarySection(READY_TO_WATCH, arrivals = true))
	(special.drop(1) + presets + custom.sorted()).forEach { add(LibrarySection(it)) }
}

private fun listKey(name: String) = "list.$name"
internal fun SharedPreferences.members(key: String) = getStringSet(key, null).orEmpty().toSet()
internal fun SharedPreferences.scores() = all.mapNotNull { (key, value) ->
	if (!key.startsWith(STARS) || value !is Int || value !in 1..5) return@mapNotNull null
	runCatching { UUID.fromString(key.removePrefix(STARS)) }.getOrNull()?.let { it to value }
}.toMap()
internal fun validListName(value: String, existing: Collection<String>) =
	value.trim().length in 1..24 && value.none { it.isISOControl() } &&
		(existing + special + READY_TO_WATCH).none { it.equals(value.trim(), true) }

private fun SharedPreferences.toggle(key: String, id: String) {
	val ids = members(key)
	val editor = edit().putStringSet(key, if (id in ids) ids - id else ids + id)
	if (id !in ids && key in listOf(FEATURED, MUTED)) {
		val other = if (key == FEATURED) MUTED else FEATURED
		editor.putStringSet(other, members(other) - id)
	}
	editor.apply()
}

internal fun Fragment.personalActions(media: BaseItemDto) {
	val container = view as? ViewGroup ?: return
	val overlay = ComposeView(container.context).apply {
		setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
	}
	fun close() {
		if (overlay.parent !== container) return
		overlay.disposeComposition()
		container.removeView(overlay)
	}
	overlay.setContent { JellyfinTheme { EditTitle(media, ::close) } }
	container.addView(overlay, 0, 0)
}

@Composable
internal fun EditTitle(media: BaseItemDto, close: () -> Unit) {
	val prefs = SilkfinPrefs.store(LocalContext.current)
	val id = media.id.toString()
	var rating by remember { mutableIntStateOf(prefs.getInt(STARS + id, 0)) }
	var creating by remember { mutableStateOf(false) }
	var names by remember { mutableStateOf(prefs.members(SHELVES)) }
	var revision by remember { mutableIntStateOf(0) }
	val lists = presets + names.sorted()
	if (creating) {
		val keyboard = LocalSoftwareKeyboardController.current
		var text by remember { mutableStateOf("") }
		val valid = validListName(text, lists)
		fun save() {
			if (!valid) return
			val name = text.trim()
			names = names + name
			prefs.edit().putStringSet(SHELVES, names).putStringSet(listKey(name), setOf(id)).apply()
			keyboard?.hide()
			creating = false
		}
		HomeDialog("Create a watchlist", { creating = false }) {
			SearchTextInput(text, { text = it.take(24) }, ::save, Modifier.fillMaxWidth(), "Watchlist name")
			Text(if (text.isNotBlank() && !valid) "Choose a different name." else "This title will be added to your new list.",
				color = CinemaMuted, fontSize = 14.sp)
			Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
				RequestButton("Create and add", enabled = valid, onClick = ::save)
				RequestButton("Cancel") { creating = false }
			}
		}
		return
	}
	HomeDialog(media.name.orEmpty(), close) {
		Text("YOUR RATING   ·   THIS PROFILE", letterSpacing = 1.4.sp, color = CinemaMuted, fontSize = 11.sp)
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			for (i in 1..5) RequestButton("$i ★", active = i <= rating) {
				rating = if (rating == i) 0 else i
				if (rating == 0) prefs.edit().remove(STARS + id).apply()
				else prefs.edit().putInt(STARS + id, rating).apply()
			}
			RequestButton("Done", onClick = close)
		}
		Text("Select your score again to clear it. Ratings shape your recommendations.", color = CinemaMuted, fontSize = 13.sp)
		LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
			val choices = buildList {
				if (media.type == BaseItemKind.MOVIE) add(FEATURED to "Feature on Home")
				add(MUTED to "Not interested")
				addAll(lists.map { listKey(it) to it })
			}
			items(choices, key = { it.first }) { (key, name) ->
				val chosen = remember(revision, key) { id in prefs.members(key) }
				Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
					RequestButton(if (chosen) "Selected" else "Select", Modifier.width(112.dp), active = chosen,
						icon = if (chosen) R.drawable.wave_check else R.drawable.wave_plus) {
						prefs.toggle(key, id)
						revision++
					}
					Text(name, color = CinemaIvory, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
			item { RequestButton("New watchlist", icon = R.drawable.wave_plus) { creating = true } }
		}
	}
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun PersonalLibrary(
	shortcuts: @Composable () -> Unit,
	preview: Boolean = false,
	client: RequestsClient? = LocalRequestAccess.current.client,
	hasShortcuts: Boolean = true,
	close: () -> Unit,
) = key(SilkfinPrefs.current()) {
	val prefs = SilkfinPrefs.store(LocalContext.current)
	val api = koinInject<ApiClient>()
	val navigation = koinInject<NavigationRepository>()
	val scores = remember { prefs.scores() }
	val groups = remember(client) { librarySections(prefs.members(SHELVES), paired = client != null) }
	var selectedSection by remember { mutableStateOf(groups.first()) }
	val section = selectedSection.takeIf { it in groups } ?: groups.first()
	val arrivals = client?.takeIf { section.arrivals }
	val saved = arrivals?.let { rememberSavedTitles(it).titles }.orEmpty()
	var page by remember(section) { mutableIntStateOf(0) }
	var retry by remember { mutableIntStateOf(0) }
	val history = section.name == special.first()
	val ids = remember(section) {
		if (section.arrivals) return@remember emptyList<UUID>()
		when (section.name) {
			"History" -> emptyList()
			"Rated" -> scores.keys.sortedByDescending { scores[it] }
			else -> prefs.members(when (section.name) {
				"Featured" -> FEATURED
				"Not interested" -> MUTED
				else -> listKey(section.name)
			}).mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }.sorted()
		}
	}
	val batch = 36
	var hasMore by remember(section, page, retry, arrivals) { mutableStateOf(false) }
	var failed by remember(section, page, retry, arrivals) { mutableStateOf(false) }
	var items by remember(section, page, retry, arrivals) { mutableStateOf<List<BaseItemDto>?>(null) }
	var ready by remember(section, page, retry, arrivals) { mutableStateOf(emptyMap<UUID, ReadyTitle>()) }
	var versions by remember(section, page, retry, arrivals) { mutableStateOf(emptyList<BaseItemDto>()) }
	fun details(id: UUID) {
		if (arrivals != null && arrivals.listKey != SilkfinPrefs.current()) return
		close()
		navigation.navigate(Destinations.itemDetails(id))
	}
	if (versions.isNotEmpty()) CinemaVersionPicker(versions, dismiss = { versions = emptyList() }, choose = ::details)
	LaunchedEffect(section, page, retry, arrivals, saved) {
		try {
			if (arrivals != null) {
				val result = arrivals.readyPage(page + 1, saved)
				hasMore = result.hasMore
				ready = result.titles.associateBy { it.item.id }
				items = result.titles.map { it.item }
				return@LaunchedEffect
			}
			val slice = ids.drop(page * batch).take(batch)
			if (!history && slice.isEmpty()) { items = emptyList(); return@LaunchedEffect }
			val titles = withContext(Dispatchers.IO) {
				if (history) api.itemsApi.getItems(
					recursive = true, includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
					sortBy = setOf(ItemSortBy.DATE_PLAYED), sortOrder = setOf(SortOrder.DESCENDING),
					fields = ItemRepository.browseFields, imageTypeLimit = 1, startIndex = page * batch, limit = batch + 1,
					enableTotalRecordCount = false,
				).content.items.filter { it.userData?.lastPlayedDate != null }
				else api.itemsApi.getItems(ids = slice, fields = ItemRepository.browseFields, imageTypeLimit = 1,
					recursive = true, collapseBoxSetItems = false).content.items
					.filter { it.id in slice }.sortedBy { slice.indexOf(it.id) }
			}
			hasMore = if (history) titles.size > batch else ids.size > (page + 1) * batch
			items = titles.take(batch)
		} catch (cancelled: CancellationException) { throw cancelled }
		catch (failure: Exception) {
			timber.log.Timber.w("My library unavailable (%s)", failure.javaClass.simpleName)
			failed = true
		}
	}
	// Keep the loaded History grid in the same composition as the rail opens and closes.
	// Explicit focus requests can return to the opener. D-pad edges stay in this panel.
	BackHandler(enabled = !preview, onBack = close)
	val back = remember { FocusRequester() }
	LaunchedEffect(preview, hasShortcuts) {
		if (!preview && !hasShortcuts) {
			withFrameNanos { }
			back.requestFocus()
		}
	}
	Box(Modifier.fillMaxSize().focusProperties {
		onEnter = { if (preview) cancelFocusChange() }
		onExit = { if (!preview && requestedFocusDirection != FocusDirection.Enter) cancelFocusChange() }
	}.focusGroup().then(if (preview) Modifier.clearAndSetSemantics { } else Modifier)
		.pointerInput(preview) {
			// Cover gaps between cards as well, so taps never reach the page underneath.
			awaitPointerEventScope {
				while (true) {
					val event = awaitPointerEvent(PointerEventPass.Initial)
					if (preview) event.changes.forEach { it.consume() }
				}
			}
		}) {
		Column(Modifier.fillMaxSize().background(CinemaNight).padding(horizontal = 42.dp, vertical = 20.dp)) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
				RequestButton("Back", Modifier.focusRequester(back), icon = R.drawable.wave_back, onClick = close)
				Text("My Library", color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 34.sp,
					lineHeight = 41.sp, letterSpacing = (-1.6).sp)
				Spacer(Modifier.weight(1f))
				if (page > 0) RequestButton("Previous", icon = R.drawable.wave_left) { page-- }
				if (hasMore) RequestButton("Next", icon = R.drawable.wave_right) { page++ }
			}
			shortcuts()
			Spacer(Modifier.height(8.dp))
			Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
				LazyColumn(Modifier.width(180.dp).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
					items(groups) { group ->
						val active = section == group
						val label = if (!group.arrivals && client != null && group.name.equals(READY_TO_WATCH, true)) "List · ${group.name}" else group.name
						RequestButton(label, Modifier.fillMaxWidth().semantics { selected = active }, active = active) {
							if (active && group.arrivals) retry++ else selectedSection = group
						}
					}
				}
				val visible = items.orEmpty()
				when {
					failed -> RequestButton(if (section.arrivals) "Couldn’t check requests   ·   Retry" else "Retry") { retry++ }
					items == null -> Text(if (section.arrivals) "Checking your Jellyfin library…" else "Loading…", color = CinemaMuted)
					visible.isEmpty() -> Text(when {
						history -> "No viewing history on this page."
						section.arrivals -> "No playable requests on this page. Titles appear after Jellyfin imports them."
						else -> "Open a film or series, then choose More → Lists & rating."
					}, color = CinemaMuted, fontSize = 16.sp)
					else -> key(section, page) {
						BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
							val rowHeight = maxHeight / 2
							CompositionLocalProvider(LocalBringIntoViewSpec provides PosterGridScroll) {
								LazyColumn {
									posterRows(visible, { it.id }, columns = 3, gap = 12.dp) { _, item ->
										var focused by remember { mutableStateOf(false) }
										val arrival = ready[item.id]
										fun openTitle() {
											if (arrival != null && arrival.versions.size > 1) versions = arrival.versions
											else details(item.id)
										}
										var held by remember(item.id) { mutableStateOf(false) }
										if (held) CompositionLocalProvider(LocalRequestAccess provides org.jellyfin.androidtv.ui.requests.RequestAccess(client)) {
											TitleActions({ held = false }, ::openTitle, local = item)
										}
										// Keep the glow and every caption in the scroll target. The artwork owns the focus border.
										Column(
											Modifier.fillMaxWidth().heightIn(min = rowHeight).onFocusChanged { focused = it.hasFocus }
												.combinedClickable(interactionSource = null, indication = null, role = Role.Button,
													onLongClick = { held = true }, onClick = ::openTitle)
												.padding(top = 10.dp, bottom = 2.dp),
											verticalArrangement = Arrangement.Center,
											horizontalAlignment = Alignment.CenterHorizontally,
										) {
											Column {
												CinemaShelfCard(item, focused, true)
												val date = if (history) item.userData?.lastPlayedDate?.format(DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH)) else null
												val label = arrival?.caption ?: listOfNotNull(date, scores[item.id]?.let { "$it ★" }).joinToString("   ·   ")
												Text(label, Modifier.padding(start = 1.5.dp, top = 2.dp),
													color = if (focused) CinemaIvory else CinemaMuted, fontSize = 12.sp,
													maxLines = 1, overflow = TextOverflow.Ellipsis)
											}
										}
									}
								}
							}
						}
					}
				}
			}
		}
	}
}
