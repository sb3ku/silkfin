package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.*
import org.jellyfin.sdk.model.api.MediaStream
import java.util.UUID

class SubtitleSearchTests : FunSpec({
	val movie = UUID.randomUUID()
	val source = movie.toString().replace("-", "")
	val choice = SubtitleLanguage("pol", "Polish", setOf("pl", "pol"))
	val track = OnlineSubtitle("test", "Example", "pol", "Provider", "SRT", true, false)
	fun sidecar(n: Int, file: String?, lang: String = "pl") = mockk<MediaStream> {
		every { isExternal } returns true
		every { index } returns n
		every { language } returns lang
		every { path } returns file
	}

	test("The new subtitle can take the previous index while another track moves") {
		val old = listOf(sidecar(2, "movie.pl.srt"))
		val added = listOf(sidecar(2, "movie.pol.srt", "pol"), sidecar(3, "movie.pl.srt"))
		downloadedIndex(old, added, choice) shouldBe 2
		downloadedIndex(old, added + sidecar(4, "extra.pl.srt"), choice) shouldBe null
		downloadedIndex(old, old + sidecar(3, null), choice) shouldBe null
		downloadedIndex(old, old + sidecar(3, "movie.en.srt", "eng"), choice) shouldBe null
	}

	test("A slow library refresh triggers reads but only one save") {
		val client = mockk<OnlineSubtitleService>()
		coEvery { client.tracks(movie, source) } returnsMany listOf(emptyList(), emptyList(), listOf(sidecar(5, "new.pl.srt")))
		coEvery { client.download(movie, track) } just Runs
		client.saveSubtitle(movie, source, track, choice) { true } shouldBe SubtitleSave.Saved(5)
		coVerify(exactly = 1) { client.download(movie, track) }
	}

	test("A changed profile, source or language blocks the save") {
		val client = mockk<OnlineSubtitleService>()
		coEvery { client.tracks(any(), any()) } returns emptyList()
		var reads = 0
		(client.saveSubtitle(movie, source, track, choice) { ++reads == 1 } is SubtitleSave.Failed) shouldBe true
		(client.saveSubtitle(movie, UUID.randomUUID().toString(), track, choice) { true } is SubtitleSave.Failed) shouldBe true
		(client.saveSubtitle(movie, source, track.copy(language = "eng"), choice) { true } is SubtitleSave.Failed) shouldBe true
		coVerify(exactly = 0) { client.download(any(), any()) }
	}

	test("Permission and provider errors never expose raw HTTP messages or provider IDs") {
		subtitleError(403, true).contains("permissions") shouldBe true
		subtitleError(503, false).contains("provider") shouldBe true
		subtitleError(429, true).contains("limit") shouldBe true
		subtitleDetails(track.copy(forced = true, hearingImpaired = true, aiTranslated = true)) shouldBe
			"Provider   ·   SRT   ·   SDH   ·   Forced   ·   AI translated"
	}
})
