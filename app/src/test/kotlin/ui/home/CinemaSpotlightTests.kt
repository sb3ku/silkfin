package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.PlayAccess
import org.jellyfin.sdk.model.api.VideoRangeType
import java.util.UUID

class CinemaSpotlightTests : FunSpec({
	fun movie(name: String, year: Int = 2020) = BaseItemDto(
		id = UUID.randomUUID(),
		type = BaseItemKind.MOVIE,
		name = name,
		productionYear = year,
		imageTags = mapOf(ImageType.LOGO to "logo"),
		backdropImageTags = listOf("still"),
	)

	test("A daily pick uses only the last unpinned slot in the default rotation") {
		val films = (1..7).map { movie("Film $it") }
		val low = mapOf(films.last().id to 1)
		featureCandidates(films, emptyList(), emptySet(), 0, low, 1) shouldBe films.take(4) + films[5]
		featureCandidates(films, emptyList(), emptySet(), 0, low, 2) shouldBe films.take(5)
		featureCandidates(films, films.take(5), emptySet(), 0, low, 1) shouldBe films.take(5)
		featureCandidates(films, emptyList(), emptySet(), 1, low, 1) shouldBe films.take(5)
	}
	test("The design feature leads only if a playable copy with full artwork exists") {
		val first = movie("La La Land", 2016)
		val feature = movie("Drive", 2011)
		spotlightSelection(listOf(first, feature)) shouldBe listOf(feature, first)
		spotlightSelection(listOf(first)) shouldBe listOf(first)
		val withoutLogo = feature.copy(imageTags = emptyMap())
		spotlightSelection(listOf(withoutLogo, first)) shouldBe listOf(first, withoutLogo)
	}

	test("The spotlight excludes inaccessible titles, placeholders, unnamed items and nonfilms") {
		val excluded = listOf(
			movie("Restricted").copy(playAccess = PlayAccess.NONE),
			movie("Missing").copy(isPlaceHolder = true),
			movie("Series").copy(type = BaseItemKind.SERIES),
			movie("  "),
			movie("Unnamed").copy(name = null),
		)
		spotlightSelection(excluded) shouldBe emptyList<BaseItemDto>()
		spotlightSelection(emptyList()) shouldBe emptyList<BaseItemDto>()
	}

	test("An edition with both images wins while a remake retains its own slot") {
		val original = movie("First title", 1985)
		val variant = movie("Local title", 1985).copy(originalTitle = original.name, imageTags = emptyMap())
		val remake = movie("First title", 2021)
		spotlightSelection(listOf(variant, original, remake)) shouldBe listOf(original, remake)
	}

	test("Artwork fallbacks rank clean backdrops before films without a backdrop") {
		val complete = movie("Complete")
		val backdrop = movie("Backdrop").copy(imageTags = emptyMap())
		val bare = movie("No artwork").copy(imageTags = emptyMap(), backdropImageTags = emptyList())
		spotlightSelection(listOf(bare, backdrop, complete)) shouldBe listOf(complete, backdrop, bare)
		spotlightSelection(listOf(bare)) shouldBe listOf(bare)
	}

	test("Five distinct films retain server order when artwork quality is equal") {
		val films = (1..7).map { movie("Movie $it") }
		val duplicate = films.first().copy(id = UUID.randomUUID())
		spotlightSelection(listOf(films.first(), duplicate) + films.drop(1)) shouldBe films.take(5)
	}

	test("Dolby Vision variants have one readable badge regardless of fallback layer") {
		listOf(
			VideoRangeType.DOVI, VideoRangeType.DOVI_WITH_EL, VideoRangeType.DOVI_WITH_SDR,
			VideoRangeType.DOVI_WITH_HLG, VideoRangeType.DOVI_WITH_HDR10,
			VideoRangeType.DOVI_WITH_HDR10_PLUS, VideoRangeType.DOVI_WITH_ELHDR10_PLUS,
		).forEach { cinemaRange(it) shouldBe "Dolby Vision" }
	}

	test("HDR labels distinguish formats and omit SDR or missing data") {
		cinemaRange(VideoRangeType.HDR10) shouldBe "HDR10"
		cinemaRange(VideoRangeType.HDR10_PLUS) shouldBe "HDR10+"
		cinemaRange(VideoRangeType.HLG) shouldBe "HLG"
		cinemaRange(VideoRangeType.SDR) shouldBe null
		cinemaRange(null) shouldBe null
	}
})
