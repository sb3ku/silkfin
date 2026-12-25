package org.jellyfin.androidtv.ui.itemdetail

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.PlayAccess
import org.jellyfin.androidtv.ui.requests.SeasonEpisode
import java.time.LocalDateTime
import java.util.UUID

class DetailFeatureTests : FunSpec({
	test("TMDB rating is taken from a score, never a provider identifier") {
		val item = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, providerIds = mapOf("Tmdb" to "7"))
		item.detailScores().tmdb shouldBe null
		item.copy(tags = listOf("TMDB Rating: 7.5/10")).detailScores().tmdb shouldBe "7.5"
	}

	val movie = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.MOVIE, productionYear = 2002,
		providerIds = mapOf("Imdb" to "tt1234567", "Tmdb" to "142"),
	)

	test("Ordinary Jellyfin ratings remain unbranded even on an IMDb-linked item") {
		movie.copy(communityRating = 8.3f, criticRating = 91f).detailScores() shouldBe
			DetailScores("8.3", false, "91%", false)
		movie.copy(communityRating = Float.NaN, criticRating = 105f, tags = listOf("IMDb: 88", "Tomatometer: 120%"))
			.detailScores() shouldBe DetailScores(null, false, null, false)
	}

	test("Only explicitly attributed scores get provider marks") {
		movie.copy(tags = listOf("IMDB: 8.7/10", "Rotten Tomatoes: 93%"), communityRating = 7f).detailScores() shouldBe
			DetailScores("8.7", true, "93%", true)
		movie.copy(providerIds = mapOf("IMDbRating" to "7.4", "RottenTomatoesRating" to "82")).detailScores() shouldBe
			DetailScores("7.4", true, "82%", true)
	}

	test("Named ratings keep their sources and displace the unattributed community average") {
		val local = movie.copy(communityRating = 7.582f).detailScores()
		local.forDisplay() shouldBe DetailScores("7.6", false, null, false)
		local.forDisplay(7.7, 93) shouldBe DetailScores(null, false, "93%", true, "7.7")
		val tagged = movie.copy(tags = listOf("TMDB: 8.2", "IMDb: 8.4", "Tomatometer: 75%"))
		tagged.detailScores().forDisplay(8.1, 90) shouldBe DetailScores("8.4", true, "75%", true, "8.2")
		local.forDisplay(7.7, 93, 7.1, 84) shouldBe DetailScores("7.1", true, "93%", true, "7.7", 84)
	}

	test("A verified RT score takes precedence over an unnamed score but keeps explicit TMDB") {
		val local = movie.copy(criticRating = 80f, tags = listOf("TMDB: 8.2")).detailScores()
		local.forDisplay(7.7, 93) shouldBe DetailScores(null, false, "93%", true, "8.2")
		movie.detailScores().forDisplay(0.0, 0) shouldBe DetailScores(null, false, "0%", true)
		movie.detailScores().forDisplay(Double.NaN, 110) shouldBe DetailScores(null, false, null, false)
	}

	test("Rotten Tomatoes icons switch at 60 and certification requires a matching explicit award") {
		fun marks(n: Int, award: Boolean = false) =
			DetailScores().forDisplay(criticsScore = n, audienceScore = n, certifiedFresh = award)
		marks(59).criticMark shouldBe CriticMark.Rotten
		marks(59).upright shouldBe false
		marks(60).criticMark shouldBe CriticMark.Fresh
		marks(60).upright shouldBe true
		marks(100).criticMark shouldBe CriticMark.Fresh
		marks(84, true).criticMark shouldBe CriticMark.Certified
		DetailScores(critics = "87%", tomatoes = true).forDisplay(criticsScore = 92, certifiedFresh = true).criticMark shouldBe CriticMark.Fresh
		DetailScores(critics = "66%").criticMark shouldBe null
	}

	test("Only the episode's own identifiers can supply its ratings") {
		val ep = movie.copy(type = BaseItemKind.EPISODE, indexNumber = 1)
		val guide = listOf(SeasonEpisode(1, null, 142, 7.3))
		val scores = mapOf("tt1234567" to 8.5)
		ep.episodeScores(guide, scores) shouldBe DetailScores("8.5", true, tmdb = "7.3")
		ep.copy(indexNumber = 2).episodeScores(guide, scores).tmdb shouldBe null
		ep.copy(indexNumberEnd = 2).episodeScores(guide, scores) shouldBe DetailScores()
		ep.copy(providerIds = null).episodeScores(guide, scores) shouldBe DetailScores()
		ep.copy(providerIds = mapOf("Tmdb" to "424")).episodeScores(guide, scores) shouldBe DetailScores()
		ep.copy(tags = listOf("RT Audience: 67%", "Tomatometer: 57%")).episodeScores(guide, scores) shouldBe
			DetailScores("8.5", true, "57%", true, "7.3", 67)
	}

	test("Timeline uses premiere order, preserves the open cut and excludes unrelated collections") {
		val alternative = movie.copy(id = UUID.randomUUID())
		val early = movie.copy(id = UUID.randomUUID(), providerIds = null, premiereDate = LocalDateTime.of(2002, 1, 2, 0, 0))
		val late = movie.copy(id = UUID.randomUUID(), providerIds = null, premiereDate = LocalDateTime.of(2002, 6, 8, 0, 0))
		val unknown = movie.copy(id = UUID.randomUUID(), productionYear = null)
		val members = listOf(unknown, late, alternative, early, movie)
		collectionReleases(movie.id, members) shouldBe listOf(early, late, movie, unknown)
		collectionReleases(UUID.randomUUID(), members) shouldBe emptyList()
		collectionReleases(movie.id, listOf(movie, alternative)) shouldBe emptyList()
	}

	test("The Discover fallback only admits matching films") {
		val hobbit = movie.copy(originalTitle = "The Hobbit: An Unexpected Journey")
		val film = movie.copy(name = "The Lord of the Rings: The Two Towers")
		val series = film.copy(type = BaseItemKind.SERIES)
		middleEarthTitles(listOf(series, hobbit, movie, film)) shouldBe listOf(hobbit, film)
	}

	test("A preview selects one playable local clip and respects the title's access") {
		val first = movie.copy(type = BaseItemKind.TRAILER, id = UUID.randomUUID())
		val second = first.copy(id = UUID.randomUUID())
		val rejected = listOf(movie, first.copy(id = movie.id), first.copy(locationType = LocationType.REMOTE),
			first.copy(playAccess = PlayAccess.NONE))
		val trailers = rejected + listOf(first, second, first)
		movie.trailerQueue(rejected, preview = true) shouldBe emptyList()
		movie.trailerQueue(trailers, preview = true) shouldBe listOf(first)
		movie.trailerQueue(trailers, preview = false) shouldBe listOf(first, second)
		movie.copy(playAccess = PlayAccess.NONE).trailerQueue(trailers, preview = true) shouldBe emptyList()
	}

	test("External trailer links reject app commands, malformed addresses and credentials") {
		isWebTrailer("https://www.youtube.com/watch?v=abcdefghijk") shouldBe true
		listOf("intent://open", "file:///data", "https://a@example.test/foo", "bad address", null)
			.forEach { isWebTrailer(it) shouldBe false }
	}

	test("Person profiles show origin and query the selected cast member's credits") {
		val person = movie.copy(type = BaseItemKind.PERSON, overview = "Bio", productionLocations = listOf("Paris"))
		person.detailEyebrow() shouldBe "Biography  ·  Paris"
		val request = filmographyRequest(person.id, BaseItemKind.SERIES)
		request.personIds?.single() shouldBe person.id
		request.fields?.contains(ItemFields.PEOPLE) shouldBe true
	}

	test("Cropped widescreen files retain their resolution class") {
		videoBadge(3840, 1600) shouldBe "4K"
		videoBadge(1920, 800) shouldBe "FHD"
		videoBadge(1280, 536) shouldBe "HD"
		videoBadge(null, null) shouldBe null
	}
})
