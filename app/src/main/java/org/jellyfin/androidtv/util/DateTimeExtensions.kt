// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.util

import android.content.Context
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Suppress("DEPRECATION")
val Context.locale: Locale
	get() = when {
		AndroidVersion.isAtLeastN -> resources.configuration.getLocales().get(0)
		else -> resources.configuration.locale
	}

// Match the English app strings without changing the device or playback language.
val Context.uiLocale: Locale
	get() = locale.takeIf { it.language == "en" } ?: Locale.UK

val Context.mediumDateFormatter: DateTimeFormatter
	get() = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(uiLocale)

@JvmOverloads
fun Context.getDateFormatter(
	style: FormatStyle = FormatStyle.SHORT
): DateTimeFormatter = DateTimeFormatter
	.ofLocalizedDateTime(style)
	.withLocale(uiLocale)

@JvmOverloads
fun Context.getTimeFormatter(
	style: FormatStyle = FormatStyle.SHORT
): DateTimeFormatter = DateTimeFormatter
	.ofLocalizedTime(style)
	.withLocale(uiLocale)
