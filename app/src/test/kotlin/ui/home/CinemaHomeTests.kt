package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.PlayAccess
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.time.LocalDate
import java.util.UUID

class CinemaHomeTests : FunSpec({
	val day = LocalDate.of(2026, 1, 1).toEpochDay()
	fun movie(name: String, minutes: Int? = null) = BaseItemDto(
		id = UUID.randomUUID(), name = name, type = BaseItemKind.MOVIE,
		runTimeTicks = minutes?.times(600_000_000L),
	)

	test("Continue Watching resumes one playable movie or episode and leaves ambiguous editions to the picker") {
		val film = movie("Film", 100)
		val progress = UserItemDataDto(
			playbackPositionTicks = 120_000_000L, playCount = 1, isFavorite = false, played = false,
			key = film.id.toString(), itemId = film.id,
		)
		val started = film.copy(userData = progress)
		started.canResumeDirectly() shouldBe true
		started.copy(type = BaseItemKind.EPISODE).canResumeDirectly() shouldBe true
		started.copy(mediaSourceCount = 2).canResumeDirectly() shouldBe false
		started.copy(type = BaseItemKind.SERIES).canResumeDirectly() shouldBe false
		started.copy(playAccess = PlayAccess.NONE).canResumeDirectly() shouldBe false
		started.copy(isPlaceHolder = true).canResumeDirectly() shouldBe false
		started.copy(locationType = LocationType.OFFLINE).canResumeDirectly() shouldBe false
		started.copy(locationType = LocationType.VIRTUAL).canResumeDirectly() shouldBe false
		started.copy(userData = progress.copy(playbackPositionTicks = 0L)).canResumeDirectly() shouldBe false
		film.canResumeDirectly() shouldBe false
	}

	test("Short films and weekend features respect runtime boundaries and exclude unavailable or unfinished films") {
		val short = listOf(movie("Short", 76), movie("At limit", 90))
		val weekend = listOf(movie("Over", 91), movie("Long", 180))
		val watched = movie("Watched", 88)
		val started = movie("In progress", 118)
		val catalog = short + weekend + listOf(
			watched, started, movie("Unknown"), movie("Too long", 181),
			movie("Blocked", 85).copy(playAccess = PlayAccess.NONE),
			movie("Missing", 85).copy(locationType = LocationType.VIRTUAL),
			movie("Unplugged", 105).copy(locationType = LocationType.OFFLINE),
		)
		val rows = recommendations(catalog, listOf(watched), day, listOf(started)).toMap()
		rows.getValue("90-Minute Movies").toSet() shouldBe short.toSet()
		rows.getValue("Weekend Picks").toSet() shouldBe weekend.toSet()
	}

	test("Critic scores and audience scores are distinct and older hidden gems surface first") {
		val critics = listOf(movie("Top").copy(criticRating = 99f), movie("Boundary").copy(criticRating = 80f))
		val older = listOf(
			movie("Latest import").copy(productionYear = 2023, communityRating = 7f),
			movie("Older import").copy(productionYear = 1985, communityRating = 8.5f),
		)
		val others = listOf(
			movie("New").copy(productionYear = 2025, communityRating = 9.5f),
			movie("Below threshold").copy(productionYear = 1995, communityRating = 6.9f, criticRating = 79f),
		)
		val rows = recommendations(critics + older + others, emptyList(), day).toMap()
		rows.getValue("Critically Acclaimed") shouldBe critics
		rows.getValue("Hidden Gems") shouldBe older.reversed()
	}

	test("Editorial shelves keep the same picks on a repeat visit and omit duplicate rows") {
		val catalog = (1..40).map { movie("Feature $it", 120).copy(productionYear = 1998, communityRating = 8f) }
		val first = recommendations(catalog, emptyList(), day)
		first shouldBe recommendations(catalog, emptyList(), day)
		first.all { it.second.size <= 12 } shouldBe true
		first.map { it.second.map { item -> item.id }.toSet() }.distinct().size shouldBe first.size
		recommendations(catalog.take(2), emptyList(), day).map { it.first } shouldBe listOf("Tonight’s Picks")
	}

	test("A second cut of a watched film stays out of recommendations") {
		val original = movie("Film").copy(productionYear = 2021, providerIds = mapOf("Tmdb" to "42"))
		val alternate = original.copy(id = UUID.randomUUID())
		recommendations(listOf(original, alternate), listOf(original), day).isEmpty() shouldBe true
	}

	test("Only playable local trailer items qualify for autoplay") {
		val feature = movie("Feature")
		val trailer = movie("Trailer").copy(type = BaseItemKind.TRAILER, locationType = LocationType.FILE_SYSTEM)
		trailer.isPreviewFor(feature) shouldBe true
		trailer.copy(type = BaseItemKind.VIDEO).isPreviewFor(feature) shouldBe true
		trailer.copy(id = feature.id).isPreviewFor(feature) shouldBe false
		trailer.copy(locationType = LocationType.REMOTE).isPreviewFor(feature) shouldBe false
		trailer.copy(isPlaceHolder = true).isPreviewFor(feature) shouldBe false
		trailer.copy(playAccess = PlayAccess.NONE).isPreviewFor(feature) shouldBe false
		movie("Another movie").isPreviewFor(feature) shouldBe false
	}

	test("Artwork tint ignores transparent and grayscale pixels and keeps a dominant hue dark") {
		artworkTint(intArrayOf(0x0011FF11, 0xFFE0E0E0.toInt())) shouldBe CinemaNight
		val warm = artworkTint(intArrayOf(0xFFFF6611.toInt(), 0xFFFF5533.toInt(), 0xFF1133FF.toInt()))
		(warm.red > warm.blue && warm.red > warm.green && warm.red < .2f) shouldBe true
	}
})
