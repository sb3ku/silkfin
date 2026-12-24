package org.jellyfin.androidtv.ui.playback

import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.playback.overlay.action.PlaybackChoice
import org.jellyfin.androidtv.ui.playback.overlay.action.PlaybackMenu
import org.koin.java.KoinJavaComponent
import kotlin.math.roundToInt

internal fun <T> captionSetting(
	name: String,
	current: T,
	presets: List<Pair<String, T>>,
	custom: String = "Custom",
	apply: (T) -> Unit,
): PlaybackChoice {
	val options = presets.map { (label, value) ->
		PlaybackChoice(label, selected = value == current) { apply(value) }
	}.toMutableList()
	if (options.none { it.selected }) options.add(0, PlaybackChoice(custom, selected = true))
	return PlaybackChoice(name, options.first { it.selected }.title, page = PlaybackMenu(name, options))
}

internal fun PlaybackController.captionAppearanceMenu(): PlaybackMenu {
	val prefs = KoinJavaComponent.get<UserPreferences>(UserPreferences::class.java)
	fun refresh() {
		if (!hasFragment()) return
		mVideoManager?.applySubtitleStyle()
		fragment?.updateSubtitleClearance()
	}
	val size = prefs[UserPreferences.subtitlesTextSize]
	val offset = prefs[UserPreferences.subtitlesOffsetPosition]
	val choices = listOf(
		captionSetting("Text size", size, listOf(16f, 20f, 24f, 28f, 32f, 38f).map { it.toInt().toString() to it },
			size.toInt().toString()) {
			prefs[UserPreferences.subtitlesTextSize] = it
			refresh()
		},
		captionSetting("Text color", prefs[UserPreferences.subtitlesTextColor].toInt(), listOf(
			"White" to -1, "Ivory" to 0xfff9f8ef.toInt(), "Yellow" to 0xffffe490.toInt(), "Sky" to 0xffb6e8ff.toInt(),
		)) {
			prefs[UserPreferences.subtitlesTextColor] = it.toLong()
			refresh()
		},
		captionSetting("Background", prefs[UserPreferences.subtitlesBackgroundColor].toInt(), listOf(
			"None" to 0x00ffffff, "Soft shadow" to 0x66000000, "Charcoal" to 0xb3141416.toInt(), "Black" to 0xff000000.toInt(),
		)) {
			prefs[UserPreferences.subtitlesBackgroundColor] = it.toLong()
			refresh()
		},
		captionSetting("Outline", prefs[UserPreferences.subtitleTextStrokeColor].toInt(), listOf(
			"None" to 0x00ffffff, "Charcoal" to 0xff28282b.toInt(), "Black" to 0xff000000.toInt(),
		)) {
			prefs[UserPreferences.subtitleTextStrokeColor] = it.toLong()
			refresh()
		},
		captionSetting("Weight", prefs[UserPreferences.subtitlesTextWeight],
			listOf("Light" to 300, "Regular" to 400, "Medium" to 500, "Semibold" to 600, "Bold" to 700)) {
			prefs[UserPreferences.subtitlesTextWeight] = it
			refresh()
		},
		captionSetting("Distance from bottom", offset,
			listOf(4, 8, 12, 16, 20, 25, 30).map { "$it%" to it / 100f }, "${(offset * 100).roundToInt()}%") {
			prefs[UserPreferences.subtitlesOffsetPosition] = it
			refresh()
		},
	)
	return PlaybackMenu("Appearance", choices, "Text subtitles only. Picture and burned-in captions keep their own style.")
}
