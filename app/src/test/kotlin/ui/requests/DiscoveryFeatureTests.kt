package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.time.LocalDate
import java.util.UUID

class DiscoveryFeatureTests : FunSpec({
	fun title(json: String) = requireNotNull(Json.parseToJsonElement(json).jsonObject.requestTitle())
	val basic = title("""{"type":"movie","title":"Night","tmdbId":9,"year":2024}""")

	test("The release label uses whole calendar days and disappears after release") {
		val now = LocalDate.of(2028, 2, 28)
		releaseLabel(null, now) shouldBe null
		releaseLabel(now.minusDays(1), now) shouldBe null
		releaseLabel(now, now) shouldBe "Today"
		releaseLabel(now.plusDays(1), now) shouldBe "Tomorrow"
		releaseLabel(LocalDate.of(2028, 3, 1), now) shouldBe "In 2 days"
	}

	test("Artwork and public catalog metadata are parsed with legacy and malformed fields tolerated") {
		val full = title("""{"type":"movie","title":"Night","tmdbId":9,"backdrop":"/image.jpg","releaseDate":"2027-01-03",
			"rating":8.4,"genres":["Mystery","Mystery"],"cast":["First","Second"],"director":"Director","runtime":89}""")
		full.backdrop shouldBe "https://image.tmdb.org/t/p/w1280/image.jpg"
		full.releaseDate shouldBe LocalDate.of(2027, 1, 3)
		full.cast shouldBe listOf("First", "Second")
		full.genres shouldBe listOf("Mystery")
		full.runtime shouldBe 89
		full.rating shouldBe 8.4
		val invalid = title("""{"type":"tv","title":"Test","tmdbId":9,"backdrop":"https://example.com/image.jpg",
			"releaseDate":"2026-02-29","runtime":0,"rating":22,"genreIds":[28,18,0,1000000000],"cast":null}""")
		invalid.backdrop shouldBe null
		invalid.releaseDate shouldBe null
		invalid.runtime shouldBe null
		invalid.rating shouldBe null
		invalid.genres.toSet() shouldBe setOf("Action", "Drama")
		basic.genres shouldBe emptyList()
	}

	test("Artwork picks match played series genres once and keep media types distinct") {
		val show = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.SERIES, genres = listOf("Comedy"), name = "Office")
		val episode = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, seriesId = show.id)
		val movie = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, genres = listOf("Crime", "Action"), name = "Day")
		val film = basic.copy(genres = listOf("Action", "Crime"))
		val series = basic.copy(type = "tv", genres = listOf("Comedy"))
		val rows = listOf(DiscoveryShelf("trending", "Trending", 1, false,
			listOf(series, film, series, film.copy(tmdbId = 700, status = "Available"))))
		val picks = featurePicks(rows, listOf(show, movie), List(5) { episode.copy(id = UUID.randomUUID()) } + movie.copy(genres = null))
		picks.map { it.item } shouldBe listOf(film, series)
		picks.map { it.reason } shouldBe listOf("Because you watched Day", "Because you watched Office")
		featurePicks(rows, emptyList(), emptyList()).first().reason shouldBe "In the spotlight"
	}

	test("My List saves enough to browse but strips stale authority, history and profile data") {
		val item = basic.copy(id = 8, status = "Processing", canRequest = true, canDeleteRequest = true, requestedBy = "private",
			poster = "https://image.tmdb.org/t/p/w342/image.jpg")
		val saved = encodeSavedTitles(listOf(item))
		saved.contains("private") shouldBe false
		decodeSavedTitles(saved) shouldBe listOf(basic.copy(poster = item.poster))
		decodeSavedTitles("not an array") shouldBe emptyList()
		val other = basic.copy(type = "tv")
		listOf(basic).toggleSaved(other) shouldBe listOf(other, basic)
		listOf(other, basic).toggleSaved(item) shouldBe listOf(other)
	}

	test("My List never uses the session token and isolates Jellyfin profiles and servers") {
		val account = Session(UUID.randomUUID(), UUID.randomUUID(), "test token")
		val key = savedTitlesKey(account)
		key.contains(account.accessToken) shouldBe false
		savedTitlesKey(account.copy(accessToken = "rotated")) shouldBe key
		(savedTitlesKey(account.copy(userId = UUID.randomUUID())) == key) shouldBe false
		(savedTitlesKey(account.copy(serverId = UUID.randomUUID())) == key) shouldBe false
	}
})
