package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.playback.overlay.*
import java.util.UUID

class CinemaTransportTests : FunSpec({
	test("Down opens captions directly, audio when alone, or the timeline with no track menus") {
		val both = listOf(TransportButton.CC, TransportButton.AUDIO)
		hiddenVerticalTarget(true, both) shouldBe TransportButton.CC
		hiddenVerticalTarget(false, both) shouldBe TransportButton.TIMELINE
		hiddenVerticalTarget(true, listOf(TransportButton.AUDIO)) shouldBe TransportButton.AUDIO
		hiddenVerticalTarget(true, emptyList()) shouldBe TransportButton.TIMELINE
	}

	test("Paused runtime uses real time at the chosen speed without showing zero minutes") {
		remainingLabel(0L) shouldBe null
		remainingLabel(59_999L) shouldBe "Under a minute left"
		remainingLabel(60_000L) shouldBe "1m left"
		remainingLabel(TransportPosition(1000L, 7_201_000L, true, 2f).realRemaining) shouldBe "1h left"
		remainingLabel(3_600_001L) shouldBe "1h 1m left"
	}

	test("Chapter transitions use the exact chapter start and allow missing opening chapters") {
		val starts = listOf(1_000L, 30_000L, 150_000L)
		chapterAt(emptyList(), 10_000) shouldBe -1
		chapterAt(starts, 999) shouldBe -1
		chapterAt(starts, 29_999) shouldBe 0
		chapterAt(starts, 30_000) shouldBe 1
		chapterAt(starts, 200_000) shouldBe 2
	}

	test("Chapter ticks omit crowded marks and endpoints without changing the chapter index") {
		val starts = listOf(-100L, 0L, 20L, 200L, 210L, 500L, 980L, 1000L, 1200L)
		fun markers(duration: Long) = buildList<Float> {
			forEachChapterMarker(starts, duration, 100f, 7f) { add(it) }
		}
		markers(1000L) shouldBe listOf(20f, 50f)
		markers(0L) shouldBe emptyList<Float>()
		chapterAt(starts, 210L) shouldBe 4
	}

	test("Strip stays centered near movie edges without repeating frames") {
		previewTimes(0, 60_000, SCRUB_STEP) shouldBe listOf(null, null, null, 0L, 10_000L, 20_000L, 30_000L)
		previewTimes(50_000, 60_000, SCRUB_STEP) shouldBe listOf(20_000L, 30_000L, 40_000L, 50_000L, null, null, null)
	}

	test("Trickplay indexes stop at the last real thumbnail and handle non-square sheets") {
		sheetCell(990_000, 10_000, 10, 10) shouldBe SheetCell(0, 9, 9)
		sheetCell(1_000_000, 10_000, 10, 10) shouldBe SheetCell(1, 0, 0)
		sheetCell(1_010_000, 10_000, 10, 10, 101) shouldBe null
		sheetCell(59_999, 10_000, 3, 2) shouldBe SheetCell(0, 2, 1)
		sheetCell(60_000, 10_000, 3, 2) shouldBe SheetCell(1, 0, 0)
		sheetCell(0, 0, 10, 10) shouldBe null
		sheetCell(-10, 10_000, 10, 10) shouldBe null
	}

	test("Missing source safely resolves one known stream without guessing between cuts") {
		val first = UUID.randomUUID()
		val second = UUID.randomUUID()
		val oneGrid = setOf(first.toString().replace("-", ""))
		previewSourceId(null, emptyList(), oneGrid) shouldBe first
		previewSourceId(null, listOf(first.toString()), oneGrid) shouldBe first
		previewSourceId(null, listOf(first.toString(), second.toString()), oneGrid) shouldBe null
		previewSourceId(null, emptyList(), oneGrid + second.toString()) shouldBe null
		previewSourceId(second.toString(), emptyList(), oneGrid) shouldBe second
	}

	test("Remote stepping clamps to playable times and accelerates only on repeats") {
		stepPreview(5_000, 100_000, -1, 0) shouldBe 0L
		stepPreview(15_000, 100_000, 1, 0) shouldBe 25_000L
		stepPreview(15_000, 100_000, 1, 10) shouldBe 45_000L
		stepPreview(15_000, 100_000, 1, 30) shouldBe 75_000L
		stepPreview(95_000, 100_000, 1, 30) shouldBe 99_999L
		stepPreview(0, 0, 1, 0) shouldBe 0L
	}

	test("Timestamps retain two minute digits until the hour") {
		playerTime(0) shouldBe "00:00"
		playerTime(361_000) shouldBe "06:01"
		playerTime(3_601_000) shouldBe "1:00:01"
	}

	test("Speed changes the finish clock without changing media remaining time") {
		val position = TransportPosition(20_000, 60_000, false, 2f)
		position.remaining shouldBe 40_000L
		position.realRemaining shouldBe 20_000L
		position.copy(speed = 0.5f).realRemaining shouldBe 80_000L
	}
})
