package org.jellyfin.androidtv.ui.requests

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import org.koin.compose.koinInject
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val calendarDate: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d  ·  yyyy", Locale.ENGLISH)
private val monthLabel = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
// Use the same TMDB artwork origin as Discover posters. The name remains visible offline.
private data class StreamingProvider(val id: Int, val name: String, val accent: Color, val logo: String)
private val streamingProviders = listOf(
	StreamingProvider(8, "Netflix", Color(0xFFFF999B), "rK1KljqmbvO9HQa1PBFLILWah72"),
	StreamingProvider(337, "Disney+", Color(0xFFA3E3E4), "5eZ872CghnHFLB1j8grszbrx0dx"),
	StreamingProvider(9, "Prime Video", Color(0xFFA3D8FF), "gMZdpavHmxFNnLpMHwVxfqeux2g"),
	StreamingProvider(350, "Apple TV", CinemaIvory, "v9SnyvYt0U3KGgBH3Sbh3z4yODe"),
	StreamingProvider(1899, "HBO Max", Color(0xFFD5C6FF), "skypuy7SXuugIQeYg0IglmzoKaS"),
)

internal fun providerForRegion(id: Int, region: String): Int = when (id) {
	9 -> if (region in setOf("US", "GB", "DE", "JP")) 9 else 119
	384 -> 1899
	else -> id
}

private val providers = streamingProviders.associate { it.id to it.name }
private val runtimes = mapOf(
	"Any" to (0..0), "Under 30 min" to (1..29), "30–59 min" to (30..59), "60–89 min" to (60..89),
	"90–119 min" to (90..119), "120–149 min" to (120..149), "150+ min" to (150..0),
)
private val tvGenres = setOf(16, 35, 80, 99, 18, 10751, 9648, 37, 10759, 10762, 10763, 10764, 10765, 10766, 10767, 10768)

internal data class CatalogFilter(
	val type: String, val provider: Int, val region: String, val genre: Int, val year: Int, val rating: Int, val month: YearMonth?,
	val decade: Int = 0, val minRuntime: Int = 0, val maxRuntime: Int = 0, val language: String = "",
) {
	val params get() = buildMap {
		put("type", type)
		if (month != null) {
			put("month", month.toString())
		} else {
			if (provider > 0) {
				put("provider", providerForRegion(provider, region).toString())
				put("region", region)
			}
			if (genre > 0) put("genre", genre.toString())
			if (year > 0) put("year", year.toString())
			else if (decade > 0) put("decade", decade.toString())
			if (minRuntime > 0) put("minRuntime", minRuntime.toString())
			if (maxRuntime > 0) put("maxRuntime", maxRuntime.toString())
			if (language.isNotEmpty()) put("language", language)
			if (rating > 0) put("rating", rating.toString())
		}
	}
}

internal fun upcomingReleases(choices: List<RequestTitle>, today: LocalDate): List<RequestTitle> =
	choices.filter { !it.isSeries && it.releaseDate?.let { date -> !date.isBefore(today) } == true }
		.distinctBy { it.key }.sortedBy { it.releaseDate }

private data class Choice(val title: String, val options: Map<String, String>, val current: String, val choose: (String) -> Unit)

@Composable
private fun ProviderButton(provider: StreamingProvider, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
	val logo = rememberAsyncImagePainter("https://image.tmdb.org/t/p/w92/${provider.logo}.png", koinInject<ImageLoader>())
	val status by logo.state.collectAsState()
	var focused by remember { mutableStateOf(false) }
	val shape = RoundedCornerShape(9.dp)
	val outline = when {
		focused -> CinemaIvory
		active -> provider.accent
		else -> Color(0x25FFFFFF)
	}
	ButtonBase(
		onClick, modifier.height(43.dp).semantics { selected = active }.onFocusChanged { focused = it.isFocused }
			.border(if (active || focused) 1.5.dp else .7.dp, outline, shape),
		shape = shape, colors = ButtonDefaults.colors(
			containerColor = if (active) provider.accent.copy(alpha = .14f) else Color(0xFF202124),
			focusedContainerColor = CinemaIvory,
		),
	) {
		Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			if (status is AsyncImagePainter.State.Success)
				Image(logo, null, Modifier.size(24.dp).clip(RoundedCornerShape(5.dp)))
			Text(
				provider.name, color = if (focused) CinemaNight else provider.accent,
				fontWeight = if (provider.id == 350) FontWeight.SemiBold else FontWeight.ExtraBold,
				letterSpacing = (-.3).sp,
				fontSize = 13.5.sp, maxLines = 1,
			)
		}
	}
}

