package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.home.READY_TO_WATCH
import org.jellyfin.androidtv.ui.home.librarySections
import org.jellyfin.androidtv.ui.home.validListName
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.PlayAccess
import java.util.UUID

class ReadyToWatchTests : FunSpec({
	val movie = BaseItemDto(
		id = UUID.randomUUID(), name = "Movie", type = BaseItemKind.MOVIE,
		productionYear = 2024, providerIds = mapOf("Tmdb" to "54"), runTimeTicks = 80 * 600_000_000L,
	)
	val request = requireNotNull(requestShortcut("Movie", "movie", 54)).copy(id = 1, year = 2024, status = "Available")
	val show = movie.copy(id = UUID.randomUUID(), type = BaseItemKind.SERIES, runTimeTicks = null, isFolder = true)
	val episode = BaseItemDto(id = UUID.randomUUID(), seriesId = show.id, type = BaseItemKind.EPISODE,
		parentIndexNumber = 1, indexNumber = 1, runTimeTicks = 20 * 600_000_000L)
	val season = request.copy(id = 2, type = "tv", seasons = listOf(1))
	val saved = decodeSavedTitles(encodeSavedTitles(listOf(request)))

	test("A completed transfer, a stale save or a missing Jellyfin match never enables a ready title") {
		for (state in statuses - "Available") {
			val row = request.copy(status = state, downloadPercent = 100, remainingBytes = 0)
			readyTitles(listOf(row), listOf(movie), saved, 12) { error("movie") }.size shouldBe 0
		}
		readyTitles(saved, listOf(movie), saved, 12) { error("movie") }.size shouldBe 0
		readyTitles(listOf(request), emptyList(), saved, 12) { error("movie") }.size shouldBe 0
		val wrong = listOf(show, movie.copy(productionYear = 2020), movie.copy(providerIds = null))
		readyTitles(listOf(request), wrong, saved, 12) { error("movie") }.size shouldBe 0
		readyTitles(listOf(request), listOf(movie), saved, 12) { error("movie") }.single().item shouldBe movie
	}

	test("Two cuts produce a single card containing both selectable Jellyfin identities") {
		val other = movie.copy(id = UUID.randomUUID())
		val rows = readyTitles(listOf(request, request.copy(id = 2)), listOf(movie, other), saved, 12) { error("movie") }
		rows.single().versions shouldBe listOf(movie, other)
		rows.single().caption shouldBe "On My List   ·   2 versions"
	}

	test("Placeholder, offline, virtual, empty and playback-restricted files never count") {
		for (bad in listOf(movie.copy(isPlaceHolder = true), movie.copy(locationType = LocationType.OFFLINE),
			movie.copy(locationType = LocationType.VIRTUAL), movie.copy(runTimeTicks = 0),
			movie.copy(playAccess = PlayAccess.NONE))) {
			readyTitles(listOf(request), listOf(bad), saved, 12) { error("movie") }.size shouldBe 0
		}
	}

	test("A show needs an actual playable episode in each requested season, including after a retry") {
		val both = season.copy(seasons = listOf(1, 2))
		val second = episode.copy(parentIndexNumber = 2, id = UUID.randomUUID())
		for (bad in listOf(second.copy(seriesId = UUID.randomUUID()), second.copy(isPlaceHolder = true),
			second.copy(locationType = LocationType.VIRTUAL), second.copy(playAccess = PlayAccess.NONE),
			second.copy(parentIndexNumber = 0), second.copy(indexNumber = 0))) {
			readyTitles(listOf(both), listOf(show), saved, 12) { listOf(episode, bad) }.size shouldBe 0
		}
		val one = readyTitles(listOf(season, both), listOf(show), saved, 12) { listOf(episode) }.single()
		one.seasons shouldBe listOf(1)
		one.saved shouldBe false
		val complete = readyTitles(listOf(season, both), listOf(show), saved, 12) { listOf(episode, second) }.single()
		complete.seasons shouldBe listOf(1, 2)
		complete.item shouldBe show
	}

	test("A series with ambiguous identity or no access cannot supply an episode") {
		val blocked = listOf(show.copy(playAccess = PlayAccess.NONE))
		val ambiguous = listOf(show, show.copy(id = UUID.randomUUID()))
		for (library in listOf(ambiguous, blocked)) {
			readyTitles(listOf(season), library, saved, 12) { error("no episode lookup") }.size shouldBe 0
		}
	}

	test("A profile's My List prioritizes confirmed requests without mutating that list") {
		val rows = listOf(season, request)
		val catalog = listOf(show, movie)
		val current = readyTitles(rows, catalog, saved, 12) { listOf(episode) }
		current.map { it.item } shouldBe listOf(movie, show)
		val another = readyTitles(rows, catalog, emptyList(), 12) { listOf(episode) }
		another.map { it.item } shouldBe listOf(show, movie)
		another.any { it.saved } shouldBe false
		saved.single().status shouldBe ""
	}

	test("Offline and unpaired profiles retain their lists without the privileged requests section") {
		val names = setOf("A list", READY_TO_WATCH)
		val plain = librarySections(names, paired = false)
		plain.none { it.arrivals } shouldBe true
		plain.map { it.name }.containsAll(names) shouldBe true
		val paired = librarySections(names, paired = true)
		paired.single { it.arrivals }.name shouldBe READY_TO_WATCH
		paired.filterNot { it.arrivals } shouldBe plain
		validListName(READY_TO_WATCH, emptyList()) shouldBe false
	}
})
