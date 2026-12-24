package org.jellyfin.androidtv.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.Locale

internal enum class TitleStyle { Epic, Condensed, Modern }

internal data class TitleDesign(val lettering: String, val style: TitleStyle)

// Keep the subtitle on its own line where possible. Never split inside a word or a surrogate pair.
internal fun titleDesign(title: String, genres: List<String>): TitleDesign {
	val name = title.trim().replace(Regex("\\s+"), " ")
	val genre = genres.map { it.lowercase(Locale.ROOT) }
	val style = when {
		name.any { it.isLetter() && it.code > 0x024F } -> TitleStyle.Modern
		genre.any { it in setOf("fantasy", "history", "adventure", "romance", "sci-fi & fantasy") } -> TitleStyle.Epic
		genre.any { it in setOf("action", "crime", "mystery", "thriller", "horror", "action & adventure") } -> TitleStyle.Condensed
		else -> TitleStyle.Modern
	}
	val text = if (style == TitleStyle.Modern) name else name.uppercase(Locale.ROOT)
	val colon = text.indexOf(": ")
	val split = when {
		colon >= 3 && text.length - colon >= 5 -> colon + 1
		text.length > 23 -> text.indices.filter { text[it] == ' ' }.minByOrNull { kotlin.math.abs(2 * it - text.length) }
		else -> null
	}
	return TitleDesign(if (split == null) text else text.replaceRange(split, split + 1, "\n"), style)
}

private val epic = FontFamily(Font(R.font.cinzel_600, FontWeight.SemiBold))
private val condensed = FontFamily(Font(R.font.bebas_neue))
private val modern = FontFamily(Font(R.font.inter_700, FontWeight.Bold))

/** Render from the title and metadata locally, at the exact size of the missing logo. */
@Composable
internal fun TitleWordmark(title: String, item: BaseItemDto?, modifier: Modifier, compact: Boolean = false) {
	val design = remember(title, item?.genres) { titleDesign(title, item?.genres.orEmpty()) }
	val style = remember(design.style) {
		val base = when (design.style) {
			TitleStyle.Epic -> TextStyle(fontFamily = epic, fontWeight = FontWeight.SemiBold, letterSpacing = 0.045.em)
			TitleStyle.Condensed -> TextStyle(fontFamily = condensed, letterSpacing = 0.065.em)
			TitleStyle.Modern -> TextStyle(fontFamily = modern, fontWeight = FontWeight.Bold, letterSpacing = (-0.045).em)
		}
		val tint = when (design.style) {
			TitleStyle.Epic -> Color(0xFFEAC997)
			TitleStyle.Condensed -> Color(0xFFC9D2DA)
			TitleStyle.Modern -> Color(0xFFE4E2DC)
		}
		base.copy(
			brush = Brush.verticalGradient(listOf(Color(0xFFFFFEF7), tint)),
			shadow = Shadow(Color(0x99000000), Offset(0f, 2f), 5f),
			lineBreak = LineBreak.Heading,
			lineHeight = 1.06.em,
		)
	}
	Box(modifier, contentAlignment = if (compact) Alignment.BottomStart else Alignment.CenterStart) {
		BasicText(
			design.lettering, modifier = Modifier.clearAndSetSemantics { contentDescription = title },
			style = style, maxLines = 2, overflow = TextOverflow.Ellipsis,
			autoSize = TextAutoSize.StepBased(minFontSize = if (compact) 9.sp else 13.sp,
				maxFontSize = if (compact) 26.sp else 76.sp, stepSize = 1.sp),
		)
	}
}
