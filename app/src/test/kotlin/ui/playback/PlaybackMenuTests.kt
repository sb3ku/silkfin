package org.jellyfin.androidtv.ui.playback

import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import org.jellyfin.androidtv.ui.playback.overlay.action.captionEndPadding
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jellyfin.androidtv.ui.playback.overlay.action.PlaybackMenu
import org.jellyfin.androidtv.ui.playback.overlay.action.qualityMenu
import org.jellyfin.androidtv.ui.playback.overlay.action.speedMenu
import org.jellyfin.androidtv.ui.playback.overlay.action.skipMenu
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentAction
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.sdk.model.api.MediaSegmentType
import java.util.UUID
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

class PlaybackMenuTests : FunSpec({
	test("DVD subtitle images keep their size and clear both controls and preview frames") {
		bitmapCaptionLift(172, 540, .875f) shouldBe 104
		bitmapCaptionLift(237, 540, .875f) shouldBe 169
		bitmapCaptionLift(172, 540, .25f) shouldBe 0
		bitmapCaptionLift(0, 540, .875f) shouldBe 0
		bitmapCaptionLift(172, 0, .875f) shouldBe 0
	}

	test("Side menus keep captions in the open part of the picture and respect existing margins") {
		captionEndPadding(960, 0, 390, 8) shouldBe 390
		captionEndPadding(760, 100, 390, 8) shouldBe 290
		captionEndPadding(480, 0, 390, 0) shouldBe 240
		captionEndPadding(640, 420, 390, 12) shouldBe 12
	}
	test("Quick focus on a search action never marks it as the playing track") {
		val items = listOf(
			org.jellyfin.androidtv.ui.playback.overlay.action.PlaybackChoice("Find Polish"),
			org.jellyfin.androidtv.ui.playback.overlay.action.PlaybackChoice("Off", selected = true),
		)
		val page = PlaybackMenu("Subtitles", items, preferredFocus = 0)
		page.initialFocus shouldBe 0
		page.choices.single { it.selected }.title shouldBe "Off"
		page.copy(preferredFocus = 42).initialFocus shouldBe 1
	}

	fun audio(id: Int, name: String) = mockk<MediaStream>(relaxed = true) {
		every { index } returns id
		every { title } returns name
		every { language } returns "eng"
		every { type } returns MediaStreamType.AUDIO
		every { codec } returns "ac3"
		every { channelLayout } returns "5.1"
	}

	test("Track labels identify commentary and focus follows the playing index, not the first row") {
		val tracks = listOf(audio(1, "Director commentary"), audio(5, "English AC3"))
		val menu = PlaybackMenu("Audio", tracks.map { it.playbackChoice(5) {} })
		menu.initialFocus shouldBe 1
		menu.choices.first().title shouldBe "English  ·  Commentary  ·  5.1"
		menu.choices.last().title shouldBe "English  ·  5.1"
		menu.choices.last().detail shouldBe "Dolby Digital"
	}

	test("Identical tracks show the real stream index and keep the original action") {
		var picked: Int? = null
		val tracks = listOf(audio(2, "English"), audio(5, "English"), audio(7, "Director commentary"))
		val rows = tracks.trackChoices(5) { picked = it }
		rows[0].detail shouldBe "Track 2  ·  Dolby Digital"
		rows[1].detail shouldBe "Track 5  ·  Dolby Digital"
		rows[1].selected shouldBe true
		rows[2].detail shouldBe "Dolby Digital  ·  Director commentary"
		rows[0].select()
		picked shouldBe 2
	}

	test("Equivalent subtitle codec names appear once") {
		val subtitle = mockk<MediaStream>(relaxed = true) {
			every { language } returns "eng"
			every { title } returns "English SRT"
			every { codec } returns "subrip"
			every { isForced } returns true
			every { type } returns MediaStreamType.SUBTITLE
		}
		val choice = subtitle.playbackChoice(-1) {}
		choice.title shouldBe "English  ·  Forced"
		choice.detail shouldBe "SRT"
	}

	test("An episode with reordered audio streams preserves normal audio or intentional commentary") {
		val queue = VideoQueueManager()
		val streams = listOf(audio(1, "Commentary"), audio(2, "English"))
		queue.rememberAudioTrack(audio(1, "Regular"))
		queue.matchingAudioIndex(streams) shouldBe 2
		queue.rememberAudioTrack(audio(2, "Writer's commentary"))
		queue.matchingAudioIndex(streams) shouldBe 1
		queue.clearVideoQueue()
		// Once the explicit exception is cleared, the commentary guard applies again.
		queue.matchingAudioIndex(streams) shouldBe 2
		queue.matchingAudioIndex(streams, 2) shouldBe null
	}

	test("Prefer regular audio in the same language, leave valid defaults and sole commentary intact") {
		val other = audio(3, "German").apply { every { language } returns "deu" }
		val first = audio(5, "Director commentary")
		val main = audio(11, "English")
		val tracks = listOf(other, first, main)
		preferredAudioIndex(tracks, 5, null) shouldBe 11
		preferredAudioIndex(tracks, 3, null) shouldBe null
		preferredAudioIndex(tracks, 11, first.trackSignature()) shouldBe 5
		preferredAudioIndex(listOf(first), 5, null) shouldBe null
		preferredAudioIndex(listOf(first, other), 5, null) shouldBe 3
		preferredAudioIndex(emptyList(), null, null) shouldBe null
	}

	test("Remember subtitle role, not the previous index, and preserve explicit off") {
		fun sub(id: Int, forced: Boolean) = mockk<MediaStream>(relaxed = true) {
			every { index } returns id
			every { language } returns "eng"
			every { type } returns MediaStreamType.SUBTITLE
			every { isForced } returns forced
		}
		val queue = VideoQueueManager()
		val tracks = listOf(sub(5, false), sub(9, true))
		queue.rememberSubtitles(sub(5, true))
		queue.matchingSubtitleIndex(tracks, 5) shouldBe 9
		queue.matchingSubtitleIndex(tracks.take(1), 5) shouldBe null
		queue.rememberSubtitles(null)
		queue.matchingSubtitleIndex(tracks, 5) shouldBe -1
		queue.clearVideoQueue()
		queue.matchingSubtitleIndex(tracks, 5) shouldBe null
	}

	test("Series memory keys are isolated by user, server and series") {
		val ids = List(4) { UUID.randomUUID() }
		val keys = setOf(
			seriesTrackKey(ids[0], ids[1], ids[2]),
			seriesTrackKey(ids[3], ids[1], ids[2]),
			seriesTrackKey(ids[0], ids[3], ids[2]),
			seriesTrackKey(ids[0], ids[1], ids[3]),
		)
		keys.size shouldBe 4
	}

	test("A new queue restores series choices and can reset both without clearing other series") {
		val editor = mockk<SharedPreferences.Editor>(relaxed = true)
		every { editor.putString(any(), any()) } returns editor
		every { editor.remove(any()) } returns editor
		val store = mockk<SharedPreferences>()
		every { store.edit() } returns editor
		every { store.getString(any(), null) } returns null
		val first = VideoQueueManager()
		first.bindTracks(store, "series")
		first.hasSeriesTracks shouldBe false
		first.rememberAudioTrack(audio(1, "Commentary"))
		first.rememberSubtitles(null)
		verify { editor.putString("series/audio", "eng/commentary/standard/5.1/ac3") }
		verify { editor.putString("series/subtitles", "off") }
		every { store.getString("series/audio", null) } returns "eng/commentary"
		every { store.getString("series/subtitles", null) } returns "off"
		val next = VideoQueueManager()
		next.bindTracks(store, "series")
		next.matchingAudioIndex(listOf(audio(3, "English"), audio(6, "Commentary"))) shouldBe 6
		next.matchingSubtitleIndex(emptyList(), 8) shouldBe -1
		next.hasSeriesTracks shouldBe true
		next.forgetSeriesTracks()
		next.hasSeriesTracks shouldBe false
		verify { editor.remove("series/audio") }
		verify { editor.remove("series/subtitles") }
		verify(exactly = 0) { editor.clear() }
	}

	test("Skip controls reflect the active mode and only change the chosen segment type") {
		val repository = mockk<MediaSegmentRepository>(relaxed = true)
		every { repository.getDefaultSegmentTypeAction(MediaSegmentType.OUTRO) } returns MediaSegmentAction.ASK_TO_SKIP
		val menu = skipMenu(repository, MediaSegmentType.OUTRO)
		menu.initialFocus shouldBe 1
		menu.choices.last().select()
		verify(exactly = 1) { repository.setDefaultSegmentTypeAction(MediaSegmentType.OUTRO, MediaSegmentAction.SKIP) }
		verify(exactly = 0) { repository.setDefaultSegmentTypeAction(MediaSegmentType.INTRO, any()) }
	}

	test("Speed menu opens at normal playback without changing the speed") {
		var choice: Float? = null
		val menu = speedMenu(1f) { choice = it.speed }
		menu.initialFocus shouldBe 3
		menu.choices[menu.initialFocus].title shouldBe "Normal  ·  1×"
		choice shouldBe null
		menu.choices.last().select()
		choice shouldBe 2f
	}

	test("The current uncommon limit stays in the short menu and all limits are accessible") {
		val profiles = listOf("200", "100", "80", "20", "15", "5", "0.42").associateWith { it }
		var choice: String? = null
		val menu = qualityMenu(profiles, "15", "Direct play") { choice = it }
		menu.choices[menu.initialFocus].title shouldBe "15"
		val all = requireNotNull(menu.choices.last().page)
		all.choices.map { it.title } shouldBe profiles.keys.toList()
		all.choices[all.initialFocus].title shouldBe "15"
		choice shouldBe null
		all.choices.last().select()
		choice shouldBe "0.42"
	}

	test("Text clears controls and chapters, honors a higher offset and restores the original position") {
		subtitleOffset(.08f, CONTROLS_INSET_DP, 540) shouldBe (172f / 540f)
		subtitleOffset(.08f, CHAPTER_INSET_DP, 540) shouldBe (237f / 540f)
		subtitleOffset(.50f, CHAPTER_INSET_DP, 540) shouldBe .50f
		subtitleOffset(.08f, 0, 540) shouldBe .08f
	}
})
