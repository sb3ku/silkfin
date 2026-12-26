package org.jellyfin.androidtv.ui.requests

import androidx.compose.ui.graphics.luminance
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.jellyfin.androidtv.ui.base.CinemaIvory

class RequestsTests : FunSpec({
	fun title(json: String) = requireNotNull(Json.parseToJsonElement(json).jsonObject.requestTitle())
	val profiles = """"defaultProfileId":4,"qualityProfiles":[{"id":4,"name":"HD-1080p"},{"id":5,"name":"Ultra-HD"}]"""
	val movie = title("""{"type":"movie","title":"Example","tmdbId":9,"year":null,"canRequest":true,$profiles}""")
	val series = title(
		"""{"type":"tv","title":"Series","tmdbId":12,"canRequest":true,"availableSeasons":[4,2,1,1,0,-1],$profiles}"""
	)
	val pending = title(
		"""{"type":"tv","title":"Series","tmdbId":12,"id":18,"status":"Pending","canManage":true,"canCancel":true}"""
	)

	fun progress(rows: String) = Json.parseToJsonElement("""{"items":[$rows]}""").jsonObject.requestProgress()
	val downloading = title("""{"type":"movie","title":"Film","tmdbId":9,"id":15,"status":"Processing","downloadPercent":42}""")

	test("Library links open a read-only preview by exact type and TMDB ID") {
		val shortcut = requireNotNull(requestShortcut("Scrubs", "tv", 4556))
		shortcut.parameters shouldBe mapOf("type" to "tv", "tmdbId" to "4556")
		RequestAction.entries.any(shortcut::permits) shouldBe false
		shortcut.canDeleteRequest shouldBe false
		shouldThrow<IllegalArgumentException> { shortcut.requestParameters(setOf(1)) }
		requestShortcut("Scrubs", "tv", 0) shouldBe null
		requestShortcut("Scrubs", "person", 4556) shouldBe null
		requestShortcut("Scrubs", null, 4556) shouldBe null
		requestShortcut(null, "tv", 4556) shouldBe null
	}

	test("Incoming searches stay within the plugin query limits") {
		requestSearchTerm(" \tScrubs\n ") shouldBe "Scrubs"
		requestSearchTerm(" \t ") shouldBe null
		requestSearchTerm("a".repeat(155))?.length shouldBe 150
	}

	test("Refreshing a request requires an exact request ID, media type and title ID") {
		pending.sameRequest(pending.copy(status = "Available", canManage = false)) shouldBe true
		pending.sameRequest(pending.copy(id = 9)) shouldBe false
		pending.sameRequest(pending.copy(tmdbId = 9)) shouldBe false
		pending.sameRequest(pending.copy(type = "movie")) shouldBe false
		series.sameRequest(series) shouldBe false
	}

	test("Progress keeps real zero and rejects invalid percentages") {
		RequestProgress().resolve(downloading) shouldBe DownloadBadge("Processing", 42)
		for (value in listOf(-1, 0, 100, 101)) {
			val item = title("""{"type":"movie","title":"Film","tmdbId":9,"downloadPercent":$value}""")
			item.downloadPercent shouldBe value.takeIf { it in 0..100 }
		}
	}

	test("Request progress matches exact IDs, while discovery ignores separate 4K requests") {
		val updates = progress("""
			{"type":"tv","tmdbId":9,"id":15,"is4k":false,"status":"Processing","downloadPercent":1},
			{"type":"movie","tmdbId":2,"id":15,"is4k":false,"status":"Processing","downloadPercent":2},
			{"type":"movie","tmdbId":9,"id":22,"is4k":true,"status":"Processing","downloadPercent":70},
			{"type":"movie","tmdbId":9,"id":18,"is4k":false,"status":"Partial","downloadPercent":84},
			{"type":"movie","tmdbId":9,"id":15,"is4k":false,"status":"Processing","downloadPercent":51}
		""")
		updates.resolve(downloading) shouldBe DownloadBadge("Processing", 51)
		updates.resolve(downloading.copy(id = 22)) shouldBe DownloadBadge("Processing", 70)
		updates.resolve(downloading.copy(id = null)) shouldBe DownloadBadge("Partial", 84)
		updates.resolve(downloading.copy(id = 100)) shouldBe DownloadBadge("Processing", null)
		updates.resolve(downloading.copy(status = "Pending")) shouldBe DownloadBadge("Pending", null)
	}

	test("Discover shows actual transfer progress once per title and quality without blending downloads") {
		val updates = progress("""
			{"type":"tv","tmdbId":9,"id":1,"is4k":false,"status":"Partial","downloadPercent":0},
			{"type":"tv","tmdbId":9,"id":2,"is4k":false,"status":"Partial","downloadPercent":0},
			{"type":"tv","tmdbId":9,"id":3,"is4k":true,"status":"Processing","downloadPercent":27},
			{"type":"movie","tmdbId":9,"id":4,"is4k":false,"status":"Processing","downloadPercent":99}
		""")
		updates.activeDownloads() shouldBe listOf(0, 27, 99)
	}

	test("Discover hides missing progress, finished downloads and transfers that stopped moving") {
		val key = """"type":"movie","tmdbId":9,"id":15,"is4k":false"""
		for (state in listOf("queued", "paused", "stalled", "import", "attention")) {
			progress("""{$key,"status":"Processing","downloadPercent":60,"transferState":"$state"}""")
				.activeDownloads() shouldBe emptyList()
		}
		for (status in listOf("Available", "Pending", "Failed", "Deleted", "Declined", "Blocked")) {
			progress("""{$key,"status":"$status","downloadPercent":60}""").activeDownloads() shouldBe emptyList()
		}
		progress("""{$key,"status":"Processing","downloadPercent":100}""").activeDownloads() shouldBe emptyList()
		progress("""{$key,"status":"Processing","remainingBytes":0,"downloadPercent":99}""").activeDownloads() shouldBe emptyList()
		progress("""{$key,"status":"Partial"}""").activeDownloads() shouldBe emptyList()
		RequestProgress().activeDownloads() shouldBe emptyList()
	}

	test("Finished, missing and stopped downloads clear the previous percentage") {
		val key = """"type":"movie","tmdbId":9,"id":15,"is4k":false"""
		progress("""{$key,"status":"Available","downloadPercent":100}""").resolve(downloading) shouldBe DownloadBadge("Available", null)
		progress("""{$key,"status":"Processing"}""").resolve(downloading) shouldBe DownloadBadge("Processing", null)
		progress("").resolve(downloading) shouldBe DownloadBadge("Processing", null)
	}

	val feed = Json.parseToJsonElement(
		"""{"shelves":[{"key":"trending","title":"Trending now","page":1,"hasMore":true,"items":[
			{"type":"movie","title":"Example","tmdbId":9,"status":"Available"},
			{"type":"movie","title":"Duplicate","tmdbId":9},
			{"type":"tv","title":"Series","tmdbId":9},
			{"type":"tv","title":"Request","tmdbId":10,"id":2},
			{"type":"person","title":"Person","tmdbId":11}]}]}"""
	).jsonObject

	test("Discover keeps status and distinct media, without management actions") {
		val row = feed.discoveryShelves(null, 1).single()
		row.key shouldBe "trending"
		row.hasMore shouldBe true
		row.items.map { it.type } shouldBe listOf("movie", "tv")
		row.items.first().status shouldBe "Available"
		row.items.all { it.id == null } shouldBe true
	}

	test("Never append a page from a different shelf or position") {
		shouldThrow<IllegalStateException> { feed.discoveryShelves("movies", 1) }
		shouldThrow<IllegalStateException> { feed.discoveryShelves("trending", 2) }
	}

	test("Adjacent previews suppress repeats and preserve complete categories") {
		val first = DiscoveryShelf("trending", "Trending", 1, true, listOf(movie))
		val tv = series.copy(tmdbId = movie.tmdbId)
		val second = DiscoveryShelf("series", "Shows", 1, true, listOf(movie, tv))
		val rows = listOf(first, second).previews()
		rows.last().items shouldBe listOf(tv)
		second.items shouldBe listOf(movie, tv)
		listOf(first, first.copy(key = "other")).previews().last().items shouldBe first.items
	}

	test("Full discovery grids append distinct titles and stop on duplicate-only pages") {
		val first = DiscoveryShelf("trending", "Trending", 1, true, listOf(movie))
		val next = first.copy(page = 2, items = listOf(movie, series))
		val combined = first.append(next)
		combined.items shouldBe listOf(movie, series)
		combined.hasMore shouldBe true
		combined.append(next.copy(page = 3)).hasMore shouldBe false
		shouldThrow<IllegalStateException> { first.append(next.copy(key = "series")) }
		shouldThrow<IllegalStateException> { first.append(next.copy(page = 3)) }
	}

	test("Every poster status has a distinct icon and readable matte fill") {
		val labels = setOf("Available", "Processing", "Pending", "Partial", "Declined", "Failed", "Blocked", "Deleted")
		requestBadges.keys shouldBe labels
		requestBadges.values.map { it.icon }.distinct().size shouldBe labels.size
		for ((label, badge) in requestBadges) {
			title("""{"type":"movie","title":"Example","tmdbId":1,"status":"$label"}""").status shouldBe label
			badge.fill.alpha shouldBe 1f
			val contrast = (CinemaIvory.luminance() + 0.05f) / (badge.fill.luminance() + 0.05f)
			(contrast >= 7f) shouldBe true
		}
	}

	test("Request cleanup requires an existing authorized row and a fresh review") {
		val row = title("""{"type":"movie","title":"Film","tmdbId":1,"id":2,"requestState":"Approved","profileName":"Ultra-HD","canDeleteRequest":true,"canRemoveFromRadarr":true}""")
		row.profileName shouldBe "Ultra-HD"
		row.cleanupBody(true, "Preview", null).keys shouldBe setOf("requestId","tmdbId","type","state","combined")
		row.cleanupBody(true, "Confirm", "first").keys.contains("ticket") shouldBe true
		shouldThrow<IllegalArgumentException> { row.cleanupBody(true, "Execute", null) }
		shouldThrow<IllegalArgumentException> { row.cleanupBody(false, "Confirm", "wrong") }
		shouldThrow<IllegalArgumentException> { movie.cleanupBody(true, "Preview", null) }
	}

	test("TV history and finished movies have no Radarr action") {
		val tv = pending.copy(canDeleteRequest = true, requestState = "Pending")
		tv.cleanupBody(false, "Preview", null).getValue("combined").toString() shouldBe "false"
		shouldThrow<IllegalArgumentException> { tv.copy(canRemoveFromRadarr = true).cleanupBody(true, "Preview", null) }
		shouldThrow<IllegalArgumentException> { tv.copy(type = "movie", status = "Available").cleanupBody(true, "Preview", null) }
	}

	test("Only an eligible new movie can use the single-panel request") {
		movie.movieRequestProfile(movie.defaultProfileId)?.label shouldBe "Full HD 1080p"
		movie.movieRequestProfile(5)?.label shouldBe "4K with upgrades"
		movie.movieRequestProfile(null) shouldBe null
		movie.movieRequestProfile(999) shouldBe null
		for (title in listOf(series, pending, movie.copy(id = 7), movie.copy(canRequest = false))) {
			title.movieRequestProfile(4) shouldBe null
		}
	}

	test("Opening, changing quality, holding OK, backing out or cancelling the PIN sends no request") {
		val calls = mutableListOf<Int>()
		val press = org.jellyfin.androidtv.ui.base.FreshOk()
		fun release(time: Long, unlock: Boolean, cancelled: Boolean = false) {
			if (press.release(23, 1, time, cancelled)) {
				movie.requestMovie(5, { confirm -> if (unlock) confirm() }) { calls.add(it) }
			}
		}
		movie.movieRequestProfile(4)
		movie.movieRequestProfile(5)
		release(1, true) // The poster consumed the down event.
		press.down(23, 1, 2, repeat = false)
		press.down(23, 1, 2, repeat = true)
		release(2, true)
		press.down(23, 1, 3, repeat = false)
		press.reset() // Back or loss of focus.
		release(3, true)
		press.down(23, 1, 4, repeat = false)
		release(4, true, cancelled = true)
		press.down(23, 1, 5, repeat = false)
		release(5, false)
		calls shouldBe emptyList()

		press.down(23, 1, 6, repeat = false)
		release(6, true)
		release(6, true)
		calls shouldBe listOf(5)
	}

	test("Movies omit season parameters") {
		movie.requestParameters(emptySet()) shouldBe mapOf("type" to "movie", "tmdbId" to "9", "profileId" to "4")
		movie.metadata shouldBe "Movie"
	}

	test("Choose a live profile for just this title, preserving the server default") {
		movie.qualityProfiles.map { it.name } shouldBe listOf("HD-1080p", "Ultra-HD")
		movie.qualityProfiles.map { it.label } shouldBe listOf("Full HD 1080p", "4K with upgrades")
		QualityProfile(7, "Best available").description.contains("No automatic upgrades") shouldBe true
		QualityProfile(10, "Custom profile").label shouldBe "Custom profile"
		movie.requestParameters(emptySet(), 5)["profileId"] shouldBe "5"
		movie.requestParameters(emptySet())["profileId"] shouldBe "4"
		series.requestParameters(setOf(2, 1), 5) shouldBe series.parameters + mapOf("seasons" to "1,2", "profileId" to "5")
	}

	test("Missing or stale profiles never silently submit a different quality") {
		shouldThrow<IllegalArgumentException> { movie.requestParameters(emptySet(), null) }
		shouldThrow<IllegalArgumentException> { movie.requestParameters(emptySet(), 6) }
		val unavailable = title("""{"type":"movie","title":"Example","tmdbId":9,"canRequest":true,"defaultProfileId":4}""")
		unavailable.defaultProfileId shouldBe null
		shouldThrow<IllegalArgumentException> { unavailable.requestParameters(emptySet()) }
	}

	test("Linked shows inherit the existing Sonarr profile") {
		val linked = title("""{"type":"tv","title":"Show","tmdbId":2,"canRequest":true,"availableSeasons":[3],"usesExistingProfile":true,$profiles}""")
		linked.qualityProfiles shouldBe emptyList()
		linked.requestParameters(setOf(3)) shouldBe linked.parameters + ("seasons" to "3")
		shouldThrow<IllegalArgumentException> { linked.requestParameters(setOf(3), 5) }
	}

	test("TV series permit only released seasons listed by the server") {
		series.availableSeasons shouldBe listOf(1, 2, 4)
		series.requestParameters(setOf(4, 1))["seasons"] shouldBe "1,4"
		series.requestParameters(series.availableSeasons.toSet())["seasons"] shouldBe "1,2,4"
		shouldThrow<IllegalArgumentException> { series.requestParameters(emptySet()) }
		shouldThrow<IllegalArgumentException> { series.requestParameters(setOf(1, 3)) }
		series.copy(availableSeasons = emptyList()).permits(RequestAction.Create) shouldBe false
	}

	test("Management requires a pending request and each server permission") {
		RequestAction.entries.filter(pending::permits) shouldBe
			listOf(RequestAction.Approve, RequestAction.Decline, RequestAction.Cancel)
		pending.copy(canCancel = false).permits(RequestAction.Cancel) shouldBe false
		pending.copy(canManage = false).permits(RequestAction.Approve) shouldBe false
		pending.copy(id = null).permits(RequestAction.Decline) shouldBe false
		pending.copy(status = "Available").permits(RequestAction.Approve) shouldBe false
		movie.copy(canRequest = false).permits(RequestAction.Create) shouldBe false
	}

	test("Invalid or external poster paths never become image requests") {
		fun url(path: String) = title("""{"type":"movie","title":"Example","tmdbId":9,"poster":"$path"}""").poster
		url("/abc_12.jpg") shouldBe "https://image.tmdb.org/t/p/w342/abc_12.jpg"
		for (path in listOf("https://example.org/a.jpg", "//example.org/a.jpg", "/../file.jpg", "/a.jpg?q=1", "/a.svg")) {
			url(path) shouldBe null
		}
	}

	test("Confirmation lists the precise season ranges even when there are gaps") {
		seasonLabel(listOf(2)) shouldBe "Season 2"
		seasonLabel(listOf(1, 2, 3, 5, 7, 8)) shouldBe "Seasons 1–3, 5, 7–8"
	}

	test("Failure text never exposes an exception message") {
		val error = IllegalStateException("private server response")
		requestError(error).contains("private server response") shouldBe false
		requestError(error, writing = true).contains("private server response") shouldBe false
	}

	test("Paged requests preserve origin when opening a card and reject a different page or filter") {
		val response = Json.parseToJsonElement("""{"page":2,"pending":true,"total":110,"hasMore":true,"items":[
			{"id":998,"tmdbId":8,"type":"tv","title":"Test","status":"Pending","canManage":true}
		]}""").jsonObject
		val page = RequestPage(2, true)
		val result = response.historyPage(page)
		result.items.single().origin shouldBe page
		result.hasMore shouldBe true
		result.total shouldBe 110
		shouldThrow<IllegalStateException> { response.historyPage(RequestPage(1, true)) }
		shouldThrow<IllegalStateException> { response.historyPage(RequestPage(2, false)) }
		shouldThrow<IllegalArgumentException> { RequestPage(501) }
	}

	test("An older server is explicitly limited and cannot replay its first page as a second one") {
		val response = Json.parseToJsonElement("""{"items":[]}""").jsonObject
		response.historyPage(RequestPage()).limited shouldBe true
		shouldThrow<IllegalStateException> { response.historyPage(RequestPage(2)) }
	}
})
