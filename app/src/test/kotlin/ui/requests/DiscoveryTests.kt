package org.jellyfin.androidtv.ui.requests

import androidx.compose.ui.unit.dp
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeout
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class DiscoveryTests : FunSpec({
	test("A fresh Discover entry builds only the visible page and adds shelves without orphan focus targets") {
		initialShelfCount(8, true, true, true) shouldBe 0
		initialShelfCount(8, true, true, false) shouldBe 2
		initialShelfCount(8, true, false, false) shouldBe 2
		initialShelfCount(1, true, false, false) shouldBe 1
		initialShelfCount(8, false, true, true) shouldBe 8
		val sizes = listOf(7, 0, 5)
		adjacentShelf(sizes, 0, 1, 1) shouldBe null
		adjacentShelf(sizes, 0, 1, 2) shouldBe null
		adjacentShelf(sizes, 0, 1, 3) shouldBe 2
		adjacentShelf(sizes, 2, -1, 3) shouldBe 0
	}

	test("Discover hands a fresh preview to the same signed-in session only once") {
		val clock = TestTimeSource()
		val session = Session(UUID.randomUUID(), UUID.randomUUID(), "test token")
		val current = MutableStateFlow<Session?>(session)
		val status = MutableStateFlow(SessionRepositoryState.READY)
		val repository = mockk<SessionRepository>()
		every { repository.currentSession } returns current
		every { repository.state } returns status
		fun client(active: Session = session) = RequestsClient(mockk(), repository, active)
		fun preview() = DiscoverPreview(client(), clock.markNow())
		val frame = preview()
		frame.take(client()) shouldBe frame.feed
		frame.take(client()) shouldBe null
		preview().take(client(session.copy())) shouldBe null
		val stale = preview()
		clock += 5.seconds
		stale.take(client()) shouldBe null
		status.value = SessionRepositoryState.SWITCHING_SESSION
		preview().take(client()) shouldBe null
		status.value = SessionRepositoryState.READY
		current.value = null
		preview().take(client()) shouldBe null
	}

	test("Opening Discover during preview shares the three loads and paints the personalized title once") {
		val client = mockk<RequestsClient>()
		val first = requireNotNull(requestShortcut("First", "movie", 1))
		val match = requireNotNull(requestShortcut("Match", "movie", 2)).copy(genres = listOf("Adventure"))
		val shelf = DiscoveryShelf("movies", "Movies", 1, false, listOf(first, match))
		val watched = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = "Yesterday", genres = listOf("Adventure"))
		val history = CompletableDeferred<List<BaseItemDto>>()
		coEvery { client.watched() } coAnswers { history.await() }
		coEvery { client.library() } returns listOf(watched)
		coEvery { client.discover() } returns listOf(shelf)
		val feed = DiscoverFeed()
		withTimeout(2_000) {
			val hover = async(start = CoroutineStart.UNDISPATCHED) { feed.load(client) }
			val live = async(start = CoroutineStart.UNDISPATCHED) { feed.load(client) }
			feed.shelves shouldBe null
			history.complete(listOf(watched))
			hover.await()
			live.await()
		}
		feed.shelves shouldBe listOf(shelf)
		feed.picks.first().item shouldBe match
		coVerify(exactly = 1) { client.watched() }
		coVerify(exactly = 1) { client.library() }
		coVerify(exactly = 1) { client.discover() }
	}

	test("A failed catalog leaves Discover collections available and allows a new attempt") {
		val client = mockk<RequestsClient>()
		coEvery { client.watched() } throws IllegalStateException()
		coEvery { client.library() } returns emptyList()
		coEvery { client.discover() } throws IllegalStateException()
		val feed = DiscoverFeed()
		feed.load(client)
		feed.library shouldBe emptyList()
		feed.error shouldBe requestError(IllegalStateException())
		feed.shelves shouldBe null
	}

	test("Scrolling through two visible history rows moves one complete row in either direction") {
		PosterGridScroll.calculateScrollDistance(400f, 200f, 400f) shouldBe 200f
		PosterGridScroll.calculateScrollDistance(-200f, 200f, 400f) shouldBe -200f
		PosterGridScroll.calculateScrollDistance(200f, 200f, 400f) shouldBe 0f
	}
	test("Streaming scrolls the focused row to the top without leaving captions from the preceding row") {
		PosterGridScroll.calculateScrollDistance(60f, 280f, 289f) shouldBe 60f
		PosterGridScroll.calculateScrollDistance(-263f, 280f, 289f) shouldBe -263f
		PosterGridScroll.calculateScrollDistance(0f, 289f, 289f) shouldBe 0f
		PosterGridScroll.calculateScrollDistance(210f, 180f, 409f) shouldBe 0f
	}

	test("The focused border grows inside its slot at both edges of the scroll viewport") {
		discoveryScale(0f) shouldBe .982f
		discoveryScale(1f) shouldBe 1f
		discoveryScale(1.05f) shouldBe 1f
	}

	test("Streaming uses the regional Prime Video catalog and the current HBO Max ID") {
		providerForRegion(9, "PL") shouldBe 119
		providerForRegion(9, "US") shouldBe 9
		providerForRegion(384, "PL") shouldBe 1899
		providerForRegion(337, "PL") shouldBe 337
	}

	test("Up after Down keeps both complete shelves in place on a 960 by 540 TV canvas") {
		val layout = DiscoverShelfLayout(835.5.dp, 409.dp)
		val scroll = DiscoverScrollSpec(layout.top.value, layout.bottom.value)
		val lower = 409f - layout.bottom.value - layout.tileHeight.value
		val upper = lower - (layout.tileHeight + layout.rowSpace + layout.header + layout.gap).value
		(upper >= (layout.header + layout.gap).value) shouldBe true
		scroll.calculateScrollDistance(upper, layout.tileHeight.value, 409f) shouldBe 0f
		scroll.calculateScrollDistance(lower, layout.tileHeight.value, 409f) shouldBe 0f
	}

	test("View all stays at the right edge on short shelves and follows the last poster on long ones") {
		for (width in listOf(835.5.dp, 840.dp, 1040.dp)) {
			val layout = DiscoverShelfLayout(width, 409.dp)
			for (ranked in listOf(false, true)) {
				val slot = layout.tileWidth + layout.spacing + if (ranked) layout.rankWidth else 0.dp
				for (size in 1..(if (ranked) 4 else 6)) {
					val end = slot * size + layout.viewAllInset(size, ranked) + layout.tileWidth
					(kotlin.math.abs((end - width).value) < .01f) shouldBe true
				}
				layout.viewAllInset(20, ranked) shouldBe 0.dp
			}
		}
	}

	test("Horizontal scroll tracks the focused poster in either direction without vertical heading margins") {
		DiscoverRowScroll.calculateScrollDistance(350f, 100f, 800f) shouldBe 0f
		DiscoverRowScroll.calculateScrollDistance(470f, 100f, 800f) shouldBe 120f
		DiscoverRowScroll.calculateScrollDistance(230f, 100f, 800f) shouldBe -120f
	}

	test("A focused poster or View all inside the safe area never scrolls when moving sideways") {
		val scroll = DiscoverScrollSpec(heading = 40f, bottom = 24f)
		scroll.calculateScrollDistance(82f, 160f, 400f) shouldBe 0f
		scroll.calculateScrollDistance(216f, 160f, 400f) shouldBe 0f
	}

	test("Changing shelves scrolls once, just far enough for the heading or bottom margin") {
		val scroll = DiscoverScrollSpec(heading = 40f, bottom = 24f)
		scroll.calculateScrollDistance(300f, 160f, 400f) shouldBe 84f
		scroll.calculateScrollDistance(-38f, 160f, 400f) shouldBe -78f
		scroll.calculateScrollDistance(40f, 160f, 400f) shouldBe 0f
		scroll.calculateScrollDistance(0f, 401f, 400f) shouldBe 0f
	}

	test("Movie, TV and trending shelves retain the complete first page and ranking") {
		val items = (1..20).map { requireNotNull(requestShortcut("Title $it", "movie", it)) }
		val movies = DiscoveryShelf("movies", "Movies", 1, true, items)
		val trending = movies.copy(key = "trending", items = items.reversed())
		val shows = movies.copy(key = "series", items = items.map { it.copy(type = "tv") })
		val rows = listOf(movies, trending, shows)
		rows.previews() shouldBe rows
	}

	test("Only approaching the last five posters prefetches a second page, then View all continues paging") {
		val items = (1..20).map { requireNotNull(requestShortcut("Title $it", "tv", it)) }
		val shows = DiscoveryShelf("series", "TV Shows", 1, true, items)
		shows.shouldLoadMore(-1, preview = true) shouldBe false
		shows.shouldLoadMore(14, preview = true) shouldBe false
		shows.shouldLoadMore(15, preview = true) shouldBe true
		shows.copy(hasMore = false).shouldLoadMore(19, preview = true) shouldBe false
		val next = shows.copy(page = 2)
		next.shouldLoadMore(19, preview = true) shouldBe false
		next.shouldLoadMore(19, preview = false) shouldBe true
		next.copy(page = 500).shouldLoadMore(19, preview = false) shouldBe false
	}

	test("A page shared with View all keeps suppressed repeats out of the shelf and preserves the selected poster") {
		val items = (1..30).map { requireNotNull(requestShortcut("Title $it", "movie", it)) }
		val first = DiscoveryShelf("movies", "Movies", 1, true, items.take(20))
		val other = first.copy(key = "upcoming", items = items.take(7))
		val preview = listOf(other, first).previews().last()
		val selected = preview.items.last().discoverIdentity
		val full = first.append(first.copy(page = 2, items = listOf(items.first()) + items.drop(18)))
		val paged = preview.previewWithPages(first, full)
		paged.items shouldBe items.drop(7)
		paged.posterIndex(selected) shouldBe preview.posterIndex(selected)
		full.items shouldBe items
		full.hasMore shouldBe true
	}

	test("A preview only removes repeats the viewer could actually see in the preceding row") {
		val items = (1..8).map { requireNotNull(requestShortcut("Title $it", "movie", it)) }
		val first = DiscoveryShelf("movies", "Movies", 1, false, items)
		val short = first.copy(key = "upcoming", items = listOf(items.first(), items.last()))
		listOf(first, short).previews().last().items.map { it.tmdbId } shouldBe listOf(8)
		listOf(short).previews().single().items.size shouldBe 2
	}

	test("Discover moves directly between posters, skipping empty or loading rows in both directions") {
		val sizes = listOf(10, 0, 0, 1, 21)
		adjacentShelf(sizes, 0, 1) shouldBe 3
		adjacentShelf(sizes, 3, -1) shouldBe 0
		adjacentShelf(sizes, 3, 1) shouldBe 4
		adjacentShelf(sizes, 0, -1) shouldBe null
		adjacentShelf(sizes, 4, 1) shouldBe null
	}

	test("A shelf keeps its last poster beyond the initial viewport, falling back to the first after a shorter refresh") {
		shelfPosterIndex(null, 10) shouldBe 0
		shelfPosterIndex(14, 21) shouldBe 14
		shelfPosterIndex(14, 1) shouldBe 0
		shelfPosterIndex(0, 0) shouldBe null
	}

	test("Combined search waits for both sources and focuses a sole visible result only once") {
		val focus = SearchResultFocus()
		focus.take(1, null) shouldBe false
		focus.take(1, 0) shouldBe true
		focus.take(1, 0) shouldBe false
		SearchResultFocus().take(null, 1) shouldBe false
		SearchResultFocus().take(0, 1) shouldBe true
		SearchResultFocus().take(0, 0) shouldBe false
		SearchResultFocus().take(1, 1) shouldBe false
		SearchResultFocus().take(0, 2) shouldBe false
	}

	test("Late combined results never take focus after the user moves away") {
		val focus = SearchResultFocus()
		focus.take(null, 1) shouldBe false
		focus.cancel()
		focus.take(0, 1) shouldBe false
	}

	test("Upcoming highlights exclude past, undated and duplicate titles and put today first") {
		val today = java.time.LocalDate.of(2026, 12, 24)
		val title = requireNotNull(requestShortcut("Title", "movie", 40))
		val now = title.copy(releaseDate = today)
		val later = title.copy(tmdbId = 41, releaseDate = today.plusDays(3))
		val past = title.copy(tmdbId = 42, releaseDate = today.minusDays(1))
		upcomingReleases(listOf(later, title, past, now, later), today) shouldBe listOf(now, later)
	}

	test("Only an explicit provider sends a market to the companion") {
		val filter = CatalogFilter("movie", 0, "PL", 0, 0, 0, null)
		filter.params shouldBe mapOf("type" to "movie")
		filter.copy(provider = 8, genre = 28, rating = 7, year = 2025).params shouldBe mapOf(
			"type" to "movie", "provider" to "8", "region" to "PL", "genre" to "28", "year" to "2025", "rating" to "7",
		)
	}

	test("Calendar isolates the selected month from earlier catalog filters") {
		CatalogFilter("tv", 8, "PL", 16, 2026, 8, java.time.YearMonth.of(2028, 2)).params shouldBe
			mapOf("type" to "tv", "month" to "2028-02")
	}

	test("Availability notifications distinguish request IDs and media kinds") {
		val item = requireNotNull(requestShortcut("Title", "movie", 40)).copy(id = 33)
		setOf(item.noticeKey(), item.copy(type = "tv").noticeKey(), item.copy(id = 35).noticeKey()).size shouldBe 3
	}

	fun movie(name: String, genres: List<String> = emptyList()) = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = name, genres = genres, backdropImageTags = listOf("cover"),
	)
	fun series(name: String) = movie(name).copy(type = BaseItemKind.SERIES)

	test("The three collections contain only matching library items and prefer the featured backdrops") {
		val shire = movie("The Hobbit: An Unexpected Journey")
		val action = movie("Bullet Train", listOf("comedy", "Action"))
		val office = series("Severance")
		val library = listOf(
			movie("The Lord of the Rings: The Two Towers"), movie("Game Night", listOf("Comedy")),
			series("The Office"), movie("The Hobbit Club"), movie("The Office"), series("The Hobbit: An Unexpected Journey"),
			shire, action, office, movie("Another movie", listOf("Action", "Comedy")),
		)
		val groups = discoveryCollections(library)
		groups.map { it.title } shouldBe listOf("Middle-earth", "Action Comedies", "At the Office")
		groups.map { it.cover.id } shouldBe listOf(shire.id, action.id, office.id)
		groups.map { it.items.size } shouldBe listOf(2, 2, 2)
	}

	test("An absent collection or cover never substitutes a file from a different group") {
		val other = movie("The Hobbit: The Battle of the Five Armies")
		val localized = movie("Hobbit").copy(originalTitle = "The Hobbit: An Unexpected Journey", backdropImageTags = emptyList())
		discoveryCollections(listOf(localized, other)).single().cover.id shouldBe other.id
		discoveryCollections(emptyList()).size shouldBe 0
		discoveryCollections(listOf(series("Some show"), movie("Drama", listOf("Drama")))).single().title shouldBe "Drama"
	}

	test("An available item opens only matching local IDs, media type and year, preserving editions") {
		val remote = requireNotNull(requestShortcut("Title", "movie", 40)).copy(year = 2020, status = "Available")
		val film = movie("Title").copy(productionYear = 2020, providerIds = mapOf("Tmdb" to "40"))
		val version = film.copy(id = UUID.randomUUID())
		val items = listOf(
			film, version, film.copy(id = UUID.randomUUID(), productionYear = 2018),
			film.copy(id = UUID.randomUUID(), providerIds = mapOf("Tmdb" to "99")),
			film.copy(id = UUID.randomUUID(), type = BaseItemKind.SERIES),
		)
		items.availableVersions(remote).map { it.id } shouldBe listOf(film.id, version.id)
		items.availableVersions(remote.copy(year = null)).size shouldBe 0
		items.availableVersions(remote.copy(status = "Partial")).size shouldBe 0
		items.availableVersions(remote.copy(id = 3)).size shouldBe 0
	}

	test("Discover keeps unsupported tools out of the main tabs and More menu") {
		val base = listOf(DiscoverySection.ForYou, DiscoverySection.Movies, DiscoverySection.Shows, DiscoverySection.Saved)
		discoverySections(filters = false, advanced = false) shouldBe base
		discoverySections(filters = false, advanced = true) shouldBe base + DiscoverySection.Seasons
		val filtered = discoverySections(filters = true, advanced = false)
		filtered.filter { it.more } shouldBe listOf(DiscoverySection.Calendar, DiscoverySection.Filters)
		filtered.filterNot { it.more }.contains(DiscoverySection.Streaming) shouldBe true
		discoverySections(filters = true, advanced = true) shouldBe filtered + DiscoverySection.Seasons
	}

	test("Each filter keeps the original paged feeds and only For You mixes media") {
		val rows = listOf("trending", "movies", "series", "upcoming", "topmovies", "topseries").map {
			DiscoveryShelf(it, it, 1, true, emptyList())
		}
		DiscoverySection.ForYou.shelves(rows).map { it.key } shouldBe
			listOf("movies", "trending", "series", "upcoming", "topmovies", "topseries")
		DiscoverySection.Movies.shelves(rows).map { it.key } shouldBe listOf("movies", "upcoming", "topmovies")
		DiscoverySection.Shows.shelves(rows).map { it.key } shouldBe listOf("series", "topseries")
		DiscoverySection.Movies.shelves(rows.take(1)) shouldBe emptyList<DiscoveryShelf>()
	}
})
