package org.jellyfin.androidtv.ui.browsing

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.children
import androidx.core.view.setPadding
import org.jellyfin.androidtv.databinding.HorizontalGridBrowseBinding
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.BrowseGridFragment.SortOption
import org.jellyfin.androidtv.ui.home.CinemaVersionPicker
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.settings.composable.SettingsDialog
import org.jellyfin.androidtv.util.dp
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.koin.compose.koinInject

fun HorizontalGridBrowseBinding.styleGridTools() {
	val ivory = 0xfff9f8f3.toInt()
	val dark = 0xff08090c.toInt()
	val focus = intArrayOf(android.R.attr.state_focused)
	val active = intArrayOf(android.R.attr.state_activated)
	val any = intArrayOf()
	for (tool in toolBar.children.filterIsInstance<ImageButton>()) {
		val size = 34.dp(tool.context)
		tool.layoutParams = LinearLayout.LayoutParams(size, size).apply { marginStart = 5.dp(tool.context) }
		tool.background = StateListDrawable().apply {
			fun circle(color: Int) = GradientDrawable().apply {
				shape = GradientDrawable.OVAL
				setColor(color)
			}
			addState(focus, circle(ivory))
			addState(active, circle(0xff555552.toInt()).apply { setStroke(1.dp(tool.context), ivory) })
			addState(any, circle(0xe6222220.toInt()))
		}
		tool.imageTintList = ColorStateList(arrayOf(focus, any), intArrayOf(dark, ivory))
		tool.setPadding(7.dp(tool.context))
		tool.setOnFocusChangeListener { button, focused ->
			toolHint.text = button.contentDescription
			toolHint.visibility = if (focused) View.VISIBLE else View.INVISIBLE
			infoRow.visibility = if (focused) View.INVISIBLE else View.VISIBLE
		}
	}
}

fun ComposeView.addSortDrawer(
	button: ImageButton,
	options: Map<Int, SortOption>,
	current: () -> ItemSortBy?,
	choose: (SortOption) -> Unit,
) {
	val sorted = options.toSortedMap().values.toList()
	var visible by mutableStateOf(false)
	var active by mutableStateOf<ItemSortBy?>(null)
	button.setOnClickListener {
		active = current()
		visible = true
	}
	setContent {
		SettingsDialog(visible, onDismissRequest = { visible = false }) {
			val requester = remember { FocusRequester() }
			val initial = sorted.indexOfFirst { it.value == active }.coerceAtLeast(0)
			Column(
				Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
				verticalArrangement = Arrangement.spacedBy(7.dp),
			) {
				Text("LIBRARY GRID", color = CinemaMuted, fontSize = 11.sp, letterSpacing = 1.sp)
				Text("Sort by", Modifier.padding(bottom = 14.dp), color = CinemaIvory, fontSize = 22.sp, fontWeight = FontWeight.Bold)
				sorted.forEachIndexed { index, option ->
					val checked = active == option.value
					var focused by remember { mutableStateOf(false) }
					val ink = if (focused) CinemaNight else CinemaIvory
					Row(
						modifier = Modifier
							.fillMaxWidth()
							.clip(RoundedCornerShape(10.dp))
							.background(when {
								focused -> CinemaIvory
								checked -> Color(0xff3a3a39)
								else -> Color.Transparent
							})
							.then(if (index == initial) Modifier.focusRequester(requester) else Modifier)
							.onFocusChanged { focused = it.isFocused }
							.semantics { selected = checked }
							.clickable(role = Role.RadioButton) {
								visible = false
								choose(option)
							}
							.padding(horizontal = 12.dp, vertical = 11.dp),
						verticalAlignment = Alignment.CenterVertically,
					) {
						Text(option.name, Modifier.weight(1f), color = ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
						Text(if (option.order == SortOrder.ASCENDING) "↑" else "↓", color = ink, fontSize = 16.sp)
						if (checked) Text("   ✓", color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
					}
				}
			}
			LaunchedEffect(requester) {
				// Let the dialog focus its group before restoring the selected sort field.
				withFrameNanos { }
				if (visible) requester.requestFocus()
			}
		}
	}
}

internal fun ComposeView.showVersions(choices: List<BaseItemDto>) {
	var visible by mutableStateOf(true)
	setContent {
		val navigation = koinInject<NavigationRepository>()
		if (visible) CinemaVersionPicker(choices, { visible = false }) {
			visible = false
			navigation.navigate(Destinations.itemDetails(it))
		}
	}
}
