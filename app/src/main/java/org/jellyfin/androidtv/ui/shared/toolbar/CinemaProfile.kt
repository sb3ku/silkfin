package org.jellyfin.androidtv.ui.shared.toolbar

import org.jellyfin.androidtv.ui.base.silkPanel
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase

@Composable
internal fun CinemaProfile(
	name: String,
	server: String?,
	avatar: Avatar,
	image: String?,
	onAvatar: (Avatar) -> Unit,
	onClose: () -> Unit,
	onSettings: () -> Unit,
	onSwitch: () -> Unit,
	onSignOut: () -> Boolean,
) {
	var picking by remember { mutableStateOf(false) }
	var confirm by remember { mutableStateOf(false) }
	var failed by remember { mutableStateOf(false) }
	val guard = org.jellyfin.androidtv.ui.settings.rememberAdminGuard()
	val initial = remember { FocusRequester() }
	Dialog(onDismissRequest = {
		if (picking) picking = false else if (confirm) { confirm = false; failed = false } else onClose()
	}) {
		Column(
			Modifier.width(322.dp).silkPanel().padding(22.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp),
		) {
			if (!confirm && !picking) ProfileAvatar(avatar, name, image, Modifier.size(42.dp), initialSize = 18)
			Text(if (confirm) "Sign out of Silkfin?" else if (picking) "Profile picture" else greeting(name),
				color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 21.sp,
				maxLines = 2, overflow = TextOverflow.Ellipsis)
			Text(
				when {
					picking -> "Only on this TV"
					failed -> "Couldn’t sign out. Your profile is still active."
					confirm -> "You’ll need to sign in again to use $name on this TV."
					else -> server?.takeIf { it.isNotBlank() } ?: "Current profile"
				},
				Modifier.padding(bottom = 8.dp), color = CinemaMuted, fontSize = 13.sp,
			)
			key(confirm, picking) {
				if (picking) {
					for (options in Avatar.entries.chunked(5)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
						for (option in options) {
							ButtonBase(
								modifier = Modifier.semantics { selected = option == avatar }
									.then(if (option == avatar) Modifier.focusRequester(initial) else Modifier),
								onClick = { onAvatar(option) }, shape = androidx.compose.foundation.shape.CircleShape,
								colors = navigationColors(Color(0x10FFFFFF)),
							) {
								ProfileAvatar(option, name, image, Modifier.padding(3.dp).size(36.dp), initialSize = 16)
							}
						}
					}
					ProfileChoice("Back", R.drawable.wave_back) { picking = false }
				} else if (confirm) {
					ProfileChoice("Cancel", R.drawable.btr_cancel, Modifier.focusRequester(initial)) {
						confirm = false
						failed = false
					}
					ProfileChoice("Sign out", R.drawable.ic_logout, danger = true) { failed = !onSignOut() }
				} else {
					ProfileChoice("Switch profile", R.drawable.ic_switch_users, Modifier.focusRequester(initial), onClick = onSwitch)
					ProfileChoice("Profile picture", R.drawable.wave_star) { picking = true }
					ProfileChoice("Settings", R.drawable.wave_settings, onClick = onSettings)
					ProfileChoice("Sign out", R.drawable.ic_logout, Modifier.padding(top = 8.dp), danger = true) { guard { confirm = true } }
				}
				LaunchedEffect(Unit) { initial.requestFocus() }
			}
		}
	}
}

@Composable
private fun ProfileChoice(label: String, icon: Int, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
	ButtonBase(
		modifier = modifier.fillMaxWidth(), onClick = onClick, shape = RoundedCornerShape(12.dp),
		colors = navigationColors(Color(0x18FFFFFF), if (danger) Color(0xFFE6A49E) else CinemaIvory),
	) {
		Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
			Icon(painterResource(icon), null, Modifier.size(16.dp))
			Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
		}
	}
}
