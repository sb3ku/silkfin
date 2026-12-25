package org.jellyfin.androidtv.ui.settings

import android.app.Dialog
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.home.HomeLayoutEditor
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
internal fun SilkfinSettings() {
	val context = LocalContext.current
	val activity = LocalActivity.current
	val user by koinInject<UserRepository>().currentUser.collectAsState()
	val prefs = remember { SilkfinPrefs.store(context) }
	var protected by remember { mutableStateOf(ParentalControls.configured(context)) }
	var kids by remember { mutableStateOf(SilkfinPrefs.kids(context)) }
	val eligible = SilkfinPrefs.eligible(user?.policy)
	var sidebar by remember { mutableStateOf(false) }
	var layout by remember { mutableStateOf(false) }
	var prompt by remember { mutableStateOf<Dialog?>(null) }
	val guard = rememberAdminGuard()
	val session = SilkfinPrefs.current()
	DisposableEffect(Unit) { onDispose { prompt?.dismiss() } }
	fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
	fun setPin() {
		prompt = ParentalControls.prompt(context, true) {
			protected = true
			notice("PIN saved on this TV")
		}
	}
	fun enterKids() {
		if (session == null || !eligible || !ParentalControls.configured(context)) return
		if (!SilkfinPrefs.device(context).edit().putString("child", session).commit()) return
		kids = true
		notice("Kids mode is on for this profile")
		activity?.recreate()
	}
	if (sidebar) SidebarEditor { sidebar = false }
	if (layout) HomeLayoutEditor { layout = false }
	SettingsColumn {
		item {
			ListSection(overlineContent = { Text("SILKFIN   /   ${user?.name.orEmpty()}", letterSpacing = 1.sp) },
				headingContent = { Text("Viewing preferences", fontSize = 21.sp) })
		}
		item {
			ListButton(headingContent = { Text("Home layout") },
				captionContent = { Text("Pin, hide or reorder rows for this profile") },
				leadingContent = { Icon(painterResource(R.drawable.wave_grid), null) },
				modifier = Modifier.focusKey("personal_home"), onClick = { layout = true })
		}
		item { CinemaModeSettings() }
		item {
			ListButton(headingContent = { Text("Sidebar") }, captionContent = { Text("Show, hide and move menu entries") },
				leadingContent = { Icon(painterResource(R.drawable.wave_grid), null) },
				modifier = Modifier.focusKey("side_editor"), onClick = { sidebar = true })
		}
		item { ProfileChoice(CAROUSEL, "Featured films", listOf("Curated", "Recent", "Unwatched", "Favorites", "Pinned"),
			"Pinned films come first. Add one from Lists & rating. Empty groups fall back to curated films.") }
		item { ViewingSwitch("Rotate features", "Change films after 18 seconds on the featured banner", ROTATE, false) }
		item { ViewingSwitch("Spotlight Mode", "After 20 seconds on Home, show the selected title over its artwork. OK plays a film or episode. Use an arrow to return.", SPOTLIGHT_MODE, true) }
		item { ViewingSwitch("Ambient mode", "Fade to artwork after a minute on Home. Press a button to return.", AMBIENT, false) }
		item { ProfileChoice(ACCENT, "Accent", accents, "Highlight focused controls and navigation") }
		item { ProfileChoice(DENSITY, "Spacing", listOf("Standard", "Compact", "Spacious"), "Card size and sidebar spacing") }
		item { ViewingSwitch("Adaptive colors", "Pick up subtle colors from the artwork", "adaptive", true) }
		item { ViewingSwitch("Reduce motion", "Simplify transitions, background motion and focus effects", "reduce_motion", false) }
		item { ViewingSwitch("Hide spoilers", "Conceal unwatched episode stills and descriptions", "spoilers", false) }
		item {
			var previews by remember { mutableStateOf(prefs.getBoolean("trailer_previews", false)) }
			ListButton(headingContent = { Text("Muted trailer previews") },
				captionContent = { Text("Preview local trailers on featured films after five seconds") },
				trailingContent = { Checkbox(checked = previews) }, modifier = Modifier.focusKey("preview"),
				onClick = { previews = !previews; prefs.edit().putBoolean("trailer_previews", previews).apply() })
		}
		item {
			ListSection(headingContent = { Text("Family controls") },
				overlineContent = { Text("THIS TV", letterSpacing = 1.sp) })
		}
		item {
			ListButton(
				headingContent = { Text(if (kids) "Exit Kids mode" else "Kids mode") },
				captionContent = { Text(when {
					kids -> "Enter the TV PIN to allow other profiles"
					!eligible -> "Switch to a non-admin Jellyfin profile with parental limits and no deletion rights"
					!protected -> "Create the TV PIN first"
					else -> "Lock this TV to this restricted profile until a parent enters the PIN"
				}) },
				trailingContent = { Checkbox(checked = kids) },
				modifier = Modifier.focusKey("family"),
				onClick = {
					when {
						kids -> prompt = ParentalControls.unlock(context) {
							kids = false
							notice("Kids mode is off")
							activity?.recreate()
						}
						!eligible -> notice("Set a parental rating or library restriction on a separate Jellyfin account first.")
						!protected -> setPin()
						else -> guard { enterKids() }
					}
				},
			)
		}
		if (!kids) {
			item {
				ListButton(headingContent = { Text(if (protected) "Change TV PIN" else "Create TV PIN") },
					captionContent = { Text("Protect request management, deletions and login settings. Keep the PIN safe.") },
					modifier = Modifier.focusKey("parent_pin"), onClick = { guard { setPin() } })
			}
			if (protected) item {
				ListButton(headingContent = { Text("Remove TV PIN") },
					captionContent = { Text("Requires the current PIN") }, modifier = Modifier.focusKey("remove_pin"),
					onClick = { guard { if (ParentalControls.disable(context)) protected = false } })
			}
		}
	}
}

@Composable
private fun ViewingSwitch(title: String, description: String, key: String, default: Boolean) {
	val prefs = SilkfinPrefs.store(LocalContext.current)
	var checked by remember(prefs) { mutableStateOf(prefs.getBoolean(key, default)) }
	ListButton(headingContent = { Text(title) }, captionContent = { Text(description) },
		trailingContent = { Checkbox(checked = checked) }, modifier = Modifier.focusKey(key),
		onClick = { checked = !checked; prefs.edit().putBoolean(key, checked).apply() })
}
