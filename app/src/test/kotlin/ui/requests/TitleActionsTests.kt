package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.itemdetail.Franchise
import org.jellyfin.sdk.model.api.*
import java.util.UUID

class TitleActionsTests : FunSpec({
	fun film(id: Int) = BaseItemDto(
		id = UUID.randomUUID(), name = "Film $id", type = BaseItemKind.MOVIE,
		productionYear = 2020, providerIds = mapOf("Tmdb" to id.toString(), "TmdbCollection" to (id / 10).toString()),
	)

	test("Saving uses the correct kind, ID and year and never treats an episode as a show") {
		val movie = film(41)
		val title = requireNotNull(movie.savedTitle())
		title.tmdbId shouldBe 41
		title.year shouldBe 2020
		title.isSeries shouldBe false
		movie.copy(type = BaseItemKind.SERIES).savedTitle()?.isSeries shouldBe true
		movie.copy(type = BaseItemKind.EPISODE).savedTitle() shouldBe null
		movie.copy(providerIds = emptyMap()).savedTitle() shouldBe null
		movie.copy(providerIds = mapOf("TMDB" to "-1")).savedTitle() shouldBe null
	}

	test("The collection shortcut requires this title and a playable second title") {
		val anchor = film(20)
		val sequel = film(21)
		val missing = sequel.copy(locationType = LocationType.OFFLINE)
		Franchise("Films", listOf(anchor), listOf(requireNotNull(sequel.savedTitle()))).containsLibraryGroup(anchor) shouldBe false
		Franchise("Films", listOf(missing, anchor)).containsLibraryGroup(anchor) shouldBe false
		Franchise("Films", listOf(missing, anchor)).next shouldBe 1
		val group = Franchise("Films", listOf(anchor, sequel))
		group.containsLibraryGroup(anchor) shouldBe true
		group.containsLibraryGroup(film(22)) shouldBe false
	}

	test("View all keeps a fourth collection and groups alternate cuts") {
		val releases = listOf(10, 11, 20, 21, 30, 31, 40, 41).map(::film)
		discoveryCollections(releases).map { it.items.size } shouldBe listOf(2, 2, 2, 2)
		val watched = releases.first()
		val played = watched.copy(id = UUID.randomUUID(), userData = UserItemDataDto(
			playbackPositionTicks = 0L, playCount = 1, isFavorite = false, played = true,
			key = watched.id.toString(), itemId = watched.id,
		))
		val groups = collectionGroups(listOf(watched, played, releases.last()))
		groups.map { it.size } shouldBe listOf(1, 2)
		groups.first().first().id shouldBe releases.last().id
	}
})
