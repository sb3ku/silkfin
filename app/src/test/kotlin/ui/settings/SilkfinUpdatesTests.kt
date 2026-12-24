package org.jellyfin.androidtv.ui.settings

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.net.URI

class SilkfinUpdatesTests : FunSpec({
	val digest = "a".repeat(64)
	val base = "https://github.com/sb3ku/silkfin/releases/download/v1.1.0"
	val asset = """{"name":"silkfin.apk","size":42000,"digest":"sha256:$digest","browser_download_url":"$base/silkfin.apk"}"""
	fun response(assets: String = asset) =
		"""{"tag_name":"v1.1.0","draft":false,"prerelease":false,"ignored":"ok","assets":[$assets]}"""

	test("Only newer stable releases with the exact APK qualify") {
		parseSilkfinRelease(response(), 1_000_099) shouldBe SilkfinRelease("v1.1.0", 1_010_099, 42000L, digest)
		parseSilkfinRelease(response(), 1_010_099) shouldBe null
		parseSilkfinRelease(response(), 2_000_099) shouldBe null
		silkfinReleaseCode("v1.10.0") shouldBe 1_100_099
		silkfinReleaseCode("v1.1.0-rc.2") shouldBe null
		silkfinReleaseCode("v1.1.0/../") shouldBe null
		silkfinReleaseCode("v1.100.0") shouldBe null
	}

	test("Reject drafts, ambiguous assets, unexpected paths, missing digests and excessive sizes") {
		for (json in listOf(
			response().replace("false", "true"),
			response(""),
			response("$asset,$asset"),
			response().replace("silkfin.apk", "other.apk"),
			response().replace("github.com", "elsewhere.example"),
			response().replace("$base/", "$base/../"),
			response().replace("sha256:$digest", "sha256:abcd"),
			response().replace("\"sha256:$digest\"", "null"),
			response().replace("42000", "0"),
			response().replace("42000", "300000000"),
		)) shouldThrow<IllegalArgumentException> { parseSilkfinRelease(json, 1) }
	}

	test("Allow only HTTPS GitHub asset hosts without credentials, fragments or custom ports") {
		val host = "release-assets.githubusercontent.com"
		isSilkfinAssetRedirect(URI("https://$host/path?sig=value")) shouldBe true
		isSilkfinAssetRedirect(URI("https://objects.githubusercontent.com/path")) shouldBe true
		for (redirect in listOf(
			"http://$host/file", "https://$host.example.org/file", "https://$host@elsewhere.example/",
			"https://unexpected@$host/", "https://$host:8443/", "https://$host/file#part",
			"file:///tmp/test", "/untrusted", "https://github.com/file",
		)) isSilkfinAssetRedirect(URI(redirect)) shouldBe false
	}

	test("Daily checks wait a full day, recover after clock rollback and run on first launch") {
		updateCheckDue(0, 100L) shouldBe true
		updateCheckDue(100L, 100L) shouldBe false
		updateCheckDue(100L, 86_400_099L) shouldBe false
		updateCheckDue(100L, 86_400_100L) shouldBe true
		updateCheckDue(100L, 50L) shouldBe true
	}
})
