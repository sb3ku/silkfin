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
})
