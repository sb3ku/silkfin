package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.shared.toolbar.SpotlightAction
import org.jellyfin.androidtv.ui.shared.toolbar.spotlightAction
import org.jellyfin.sdk.model.api.*
import java.util.UUID

class Silkfin24Tests : FunSpec({
	val movie = BaseItemDto(id = UUID.randomUUID(), name = "Film", type = BaseItemKind.MOVIE)
	val progress = UserItemDataDto(
		playbackPositionTicks = 150_000_000L, playCount = 0, isFavorite = false, played = false,
		key = movie.id.toString(), itemId = movie.id,
	)
	test("Spotlight respects the resume point and never plays a series or a restricted title directly") {
		movie.spotlightAction() shouldBe SpotlightAction.Play
		movie.copy(type = BaseItemKind.EPISODE, userData = progress).spotlightAction() shouldBe SpotlightAction.Resume
		movie.copy(type = BaseItemKind.SERIES).spotlightAction() shouldBe SpotlightAction.Details
		movie.copy(playAccess = PlayAccess.NONE).spotlightAction() shouldBe SpotlightAction.Details
		movie.copy(locationType = LocationType.VIRTUAL).spotlightAction() shouldBe null
		movie.copy(locationType = LocationType.OFFLINE).spotlightAction() shouldBe null
		movie.copy(type = BaseItemKind.USER_VIEW).spotlightAction() shouldBe null
	}
	test("Hidden Gems uses the current profile's tastes when ordering equally eligible films") {
		val drama = movie.copy(genres = listOf("Drama"), communityRating = 8f, productionYear = 2000)
		val comedy = drama.copy(id = UUID.randomUUID(), name = "Comedy", genres = listOf("Comedy"))
		val recent = movie.copy(id = UUID.randomUUID(), name = "New", productionYear = 2026)
		val catalog = listOf(drama, comedy, recent)
		val rows = recommendations(catalog, emptyList(), java.time.LocalDate.of(2026, 1, 1).toEpochDay(),
			scores = mapOf(drama.id to 5))
		rows.toMap().getValue("Hidden Gems").first() shouldBe drama
	}
})
