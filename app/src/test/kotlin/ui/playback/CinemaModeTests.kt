package org.jellyfin.androidtv.ui.playback

import android.media.session.PlaybackState
import androidx.media3.common.Player
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.ui.playback.overlay.creditsEpisode
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import java.util.UUID

class CinemaModeTests : FunSpec({
	fun audio(id: Int, label: String, count: Int) = mockk<MediaStream>(relaxed = true) {
		every { type } returns MediaStreamType.AUDIO
		every { index } returns id
		every { title } returns label
		every { channels } returns count
		every { language } returns "eng"
		every { codec } returns "eac3"
	}

	test("An explicit mix survives reordered streams and episodes missing that mix") {
		val stereo = audio(3, "Stereo", 2)
		val surround = audio(6, "5.1", 6)
		val atmos = audio(9, "5.1 Dolby Atmos", 6)
		val tracks = listOf(stereo, surround, atmos)
		val queue = VideoQueueManager()
		queue.rememberAudioTrack(audio(1, "Dolby Atmos", 6))
		queue.matchingAudioIndex(tracks, 3) shouldBe 9
		queue.matchingAudioIndex(tracks.take(2), 3) shouldBe 6
		queue.matchingAudioIndex(tracks.reversed(), 6) shouldBe 9
		queue.rememberAudioTrack(surround)
		queue.matchingAudioIndex(tracks, 9) shouldBe 6
		queue.rememberAudioTrack(stereo)
		queue.matchingAudioIndex(tracks.reversed(), 6) shouldBe 3
		preferredAudioIndex(tracks, 6, "eng/main") shouldBe 6
	}

	test("Cinema introductions never interrupt an episode, a seek or a resume rounded down to zero") {
		val movie = mockk<BaseItemDto> {
			every { type } returns BaseItemKind.MOVIE
			every { userData } returns null
		}
		isCinemaStart(movie, null) shouldBe true
		isCinemaStart(movie, 0) shouldBe true
		isCinemaStart(movie, 1000) shouldBe false
		every { movie.userData } returns mockk { every { playbackPositionTicks } returns 1L }
		isCinemaStart(movie, 0) shouldBe false
		every { movie.type } returns BaseItemKind.EPISODE
		every { movie.userData } returns null
		isCinemaStart(movie, 0) shouldBe false
	}

	test("The night window crosses midnight and leaves the global audio output alone") {
		listOf(21, 22, 23, 0, 6, 7, 12).map(::nightHour) shouldBe listOf(false, true, true, true, true, false, false)
		createNightEffect(0) shouldBe null
		createNightEffect(-1) shouldBe null
	}

	test("Android reports actual video playback, buffering, pause and completion") {
		videoSessionState(Player.STATE_READY, true, true) shouldBe PlaybackState.STATE_PLAYING
		videoSessionState(Player.STATE_BUFFERING, false, true) shouldBe PlaybackState.STATE_BUFFERING
		videoSessionState(Player.STATE_BUFFERING, false, false) shouldBe PlaybackState.STATE_PAUSED
		videoSessionState(Player.STATE_READY, false, false) shouldBe PlaybackState.STATE_PAUSED
		videoSessionState(Player.STATE_READY, false, true) shouldBe PlaybackState.STATE_PAUSED
		videoSessionState(Player.STATE_ENDED, false, true) shouldBe PlaybackState.STATE_STOPPED
	}

	test("The end credits preview only advertises a contiguous episode") {
		val series = UUID.randomUUID()
		fun episode(season: Int, number: Int, show: UUID = series) = mockk<BaseItemDto> {
			every { type } returns BaseItemKind.EPISODE
			every { seriesId } returns show
			every { parentIndexNumber } returns season
			every { indexNumber } returns number
			every { indexNumberEnd } returns null
		}
		val current = episode(3, 5)
		val next = episode(3, 6)
		val premiere = episode(4, 1)
		creditsEpisode(current, next) shouldBe next
		creditsEpisode(current, premiere) shouldBe premiere
		creditsEpisode(current, episode(3, 7)) shouldBe null
		creditsEpisode(current, episode(3, 4)) shouldBe null
		creditsEpisode(current, episode(3, 6, UUID.randomUUID())) shouldBe null
		creditsEpisode(current, null) shouldBe null
	}
})
