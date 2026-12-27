package org.jellyfin.androidtv.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.requests.*
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.ui.shared.toolbar.LocalCinemaNotice
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.koin.compose.koinInject

// Long press is intentionally separate from the admin menu and from a poster's tap action.
@Composable
internal fun TitleActions(
	dismiss: () -> Unit,
	details: () -> Unit,
	local: BaseItemDto? = null,
	catalog: RequestTitle? = null,
	remove: ((Boolean) -> Unit)? = null,
) {
	val context = LocalContext.current
	val profile = remember { SilkfinPrefs.current() }
	val client = LocalRequestAccess.current.client?.takeIf { it.listKey == profile }
	val entry = catalog ?: local?.savedTitle()
	val saved = if (client != null && entry != null) rememberSavedTitles(client) else null
	val inList = saved != null && saved.titles.any { it.key == entry?.key }
	val notify = LocalCinemaNotice.current
	val scope = rememberCoroutineScope()
	val first = remember { FocusRequester() }
	var busy by remember { mutableStateOf(false) }
	var lists by remember { mutableStateOf(false) }
	if (lists && local != null) {
		EditTitle(local, dismiss)
		return
	}
	val title = if (local?.type == BaseItemKind.EPISODE) listOfNotNull(
		local.seriesName ?: "Episode", local.parentIndexNumber?.let { "S$it" }, local.indexNumber?.let { "E$it" },
	).joinToString("  ") else local?.name ?: catalog?.title ?: "Title options"
	HomeDialog(title, dismiss) {
		LaunchedEffect(Unit) { first.requestFocus() }
		Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
			RequestButton("Details", Modifier.focusRequester(first), icon = R.drawable.wave_info, enabled = !busy) {
				dismiss()
				if (profile == SilkfinPrefs.current()) details()
			}
			if (entry != null && saved != null) {
				RequestButton(if (inList) "Remove from My List" else "Save to My List",
					icon = if (inList) R.drawable.wave_check else R.drawable.wave_plus, enabled = !busy) {
					if (profile == SilkfinPrefs.current() && !SilkfinPrefs.kids(context)) {
						saved.toggle(entry)
						notify(if (inList) "Removed from My List" else "Saved to My List")
					}
					dismiss()
				}
			} else if (local != null && profile != null) {
				RequestButton("Save to a list", icon = R.drawable.wave_plus, enabled = !busy) {
					if (profile == SilkfinPrefs.current()) lists = true else dismiss()
				}
			}
			RequestButton("Cancel", onClick = dismiss)
		}
		if (remove != null && local != null) {
			val mutations = koinInject<ItemMutationRepository>()
			val player = koinInject<PlaybackHelper>()
			Text("Remove from row hides this title on this TV until you play it again. Your saved position stays intact.",
				fontSize = 14.sp, color = CinemaMuted)
			Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
				if (local.canPlay() && local.locationType != LocationType.OFFLINE && local.locationType != LocationType.VIRTUAL &&
					(local.userData?.playbackPositionTicks ?: 0L) > 0L) {
					RequestButton("Play from start", icon = R.drawable.wave_play, enabled = !busy) {
						dismiss()
						if (profile == SilkfinPrefs.current()) player.retrieveAndPlay(listOf(local.id), false, 0L, 0, context)
					}
				}
				RequestButton(if (busy) "Saving…" else "Mark watched", enabled = !busy) {
					if (busy || profile != SilkfinPrefs.current()) return@RequestButton
					busy = true
					scope.launch {
						try {
							mutations.setPlayed(local.id, true)
							if (profile == SilkfinPrefs.current()) {
								remove(false)
								notify("Marked as watched")
							}
						} catch (cancelled: CancellationException) {
							throw cancelled
						} catch (_: Exception) {
							busy = false
							notify("Couldn’t update watch history")
						}
					}
				}
				RequestButton("Remove from row", enabled = !busy) {
					if (profile == SilkfinPrefs.current()) remove(true) else dismiss()
				}
			}
		}
	}
}
