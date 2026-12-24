package org.jellyfin.androidtv.ui.itemdetail

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

class FranchiseTests : FunSpec({
	fun film(year: Int? = null, seen: Boolean = false, position: Long = 0L): BaseItemDto {
		val id = UUID.randomUUID()
		val data = UserItemDataDto(playbackPositionTicks = position, playCount = if (seen) 1 else 0,
			isFavorite = false, played = seen, key = id.toString(), itemId = id)
		return BaseItemDto(id = id, type = BaseItemKind.MOVIE, productionYear = year, userData = data)
	}

	test("Resume an unfinished release before starting an earlier unwatched title") {
		Franchise("Films", listOf(film(seen = true, position = 14), film(), film(position = 20))).next shouldBe 2
	}

	test("Choose the first unwatched release, with a replay option after completion") {
		val midway = Franchise("Films", listOf(film(seen = true), film()))
		midway.next shouldBe 1
		midway.progress shouldBe .5f
		val complete = Franchise("Films", listOf(film(seen = true), film(seen = true)))
		complete.next shouldBe 0
		complete.progress shouldBe 1f
	}

	test("A new collection has no completion and skips unknown release dates") {
		val title = Franchise("Films", listOf(film(2009), film(2012), film(null)))
		title.years shouldBe "2009 – 2012"
		title.progress shouldBe 0f
		title.next shouldBe 0
		Franchise("Films", listOf(film(2009), film(2009))).years shouldBe "2009"
	}
})
