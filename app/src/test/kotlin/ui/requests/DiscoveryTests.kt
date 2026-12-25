package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class DiscoveryTests : FunSpec({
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
