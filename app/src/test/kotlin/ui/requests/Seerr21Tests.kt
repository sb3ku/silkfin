package org.jellyfin.androidtv.ui.requests

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate

class Seerr21Tests : FunSpec({
	fun payload(data: String) = Json.parseToJsonElement(data).jsonObject

	test("Activity only accepts the server page requested with the selected filter") {
		val origin = RequestPage(2, filter = ActivityFilter.Completed.filter)
		origin.params shouldBe mapOf("page" to "2", "pending" to "false", "filter" to "completed")
		val result = payload("""{"page":2,"pending":false,"filter":"completed","total":51,"hasMore":false,"items":[
			{"id":7,"type":"tv","title":"A series","tmdbId":12,"status":"Available"}
		]}""")
		result.historyPage(origin).items.single().origin shouldBe origin
		result.historyPage(origin).total shouldBe 51
		shouldThrow<IllegalStateException> { result.historyPage(RequestPage(2)) }
		shouldThrow<IllegalStateException> { result.historyPage(origin.copy(filter = "unavailable")) }
		shouldThrow<IllegalArgumentException> { origin.copy(pending = true) }
		shouldThrow<IllegalArgumentException> { origin.copy(filter = "unknown") }
	}

	test("Estimates use one transfer and omit invalid speed or stale status data") {
		val item = requireNotNull(payload("""{"id":7,"tmdbId":3,"type":"movie","title":"Film",
			"status":"Processing","remainingBytes":1500000000,"etaSeconds":600}""").requestTitle())
		val badge = RequestProgress().resolve(item)
		badge.transferLabel() shouldBe "~2.5 MB/s  ·  1.5 GB left"
		badge.copy(etaSeconds = null).transferLabel() shouldBe "1.5 GB left"
		badge.copy(remainingBytes = 0).transferLabel() shouldBe "Waiting for import"
		badge.copy(status = "Available").transferLabel() shouldBe null
		val update = payload("""{"items":[{"id":7,"tmdbId":3,"type":"movie","is4k":false,
			"status":"Processing","transferState":"stalled"}]}""").requestProgress()
		update.resolve(item).transferLabel() shouldBe "Download stalled"
		update.resolve(item.copy(id = 8)).transferLabel() shouldBe null
		payload("""{"transferState":"private message"}""").transferState() shouldBe null
		payload("""{"remainingBytes":-1}""").remainingBytes() shouldBe null
	}

	test("Library calendar orders open releases, keeps request identity and skips duplicate season dates") {
		val today = LocalDate.of(2028, 1, 1)
		val title = requireNotNull(requestShortcut("A movie", "movie", 42))
		val movie = title.copy(id = 1, status = "Pending", releaseDate = today.plusDays(2))
		val released = movie.copy(id = 2, tmdbId = 43, releaseDate = today.minusDays(5))
		val preview = requireNotNull(requestShortcut("A show", "tv", 45)).copy(
			upcomingSeasons = listOf(SeasonPremiere(2, today.plusDays(1))),
		)
		val show = preview.copy(id = 3, status = "Processing")
		libraryCalendar(listOf(movie, released), listOf(preview), today) shouldBe listOf(preview, movie, released)
		libraryCalendar(listOf(show, movie.copy(status = "Available")), listOf(preview), today) shouldBe listOf(show)
	}

	test("Episode metadata discards specials, duplicates and invalid air dates") {
		payload("""{"items":[{"number":0},{"number":2,"airDate":"2028-02-29"},
			{"number":1,"airDate":"2028-04-31"},{"number":2}]}""").seasonEpisodes() shouldBe
			listOf(SeasonEpisode(1, null), SeasonEpisode(2, LocalDate.of(2028, 2, 29)))
		val film = requireNotNull(payload("""{"tmdbId":7,"type":"movie","title":"A","collectionName":"A trilogy"}""").requestTitle())
		film.collectionName shouldBe "A trilogy"
		film.permits(RequestAction.Create) shouldBe false
	}
})
