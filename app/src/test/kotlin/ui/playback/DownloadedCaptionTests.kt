package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.data.compat.StreamInfo
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import java.util.UUID

class DownloadedCaptionTests : FunSpec({
	val movie = UUID.randomUUID()
	val sound = mockk<MediaStream> {
		every { type } returns MediaStreamType.AUDIO
		every { index } returns 1
	}
	fun stream(
		file: String = "edition-a", delivery: SubtitleDeliveryMethod = SubtitleDeliveryMethod.EXTERNAL,
		url: String? = "/subtitle.srt", external: Boolean = true, audio: Int = 1, caption: Int = 5,
	): StreamInfo {
		val sub = mockk<MediaStream> {
			every { type } returns MediaStreamType.SUBTITLE
			every { index } returns 5
			every { isExternal } returns external
			every { deliveryMethod } returns delivery
			every { deliveryUrl } returns url
			every { codec } returns "srt"
		}
		return StreamInfo().apply {
			itemId = movie
			mediaUrl = "/video"
			mediaSource = mockk<MediaSourceInfo> {
				every { id } returns file
				every { mediaStreams } returns listOf(sound, sub)
				every { defaultAudioStreamIndex } returns audio
				every { defaultSubtitleStreamIndex } returns caption
			}
		}
	}

	test("Only the selected edition and refreshed external index can replace playback") {
		val previous = stream()
		stream().canDeliverCaption(previous, 5, 1) shouldBe true
		stream("edition-b").canDeliverCaption(previous, 5, 1) shouldBe false
		stream().apply { itemId = UUID.randomUUID() }.canDeliverCaption(previous, 5, 1) shouldBe false
		stream().canDeliverCaption(previous, 6, 1) shouldBe false
		stream().canDeliverCaption(previous, 5, 2) shouldBe false
		stream(external = false).canDeliverCaption(previous, 5, 1) shouldBe false
	}

	test("Missing delivery instructions leave the running video alone") {
		stream(url = null).canDeliverCaption(stream(), 5, 1) shouldBe false
		stream(delivery = SubtitleDeliveryMethod.DROP).canDeliverCaption(stream(), 5, 1) shouldBe false
	}

	test("A transcode must confirm both the requested mix and the subtitle to burn") {
		fun burned(audio: Int, caption: Int) = stream(delivery = SubtitleDeliveryMethod.ENCODE, audio = audio, caption = caption)
			.apply { playMethod = PlayMethod.TRANSCODE }
		burned(1, 5).canDeliverCaption(stream(), 5, 1) shouldBe true
		burned(2, 5).canDeliverCaption(stream(), 5, 1) shouldBe false
		burned(1, 3).canDeliverCaption(stream(), 5, 1) shouldBe false
	}

	test("A cancelled burned stream can restore Off only from a matching playback response") {
		val previous = stream(caption = -1)
		fun fallback(file: String = "edition-a", audio: Int = 1, caption: Int = -1) =
			stream(file, SubtitleDeliveryMethod.ENCODE, audio = audio, caption = caption)
				.apply { playMethod = PlayMethod.TRANSCODE }
		fallback().canRestoreCaption(previous, -1, 1) shouldBe true
		fallback("edition-b").canRestoreCaption(previous, -1, 1) shouldBe false
		fallback(audio = 2).canRestoreCaption(previous, -1, 1) shouldBe false
		fallback(caption = 5).canRestoreCaption(previous, -1, 1) shouldBe false
		fallback(caption = 5).canRestoreCaption(previous, 5, 1) shouldBe true
	}

	test("Back or timeout rolls back a pending burned video once, even before ready") {
		for (ready in listOf(false, true)) {
			var restored = 0
			val pending = CaptionActivation(stream(), { true }, { true }) { it shouldBe false }
			pending.replacement = stream()
			pending.ready = ready
			pending.restore = { restored++ }
			pending.selection.finish(false)
			pending.selection.finish(true)
			restored shouldBe 1
		}
	}

	test("A completed burn-in or detached player never reloads the old video") {
		for (attached in listOf(true, false)) {
			val pending = CaptionActivation(stream(), { attached }, { attached }) { it shouldBe attached }
			pending.replacement = stream()
			pending.restore = { error("must not reload") }
			pending.selection.finish(true)
			pending.selection.finish(false)
		}
	}

	test("An HLS caption must match the source and exact rendition, never the first group") {
		val path = "/Videos/movie/edition-a/Subtitles/5/subtitles.m3u8"
		matchesHlsCaption(path, "edition-a", 5) shouldBe true
		matchesHlsCaption(path, "edition-a", 15) shouldBe false
		matchesHlsCaption(path, "edition-b", 5) shouldBe false
		matchesHlsCaption(null, "edition-a", 5) shouldBe false
	}

	test("A sidecar must match the complete format id with or without a Media3 prefix") {
		externalCaptionIndex("JF_EXTERNAL:5") shouldBe 5
		externalCaptionIndex("2:JF_EXTERNAL:5") shouldBe 5
		externalCaptionIndex("2:JF_EXTERNAL:15") shouldBe 15
		externalCaptionIndex("2:JF_EXTERNAL:5extra") shouldBe null
		externalCaptionIndex("2:0") shouldBe null
		externalCaptionIndex(null) shouldBe null
	}

	test("A new index occupied by a different same-language sidecar never inherits the prior checkmark") {
		fun withSidecars(vararg files: Pair<Int, String>): StreamInfo {
			val subs = files.map { (id, file) ->
				mockk<MediaStream> {
					every { type } returns MediaStreamType.SUBTITLE
					every { index } returns id
					every { path } returns file
					every { isExternal } returns true
					every { language } returns "eng"
				}
			}
			return StreamInfo().apply { mediaSource = mockk<MediaSourceInfo> { every { mediaStreams } returns subs } }
		}
		val before = withSidecars(5 to "original.srt")
		val after = withSidecars(5 to "other.srt", 6 to "original.srt")
		after.previousCaptionIndex(before, 5) shouldBe 6
		after.previousCaptionIndex(before, -1) shouldBe -1
		withSidecars(5 to "replacement.srt").previousCaptionIndex(before, 5) shouldBe -1
	}

	fun part(number: Int, kind: MediaStreamType, encoding: String, external: Boolean = false, file: String? = null) =
		mockk<MediaStream>(relaxed = true) {
			every { index } returns number
			every { type } returns kind
			every { codec } returns encoding
			every { language } returns "pol"
			every { isExternal } returns external
			every { path } returns file
		}

	test("Prepending a Polish SRT shifts DTS audio to index two while the downloaded caption is zero") {
		val before = listOf(part(0, MediaStreamType.VIDEO, "h264"), part(1, MediaStreamType.AUDIO, "dts"))
		val target = part(0, MediaStreamType.SUBTITLE, "srt", true, "movie.pol.srt")
		val after = listOf(target, part(1, MediaStreamType.VIDEO, "h264"), part(2, MediaStreamType.AUDIO, "dts"))
		resolveCaptionIndices(before, after, 1, target) shouldBe CaptionIndices(2, 0)
		externalCaptionIndex("1:JF_EXTERNAL:0") shouldBe 0
	}

	test("Reindexing keeps the second audio mix and the original embedded subtitle") {
		val audio = MediaStreamType.AUDIO
		val sub = MediaStreamType.SUBTITLE
		val before = listOf(part(1, audio, "aac"), part(2, audio, "dts"), part(3, sub, "subrip"))
		val wanted = part(7, sub, "srt", true, "download.srt")
		val after = listOf(part(0, sub, "srt", true, "old.srt"), part(1, sub, "srt", true, "download.srt"),
			part(3, audio, "aac"), part(4, audio, "dts"), part(5, sub, "subrip"))
		resolveCaptionIndices(before, after, 2, wanted) shouldBe CaptionIndices(4, 1)
		resolveCaptionIndices(before, after.filter { it.index != 4 }, 2, wanted) shouldBe null
		fun source(streams: List<MediaStream>) = StreamInfo().apply {
			mediaSource = mockk<MediaSourceInfo> { every { mediaStreams } returns streams }
		}
		source(after).previousCaptionIndex(source(before), 3) shouldBe 5
	}

	test("Retry without a path requires exactly one external stream in the requested language") {
		val wanted = part(2, MediaStreamType.SUBTITLE, "srt", true)
		val old = part(0, MediaStreamType.SUBTITLE, "srt", true, "existing.srt")
		val other = part(1, MediaStreamType.SUBTITLE, "srt", true, "other.srt")
		resolveCaptionIndices(emptyList(), listOf(old), -1, wanted) shouldBe CaptionIndices(-1, 0)
		resolveCaptionIndices(emptyList(), listOf(old, other), -1, wanted) shouldBe null
		resolveCaptionIndices(emptyList(), listOf(other), -1, old) shouldBe null
	}

	test("A late group must be selected and confirmed, even when the previous group is in the same language") {
		val completions = mutableListOf<Boolean>()
		val selection = CaptionSelection { completions.add(it) }
		var requests = 0
		fun changed(found: Boolean, selected: Boolean) = selection.update(true, found, selected) { requests++ }
		changed(false, false)
		requests shouldBe 0
		changed(true, false)
		changed(true, false)
		requests shouldBe 1
		completions shouldBe emptyList()
		changed(true, true)
		changed(true, true)
		selection.finish(false)
		completions shouldBe listOf(true)
	}

	test("A stale track event, manual override or timeout cannot select a delayed track") {
		for (stale in listOf(true, false)) {
			val completions = mutableListOf<Boolean>()
			val selection = CaptionSelection { completions.add(it) }
			if (stale) selection.update(false, true, true) { error("stale") }
			else selection.finish(false)
			selection.update(true, true, false) { error("cancelled") }
			selection.update(true, true, true) { error("cancelled") }
			completions shouldBe listOf(false)
		}
	}
})
