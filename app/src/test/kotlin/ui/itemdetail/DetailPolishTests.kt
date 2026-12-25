package org.jellyfin.androidtv.ui.itemdetail

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.VideoRangeType
import org.w3c.dom.Element
import java.io.File
import java.util.UUID
import javax.xml.parsers.DocumentBuilderFactory

class DetailPolishTests : FunSpec({
	val episode = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.EPISODE, name = "Episode",
		seriesName = "Show", parentIndexNumber = 1, indexNumber = 20, canDelete = true,
	)

	test("Movie tabs keep the preview order with optional features after Details") {
		listOf(0L, 3L, 1L, 5L, 4L, 2L, -2L).sortedBy(::movieTabOrder) shouldBe
			listOf(1L, 2L, 5L, -2L, 0L, 3L, 4L)
		listOf(-2L, 5L).sortedBy(::movieTabOrder) shouldBe listOf(5L, -2L)
	}

	test("Movie and season tabs keep both ends of the focus pill inside the padded details frame") {
		val layout = File("src/main/res/layout/movie_tabs.xml")
		val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder()
			.parse(if (layout.isFile) layout else File("app", layout.path))
		val scroll = xml.getElementsByTagName("HorizontalScrollView").item(0) as Element
		for (edge in listOf("Start", "End", "Left", "Right", "Horizontal", "")) {
			scroll.getAttribute("android:layout_margin$edge").startsWith("-") shouldBe false
		}
	}

	test("A returning movie shelf keeps its focus position until the section changes") {
		val selected = MovieTabSelection()
		selected.select(1L)
		selected.card = 15
		selected.restoreCard = true
		selected.select(1L)
		selected.card shouldBe 15
		selected.restoreCard shouldBe true
		selected.select(2L)
		selected.card shouldBe 0
		selected.restoreCard shouldBe false
	}

	test("Episodes use exact progress for a rewatch and ignore invalid durations") {
		episodeProgress(60L, 240L, false) shouldBe .25f
		episodeProgress(null, 120L, true) shouldBe 1f
		episodeProgress(30L, 120L, true) shouldBe .25f
		episodeProgress(500L, 120L, false) shouldBe 1f
		episodeProgress(100L, 0L, false) shouldBe 0f
	}

	test("Season chips keep specials separate from numbered seasons") {
		val season = episode.copy(type = BaseItemKind.SEASON)
		season.copy(indexNumber = 0).seasonLabel() shouldBe "Specials"
		season.copy(indexNumber = 3, name = "Sezon 3").seasonLabel() shouldBe "Season 3"
		season.copy(indexNumber = null, name = "Holiday").seasonLabel() shouldBe "Holiday"
	}

	test("Technical details show the file's range and bitrate when known") {
		videoFormats(VideoRangeType.DOVI_WITH_HDR10) shouldBe "Dolby Vision / HDR10"
		videoFormats(VideoRangeType.DOVI_WITH_ELHDR10_PLUS) shouldBe "Dolby Vision / HDR10+"
		videoFormats(VideoRangeType.HLG) shouldBe "HLG"
		videoFormats(null) shouldBe null
		formatMbps(12_300_000) shouldBe "12.3 Mbps"
		formatMbps(0) shouldBe null
	}

	test("Episode context keeps the series and available episode coordinates") {
		episode.detailEyebrow() shouldBe "Show  ·  S1 E20"
		episode.copy(parentIndexNumber = 0).detailNumber() shouldBe "S0 E20"
		episode.copy(indexNumber = null, parentIndexNumber = null).detailEyebrow() shouldBe "Show"
	}

	test("Media actions have explicit scope and never offer movie deletion via Jellyfin") {
		episode.deletionScope()?.first shouldBe R.string.detail_delete_episode
		episode.copy(type = BaseItemKind.SERIES).deletionScope()?.first shouldBe R.string.detail_delete_series
		episode.copy(type = BaseItemKind.SEASON).deletionScope()?.first shouldBe R.string.detail_delete_season
		episode.copy(type = BaseItemKind.MOVIE).deletionScope() shouldBe null
		episode.copy(type = BaseItemKind.FOLDER).deletionScope() shouldBe null
		episode.copy(canDelete = false).deletionScope() shouldBe null
		episode.copy(name = null).deletionScope() shouldBe null
	}

	test("Missing portraits show initials, including single names") {
		portraitInitials("  Mary Alice  Smith  ") shouldBe "MS"
		portraitInitials("Prince") shouldBe "P"
		portraitInitials(null) shouldBe ""
	}

	test("Chapter fallback is reserved for uniformly blank images") {
		blankChapter { _, _ -> 0xff030303.toInt() } shouldBe true
		blankChapter { x, y -> if (x == 8 && y == 4) 0xff182120.toInt() else 0 } shouldBe false
	}
})
