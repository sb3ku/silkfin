// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.base

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import org.jellyfin.design.Tokens

internal val CinemaNight = Color(0xFF08090C)
internal val CinemaIvory = Color(0xFFF9F8F3)
internal val CinemaText = Color(0xFFF9F8F3)
internal val CinemaMuted = Color(0xFFBABBBD)
private val CinemaSurface = Color(0xFF222220)

fun colorScheme(): ColorScheme = ColorScheme(
	background = CinemaNight,
	onBackground = CinemaText,
	button = CinemaSurface.copy(alpha = 0.94f),
	onButton = CinemaText,
	buttonFocused = CinemaIvory,
	onButtonFocused = CinemaNight,
	buttonDisabled = Color(0x33747474),
	onButtonDisabled = Color(0xFF686868),
	buttonActive = Color(0xFF33322F),
	onButtonActive = CinemaIvory,
	input = CinemaSurface,
	onInput = CinemaText,
	inputFocused = CinemaIvory,
	onInputFocused = CinemaText,
	selectionControl = Color(0xB3747474),
	onSelectionControl = CinemaNight,
	selectionControlActive = CinemaIvory,
	rangeControlBackground = Color(0xFF464644),
	rangeControlFill = CinemaIvory,
	rangeControlKnob = CinemaText,
	seekbarBuffer = Color(0xFF898986),
	recording = Tokens.Color.colorRed300,
	onRecording = Tokens.Color.colorRed25,
	badge = CinemaIvory,
	onBadge = CinemaNight,
	listHeader = CinemaText,
	listOverline = CinemaMuted,
	listHeadline = CinemaText,
	listCaption = CinemaMuted,
	listButton = Color.Transparent,
	listButtonFocused = Color(0xFF393936),
	surface = CinemaSurface,
	scrim = Tokens.Color.colorBlack.copy(alpha = 0.67f),
)

@Immutable
data class ColorScheme(
	val background: Color,
	val onBackground: Color,

	val button: Color,
	val onButton: Color,
	val buttonFocused: Color,
	val onButtonFocused: Color,
	val buttonDisabled: Color,
	val onButtonDisabled: Color,
	val buttonActive: Color,
	val onButtonActive: Color,

	val input: Color,
	val onInput: Color,
	val inputFocused: Color,
	val onInputFocused: Color,

	val selectionControl: Color,
	val onSelectionControl: Color,
	val selectionControlActive: Color,

	val rangeControlBackground: Color,
	val rangeControlFill: Color,
	val rangeControlKnob: Color,
	val seekbarBuffer: Color,

	val recording: Color,
	val onRecording: Color,

	val badge: Color,
	val onBadge: Color,

	val listHeader: Color,
	val listOverline: Color,
	val listHeadline: Color,
	val listCaption: Color,
	val listButton: Color,
	val listButtonFocused: Color,

	val surface: Color,
	val scrim: Color,
)

val LocalColorScheme = staticCompositionLocalOf { colorScheme() }
