package org.jellyfin.androidtv.ui.playback

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.requests.RequestButton
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.localizationApi
import org.jellyfin.sdk.model.api.CultureDto
import java.util.Locale
import java.util.MissingResourceException

internal data class SubtitleLanguage(val code: String, val name: String, val aliases: Set<String> = setOf(code))

internal fun List<SubtitleLanguage>.savedLanguage(code: String?): SubtitleLanguage? =
	code?.lowercase()?.let { key -> find { it.code == key } ?: find { key in it.aliases } }

private val cultureCode = Regex("[a-z]{2,3}(-[a-z0-9]{2,4})?")

internal fun subtitleLanguages(cultures: List<CultureDto>): List<SubtitleLanguage> {
	val claimed = mutableSetOf<String>()
	return cultures.mapNotNull { culture ->
		val tag = culture.twoLetterIsoLanguageName.lowercase()
		val codes = (listOfNotNull(culture.threeLetterIsoLanguageName) + culture.threeLetterIsoLanguageNames + tag)
			.map { it.lowercase() }.filter { it.matches(cultureCode) }.distinct()
		// Older servers can repeat the base code for a regional variant.
		val code = codes.firstOrNull() ?: return@mapNotNull null
		val primary = if (code in claimed && '-' in tag && tag in codes) tag else code
		val name = culture.displayName.ifBlank { culture.name }.trim()
		if (name.isEmpty() || primary in setOf("und", "mul", "mis", "zxx") || !claimed.add(primary)) return@mapNotNull null
		// Treat equivalent subtitle tags as one choice without matching another region.
		val aliases = when (primary) {
			"pt-br" -> setOf("pt-br", "pob", "pb")
			"pt-pt" -> setOf("pt-pt", "pop")
			"es-419" -> setOf("es-419", "es-mx")
			"zh-cn", "zh-hans" -> setOf("zh-cn", "zh-hans")
			"zh-tw", "zh-hant" -> setOf("zh-tw", "zh-hant")
			else -> if ('-' in primary) setOf(primary) else codes.toSet()
		}
		SubtitleLanguage(primary, name, aliases)
	}.distinctBy { it.aliases }.sortedBy { it.name.lowercase() }
}

private val fallbackLanguages by lazy {
	Locale.getISOLanguages().mapNotNull { tag ->
		val locale = Locale.forLanguageTag(tag)
		val code = try { locale.getISO3Language() } catch (_: MissingResourceException) { return@mapNotNull null }
		if (code.length != 3) return@mapNotNull null
		SubtitleLanguage(code, locale.getDisplayLanguage(Locale.ENGLISH), setOf(code, tag, locale.language))
	}.distinctBy { it.code }.sortedBy { it.name.lowercase() }
}

internal fun subtitleLanguages(): List<SubtitleLanguage> = fallbackLanguages

internal suspend fun ApiClient.subtitleLanguages(): List<SubtitleLanguage> = withContext(Dispatchers.IO) {
	try {
		subtitleLanguages(localizationApi.getCultures().content).ifEmpty { fallbackLanguages }
	} catch (cancelled: CancellationException) {
		throw cancelled
	} catch (_: Exception) {
		fallbackLanguages
	}
}

@Composable
internal fun SubtitleLanguagePicker(
	languages: List<SubtitleLanguage>, current: String?, onSelect: (SubtitleLanguage) -> Unit,
) {
	if (languages.isEmpty()) {
		Text("No languages available", color = CinemaMuted)
		return
	}
	val selected = remember(languages, current) {
		languages.savedLanguage(current)
	}
	val shortcuts = remember(languages, selected) {
		listOfNotNull(selected, languages.find { it.code == "eng" }, languages.find { it.code == "pol" })
			.distinctBy { it.code }.ifEmpty { listOf(languages.first()) }
	}
	val groups = remember(languages) { languages.groupBy { it.name.first().uppercaseChar() } }
	var letter by remember(groups, selected) { mutableStateOf(selected?.name?.first()?.uppercaseChar() ?: groups.keys.first()) }
	val initial = remember { FocusRequester() }
	val activeLetter = remember { FocusRequester() }
	val first = remember { FocusRequester() }
	var enter by remember { mutableStateOf(false) }
	LaunchedEffect(Unit) { initial.requestFocus() }
	Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			shortcuts.forEachIndexed { index, language ->
				val shortcut = if (index == 0) Modifier.focusRequester(initial).focusProperties { down = activeLetter } else Modifier
				RequestButton(language.name, Modifier.weight(1f).then(shortcut), active = language == selected) { onSelect(language) }
			}
		}
		Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
			Column(Modifier.width(136.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
				for (row in groups.keys.chunked(4)) {
					Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
						for (key in row) {
							val active = letter == key
							ButtonBase(
								onClick = { letter = key; enter = true },
								modifier = Modifier.width(31.dp).fillMaxHeight()
									.then(if (active) Modifier.focusRequester(activeLetter) else Modifier)
									.onFocusChanged { if (it.isFocused) letter = key },
								shape = RoundedCornerShape(8.dp),
								colors = ButtonDefaults.colors(containerColor = if (active) Color(0x40FFFFFF) else Color(0x10FFFFFF)),
							) {
								Text(key.toString(), Modifier.align(Alignment.Center), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
							}
						}
					}
				}
			}
			key(letter) {
				val grid = rememberLazyGridState()
				LaunchedEffect(enter) { if (enter) grid.scrollToItem(0) }
				LazyVerticalGrid(GridCells.Fixed(2), state = grid, horizontalArrangement = Arrangement.spacedBy(7.dp),
					verticalArrangement = Arrangement.spacedBy(7.dp)) {
					itemsIndexed(groups.getValue(letter), key = { _, language -> language.code }) { i, language ->
						if (i == 0 && enter) LaunchedEffect(Unit) { first.requestFocus(); enter = false }
						ButtonBase(
							onClick = { onSelect(language) },
							modifier = Modifier.height(36.dp).then(if (i == 0) Modifier.focusRequester(first) else Modifier)
								.focusProperties { if (i % 2 == 0) left = activeLetter },
							shape = RoundedCornerShape(10.dp),
							colors = ButtonDefaults.colors(containerColor = if (selected == language) Color(0x38FFFFFF) else Color(0x18FFFFFF)),
						) {
							Text(language.name, Modifier.align(Alignment.CenterStart).padding(horizontal = 12.dp), fontSize = 13.sp,
								fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
						}
					}
				}
			}
		}
	}
}
