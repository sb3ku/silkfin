package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.CultureDto

class SubtitleLanguagesTests : FunSpec({
	test("Quick search restores the profile language but never guesses when missing") {
		val languages = listOf(SubtitleLanguage("eng", "English"), SubtitleLanguage("pol", "Polish", setOf("pol", "pl")))
		languages.savedLanguage("pl")?.name shouldBe "Polish"
		languages.savedLanguage("pol")?.name shouldBe "Polish"
		languages.savedLanguage(null) shouldBe null
		languages.savedLanguage("zzz") shouldBe null
	}

	fun culture(name: String, tag: String, vararg codes: String) =
		CultureDto(name, name, tag, codes.firstOrNull(), codes.toList())

	test("Jellyfin primary codes are used for search and bibliographic codes still match") {
		val result = subtitleLanguages(listOf(
			culture("French", "fr", "fra", "fre"), culture("Chinese", "zh", "zho", "chi"),
			culture("French", "fr", "fra", "fre"),
		))
		result.map { it.code } shouldBe listOf("zho", "fra")
		result.first().aliases shouldBe setOf("zho", "chi", "zh")
		result.last().aliases shouldBe setOf("fra", "fre", "fr")
	}
	test("Regional options stay distinct when a server also sends the base language code") {
		val result = subtitleLanguages(listOf(
			culture("Portuguese", "pt", "por"), culture("Portuguese (Brazil)", "pt-BR", "por"),
			culture("Spanish (Latin America)", "es-419", "es-419", "spa"),
		))
		result.map { it.code } shouldBe listOf("por", "pt-br", "es-419")
		result[1].aliases shouldBe setOf("pt-br", "pob", "pb")
		result.last().aliases shouldBe setOf("es-419", "es-mx")
	}
	test("Chinese scripts and regions share one entry each without collapsing base Chinese") {
		val result = subtitleLanguages(listOf(
			culture("Chinese", "zh", "zho", "chi"),
			culture("Chinese (Simplified)", "zh-cn", "zh-cn", "zho"),
			culture("Chinese (Simplified)", "zh-hans", "zh-hans", "zho"),
			culture("Chinese (Traditional)", "zh-tw", "zh-tw", "zho"),
		))
		result.map { it.code } shouldBe listOf("zho", "zh-cn", "zh-tw")
		result[1].aliases shouldBe setOf("zh-cn", "zh-hans")
	}
	test("Ignore placeholder and malformed catalog entries") {
		val result = subtitleLanguages(listOf(
			culture("Undetermined", "", "und"), culture("Unknown", "", "../bad"),
			culture("", "xx", "xxx"), culture("Polish", "pl", "pol"),
		))
		result.single().code shouldBe "pol"
	}
	test("The offline list has English names and unique searchable language codes") {
		val result = subtitleLanguages()
		result.distinctBy { it.code }.size shouldBe result.size
		result.first { it.code == "eng" }.name shouldBe "English"
		result.first { it.code == "pol" }.name shouldBe "Polish"
	}
})
