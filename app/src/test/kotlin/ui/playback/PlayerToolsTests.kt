package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.ui.playback.nextup.concealEpisode
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import java.util.UUID

class PlayerToolsTests : FunSpec({
	val show = UUID.randomUUID()
	fun episode(season: Int, number: Int, last: Int? = null, series: UUID = show) = mockk<BaseItemDto> {
		every { type } returns BaseItemKind.EPISODE
		every { seriesId } returns series
		every { parentIndexNumber } returns season
		every { indexNumber } returns number
		every { indexNumberEnd } returns last
		every { userData } returns null
	}

	test("Only verified gaps in the same show stop automatic playback") {
		episodeGap(episode(1, 2), episode(1, 4)) shouldBe "S1 E3 is missing from this queue"
		episodeGap(episode(1, 2, 3), episode(1, 4)) shouldBe null
		episodeGap(episode(2, 8), episode(2, 1)) shouldBe null
		episodeGap(episode(1, 8), episode(2, 1)) shouldBe null
		episodeGap(episode(1, 8), episode(2, 3)) shouldBe "S2 E1–2 are missing from this queue"
		episodeGap(episode(1, 8), episode(3, 1)) shouldBe "Season 2 is missing from this queue"
		episodeGap(episode(0, 1), episode(0, 7)) shouldBe null
		episodeGap(episode(1, 2), episode(1, 6, series = UUID.randomUUID())) shouldBe null
		episodeGap(null, episode(3, 5)) shouldBe null
	}

	test("Spoiler protection treats unknown watched state as unwatched") {
		val next = episode(1, 2)
		concealEpisode(next, true) shouldBe true
		concealEpisode(next, false) shouldBe false
		every { next.userData } returns mockk { every { played } returns true }
		concealEpisode(next, true) shouldBe false
	}

	test("Caption timing affects only the active item, including a stream restart") {
		val clock = CaptionTiming()
		clock.bind(show)
		clock.adjust(100)
		clock.renderTimeUs(2_000_000L) shouldBe 1_900_000L
		clock.bind(show)
		clock.delayMs shouldBe 100
		clock.adjust(-300)
		clock.renderTimeUs(2_000_000L) shouldBe 2_200_000L
		clock.adjust(-20_000)
		clock.delayMs shouldBe -10_000
		clock.adjust(0)
		timingLabel(clock.delayMs) shouldBe "In sync"
		clock.adjust(20_000)
		clock.delayMs shouldBe 10_000
		clock.bind(UUID.randomUUID())
		clock.delayMs shouldBe 0
	}

	test("A reopened timing control cannot adjust a different video") {
		val clock = CaptionTiming()
		val page = clock.menu { true }
		page.choices[1].adjust!!.invoke().subtitle shouldBe "0.1 s later   ·   This video only"
		clock.menu { false }.choices[1].adjust!!.invoke()
		clock.delayMs shouldBe 100
	}

	test("Sleep timer tracks its queue across episodes and resets on a fresh play session") {
		val queue = VideoQueueManager()
		val items = listOf(episode(1, 1), episode(1, 2))
		queue.setCurrentVideoQueue(items)
		queue.sleepTimer.set(15, 100L)
		queue.setCurrentMediaPosition(1)
		queue.sleepTimer.expired(900_099L) shouldBe false
		queue.sleepTimer.expired(900_100L) shouldBe true
		queue.setCurrentVideoQueue(items)
		queue.sleepTimer.expired(900_101L) shouldBe false
		queue.sleepTimer.set(-1, 0)
		queue.sleepTimer.stopAfterItem() shouldBe true
		queue.clearVideoQueue()
		queue.sleepTimer.minutes shouldBe 0
	}

	fun track(id: Int, name: String, kind: MediaStreamType = MediaStreamType.AUDIO) = mockk<MediaStream>(relaxed = true) {
		every { index } returns id
		every { type } returns kind
		every { title } returns name
		every { language } returns "eng"
		every { deliveryMethod } returns SubtitleDeliveryMethod.EMBED
	}

	test("Main audio replaces default audio description unless specifically selected") {
		val described = track(1, "Audio Description")
		val regular = track(2, "English")
		val tracks = listOf(described, track(3, "Commentary"), regular)
		preferredAudioIndex(tracks, 1, null) shouldBe 2
		preferredAudioIndex(tracks, 2, described.trackSignature()) shouldBe 1
		preferredAudioIndex(listOf(described), 1, null) shouldBe null
	}

	test("Replay keeps selected Polish or English subtitles and only adds captions when off") {
		val audio = track(1, "Main").apply { every { language } returns "pol" }
		val pl = track(2, "Polish", MediaStreamType.SUBTITLE).apply { every { language } returns "pol" }
		val en = track(3, "English", MediaStreamType.SUBTITLE)
		val tracks = listOf(audio, en, pl)
		replayCaption(tracks, 1, 2) shouldBe null
		replayCaption(tracks, 1, 3) shouldBe null
		replayCaption(tracks, 1, -1)?.index shouldBe 2
		replayCaption(tracks, 1, -1) { it.index != 2 }?.index shouldBe 3
		replayCaption(tracks, 1, -1) { false } shouldBe null
		replayCaption(listOf(audio), 1, -1) shouldBe null
	}

	test("Replay prefers dialogue captions in the audio language and never triggers burn-in") {
		val english = track(1, "Main")
		val other = track(2, "German", MediaStreamType.SUBTITLE).apply { every { language } returns "deu" }
		val captions = track(3, "English", MediaStreamType.SUBTITLE)
		val forced = track(4, "Signs", MediaStreamType.SUBTITLE).apply { every { isForced } returns true }
		val commentary = track(5, "Commentary", MediaStreamType.SUBTITLE)
		val baked = track(6, "English", MediaStreamType.SUBTITLE).apply {
			every { deliveryMethod } returns SubtitleDeliveryMethod.ENCODE
		}
		val unavailable = listOf(english, forced, commentary, baked)
		replayCaption(unavailable, 1) shouldBe null
		replayCaption(unavailable + other + captions, 1)?.index shouldBe 3
		replayStart(7000L) shouldBe 0L
		replayStart(21000L) shouldBe 11000L
	}
})
