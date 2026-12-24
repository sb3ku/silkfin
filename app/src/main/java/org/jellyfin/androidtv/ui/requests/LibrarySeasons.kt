package org.jellyfin.androidtv.ui.requests

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.*
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.Text
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val SeasonPageSize = 10
internal data class SeasonPremiere(val number: Int, val airDate: LocalDate)

internal fun JsonObject.premieres(today: LocalDate): List<SeasonPremiere> =
	(get("upcomingSeasons") as? JsonArray).orEmpty().mapNotNull { entry ->
		val row = entry as? JsonObject ?: return@mapNotNull null
		val season = (row["number"] as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 } ?: return@mapNotNull null
		val date = (row["airDate"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
		val day = runCatching { LocalDate.parse(date) }.getOrNull()?.takeIf { it > today } ?: return@mapNotNull null
		SeasonPremiere(season, day)
	}.sortedBy { it.airDate }.distinctBy { it.number }.take(12)

private enum class SeasonView(val label: String) {
	Library("Library series"), Upcoming("Coming soon"), Missing("Missing seasons");

	fun filter(shows: List<RequestTitle>) = when (this) {
		Library -> shows
		Upcoming -> shows.filter { it.upcomingSeasons.isNotEmpty() }.sortedBy { it.upcomingSeasons.first().airDate }
		Missing -> shows.filter { it.availableSeasons.isNotEmpty() }
	}
}

private val premiereDate = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

@Composable
internal fun LibrarySeasons(
	client: RequestsClient, tab: FocusRequester, menu: FocusRequester, select: (RequestTitle) -> Unit,
) {
	var page by rememberSaveable { mutableIntStateOf(1) }
	var view by rememberSaveable { mutableStateOf(SeasonView.Library) }
	val focus = remember { FocusRequester() }
	var rows by remember(page) { mutableStateOf<List<RequestTitle>?>(null) }
	var next by remember(page) { mutableStateOf(false) }
	var skipped by remember(page) { mutableIntStateOf(0) }
	var attempt by remember { mutableIntStateOf(0) }
	var failed by remember(page, attempt) { mutableStateOf(false) }
	LaunchedEffect(page, attempt) {
		try {
			// Only check series on the requested page. At most two simultaneous Seerr calls.
			val shows = client.librarySeries(page)
			val batch = shows.take(SeasonPageSize)
			val previews = batch.chunked(2).flatMap { pair ->
				coroutineScope {
					pair.map { show ->
						async {
							val id = show.providerIds?.entries?.firstOrNull { it.key.equals("Tmdb", true) }
								?.value?.toIntOrNull() ?: return@async null
							try {
								client.seasonPreview(id, show.productionYear ?: return@async null)
							} catch (cancelled: CancellationException) {
								throw cancelled
							} catch (_: Exception) {
								null
							}
						}
					}.awaitAll().filterNotNull()
				}
			}
			skipped = batch.size - previews.size
			next = shows.size > SeasonPageSize
			rows = previews.distinctBy { it.key }
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			failed = true
		}
	}
	val shows = rows.orEmpty()
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
		SeasonView.entries.forEach { entry ->
			val active = view == entry
			val anchor = if (active) Modifier.focusRequester(focus) else Modifier
			DiscoverAction("${entry.label}  ${entry.filter(shows).size}", anchor.focusProperties {
				up = tab
				if (entry == SeasonView.Library) left = menu
			}, active = active) { view = entry }
		}
		Spacer(Modifier.weight(1f))
		Text("Page $page", color = CinemaMuted, fontSize = 13.sp)
		if (page > 1) DiscoverAction("Previous", Modifier) { focus.requestFocus(); page-- }
		if (next) DiscoverAction("Next", Modifier) { focus.requestFocus(); page++ }
	}
	Spacer(Modifier.height(10.dp))
	val visible = view.filter(shows)
	if (failed || skipped > 0) {
		val message = if (failed) "Couldn’t load your library" else "$skipped series unavailable or unmatched"
		RequestButton("$message   ·   Retry") { focus.requestFocus(); attempt++ }
	} else Text(
		when {
			rows == null -> "Checking premiere dates and available seasons…"
			visible.isEmpty() -> "No matching series on this page."
			view == SeasonView.Upcoming -> "Upcoming season premieres on this page"
			else -> "Open a series to request missing seasons. Only released seasons can be selected."
		}, color = CinemaMuted, fontSize = 13.sp,
	)
	Spacer(Modifier.height(9.dp))
	key(page, view) {
		RequestPosterGrid(visible, focus, menu, caption = { item ->
			val premiere = item.upcomingSeasons.firstOrNull()
			when {
				view != SeasonView.Missing && premiere != null -> "S${premiere.number}  ·  ${premiere.airDate.format(premiereDate)}"
				item.availableSeasons.isNotEmpty() -> "Missing  ·  ${seasonLabel(item.availableSeasons)}"
				else -> item.metadata
			}
		}, onSelect = select)
	}
}
