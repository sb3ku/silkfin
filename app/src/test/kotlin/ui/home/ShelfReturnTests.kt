package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class ShelfReturnTests : FunSpec({
	val movie = BaseItemDto(id = UUID.randomUUID(), name = "Film", type = BaseItemKind.MOVIE)
	val target = HomeFragment.ReturnCard("viewer", "Recently added", movie, 4, false)
	test("Back follows the original ID across a reorder, even while later pages are loading") {
		val page = listOf(null, movie.id, UUID.randomUUID())
		target.restoreColumn(page.size, false) { page[it] } shouldBe 1
	}
	test("Back waits for a missing page and never targets an empty row") {
		target.restoreColumn(3, false) { UUID.randomUUID() } shouldBe null
		target.restoreColumn(0, true) { error("empty") } shouldBe null
	}
	test("A removed title falls back to the closest surviving column of its own shelf") {
		target.restoreColumn(3, true) { UUID.randomUUID() } shouldBe 2
		target.restoreColumn(8, true) { UUID.randomUUID() } shouldBe 4
	}
})
