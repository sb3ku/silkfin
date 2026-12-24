package org.jellyfin.androidtv.ui.itemdetail

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.preference.constant.BackdropBehavior
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.PersonKind
import java.util.UUID

class CinemaDetailTests : FunSpec({
	val movie = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE)
	val clear = BackdropBehavior.BACKDROP_WITHOUT_BLUR

	test("The portrait shelf starts with the cast in billing order and keeps all crew") {
		fun person(name: String, kind: PersonKind) = BaseItemPerson(id = UUID.randomUUID(), name = name, type = kind)
		val director = person("Director", PersonKind.DIRECTOR)
		val lead = person("Zoe", PersonKind.ACTOR)
		val support = person("Ann", PersonKind.ACTOR)
		castFirst(listOf(director, lead, support)) shouldBe listOf(lead, support, director)
	}

	test("Clear movie artwork replaces the inset cover only when a backdrop exists") {
		MyDetailsOverviewRow(movie).needsCover(clear) shouldBe true
		val row = MyDetailsOverviewRow(movie.copy(backdropImageTags = listOf("still")))
		row.needsCover(clear) shouldBe false
		row.needsCover(BackdropBehavior.BACKDROP_WITH_BLUR) shouldBe true
		row.needsCover(BackdropBehavior.DISABLED) shouldBe true
	}

	test("An episode can use its series backdrop while a person retains the portrait") {
		val episode = movie.copy(
			type = BaseItemKind.EPISODE,
			parentBackdropItemId = UUID.randomUUID(),
			parentBackdropImageTags = listOf("series"),
		)
		MyDetailsOverviewRow(episode).needsCover(clear) shouldBe false
		val person = movie.copy(type = BaseItemKind.PERSON, backdropImageTags = listOf("still"))
		MyDetailsOverviewRow(person).needsCover(clear) shouldBe true
	}
})
