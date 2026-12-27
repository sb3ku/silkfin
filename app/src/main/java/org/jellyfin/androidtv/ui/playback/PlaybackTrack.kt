package org.jellyfin.androidtv.ui.playback

import org.jellyfin.androidtv.ui.playback.overlay.action.PlaybackChoice
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import java.util.Locale

internal const val CONTROLS_INSET_DP = 172
internal const val CHAPTER_INSET_DP = 237

internal fun subtitleOffset(preference: Float, covered: Int, height: Int): Float =
	if (height <= 0 || covered <= 0) preference else maxOf(preference, minOf(0.7f, covered.toFloat() / height))

// DVD/PGS cues use a fixed position, so Media3 ignores text padding. Move
// only the overlap with controls, leaving top captions and the video untouched.
internal fun bitmapCaptionLift(covered: Int, height: Int, bottom: Float): Int {
	if (covered <= 0 || height <= 0 || bottom !in 0f..1f) return 0
	val edge = (bottom * height).toInt()
	return (edge - (height - covered)).coerceIn(0, (height * .7f).toInt())
}

private val commentary = Regex("""\b(commentar(?:y|ies)|komentarz|commentaire)\b""", RegexOption.IGNORE_CASE)

internal fun MediaStream.isCommentary() =
	listOfNotNull(title, displayTitle, comment).any { commentary.containsMatchIn(it) }

private val description = Regex(
	"""\b(?:audio[ -]?descrip(?:tion|tive)|descriptive audio|described video|visually impaired|audiodeskrypcja|hörfilm|audiodescripción)\b""",
	RegexOption.IGNORE_CASE,
)

internal fun MediaStream.isDescribedAudio() = type == MediaStreamType.AUDIO &&
	listOfNotNull(title, displayTitle, comment).any { description.containsMatchIn(it) }

private fun MediaStream.languageName(): String {
	val code = language?.trim()?.takeUnless { it.isBlank() || it.equals("und", true) }
		?: return "Track $index"
	val locale = Locale.forLanguageTag(code.replace('_', '-'))
	return locale.getDisplayName(Locale.ENGLISH).ifBlank { code.uppercase(Locale.ROOT) }
}

internal fun MediaStream.playbackChoice(active: Int, select: () -> Unit): PlaybackChoice {
	val isAudio = type == MediaStreamType.AUDIO
	val name = languageName()
	val role = when {
		isCommentary() -> "Commentary"
		isHearingImpaired -> if (isAudio) "Hearing impaired" else "SDH"
		isForced -> "Forced"
		isDescribedAudio() -> "Audio description"
		else -> null
	}
	val layout = if (isAudio) {
		when (val value = channelLayout?.takeIf { it.isNotBlank() }) {
			"mono" -> "Mono"
			"stereo" -> "Stereo"
			"5.1(side)" -> "5.1"
			null -> when (val count = channels) {
				null, 0 -> null
				1 -> "Mono"
				2 -> "Stereo"
				else -> "$count channels"
			}
			else -> value
		}
	} else null
	val format = when (val type = codec?.uppercase(Locale.ROOT)) {
		"SUBRIP" -> "SRT"
		"HDMV_PGS_SUBTITLE", "PGSSUB" -> "PGS"
		"TRUEHD" -> "Dolby TrueHD"
		"AC3" -> "Dolby Digital"
		"EAC3" -> "Dolby Digital Plus"
		"DTS" -> profile?.takeIf { it.startsWith("DTS", ignoreCase = true) } ?: type
		else -> type
	}
	// Keep descriptive titles for similarly encoded tracks, omitting file metadata already shown.
	val localName = language?.let { Locale.forLanguageTag(it).run { getDisplayName(this) } }
	val redundant = listOfNotNull(name, localName, format, codec, layout, role, "default", "SRT", "SUBRIP", "DTS-HD MA")
		.filter { it.isNotBlank() }.sortedByDescending { it.length }
	val description = title?.trim()?.takeUnless { original ->
		redundant.fold(original.lowercase(Locale.ROOT)) { s, token ->
			s.replace(token.lowercase(Locale.ROOT), "")
		}.none { it.isLetterOrDigit() }
	}
	val atmos = "Atmos".takeIf {
		isAudio && listOfNotNull(displayTitle, profile).any { value -> value.contains("Atmos", ignoreCase = true) } &&
			description?.contains("Atmos", ignoreCase = true) != true
	}
	val detail = listOfNotNull(format, atmos, description).joinToString("  ·  ").ifBlank { null }
	return PlaybackChoice(listOfNotNull(name, role, layout).joinToString("  ·  "), detail, index == active, select = select)
}

internal fun List<MediaStream>.trackChoices(active: Int, select: (Int) -> Unit): List<PlaybackChoice> {
	val options = map { stream -> stream.playbackChoice(active) { select(stream.index) } }
	val counts = options.groupingBy { it.title to it.detail }.eachCount()
	return options.mapIndexed { i, option ->
		if (counts[option.title to option.detail] == 1) option
		else option.copy(detail = listOfNotNull("Track ${this[i].index}", option.detail).joinToString("  ·  "))
	}
}
