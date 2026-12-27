package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.playback.nextup.CreditsCountdown
import org.jellyfin.androidtv.ui.playback.nextup.finalCredits
import org.jellyfin.androidtv.ui.playback.nextup.countdownSeconds
import org.jellyfin.androidtv.ui.playback.nextup.countdownStart
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID
import org.jellyfin.androidtv.ui.playback.nextup.episodeEndTitle
import org.jellyfin.androidtv.ui.playback.nextup.nextUpAutomatic
import org.jellyfin.androidtv.ui.playback.segment.SkipPrompt
import org.jellyfin.androidtv.ui.playback.segment.chapterPrompts
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.MediaSegmentType.INTRO
import org.jellyfin.sdk.model.api.MediaSegmentType.OUTRO

class CinemaPlaybackTests : FunSpec({
	fun chapter(ms: Long, name: String) = ChapterInfo(ms * 10_000, name, null, java.time.LocalDateTime.MIN, null)

	test("Spoiler mode keeps chapter positions without scene names or previews") {
		val episode = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE,
			chapters = listOf(chapter(0, "Opening"), chapter(24_000, "The big reveal")))
		val hidden = episode.playbackChapters(true)
		hidden.map { it.startPositionTicks } shouldBe listOf(0L, 240_000_000L)
		hidden.map { it.name } shouldBe listOf("Chapter 1", "Chapter 2")
		hidden.all { it.image == null } shouldBe true
	}

	test("An end card can start only its still-current playable queue entry") {
		val queue = VideoQueueManager()
		val previous = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE)
		val next = previous.copy(id = UUID.randomUUID())
		queue.setCurrentVideoQueue(listOf(previous, next))
		queue.setCurrentMediaPosition(1)
		val target = QueueTarget(queue, next.id)
		target.canStart(next) shouldBe true
		target.canStart(null) shouldBe false
		target.canStart(previous) shouldBe false
		target.canStart(next.copy(mediaSourceCount = 0)) shouldBe false
		queue.setCurrentMediaPosition(0)
		target.canStart(next) shouldBe false
		queue.setCurrentVideoQueue(listOf(previous, next))
		queue.setCurrentMediaPosition(1)
		target.canStart(next) shouldBe false
		val replacement = QueueTarget(queue, next.id)
		queue.sleepTimer.set(-1, 0)
		replacement.canStart(next) shouldBe false
	}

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

	test("The compact end card keeps unwatched titles private and handles missing names") {
		episodeEndTitle("The Crossing", "Example series", false) shouldBe "The Crossing"
		episodeEndTitle("The Crossing", "Example series", true) shouldBe "Example series"
		episodeEndTitle("The Crossing", null, true) shouldBe "Next episode"
		episodeEndTitle("  ", "Example series", false) shouldBe "Example series"
		episodeEndTitle(null, null, false) shouldBe "Next episode"
	}

	test("The play button counts down only for a continuous queue and an enabled timer") {
		nextUpAutomatic(7_000, null) shouldBe true
		nextUpAutomatic(0, null) shouldBe false
		nextUpAutomatic(7_000, "S1 E2 is missing from this queue") shouldBe false
	}

	test("Only closing credits that reach the end qualify for Play next") {
		finalCredits(100_000, 98_000) shouldBe false
		finalCredits(100_000, 100_000) shouldBe true
		finalCredits(0, 100_000) shouldBe false
		finalCredits(100_000, 109_000) shouldBe false
	}

	test("Live countdown freezes while paused and cannot advance twice or after Back") {
		val next = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE)
		val from = UUID.randomUUID()
		val timer = CreditsCountdown(from, next, 7_000)
		timer.matches(from, next.id) shouldBe true
		timer.matches(UUID.randomUUID(), next.id) shouldBe false
		timer.matches(from, UUID.randomUUID()) shouldBe false
		timer.progress shouldBe 0f
		timer.elapse(2_000, true) shouldBe false
		timer.elapse(4_000, false) shouldBe false
		timer.remainingMs shouldBe 5_000
		timer.progress shouldBe countdownStart(7_000, 5_000)
		timer.elapse(4_999, true) shouldBe false
		timer.elapse(1, true) shouldBe true
		timer.progress shouldBe 1f
		timer.elapse(1, true) shouldBe false
		val cancelled = CreditsCountdown(from, next, 7_000)
		cancelled.dismiss()
		cancelled.elapse(7_000, true) shouldBe false
		cancelled.dismissed shouldBe true
		val manual = CreditsCountdown(from, next, 0)
		manual.elapse(10_000, true) shouldBe false
		manual.progress shouldBe 1f
	}

	test("Ending during credits carries only leftover time into the fallback card") {
		countdownStart(7_000, -1) shouldBe 0f
		countdownStart(7_000, 3_500) shouldBe .5f
		countdownStart(7_000, 0) shouldBe 1f
		countdownStart(0, 0) shouldBe 0f
		nextUpAutomatic(7_000, null, 0) shouldBe false
		nextUpAutomatic(7_000, null, 3_500) shouldBe true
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