@Composable
internal fun BrowseCatalog(
	client: RequestsClient, calendar: Boolean, upcoming: DiscoveryShelf?, tab: FocusRequester, menu: FocusRequester,
	select: (RequestTitle) -> Unit, streaming: Boolean = false, reload: Int = 0,
) {
	val today = remember { YearMonth.now() }
	var tv by rememberSaveable { mutableStateOf(false) }
	var region by rememberSaveable { mutableStateOf(Locale.getDefault().country.takeIf { it.length == 2 } ?: "US") }
	var provider by rememberSaveable { mutableIntStateOf(if (streaming) 8 else 0) }
	var runtime by rememberSaveable { mutableStateOf("Any") }
	var language by rememberSaveable { mutableStateOf("") }
	var decade by rememberSaveable { mutableIntStateOf(0) }
	var genre by rememberSaveable { mutableIntStateOf(0) }
	var year by rememberSaveable { mutableIntStateOf(0) }
	var rating by rememberSaveable { mutableIntStateOf(0) }
	var offset by rememberSaveable { mutableIntStateOf(-1) }
	var personal by rememberSaveable { mutableStateOf(false) }
	val library = calendar && client.libraryTools && personal
	val libraryFocus = remember { FocusRequester() }
	val coming = calendar && offset < 0 && !tv
	var chooser by remember { mutableStateOf<Choice?>(null) }
	val duration = runtimes.getValue(runtime)
	val filter = CatalogFilter(
		if (tv) "tv" else "movie", provider, region, genre, year, rating,
		if (calendar) today.plusMonths(offset.coerceAtLeast(0).toLong()) else null,
		decade, duration.first, duration.last, language,
	)
	val advanced = !calendar && !streaming && client.advancedFilters
	val selectedProvider = remember { FocusRequester() }
	val extra = remember { FocusRequester() }
	if (streaming) {
		// Down from Streaming returns to the selected service, even after switching sections.
		Row(Modifier.fillMaxWidth().focusProperties {
			onEnter = { if (requestedFocusDirection == FocusDirection.Down) selectedProvider.requestFocus() }
		}.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			streamingProviders.forEach { service ->
				val active = provider == service.id
				val anchor = if (active) Modifier.focusRequester(selectedProvider) else Modifier
				ProviderButton(service, active, anchor.weight(1f).focusProperties {
					up = tab
					if (service == streamingProviders.first()) left = menu
				}) { provider = service.id }
			}
		}
		Spacer(Modifier.height(8.dp))
	}
	val first = remember { FocusRequester() }
	// Returning from posters or the spotlight restores the exact filter in each row.
	Row(Modifier.fillMaxWidth().focusRequester(first).focusRestorer().focusGroup(),
		horizontalArrangement = Arrangement.spacedBy(3.dp)) {
		val above = if (streaming) selectedProvider else tab
		val chip = Modifier.focusProperties { up = above }
		DiscoverAction(if (tv) "TV Shows" else "Movies", Modifier.focusProperties { left = menu; up = above }, active = !library) {
			if (library) personal = false else tv = !tv
			genre = 0
		}
		if (calendar) {
			DiscoverAction(if (coming) "Coming soon" else requireNotNull(filter.month).format(monthLabel), chip, dropdown = true) {
				val months = (0..11).associate { it.toString() to today.plusMonths(it.toLong()).format(monthLabel) }
				chooser = Choice("Release month", if (tv) months else mapOf("-1" to "Coming soon") + months,
					if (coming) "-1" else offset.coerceAtLeast(0).toString()) { offset = it.toInt(); personal = false }
			}
			if (client.libraryTools) DiscoverAction("Coming to your library", chip.focusRequester(libraryFocus), active = library) {
				personal = !personal
			}
		} else {
			fun pick(name: String, current: Int, options: Map<Int, String>, set: (Int) -> Unit) {
				val values = mapOf(0 to "Any") + options
				chooser = Choice(name, values.mapKeys { it.key.toString() }, current.toString()) { set(it.toInt()) }
			}
			if (!streaming) DiscoverAction(providers[provider] ?: "Provider", chip, active = provider > 0, dropdown = true) {
				pick("Streaming provider", provider, providers) { provider = it }
			}
			DiscoverAction(region, chip, dropdown = true) {
				val countries = Locale.getISOCountries().associateWith { Locale("", it).getDisplayCountry(Locale.ENGLISH) }
				chooser = Choice("Provider region", countries.entries.sortedBy { it.value }.associate { it.toPair() }, region) { region = it }
			}
			if (!streaming) DiscoverAction(tmdbGenres[genre] ?: "Genre", chip, active = genre > 0, dropdown = true) {
				pick("Genre", genre, tmdbGenres.filterKeys { if (tv) it in tvGenres else it < 10759 || it == 10770 }) { genre = it }
			}
			if (!streaming) DiscoverAction(if (year > 0) year.toString() else "Year", chip, active = year > 0, dropdown = true) {
				pick("Release year", year, (today.year + 1 downTo 1900).associateWith(Int::toString)) { year = it; decade = 0 }
			}
			if (!streaming) DiscoverAction(if (rating > 0) "$rating+" else "Rating", chip, active = rating > 0, dropdown = true) {
				pick("Minimum TMDB score", rating, (9 downTo 1).associateWith { "$it+" }) { rating = it }
			}
		}
	}
	if (advanced) {
		Row(Modifier.fillMaxWidth().padding(top = 8.dp).focusRequester(extra).focusRestorer().focusGroup(),
			horizontalArrangement = Arrangement.spacedBy(3.dp)) {
			DiscoverAction(if (decade > 0) "${decade}s" else "Decade", Modifier.focusProperties {
				left = menu
			}, active = decade > 0, dropdown = true) {
				val decades = (today.year / 10 * 10 downTo 1900 step 10).associate { it.toString() to "${it}s" }
				chooser = Choice("Release decade", mapOf("0" to "Any") + decades, decade.toString()) { decade = it.toInt(); year = 0 }
			}
			DiscoverAction(if (runtime == "Any") "Runtime" else runtime, Modifier, active = runtime != "Any", dropdown = true) {
				chooser = Choice(if (tv) "Episode runtime" else "Movie runtime", runtimes.keys.associateWith { it }, runtime) { runtime = it }
			}
			val selected = if (language.isEmpty()) "Language" else Locale(language).getDisplayLanguage(Locale.ENGLISH)
			DiscoverAction(selected, Modifier, active = language.isNotEmpty(), dropdown = true) {
				val languages = Locale.getISOLanguages().filter { it.length == 2 }
					.associateWith { Locale(it).getDisplayLanguage(Locale.ENGLISH) }
					.entries.sortedBy { it.value }.associate { it.toPair() }
				chooser = Choice("Original language", mapOf("" to "Any") + languages, language) { language = it }
			}
			DiscoverAction("Reset", Modifier) {
				provider = 0
				genre = 0
				year = 0
				rating = 0
				decade = 0
				runtime = "Any"
				language = ""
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
	if (library) {
		LibraryCalendar(client, libraryFocus, menu, select)
		return
	}
	key(filter, coming, reload) {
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
			streaming -> "Popular on ${providers[provider]}   ·   $region   ·   " + if (tv) "TV shows" else "Movies"
			coming -> "Upcoming highlights   ·   Select a month to see all releases"
			calendar -> if (tv) "Series premieres by air date" else "Movies by release date"
			else -> "By popularity" + if (rating != 0) "   ·   At least 50 ratings" else ""
		}, color = CinemaMuted, fontSize = 13.sp)
		Spacer(Modifier.height(12.dp))
		val spotlight = remember(current) {
			if (!streaming) emptyList() else current?.items.orEmpty().filter { it.backdrop != null }
				.take(5).map { FeaturePick(it, "Spotlight on ${providers[provider]}") }
		}
		if (current != null) RequestPosterGrid(current.items, if (advanced) extra else first, menu, onFocus = { index ->
			if (!failed && current.hasMore && index >= current.items.size - 6) page = current.page + 1
		}, calendar = calendar, spotlights = spotlight, onSelect = select)
	}
}
