package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.playback.nextup.countdownSeconds
import org.jellyfin.androidtv.ui.playback.segment.SkipPrompt
import org.jellyfin.androidtv.ui.playback.segment.chapterPrompts
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.MediaSegmentType.INTRO
import org.jellyfin.sdk.model.api.MediaSegmentType.OUTRO

class CinemaPlaybackTests : FunSpec({
	fun chapter(ms: Long, name: String) = ChapterInfo(ms * 10_000, name, null, java.time.LocalDateTime.MIN, null)

	test("Skip labels and bounds follow real playback, including a seek into an intro") {
		val intro = SkipPrompt(INTRO, 5_000, 30_000)
		intro.label shouldBe "Skip Intro"
		intro.contains(4_999) shouldBe false
		intro.contains(5_000) shouldBe true
		intro.contains(10_000) shouldBe true
		intro.contains(29_001) shouldBe false
		SkipPrompt(OUTRO, 88_000, 100_000).label shouldBe "Skip Credits"
	}

	test("An explicit chapter stops at the next scene, including a post-credit scene") {
		val marks = listOf(chapter(0, "Opening Credits"), chapter(24_000, "Chapter 2"),
			chapter(80_000, "END CREDITS"), chapter(98_000, "After the credits"))
		chapterPrompts(marks, 100_000, emptySet()) shouldBe listOf(
			SkipPrompt(INTRO, 0, 24_000), SkipPrompt(OUTRO, 80_000, 98_000))
		chapterPrompts(marks, 100_000, setOf(INTRO, OUTRO)) shouldBe emptyList()
	}

	test("Ambiguous names, tiny segments and missing intro end markers are ignored") {
		val marks = listOf(chapter(0, "Opening scene"), chapter(11_000, "Credits scene"),
			chapter(13_000, "Intro"), chapter(14_000, "Chapter 3"), chapter(50_000, "Intro"))
		chapterPrompts(marks, 100_000, emptySet()) shouldBe emptyList()
		chapterPrompts(listOf(chapter(80_000, "Credits")), 100_000, emptySet()) shouldBe
			listOf(SkipPrompt(OUTRO, 80_000, 100_000))
	}

	test("Countdown rounds up to the last second and honors disabled timers") {
		countdownSeconds(0, 0f) shouldBe 0
		countdownSeconds(7_000, 0f) shouldBe 7
		countdownSeconds(7_000, .5f) shouldBe 4
		countdownSeconds(7_000, .999f) shouldBe 1
		countdownSeconds(7_000, 1f) shouldBe 0
	}

	test("Custom subtitle settings survive opening and backing out of the appearance menu") {
		var choice: Int? = null
		val size = captionSetting("Size", 21, listOf("Small" to 16, "Large" to 28), "21") { choice = it }
		size.detail shouldBe "21"
		val page = requireNotNull(size.page)
		page.choices[page.initialFocus].selected shouldBe true
		page.choices[page.initialFocus].select()
		choice shouldBe null
		page.choices.last().select()
		choice shouldBe 28
	}
})
