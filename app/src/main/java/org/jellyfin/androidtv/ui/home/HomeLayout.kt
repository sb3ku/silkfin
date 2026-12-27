package org.jellyfin.androidtv.ui.home

import org.jellyfin.androidtv.ui.base.silkPanel
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.requests.RequestButton
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.koin.compose.koinInject

internal const val HOME_LAYOUT = "homeLayout"
internal const val NEW_EPISODES = "New Episodes"
internal const val READY_TO_WATCH = "Ready to watch"
internal const val REDISCOVER = "Rediscover"
internal const val CONTINUE = "Continue Watching"
internal const val BECAUSE = "Because You Watched"

internal val HomeSectionType.shelf: String? get() = when (this) {
	HomeSectionType.RESUME, HomeSectionType.NEXT_UP -> CONTINUE
	HomeSectionType.LATEST_MEDIA -> "Recently Added"
	HomeSectionType.RESUME_AUDIO -> "Continue Listening"
	HomeSectionType.ACTIVE_RECORDINGS -> "Recordings"
	HomeSectionType.LIVE_TV -> "Live TV"
	else -> null
}

internal fun homeSections(active: List<HomeSectionType>) = active.mapNotNull { it.shelf }.distinct()
	.ifEmpty { listOf("Recently Added") } + listOf(
	READY_TO_WATCH, "Tonight’s Picks", BECAUSE, NEW_EPISODES, "Recently Released", REDISCOVER,
	"90-Minute Movies", "Critically Acclaimed", "Hidden Gems", "Weekend Picks",
)

internal data class HomeLayout(
	val order: List<String>,
	val pinned: Set<String> = emptySet(),
	val hidden: Set<String> = emptySet(),
) {
	val shelves get() = order.sortedBy { it !in pinned }

	fun move(name: String, delta: Int): HomeLayout {
		val next = shelves.getOrNull(shelves.indexOf(name) + delta) ?: return this
		if ((name in pinned) != (next in pinned)) return this
		return copy(order = order.map { if (it == name) next else if (it == next) name else it })
	}

	fun togglePin(name: String) = if (name in pinned) copy(pinned = pinned - name)
		else copy(pinned = pinned + name, hidden = hidden - name)

	fun toggleHidden(name: String) = when {
		name in hidden -> copy(hidden = hidden - name)
		hidden.size + 1 >= order.size -> this
		else -> copy(hidden = hidden + name, pinned = pinned - name)
	}

	fun encode() = order.joinToString("|") { name ->
		when (name) {
			in hidden -> "-$name"
			in pinned -> "+$name"
			else -> name
		}
	}

	companion object {
		// Respect Jellyfin sections enabled or removed since the user last edited this TV.
		fun decode(available: List<String>, saved: String?): HomeLayout {
			val legacy = saved.orEmpty().split('|')
			val entries = if (legacy.any { it.trimStart('+', '-') == CONTINUE }) legacy else
				legacy.map { if (it.trimStart('+', '-') == "Up Next") it.replace("Up Next", CONTINUE) else it }
			val order = entries.map { it.trimStart('+', '-') }.filter { it in available }
			val hidden = available.filter { "-$it" in entries }.toSet()
			if (hidden.size == available.size) return HomeLayout(available)
			return HomeLayout((order + available).distinct(), available.filter { "+$it" in entries }.toSet() - hidden, hidden)
		}
	}
}

@Composable
internal fun HomeDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
	DialogBase(true, onDismiss) {
		Column(
			Modifier.width(620.dp).heightIn(max = 438.dp)
				.silkPanel().padding(24.dp),
			verticalArrangement = Arrangement.spacedBy(14.dp),
		) {
			Text(title, color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
			content()
		}
	}
}

@Composable
internal fun HomeLayoutEditor(onDismiss: () -> Unit) {
	val settings = koinInject<UserSettingPreferences>()
	val prefs = SilkfinPrefs.store(LocalContext.current)
	val available = remember(settings) { homeSections(settings.activeHomesections) }
	var layout by remember(prefs) { mutableStateOf(HomeLayout.decode(available, prefs.getString(HOME_LAYOUT, null))) }
	HomeDialog("Customize Home", onDismiss) {
		Text("Pinned rows appear first. Empty rows stay hidden until there’s something to show.",
			color = Color(0xFFBDBCC0), fontSize = 13.sp)
		Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
			RequestButton("Save") {
				val value = layout.takeUnless { it == HomeLayout(available) }?.encode()
				prefs.edit().putString(HOME_LAYOUT, value).apply()
				onDismiss()
			}
			RequestButton("Reset layout") { layout = HomeLayout(available) }
			RequestButton("Cancel", onClick = onDismiss)
		}
		val shelves = layout.shelves
		LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 5.dp)) {
			itemsIndexed(shelves, key = { _, key -> key }) { index, name ->
				val pinned = name in layout.pinned
				val hidden = name in layout.hidden
				Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
					Text(name, Modifier.weight(1f), color = CinemaIvory.copy(alpha = if (hidden) .54f else 1f),
						fontSize = 15.sp, maxLines = 1, fontWeight = FontWeight.Medium)
					RequestButton(if (pinned) "Unpin" else "Pin", Modifier.width(78.dp), active = pinned) {
						layout = layout.togglePin(name)
					}
					RequestButton("Up", enabled = index > 0 && (shelves[index - 1] in layout.pinned) == pinned) {
						layout = layout.move(name, -1)
					}
					RequestButton("Down", enabled = index < shelves.lastIndex && (shelves[index + 1] in layout.pinned) == pinned) {
						layout = layout.move(name, 1)
					}
					RequestButton(if (hidden) "Show" else "Hide", Modifier.width(78.dp),
						enabled = hidden || layout.hidden.size + 1 < shelves.size) {
						layout = layout.toggleHidden(name)
					}
				}
			}
		}
	}
}
