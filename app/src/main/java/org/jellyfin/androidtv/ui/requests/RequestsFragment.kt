package org.jellyfin.androidtv.ui.requests

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.MainActivity
import org.jellyfin.androidtv.ui.home.cinemaGroups
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaDrawer
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaPage
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaShell
import org.jellyfin.androidtv.ui.shared.toolbar.LocalCinemaDrawer
import org.jellyfin.androidtv.ui.shared.toolbar.LocalCinemaNotice
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val requestScreen = Modifier.fillMaxSize().padding(start = 87.dp, end = 37.5.dp, top = 22.dp)

class RequestsFragment : Fragment() {
	companion object {
		const val EXTRA_QUERY = "requestQuery"
		const val EXTRA_TYPE = "requestType"
		const val EXTRA_TMDB_ID = "requestTmdbId"
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	) = content {
		val start = remember { FocusRequester() }
		val navigation = koinInject<NavigationRepository>()
		val initialQuery = remember { requestSearchTerm(arguments?.getString(EXTRA_QUERY)) }
		val shortcut = remember {
			requestShortcut(initialQuery, arguments?.getString(EXTRA_TYPE), arguments?.getInt(EXTRA_TMDB_ID) ?: 0)
		}
		fun goBack() {
			if (!navigation.goBack()) navigation.reset(clearHistory = true)
		}
		val unified = initialQuery != null && shortcut == null
		CinemaShell(if (unified) CinemaPage.Search else CinemaPage.Requests, start) { menu ->
			val access = LocalRequestAccess.current
			val open = LocalCinemaDrawer.current != CinemaDrawer.Closed
			LaunchedEffect(access) {
				if (!open) start.requestFocus()
				// Keep the read-only preview above the independent permissions check.
				if (!access.checking && initialQuery == null) {
					(activity as? MainActivity)?.railHandoff?.arrived(CinemaPage.Requests, null, null)
				}
			}
			Box(Modifier.fillMaxSize().background(CinemaNight)) {
				if (access.client == null) Column(requestScreen) {
					RequestHeading("Requests")
					RequestButton("Back", Modifier.focusRequester(start).focusProperties { left = menu }, onClick = ::goBack)
					Text(
						if (access.checking) "Checking access…" else "Requests are unavailable for this account or server.",
						Modifier.padding(top = 22.dp), color = CinemaMuted, fontSize = 15.sp,
					)
				} else key(access.client) {
					RequestBrowser(access.client, start, menu, open, initialQuery, shortcut, ::goBack)
				}
			}
		}
	}
}

private enum class RequestView(val heading: String, val label: String) {
	Discover("Discover", "Discover"),
	Search("Search library & Seerr", "Search"),
	Recent("Requests", "All requests"),
	Pending("Pending requests", "Pending"),
	Activity("Notification center", "Activity"),
}

@Composable
private fun RequestHeading(title: String) {
	Text(title, color = CinemaText, fontSize = 31.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.1).sp)
	Spacer(Modifier.height(17.dp))
}

// A result may take focus only once per submitted query. Never move it under a remote press.
internal class SearchResultFocus {
	private var pending = true

	fun cancel() { pending = false }

	fun take(library: Int?, seerr: Int?): Boolean {
		if (!pending || library == null || seerr == null) return false
		pending = false
		return library + seerr == 1
	}
}

