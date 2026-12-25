package org.jellyfin.androidtv.ui.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.home.HomeDialog
import org.jellyfin.androidtv.ui.home.HomeLayout
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.requests.RequestButton

internal const val SIDEBAR = "sidebar"
internal const val DENSITY = "spacing"
internal const val ACCENT = "accent"
internal const val SPOTLIGHT_MODE = "spotlight_mode"
internal const val AMBIENT = "ambient"
internal const val CAROUSEL = "carousel"
internal const val ROTATE = "rotate"
internal val libraryShortcuts = setOf("Favorites", "Genres", "Surprise Me", "Other libraries")
private val menuSections = listOf("Search", "Discover", "Libraries", "My library") + libraryShortcuts

internal fun sidebar(saved: String?): HomeLayout {
	if (saved.isNullOrBlank()) return HomeLayout(menuSections, hidden = libraryShortcuts)
	// Older profiles moved or hid all their libraries as one group.
	val entries = saved.split('|')
	val migrated = if (entries.any { it.trimStart('-', '+') == "Other libraries" }) saved else entries.joinToString("|") {
		if (it.trimStart('-', '+') == "Libraries") "$it|${it.replace("Libraries", "Other libraries")}" else it
	}
	return HomeLayout.decode(menuSections, migrated)
}

internal val accents = listOf("Ivory", "Champagne", "Sage", "Mist", "Rose")
internal fun accent(index: Int) = when (index) {
	1 -> Color(0xFFEACD94)
	2 -> Color(0xFFB6D6B6)
	3 -> Color(0xFFB7D7EF)
	4 -> Color(0xFFE7B7B3)
	else -> CinemaIvory
}
internal fun Context.profileAccent() = accent(SilkfinPrefs.store(this).getInt(ACCENT, 0))
internal fun Context.spacing() = SilkfinPrefs.store(this).getInt(DENSITY, 0).coerceIn(0, 2)

@Composable
internal fun ProfileChoice(key: String, title: String, options: List<String>, hint: String) {
	val prefs = SilkfinPrefs.store(LocalContext.current)
	var index by remember(prefs, key) { mutableIntStateOf(prefs.getInt(key, 0).coerceIn(options.indices)) }
	ListButton(headingContent = { Text(title) }, captionContent = { Text(hint) },
		trailingContent = {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
				if (key == ACCENT) Box(Modifier.size(11.dp).background(accent(index), CircleShape))
				Text(options[index], fontSize = 13.sp, color = CinemaIvory)
			}
		},
		modifier = Modifier.focusKey(key),
		onClick = { index = (index + 1) % options.size; prefs.edit().putInt(key, index).apply() })
}

@Composable
internal fun SidebarEditor(close: () -> Unit) {
	val prefs = SilkfinPrefs.store(LocalContext.current)
	var layout by remember { mutableStateOf(sidebar(prefs.getString(SIDEBAR, null))) }
	HomeDialog("Customize sidebar", close) {
		Text("Hide Favorites, Genres, Surprise Me or other libraries here to move them to My Library. Discover needs a paired account.",
			color = CinemaMuted, fontSize = 13.sp)
		Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
			RequestButton("Save") { prefs.edit().putString(SIDEBAR, layout.encode()).apply(); close() }
			RequestButton("Reset") { layout = sidebar(null) }
			RequestButton("Cancel", onClick = close)
		}
		LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
			itemsIndexed(layout.order, key = { _, name -> name }) { index, name ->
				val hidden = name in layout.hidden
				val label = when (name) {
					"Libraries" -> "Movies & TV Shows"
					"My library" -> "My Library"
					else -> name
				}
				Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
					Text(label, Modifier.weight(1f), color = if (hidden) CinemaMuted else CinemaIvory,
						fontWeight = FontWeight.Medium, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
					RequestButton("Up", enabled = index > 0) { layout = layout.move(name, -1) }
					RequestButton("Down", enabled = index < layout.order.lastIndex) { layout = layout.move(name, 1) }
					RequestButton(if (hidden) "Show" else "Hide", Modifier.width(85.dp),
						enabled = hidden || layout.hidden.size + 1 < layout.order.size) { layout = layout.toggleHidden(name) }
				}
			}
		}
	}
}
