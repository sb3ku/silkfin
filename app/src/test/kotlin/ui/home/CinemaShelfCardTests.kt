package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.presentation.SHELF_GAP_DP
import org.jellyfin.androidtv.ui.presentation.SHELF_HEADER_DP
import org.jellyfin.androidtv.ui.presentation.shelfTopDp
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.ui.presentation.cinemaShelfCaption
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID

class CinemaShelfCardTests : FunSpec({
	test("A focused shelf fits the TV even when Home starts with posters or uses larger captions") {
		for (factor in listOf(.88f, 1f, 1.07f)) for (scale in listOf(1f, 1.3f, 2f)) {
			for (wide in listOf(true, false)) {
				val top = shelfTopDp(wide, scale) + SHELF_HEADER_DP
				val height = if (wide) 112.5f * factor + 16f + 32f * scale else 189f * factor
				// Leanback grows the card by 4% about its center, even without the optional lift.
				(top + height * 1.02f < 540f) shouldBe true
				(top + height + SHELF_GAP_DP >= 540f) shouldBe true
			}
		}
	}

	val movie = BaseItemDto(
		id = UUID.randomUUID(),
		type = BaseItemKind.MOVIE,
		imageTags = mapOf(ImageType.PRIMARY to "poster", ImageType.THUMB to "branded"),
		backdropImageTags = listOf("still"),
	)

	test("Home resume cards prefer a clean background while the shelves keep their posters") {
		movie.cinemaCardImage(true)?.tag shouldBe "still"
		movie.cinemaCardImage(false)?.tag shouldBe "poster"
		movie.copy(backdropImageTags = emptyList()).cinemaCardImage(true)?.tag shouldBe "branded"
	}

	test("An episode uses series art before its still and falls back without a logo") {
		val episode = movie.copy(
			type = BaseItemKind.EPISODE,
			backdropImageTags = emptyList(),
			parentBackdropItemId = UUID.randomUUID(),
			parentBackdropImageTags = listOf("series"),
			imageTags = mapOf(ImageType.PRIMARY to "episode"),
		)
		episode.cinemaCardImage(true)?.tag shouldBe "series"
		episode.copy(parentBackdropItemId = null).cinemaCardImage(true)?.tag shouldBe "episode"
		episode.copy(parentBackdropItemId = null, imageTags = emptyMap()).cinemaCardImage(true) shouldBe null
	}

	test("Time left rounds up to the minute and skips invalid progress") {
		val minute = 600_000_000L
		cinemaShelfCaption("S1 E20", 21 * minute, .25f) shouldBe "S1 E20  ·  16 min left"
		cinemaShelfCaption(null, 120 * minute, .4f) shouldBe "1h 12m left"
		cinemaShelfCaption(null, 120 * minute, .5f) shouldBe "1h left"
		cinemaShelfCaption("S2 E3", null, .3f) shouldBe "S2 E3"
		cinemaShelfCaption(null, minute, Float.NaN) shouldBe ""
		cinemaShelfCaption(null, minute, 1f) shouldBe ""
	}

	test("A shelf keeps movie versions together with their separate IDs and preserves server order") {
		val first = movie.copy(productionYear = 2015, providerIds = mapOf("Tmdb" to "261392"))
		val second = first.copy(id = UUID.randomUUID())
		val unlinked = second.copy(id = UUID.randomUUID(), providerIds = emptyMap())
		val revival = first.copy(id = UUID.randomUUID(), productionYear = 2026)
		val series = first.copy(id = UUID.randomUUID(), type = BaseItemKind.SERIES)
		cinemaGroups(listOf(first, unlinked, revival, second, series, first)).map { group -> group.map { it.id } } shouldBe
			listOf(listOf(first.id, second.id), listOf(unlinked.id), listOf(revival.id), listOf(series.id))
	}

	test("Season art falls back to inherited backdrop before showing a blank card") {
		movie.copy(type = BaseItemKind.SEASON, imageTags = emptyMap(), backdropImageTags = emptyList(),
			parentBackdropItemId = UUID.randomUUID(), parentBackdropImageTags = listOf("parent"))
			.cinemaCardImage(false)?.tag shouldBe "parent"
	}
})
