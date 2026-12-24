package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class DiscoveryTests : FunSpec({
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