@Composable
private fun RequestBrowser(
	client: RequestsClient, start: FocusRequester, menu: FocusRequester, drawerOpen: Boolean,
	initialQuery: String?, shortcut: RequestTitle?, goBack: () -> Unit,
) {
	var view by rememberSaveable { mutableStateOf(if (initialQuery == null) RequestView.Discover else RequestView.Search) }
	var query by rememberSaveable { mutableStateOf(initialQuery) }
	var page by rememberSaveable { mutableIntStateOf(1) }
	var activityFilter by rememberSaveable { mutableStateOf(ActivityFilter.All) }
	var revision by remember { mutableIntStateOf(0) }
	val notify = LocalCinemaNotice.current
	var searching by remember { mutableStateOf(false) }
	var selected by remember { mutableStateOf(shortcut) }
	val guard = org.jellyfin.androidtv.ui.settings.rememberAdminGuard()
	fun select(item: RequestTitle) {
		// Unlock before loading a management dialog, never while a destructive hold is in progress.
		if (item.id == null) selected = item else guard { selected = item }
	}
	val direct = shortcut != null && selected === shortcut

	fun show(next: RequestView, text: String? = null, message: String? = null) {
		page = 1
		view = next
		query = text
		if (message != null) notify(message)
		revision++
	}

	BackHandler(enabled = !drawerOpen && !searching && selected == null && view != RequestView.Discover) {
		if (initialQuery != null && view == RequestView.Search) goBack()
		else show(RequestView.Discover)
	}

	// Start only points at the current page. After a successful action the
	// destination button may not exist until the next composition.
	LaunchedEffect(view, revision) {
		if (!drawerOpen && !searching && selected == null) start.requestFocus()
	}

	val searchFocus = remember(query, revision) { SearchResultFocus() }
	if (drawerOpen || searching || selected != null) SideEffect { searchFocus.cancel() }
	val origin = RequestPage(page, view == RequestView.Pending,
		if (view == RequestView.Activity && client.libraryTools) activityFilter.filter else null)
	// Calendar cards may come from a different page than the surrounding Discover view.
	val progressPage = selected?.takeIf { it.id != null }?.origin ?: origin
	val discoverState = rememberSaveableStateHolder()
	val progress = rememberRequestProgress(client, progressPage, revision, immediate = view == RequestView.Discover)
	CompositionLocalProvider(LocalRequestProgress provides progress) {
		if (view == RequestView.Discover) {
			discoverState.SaveableStateProvider(client.listKey) {
				DiscoverRows(client, start, menu, onSearch = { searching = true }, onRequests = {
					show(RequestView.Recent)
				}, onSelect = ::select)
			}
		} else Column(requestScreen) {
			if (view == RequestView.Search && !direct) {
				Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
					Text("Search", Modifier.weight(1f), color = CinemaText, fontSize = 34.sp, letterSpacing = (-1.6).sp, fontWeight = FontWeight.SemiBold)
					RequestButton("Edit search", Modifier.focusRequester(start).focusProperties { left = menu }
						.onPreviewKeyEvent {
							if (it.type == KeyEventType.KeyDown) searchFocus.cancel()
							false
						}, icon = R.drawable.wave_search) {
						searching = true
					}
					RequestButton("Refresh") { revision++ }
				}
			} else {
				RequestHeading(if (direct) "Requests" else view.heading)
				Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
					for (tab in RequestView.entries) {
						val active = view == tab
						val marker = if (!active) Modifier else Modifier.focusRequester(start).drawBehind {
							val y = size.height + 5.dp.toPx()
							drawLine(CinemaText, Offset(size.width * .32f, y), Offset(size.width * .68f, y), 2.dp.toPx(), StrokeCap.Round)
						}
						RequestButton(
							tab.label,
							marker.semantics { this.selected = active }
								.focusProperties { if (tab == RequestView.Discover) left = menu },
							active = active, icon = R.drawable.wave_search.takeIf { tab == RequestView.Search },
						) {
							if (tab == RequestView.Search) searching = true else show(tab)
						}
					}
					Spacer(Modifier.weight(1f))
					RequestButton("Refresh") { revision++ }
				}
			}
			if (!direct) key(revision, origin.page) {
				RequestGrid(client, start, menu, query, origin, searchFocus, activity = view == RequestView.Activity,
					category = activityFilter, onCategory = {
						if (page > 1) start.requestFocus()
						activityFilter = it
						page = 1
					}, onPage = {
						start.requestFocus()
						page = it
					}, onSelect = ::select)
			}
		}
		if (searching) RequestSearchDialog(
			initial = query.orEmpty(),
			onDismiss = { searching = false },
			onSearch = {
				searching = false
				show(RequestView.Search, text = it)
			},
		)
		selected?.let { item ->
			RequestDetailsDialog(
				item = item,
				client = client,
				onDismiss = { if (direct) goBack() else selected = null },
				onSuccess = {
					selected = null
					val destination = if (view == RequestView.Pending || view == RequestView.Activity) view else RequestView.Recent
					show(destination, message = it)
				},
			)
		}
	}
}

