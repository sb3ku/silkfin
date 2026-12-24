package org.jellyfin.androidtv.ui.playback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.RemoteSubtitleInfo
import java.util.UUID

internal data class OnlineSubtitle(
	val id: String,
	val name: String,
	val language: String,
	val provider: String,
	val format: String,
	val perfect: Boolean,
	val hearingImpaired: Boolean,
	val forced: Boolean = false,
	val aiTranslated: Boolean = false,
	val machineTranslated: Boolean = false,
	val frameRate: Float? = null,
	val downloadCount: Int? = null,
) {
	// Provider IDs are opaque and can contain release information.
	override fun toString() = "OnlineSubtitle(language=$language, format=$format)"
}

private val languageTag = Regex("[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,2}")
private val subtitleFormat = Regex("[a-zA-Z0-9]{1,12}")
private val unsafeLabel = Regex("""(?i)(?:https?:|www\.|[/\\]|\p{Cc}|\p{Cf}|api[_-]?key=|token=)""")

// The SDK encodes path parameters. Reject ambiguous path segments before they reach a proxy.
private fun validSubtitleId(id: String) = id.length in 1..2048 && id != "." && id != ".." &&
	id.none { it.isISOControl() || it.isWhitespace() || it in "/\\%?#" }

private fun String?.displayLabel(id: String, fallback: String): String {
	val text = this?.trim().orEmpty()
	return if (text.isEmpty() || (id.length >= 8 && id in text) || id == text || unsafeLabel.containsMatchIn(text)) fallback
	else text.take(140)
}

internal fun rankOnlineSubtitles(
	results: List<RemoteSubtitleInfo>, language: String, aliases: Set<String> = emptySet(),
): List<OnlineSubtitle> {
	val allowed = (aliases + language).mapTo(mutableSetOf()) { it.lowercase() }
	return results.asSequence()
		.filter { entry ->
			val code = entry.threeLetterIsoLanguageName?.trim()
			(code.isNullOrEmpty() || code.lowercase() in allowed) && entry.id?.let(::validSubtitleId) == true
		}
		.sortedWith(compareByDescending<RemoteSubtitleInfo> { it.isHashMatch == true }
			.thenBy { it.forced == true }
			.thenBy { it.aiTranslated == true || it.machineTranslated == true }
			.thenByDescending { it.communityRating?.takeIf(Float::isFinite) ?: 0f }
			.thenByDescending { it.downloadCount ?: 0 })
		.distinctBy { it.id }
		.map { entry ->
			val id = requireNotNull(entry.id)
			OnlineSubtitle(
				id = id,
				name = entry.name.displayLabel(id, "Subtitle track"),
				language = language,
				provider = entry.providerName.displayLabel(id, "Subtitle provider"),
				format = entry.format?.takeIf(subtitleFormat::matches)?.uppercase().orEmpty(),
				perfect = entry.isHashMatch == true,
				hearingImpaired = entry.hearingImpaired == true,
				forced = entry.forced == true,
				aiTranslated = entry.aiTranslated == true,
				machineTranslated = entry.machineTranslated == true,
				frameRate = entry.frameRate?.takeIf { it.isFinite() && it > 0 },
				downloadCount = entry.downloadCount?.takeIf { it >= 0 },
			)
		}.toList()
}

internal fun externalSubtitleTracks(item: BaseItemDto, itemId: UUID, sourceId: String?): List<MediaStream> {
	if (item.id != itemId || sourceId.isNullOrBlank()) return emptyList()
	if (!sameSubtitleSource(itemId, sourceId)) return emptyList()
	val source = item.mediaSources?.singleOrNull { sameSubtitleSource(itemId, it.id) } ?: return emptyList()
	return source.mediaStreams.orEmpty().filter {
		it.type == MediaStreamType.SUBTITLE && it.isExternal && it.index >= 0
	}
}

internal class OnlineSubtitleService(private val api: ApiClient) {
	suspend fun search(itemId: UUID, language: String, aliases: Set<String> = emptySet()): List<OnlineSubtitle> =
		withContext(Dispatchers.IO) {
			require(languageTag.matches(language))
			val results = api.subtitleApi.searchRemoteSubtitles(itemId, language, isPerfectMatch = false).content
			rankOnlineSubtitles(results, language, aliases)
		}

	// Submit once. Poll the item separately while Jellyfin refreshes its media streams.
	suspend fun download(itemId: UUID, result: OnlineSubtitle): Unit = withContext(Dispatchers.IO) {
		require(validSubtitleId(result.id))
		api.subtitleApi.downloadRemoteSubtitles(itemId, result.id)
	}

	suspend fun tracks(itemId: UUID, sourceId: String?): List<MediaStream> = withContext(Dispatchers.IO) {
		val item = api.userLibraryApi.getItem(itemId).content
		// An unavailable file isn't a verified empty track list. Never save against an unknown edition.
		require(item.id == itemId && sameSubtitleSource(itemId, sourceId) &&
			item.mediaSources?.singleOrNull { sameSubtitleSource(itemId, it.id) }?.mediaStreams?.isNotEmpty() == true)
		externalSubtitleTracks(item, itemId, sourceId)
	}
}
