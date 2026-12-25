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
	test("Only a file match with no saved track can take focus for a download") {
		track.canFocusDownload(false) shouldBe true
		track.canFocusDownload(true) shouldBe false
		track.copy(perfect = false).canFocusDownload(false) shouldBe false
	}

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

	test("A file indexed after closing the picker prevents a second POST") {
		val client = mockk<OnlineSubtitleService>()
		val late = sidecar(3, "new.pl.srt")
		coEvery { client.tracks(movie, source) } returns listOf(late)
		val result = client.saveSubtitle(movie, source, track, choice, displayed = emptyList()) { true }
		(result as SubtitleSave.Unconfirmed).matches shouldBe listOf(late)
		coVerify(exactly = 0) { client.download(any(), any()) }
	}

	test("Reopening a pending download only checks the item until a new playback session") {
		val client = mockk<OnlineSubtitleService>()
		val pending = SubtitleReceipts()
		coEvery { client.tracks(movie, source) } returns emptyList()
		coEvery { client.download(movie, track) } throws java.io.IOException()
		(client.saveSubtitle(movie, source, track, choice, receipts = pending) { true } is SubtitleSave.Unconfirmed) shouldBe true
		coEvery { client.tracks(movie, source) } returns listOf(sidecar(0, "late.pl.srt"))
		(client.saveSubtitle(movie, source, track, choice, receipts = pending) { true } as SubtitleSave.Saved).track.index shouldBe 0
		coVerify(exactly = 1) { client.download(movie, track) }
	}

	test("A slow library refresh triggers reads but only one save") {
		val client = mockk<OnlineSubtitleService>()
		coEvery { client.tracks(movie, source) } returnsMany listOf(emptyList(), emptyList(), listOf(sidecar(5, "new.pl.srt")))
		coEvery { client.download(movie, track) } just Runs
		(client.saveSubtitle(movie, source, track, choice) { true } as SubtitleSave.Saved).track.index shouldBe 5
		coVerify(exactly = 1) { client.download(movie, track) }
	}

	test("A completed request with unchanged streams never claims a save") {
		val client = mockk<OnlineSubtitleService>()
		coEvery { client.tracks(movie, source) } returns emptyList()
		coEvery { client.download(movie, track) } just Runs
		val result = client.saveSubtitle(movie, source, track, choice) { true }
		(result is SubtitleSave.Unconfirmed) shouldBe true
		coEvery { client.tracks(movie, source) } returns listOf(sidecar(6, "late.pl.srt"))
		(client.checkSubtitle(movie, source, (result as SubtitleSave.Unconfirmed).before, choice) { true } as SubtitleSave.Saved).track.index shouldBe 6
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
