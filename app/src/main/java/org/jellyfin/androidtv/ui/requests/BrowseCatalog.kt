package org.jellyfin.androidtv.ui.requests

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val calendarDate: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d  ·  yyyy", Locale.ENGLISH)
private val monthLabel = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val providers = mapOf(8 to "Netflix", 337 to "Disney+", 9 to "Prime Video", 350 to "Apple TV+", 1899 to "Max", 384 to "HBO Max")
private val tvGenres = setOf(16, 35, 80, 99, 18, 10751, 9648, 37, 10759, 10762, 10763, 10764, 10765, 10766, 10767, 10768)

internal data class CatalogFilter(
	val type: String, val provider: Int, val region: String, val genre: Int, val year: Int, val rating: Int, val month: YearMonth?,
) {
	val params get() = buildMap {
		put("type", type)
		if (month != null) {
			put("month", month.toString())
		} else {
			if (provider > 0) {
				put("provider", provider.toString())
				put("region", region)
			}
			if (genre > 0) put("genre", genre.toString())
			if (year > 0) put("year", year.toString())
			if (rating > 0) put("rating", rating.toString())
		}
	}
}

internal fun upcomingReleases(choices: List<RequestTitle>, today: LocalDate): List<RequestTitle> =
	choices.filter { !it.isSeries && it.releaseDate?.let { date -> !date.isBefore(today) } == true }
		.distinctBy { it.key }.sortedBy { it.releaseDate }

private data class Choice(val title: String, val options: Map<String, String>, val current: String, val choose: (String) -> Unit)

@Composable
internal fun BrowseCatalog(client: RequestsClient, calendar: Boolean, upcoming: DiscoveryShelf?, tab: FocusRequester, menu: FocusRequester, select: (RequestTitle) -> Unit) {
	val today = remember { YearMonth.now() }
	var tv by rememberSaveable { mutableStateOf(false) }
	var region by rememberSaveable { mutableStateOf(Locale.getDefault().country.takeIf { it.length == 2 } ?: "US") }
	var provider by rememberSaveable { mutableIntStateOf(0) }
	var genre by rememberSaveable { mutableIntStateOf(0) }
	var year by rememberSaveable { mutableIntStateOf(0) }
	var rating by rememberSaveable { mutableIntStateOf(0) }
	var offset by rememberSaveable { mutableIntStateOf(-1) }
	val coming = calendar && offset < 0 && !tv
	var chooser by remember { mutableStateOf<Choice?>(null) }
	val filter = CatalogFilter(if (tv) "tv" else "movie", provider, region, genre, year, rating, if (calendar) today.plusMonths(offset.coerceAtLeast(0).toLong()) else null)
	val first = remember { FocusRequester() }
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
		val chip = Modifier.focusProperties { up = tab }
		DiscoverAction(if (tv) "TV Shows" else "Movies", Modifier.focusRequester(first).focusProperties { left = menu; up = tab }, active = true) {
			tv = !tv
			genre = 0
		}
		if (calendar) {
			DiscoverAction(if (coming) "Coming soon" else requireNotNull(filter.month).format(monthLabel), chip, dropdown = true) {
				val months = (0..11).associate { it.toString() to today.plusMonths(it.toLong()).format(monthLabel) }
				chooser = Choice("Release month", if (tv) months else mapOf("-1" to "Coming soon") + months,
					if (coming) "-1" else offset.coerceAtLeast(0).toString()) { offset = it.toInt() }
			}
		} else {
			fun pick(name: String, current: Int, options: Map<Int, String>, set: (Int) -> Unit) {
				val values = mapOf(0 to "Any") + options
				chooser = Choice(name, values.mapKeys { it.key.toString() }, current.toString()) { set(it.toInt()) }
			}
			DiscoverAction(providers[provider] ?: "Provider", chip, active = provider > 0, dropdown = true) {
				pick("Streaming provider", provider, providers) { provider = it }
			}
			DiscoverAction(region, chip, dropdown = true) {
				val countries = Locale.getISOCountries().associateWith { Locale("", it).getDisplayCountry(Locale.ENGLISH) }
				chooser = Choice("Provider region", countries.entries.sortedBy { it.value }.associate { it.toPair() }, region) { region = it }
			}
			DiscoverAction(tmdbGenres[genre] ?: "Genre", chip, active = genre > 0, dropdown = true) {
				pick("Genre", genre, tmdbGenres.filterKeys { if (tv) it in tvGenres else it < 10759 || it == 10770 }) { genre = it }
			}
			DiscoverAction(if (year > 0) year.toString() else "Year", chip, active = year > 0, dropdown = true) {
				pick("Release year", year, (today.year + 1 downTo 1900).associateWith(Int::toString)) { year = it }
			}
			DiscoverAction(if (rating > 0) "$rating+" else "Rating", chip, active = rating > 0, dropdown = true) {
				pick("Minimum TMDB score", rating, (9 downTo 1).associateWith { "$it+" }) { rating = it }
			}
		}
	}
	chooser?.let { choice ->
		DialogBase(true, { chooser = null }) {
			Column(Modifier.width(654.dp).heightIn(max = 382.dp).background(CinemaNight, RoundedCornerShape(18.dp)).padding(24.dp)) {
				Text(choice.title, color = CinemaText, fontSize = 23.sp)
				Spacer(Modifier.height(18.dp))
				LazyVerticalGrid(GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
					items(choice.options.keys.toList()) { id ->
						RequestButton(choice.options.getValue(id), active = choice.current == id) { choice.choose(id); chooser = null }
					}
				}
			}
		}
	}
	Spacer(Modifier.height(12.dp))
	key(filter, coming) {
		var page by remember { mutableIntStateOf(1) }
		var result by remember { mutableStateOf<DiscoveryShelf?>(null) }
		var failed by remember { mutableStateOf(false) }
		var retry by remember { mutableIntStateOf(0) }
		LaunchedEffect(page, retry) {
			failed = false
			try {
				val next = if (coming) {
					val source = upcoming ?: client.discover("upcoming", 1).single()
					val picks = upcomingReleases(source.items, LocalDate.now())
					source.copy(items = picks, hasMore = false)
				} else client.browse(filter, page)
				result = result?.append(next) ?: next
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (_: Exception) {
				failed = true
			}
		}
		val current = result
		if (failed) RequestButton("Couldn’t load catalog  ·  Retry") { first.requestFocus(); retry++ }
		else Text(when {
			current == null -> "Loading titles…"
			current.items.isEmpty() -> "No matches. Try another selection."
			coming -> "Upcoming highlights   ·   Select a month to see all releases"
			calendar -> if (tv) "Series premieres by air date" else "Movies by release date"
			else -> "By popularity" + if (rating != 0) "   ·   At least 50 ratings" else ""
		}, color = CinemaMuted, fontSize = 13.sp)
		Spacer(Modifier.height(9.dp))
		if (current != null) RequestPosterGrid(current.items, first, menu, onFocus = { index ->
			if (!failed && current.hasMore && index >= current.items.size - 6) page = current.page + 1
		}, calendar = calendar, onSelect = select)
	}
}