@Composable
private fun RequestGrid(
	client: RequestsClient, tab: FocusRequester, menu: FocusRequester,
	query: String?, origin: RequestPage, searchFocus: SearchResultFocus, activity: Boolean,
	category: ActivityFilter, onCategory: (ActivityFilter) -> Unit, onPage: (Int) -> Unit, onSelect: (RequestTitle) -> Unit,
) {
	var local by remember { mutableStateOf<List<BaseItemDto>?>(null) }
	var libraryError by remember { mutableStateOf(false) }
	LaunchedEffect(query) {
		if (query != null) {
			try {
				local = client.library(query)
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (_: Exception) {
				libraryError = true
			}
		}
	}
	var listing by remember(origin) { mutableStateOf<RequestList?>(null) }
	var error by remember(origin) { mutableStateOf<String?>(null) }
	var updated by remember(origin) { mutableStateOf<String?>(null) }
	LaunchedEffect(origin) {
		try {
			listing = client.items(query, origin)
			updated = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH))
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (failure: Exception) {
			error = requestError(failure)
		}
	}
	val updates = LocalRequestProgress.current
	val cards = listing?.items.orEmpty()
	val all = if (activity) cards.map(updates::activityCard) else cards
	val filterFocus = remember { FocusRequester() }
	// Only older plugins need a client-side fallback. Seerr can mark an individual
	// request complete even when other seasons of the same series are still missing.
	val visible = if (activity && !client.libraryTools) all.filter { category.matches(updates.resolve(it).status) } else all
	val pending = origin.pending
	val limited = listing?.limited == true
	Row(
		Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		val heading = when {
			activity -> if (client.libraryTools) "Request updates" else "Request updates on this page"
			query != null -> "Results for “$query”"
			limited -> if (pending) "Pending in the latest 50" else "Latest 50 requests"
			else -> if (pending) "Awaiting approval" else "Request history"
		}
		Text(
			heading, Modifier.weight(1f), color = CinemaText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
			letterSpacing = (-0.55).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
		)
		updated?.let {
			val total = listing?.total ?: visible.size
			val count = when {
				query != null -> "Library & Seerr"
				total > 50 -> "Page ${origin.page}  ·  $total total"
				activity -> "${visible.size} of $total"
				else -> "$total shown"
			}
			Text("$count  ·  Updated $it", color = CinemaMuted, fontSize = 13.sp)
		}
		if (origin.page > 1) RequestButton("Previous", Modifier.padding(start = 10.dp)) { onPage(origin.page - 1) }
		if (listing?.hasMore == true) RequestButton("Next", Modifier.padding(start = 10.dp)) { onPage(origin.page + 1) }
	}

	if (activity) {
		Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
			ActivityFilter.entries.forEach { entry ->
				val count = when {
					!client.libraryTools -> all.count { entry.matches(updates.resolve(it).status) }
					entry == category -> listing?.total
					else -> null
				}
				val trigger = if (entry == category) Modifier.focusRequester(filterFocus) else Modifier
				DiscoverAction(if (count == null) entry.label else "${entry.label}  $count", trigger.focusProperties {
					up = tab
					if (entry == ActivityFilter.All) left = menu
				}, active = entry == category) { onCategory(entry) }
			}
		}
	}
	val message = when {
		error != null -> error
		listing == null -> if (query != null) "Searching…" else "Loading requests…"
		visible.isNotEmpty() -> null
		activity && origin.page > 1 -> "No more updates. Go back to the previous page."
		activity && category == ActivityFilter.All -> "No request updates yet."
		activity && client.libraryTools -> "No ${category.label.lowercase(Locale.ENGLISH)} requests."
		activity -> "No ${category.label.lowercase(Locale.ENGLISH)} requests on this page."
		query != null -> "No matching movies or TV shows. Try another title."
		origin.page > 1 -> "No more requests. Go back to the previous page."
		pending && limited -> "No pending approvals here. Check Seerr for older requests."
		pending -> "No requests are waiting for approval."
		else -> "No requests yet. Search for a movie or TV show to get started."
	}
	if (query != null) {
		CombinedSearchGrid(local, libraryError, visible, message, tab, menu, searchFocus, listing != null, onSelect)
	} else if (message != null) Text(message, Modifier.padding(top = 8.dp), color = CinemaMuted, fontSize = 15.sp)
	else key(category) {
		RequestPosterGrid(visible, if (activity) filterFocus else tab, menu, caption = { item ->
			val badge = updates.resolve(item)
			badge.stateLabel ?: etaLabel(badge.etaSeconds) ?: if (activity) item.profileName ?: item.metadata else item.metadata
		}, onSelect = onSelect)
	}
}

