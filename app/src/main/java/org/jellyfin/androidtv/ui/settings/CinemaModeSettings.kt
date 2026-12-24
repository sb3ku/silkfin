package org.jellyfin.androidtv.ui.settings

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.home.HomeDialog
import org.jellyfin.androidtv.ui.navigation.focus.focusKey

@Composable
internal fun CinemaModeSettings() {
	val prefs = SilkfinPrefs.store(LocalContext.current)
	var cinema by remember(prefs) { mutableStateOf(prefs.getBoolean("cinema_mode", false)) }
	var trailer by remember(prefs) { mutableStateOf(prefs.getBoolean("cinema_trailer", false)) }
	var night by remember(prefs) { mutableStateOf(prefs.getBoolean("automatic_night", false)) }
	var open by remember { mutableStateOf(false) }
	ListButton(
		headingContent = { Text("Cinema Mode & sound") },
		captionContent = { Text(if (cinema) "Movie introductions on • Manage trailers and night sound"
			else "Movie introductions, local trailers and automatic night sound") },
		modifier = Modifier.focusKey("cinema_sound"),
		onClick = { open = true },
	)
	if (open) HomeDialog("Cinema Mode & sound", { open = false }) {
		ListButton(
			headingContent = { Text("Cinema Mode") },
			captionContent = { Text("A skippable title sequence replaces pre-rolls for new movie starts.") },
			trailingContent = { Checkbox(checked = cinema) },
			onClick = {
				cinema = !cinema
				prefs.edit().putBoolean("cinema_mode", cinema).apply()
			},
		)
		ListButton(
			headingContent = { Text("Play one local trailer") },
			captionContent = { Text("Include the movie’s own trailer with sound when available.") },
			trailingContent = { Checkbox(checked = trailer && cinema) },
			enabled = cinema,
			onClick = {
				trailer = !trailer
				prefs.edit().putBoolean("cinema_trailer", trailer).apply()
			},
		)
		ListButton(
			headingContent = { Text("Automatic night sound") },
			captionContent = { Text("Soften loud scenes when starting between 22:00 and 07:00 on supported outputs. Manual night mode stays on all day.") },
			trailingContent = { Checkbox(checked = night) },
			onClick = {
				night = !night
				prefs.edit().putBoolean("automatic_night", night).apply()
			},
		)
	}
}
