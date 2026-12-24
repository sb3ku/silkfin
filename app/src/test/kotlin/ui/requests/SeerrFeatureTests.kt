package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import java.time.YearMonth

class SeerrFeatureTests : FunSpec({
	fun payload(data: String) = Json.parseToJsonElement(data).jsonObject

	test("Filters combine provider, region, original language, runtime, decade, genre and rating") {
		val filters = CatalogFilter("tv", 8, "PL", 35, 0, 7, null, 1990, 30, 59, "de")
		filters.params shouldBe mapOf(
			"type" to "tv", "provider" to "8", "region" to "PL", "genre" to "35", "rating" to "7",
			"decade" to "1990", "minRuntime" to "30", "maxRuntime" to "59", "language" to "de",
		)
		filters.copy(year = 1995).params.containsKey("decade") shouldBe false
		filters.copy(maxRuntime = 0).params.containsKey("maxRuntime") shouldBe false
		filters.copy(month = YearMonth.of(2028, 3)).params shouldBe mapOf("type" to "tv", "month" to "2028-03")
	}

	test("Season previews ignore specials, past dates, malformed dates and repeated seasons") {
		val data = payload("""{"type":"tv","tmdbId":12,"title":"Show","year":2024,
			"availableSeasons":[1,2],"upcomingSeasons":[
			{"number":0,"airDate":"2028-02-02"},{"number":1,"airDate":"2025-03-04"},
			{"number":2,"airDate":"2026-03-04"},{"number":3,"airDate":"2027-02-30"},
			{"number":4,"airDate":"2029-01-03"},{"number":4,"airDate":"2029-01-05"},
			{"number":3,"airDate":"2028-02-29"}]}""")
		data.premieres(LocalDate.of(2026, 3, 4)) shouldBe listOf(
			SeasonPremiere(3, LocalDate.of(2028, 2, 29)),
			SeasonPremiere(4, LocalDate.of(2029, 1, 3)),
		)
		val title = requireNotNull(data.requestTitle())
		title.availableSeasons shouldBe listOf(1, 2)
		RequestAction.entries.any(title::permits) shouldBe false
	}

	test("ETAs are estimates, rounded up to minutes and cleared on completion, failure or identity mismatch") {
		val item = requireNotNull(payload("""{"id":7,"tmdbId":3,"type":"movie","title":"Film",
			"status":"Processing","downloadPercent":60,"etaSeconds":601}""").requestTitle())
		etaLabel(RequestProgress().resolve(item).etaSeconds) shouldBe "~11 min left"
		etaLabel(3601) shouldBe "~1h 1m left"
		etaLabel(86400) shouldBe "~1d 0h left"
		for (bad in listOf("0", "-1", "2592001", "false", "{}", "null")) {
			payload("""{"etaSeconds":$bad}""").etaSeconds() shouldBe null
		}
		fun update(status: String) = payload("""{"items":[{"id":7,"tmdbId":3,"type":"movie","is4k":false,
			"status":"$status","downloadPercent":70,"etaSeconds":360}]}""").requestProgress()
		update("Processing").resolve(item) shouldBe DownloadBadge("Processing", 70, 360)
		update("Processing").resolve(item.copy(id = 8)).etaSeconds shouldBe null
		update("Available").resolve(item) shouldBe DownloadBadge("Available", null)
		update("Failed").resolve(item) shouldBe DownloadBadge("Failed", null)
		val pending = item.copy(status = "Pending", canManage = true, canCancel = true)
		val approved = update("Processing").activityCard(pending)
		approved.status shouldBe "Processing"
		approved.canManage shouldBe false
		approved.canCancel shouldBe false
		update("Failed").activityCard(pending.copy(id = 9)).status shouldBe "Pending"
		update("Unknown").activityCard(pending) shouldBe pending
	}

	test("Activity keeps failed, processing and completed distinct from declined and pending") {
		val states = listOf("Available", "Pending", "Declined", "Failed", "Processing", "Partial")
		states.filter(ActivityFilter.All::matches) shouldBe states
		states.filter(ActivityFilter.Completed::matches) shouldBe listOf("Available")
		states.filter(ActivityFilter.Processing::matches) shouldBe listOf("Processing", "Partial")
		states.filter(ActivityFilter.Failed::matches) shouldBe listOf("Failed")
	}
})
