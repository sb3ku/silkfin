package org.jellyfin.androidtv.ui.itemdetail

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.requests.SeasonEpisode
import org.jellyfin.androidtv.ui.requests.SeasonPremiere
import org.jellyfin.androidtv.ui.requests.discoveryCollections
import org.jellyfin.androidtv.ui.requests.requestShortcut
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.time.LocalDate
import java.util.UUID

class CollectionGuideTests : FunSpec({
	val today = LocalDate.of(2026, 12, 24)
	fun episode(start: Int, end: Int? = null) = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.EPISODE, parentIndexNumber = 1,
		indexNumber = start, indexNumberEnd = end,
	)
	fun movie(name: String, year: Int, number: Int) = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = name, productionYear = year,
		providerIds = mapOf("Tmdb" to number.toString(), "TmdbCollection" to "70"),
	)
	fun remote(name: String, year: Int, number: Int) =
		requireNotNull(requestShortcut(name, "movie", number)).copy(year = year)

	test("A collection uses the shared franchise name only when all releases agree") {
		val first = movie("Example and the Lost Key", 2010, 1)
		val second = movie("Example and the New Door", 2012, 2)
		discoveryCollections(listOf(first, second)).single().title shouldBe "Example"
		discoveryCollections(listOf(first, second.copy(name = "The Return"))).single().title shouldBe first.name
	}

	test("Combined files cover their full range and a verified schedule can reveal a trailing gap") {
		val episodes = listOf(episode(1, 3), episode(5), episode(6).copy(parentIndexNumber = 2))
		episodeNotices(1, episodes, emptyList(), today, false) shouldBe listOf(EpisodeNotice(4))
		val schedule = listOf(SeasonEpisode(6, today.minusDays(1)), SeasonEpisode(7, today.minusDays(1)), SeasonEpisode(8, null))
		episodeNotices(1, episodes, schedule, today, true) shouldBe listOf(
			EpisodeNotice(4, review = true), EpisodeNotice(6, end = 7, review = true),
		)
	}

	test("Airing dates are countdowns, not missing episode requests") {
		val episodes = listOf(episode(1), episode(2).copy(locationType = LocationType.VIRTUAL, premiereDate = today.plusDays(2).atStartOfDay()))
		val next = episodeNotices(1, episodes, listOf(SeasonEpisode(3, today.plusDays(9))), today, true).single()
		next.review shouldBe false
		next.heading(today) shouldBe "Airs in 2 days"
		next.heading(today.plusDays(1)) shouldBe "Airs tomorrow"
		next.heading(today.plusDays(2)) shouldBe "Airs today"
	}

	test("Absolute numbering does not invent an entire earlier season of gaps") {
		val episodes = listOf(episode(25), episode(26))
		val premiere = SeasonPremiere(2, today.plusDays(12))
		val next = episodeNotices(1, episodes, emptyList(), today, true, premiere).single()
		next.episodes shouldBe "Season 2 premiere"
		next.heading(today) shouldBe "Airs in 12 days"
		next.review shouldBe false
	}

	test("Specials and invalid numbering never create enormous gaps") {
		episodeNotices(0, listOf(episode(6)), emptyList(), today, false) shouldBe emptyList()
		episodeNotices(1, listOf(episode(Int.MAX_VALUE), episode(-1)), emptyList(), today, false) shouldBe emptyList()
	}

	test("Play dates distinguish completed rewatches from partial playback") {
		val item = episode(5)
		val data = UserItemDataDto(playbackPositionTicks = 0L, playCount = 2, isFavorite = false, played = true,
			lastPlayedDate = today.atStartOfDay(), key = item.id.toString(), itemId = item.id)
		item.viewingHistory() shouldBe null
		item.copy(userData = data).viewingHistory() shouldBe "Last watched 24 Dec 2026   ·   2 plays"
		item.copy(userData = data.copy(played = false, playCount = 0)).viewingHistory() shouldBe "Last played 24 Dec 2026"
	}

	test("Catalog membership requires a movie ID and release year, never a similar title") {
		val film = movie("First", 1999, 1)
		val one = remote("First", 1999, 1)
		val two = remote("Second", 2001, 2)
		val catalog = listOf(one, two, two, two.copy(tmdbId = 4, type = "tv"))
		catalog.verifiedCollection(film.copy(productionYear = 2000)) shouldBe emptyList()
		catalog.verifiedCollection(film.copy(providerIds = null)) shouldBe emptyList()
		val verified = catalog.verifiedCollection(film)
		verified shouldBe listOf(one, two)
		verified.missingFrom(listOf(film)) shouldBe listOf(two)
		verified.missingFrom(listOf(film, movie("Second", 2001, 5).copy(providerIds = null))) shouldBe emptyList()
		listOf(two.copy(status = "Available")).missingFrom(listOf(film)) shouldBe emptyList()
	}

	test("Cross-library release and story order keep missing entries visible without assigning local IDs") {
		val first = movie("The Lord of the Rings: The Fellowship of the Ring", 2001, 1)
		val second = remote("The Hobbit: An Unexpected Journey", 2012, 2)
		val franchise = Franchise("Middle-earth", listOf(first), listOf(second))
		franchise.count shouldBe 2
		franchise.years shouldBe "2001 – 2012"
		val releases = franchise.releaseOrder()
		releases.map { it.year } shouldBe listOf(2001, 2012)
		val story = requireNotNull(releases.chronology())
		story.map { it.year } shouldBe listOf(2012, 2001)
		story.first().local shouldBe null
		story.first().availability(today) shouldBe "Missing"
		CollectionEntry(remote = second.copy(releaseDate = today.plusDays(4))).availability(today) shouldBe "Opens in 4 days"
	}

	test("Discover groups provider collections and allows only complete, unambiguous story tags") {
		val one = movie("A", 2021, 1).copy(tags = listOf("Story order: 2"))
		val two = movie("B", 2022, 2)
		discoveryCollections(listOf(one, two)).single().franchise shouldBe true
		discoveryCollections(listOf(one, one.copy(id = UUID.randomUUID()))) shouldBe emptyList()
		fun story(item: BaseItemDto) = Franchise("A", listOf(one, item)).releaseOrder().chronology()
		story(two) shouldBe null
		story(two.copy(tags = one.tags)) shouldBe null
		story(two.copy(tags = listOf("Story order: 1")))?.map { it.title } shouldBe listOf("B", "A")
	}
})
