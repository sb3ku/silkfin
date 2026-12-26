package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.androidtv.ui.itemdetail.DetailScores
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

	test("Movie scores survive saving without fabricating missing scores or mixing sources") {
		val rated = title("""{"type":"movie","title":"Night","tmdbId":9,"year":2024,"rating":8.4,"criticsScore":0}""")
		rated.previewScores(emptyList()).tmdb shouldBe "8.4"
		rated.previewScores(emptyList()).critics shouldBe "0%"
		rated.metadata.contains("8.4/10") shouldBe true
		rated.detailParameters(true)["ratings"] shouldBe "true"
		rated.detailParameters(false) shouldBe rated.parameters
		rated.copy(type = "tv").detailParameters(true).containsKey("ratings") shouldBe true
		decodeSavedTitles(encodeSavedTitles(listOf(rated))).single().facts shouldBe rated.facts
		basic.metadata shouldBe "Movie  ·  2024"
		title("""{"type":"movie","title":"Night","tmdbId":9,"criticsScore":101}""").criticsScore shouldBe null
		title("""{"type":"tv","title":"Night","tmdbId":9,"criticsScore":84}""").criticsScore shouldBe 84
	}

	test("An already visible preview observes a score arriving from the details screen") {
		val scores = RecentRatings()
		withTimeout(2_000) {
			val updates = async(start = CoroutineStart.UNDISPATCHED) { scores.updates.take(2).toList() }
			scores.record("a", basic.copy(imdbRating = 7.5))
			val (before, after) = updates.await()
			scores.find("a", basic.tmdbId, basic.year, values = before) shouldBe null
			scores.find("a", basic.tmdbId, basic.year, values = after)?.imdb shouldBe 7.5
		}
	}

	test("A cold Home snapshot can read a cache created and filled after the frame began") {
		val home = Snapshot.takeSnapshot()
		try {
			val scores = RecentRatings()
			scores.record("a", basic.copy(imdbRating = 7.5))
			home.enter { scores.find("a", basic.tmdbId, basic.year)?.imdb } shouldBe 7.5
		} finally {
			home.dispose()
		}
	}

	test("Recent scores stay with the same profile, movie and year, even when a show shares the ID") {
		val scores = RecentRatings()
		scores.record("a", basic.copy(imdbRating = 7.5, audienceScore = 74))
		scores.record("a", basic.copy(type = "tv", rating = 9.0))
		scores.record("a", basic.copy(rating = 8.0))
		scores.find("a", basic.tmdbId, basic.year) shouldBe MovieRatings(8.0, null, 7.5, 74)
		scores.find("a", basic.tmdbId, basic.year, isSeries = true)?.tmdb shouldBe 9.0
		scores.find("b", basic.tmdbId, basic.year) shouldBe null
		scores.find("a", basic.tmdbId, 2000) shouldBe null
		scores.find("a", basic.tmdbId, null) shouldBe null
	}

	test("Certified status is explicit, saved and cleared when a score changes") {
		val source = title("""{"type":"movie","title":"Test","tmdbId":9,"year":2024,"criticsScore":80,"certifiedFresh":true}""")
		decodeSavedTitles(encodeSavedTitles(listOf(source))).single().certifiedFresh shouldBe true
		val scores = RecentRatings()
		scores.record("a", source)
		scores.record("a", basic.copy(criticsScore = 90))
		scores.find("a", 9, 2024)?.certifiedFresh shouldBe false
	}

	test("Episode guide validates ratings independently from dates and season gaps") {
		val guide = Json.parseToJsonElement("""{"items":[{"number":1,"rating":8.6,"tmdbId":123},{"number":2,"rating":15,"tmdbId":-1}]}""")
		guide.jsonObject.seasonEpisodes() shouldBe listOf(SeasonEpisode(1, null, 123, 8.6), SeasonEpisode(2, null))
	}

	test("Separate IMDb, TMDB and Popcornmeter ratings survive the saved list and reject invalid responses") {
		val source = title("""{"type":"movie","title":"Night","tmdbId":9,"year":2024,"rating":8.4,"imdbRating":7.1,"criticsScore":0,"audienceScore":87}""")
		val saved = decodeSavedTitles(encodeSavedTitles(listOf(source))).single()
		saved.imdbRating shouldBe 7.1
		saved.rating shouldBe 8.4
		saved.criticsScore shouldBe 0
		saved.audienceScore shouldBe 87
		val invalid = title("""{"type":"movie","title":"Night","tmdbId":9,"imdbRating":13,"audienceScore":-9}""")
		invalid.audienceScore shouldBe null
		invalid.imdbRating shouldBe null
	}

	test("Preview scores use only the correct Jellyfin movie and year, with no lookup for each poster") {
		val movie = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, productionYear = 2024,
			providerIds = mapOf("Tmdb" to "9"), communityRating = 7.3f, criticRating = 85f)
		basic.previewScores(listOf(movie)) shouldBe DetailScores("7.3", false, "85%")
		basic.copy(rating = 8.2).previewScores(listOf(movie)) shouldBe DetailScores(critics = "85%", tmdb = "8.2")
		basic.previewScores(listOf(movie.copy(productionYear = 2022))) shouldBe DetailScores()
		basic.previewScores(listOf(movie.copy(type = BaseItemKind.SERIES))) shouldBe DetailScores()
		basic.previewScores(listOf(movie.copy(providerIds = mapOf("Tmdb" to "10")))) shouldBe DetailScores()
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

	test("Reordering the feature carousel retains the selected movie even when a show has the same ID") {
		val movie = FeaturePick(basic, "In the spotlight")
		val series = FeaturePick(basic.copy(type = "tv"), "In the spotlight")
		val rated = movie.copy(item = basic.copy(rating = 8.3), reason = "Because you watched Night")
		listOf(series, rated).featureIndex(movie.identity) shouldBe 1
		listOf(rated, series).featureIndex(series.identity) shouldBe 1
		listOf(series).featureIndex(movie.identity) shouldBe 0
		listOf(series, rated).featureIndex(null) shouldBe 0
	}

	test("A refreshed Discover shelf restores the poster by media type and ID, then falls back safely") {
		val series = basic.copy(type = "tv")
		val shelf = DiscoveryShelf("trending", "Trending", 1, true, listOf(series, basic.copy(rating = 8.3)))
		shelf.posterIndex(basic.discoverIdentity) shouldBe 1
		shelf.posterIndex(series.discoverIdentity) shouldBe 0
		shelf.copy(items = listOf(series)).posterIndex(basic.discoverIdentity) shouldBe 0
		shelf.copy(items = emptyList()).posterIndex(basic.discoverIdentity) shouldBe null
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