@Composable
private fun CombinedSearchGrid(
	local: List<BaseItemDto>?, libraryError: Boolean, seerr: List<RequestTitle>, seerrMessage: String?,
	tab: FocusRequester, menu: FocusRequester, focus: SearchResultFocus, loaded: Boolean,
	onSelect: (RequestTitle) -> Unit,
) {
	val groups = remember(local) { cinemaGroups(local.orEmpty()).toList() }
	val open = rememberLibraryOpener()
	val availableElsewhere = remember(seerr, local) { seerr.filter { local.orEmpty().availableVersions(it).isEmpty() } }
	val libraryMessage = when {
		libraryError -> "Library unavailable. Try Refresh."
		local == null -> "Searching…"
		groups.isEmpty() -> "No matching movies or TV shows."
		else -> null
	}
	val soleResult = remember { FocusRequester() }
	// Lazy grid items attach during layout. Only move focus when the single visible tile is ready.
	val target = if (loaded && local != null && groups.size + availableElsewhere.size == 1) {
		Modifier.focusRequester(soleResult).onGloballyPositioned {
			if (focus.take(groups.size, availableElsewhere.size)) soleResult.requestFocus()
		}
	} else Modifier
	// A partial show belongs in both sections. Play the library copy above
	// or open its current season choices in the Seerr section.
	PosterGrid(keepHeadings = true) { cell ->
		item("local") {
			SearchSection("Your library", libraryMessage)
		}
		posterRows(groups, { it.first().id }) { index, versions ->
			LibraryTile(versions, cell.then(target).focusProperties {
				if (index % 5 == 0) left = menu
				if (index < 5) up = tab
			}) { open(versions) }
		}
		item("seerr") {
			SearchSection("Seerr", seerrMessage ?: "All matches are in your library.".takeIf { availableElsewhere.isEmpty() })
		}
		posterRows(availableElsewhere, { item -> "${item.type}-${item.tmdbId}" }) { index, item ->
			RequestTile(item, cell.then(target).focusProperties {
				if (index % 5 == 0) left = menu
				if (groups.isEmpty() && index < 5) up = tab
			}) { onSelect(item) }
		}
	}
}

@Composable
private fun SearchSection(title: String, message: String?) {
	Row(Modifier.padding(top = 5.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
		Text(title, color = CinemaText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
		message?.let { Text(it, Modifier.padding(start = 13.dp), color = CinemaMuted, fontSize = 14.sp) }
	}
}

@Composable
internal fun RequestPosterGrid(
	items: List<RequestTitle>, tab: FocusRequester, menu: FocusRequester? = null,
	onFocus: (Int) -> Unit = {}, calendar: Boolean = false, caption: (RequestTitle) -> String = { it.metadata },
	spotlights: List<FeaturePick> = emptyList(), onSelect: (RequestTitle) -> Unit,
) {
	val columns = 5
	val feature = remember { FocusRequester() }
	PosterGrid { cell ->
		if (spotlights.isNotEmpty() && menu != null) {
			item("spotlight") {
				DiscoveryFeature(spotlights, tab, menu, feature, 164.dp, onSelect)
			}
		}
		posterRows(items, { item -> item.id?.toString() ?: "${item.type}-${item.tmdbId}" }) { index, item ->
			RequestTile(
				item, cell.onFocusChanged { if (it.isFocused) onFocus(index) }.focusProperties {
					if (menu != null && index % columns == 0) left = menu
					if (index < columns && spotlights.isEmpty()) up = tab
				}, caption = if (calendar) item.releaseDate?.format(calendarDate) ?: item.metadata else caption(item),
			) { onSelect(item) }
		}
	}
}
