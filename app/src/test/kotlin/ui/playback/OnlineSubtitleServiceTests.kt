package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.RemoteSubtitleInfo
import java.util.UUID

class OnlineSubtitleServiceTests : FunSpec({
	val release = RemoteSubtitleInfo(
		id = "provider_srt-pol-802", name = "Release 2026", providerName = "Provider",
		threeLetterIsoLanguageName = "pol", format = "srt", downloadCount = 8, frameRate = 23.976f,
	)

	test("A file match ranks first, with one entry per provider ID and full tracks before forced ones") {
		val exact = release.copy(isHashMatch = true, hearingImpaired = true)
		val downloaded = release.copy(id = "popular", downloadCount = 2000)
		val forced = release.copy(id = "partial", forced = true, communityRating = 10f)
		val automatic = release.copy(id = "translated", machineTranslated = true)
		val rows = rankOnlineSubtitles(listOf(forced, automatic, release, downloaded, exact), "pol")
		rows.map { it.id } shouldBe listOf(exact.id, downloaded.id, automatic.id, forced.id)
		rows.first().perfect shouldBe true
		rows.first().hearingImpaired shouldBe true
		rows.first().format shouldBe "SRT"
		rows.first().frameRate shouldBe 23.976f
		rows.first().machineTranslated shouldBe false
	}

	test("Filter other languages, keep aliases and accept the provider's unspecified language") {
		val alias = release.copy(id = "short", threeLetterIsoLanguageName = "PL")
		val unknown = release.copy(id = "unknown", threeLetterIsoLanguageName = null)
		val wrong = release.copy(id = "wrong", threeLetterIsoLanguageName = "eng")
		val rows = rankOnlineSubtitles(listOf(alias, wrong, unknown), "pol", setOf("pl"))
		rows.map { it.id } shouldBe listOf("short", "unknown")
		rows.all { it.language == "pol" } shouldBe true
	}

	test("Ambiguous path segments and URL-shaped IDs are discarded before any download") {
		val invalid = listOf(null, "", " ", ".", "..", "%2e%2e", "../file", "a?b", "a#b", "a\\b", "https://example.org")
		rankOnlineSubtitles(invalid.map { release.copy(id = it) }, "pol") shouldBe emptyList()
	}

	test("Do not display paths, provider IDs or control characters in result labels") {
		val untrusted = release.copy(name = "https://example.org/file", providerName = release.id,
			format = "SRT\nOTHER", frameRate = Float.NaN, downloadCount = -1)
		val row = rankOnlineSubtitles(listOf(untrusted), "pol").single()
		row.name shouldBe "Subtitle track"
		row.provider shouldBe "Subtitle provider"
		row.format shouldBe ""
		row.frameRate shouldBe null
		row.downloadCount shouldBe null
		row.toString().contains(row.id) shouldBe false
	}

	test("Refreshed tracks require an exact unique source on the same item") {
		val id = UUID.randomUUID()
		val compact = id.toString().replace("-", "")
		val other = UUID.randomUUID()
		fun track(n: Int, external: Boolean, kind: MediaStreamType = MediaStreamType.SUBTITLE) = mockk<MediaStream> {
			every { index } returns n
			every { type } returns kind
			every { isExternal } returns external
		}
		val external = track(4, true)
		val streams = listOf(track(0, true, MediaStreamType.AUDIO), track(1, false), external)
		val source = mockk<MediaSourceInfo> {
			every { this@mockk.id } returns compact
			every { mediaStreams } returns streams
		}
		val movie = BaseItemDto(id = id, type = BaseItemKind.MOVIE, mediaSources = listOf(source))
		verifiedStreams(movie, id, id.toString()).externalSubtitles() shouldBe listOf(external)
		verifiedStreams(movie, id, compact).externalSubtitles() shouldBe listOf(external)
		verifiedStreams(movie, other, compact).externalSubtitles() shouldBe emptyList()
		verifiedStreams(movie, id, other.toString()).externalSubtitles() shouldBe emptyList()
		verifiedStreams(movie, id, null).externalSubtitles() shouldBe emptyList()
		verifiedStreams(movie.copy(mediaSources = listOf(source, source)), id, compact).externalSubtitles() shouldBe emptyList()
	}
})
