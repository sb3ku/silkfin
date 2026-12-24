package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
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
	val panel = RoundedCornerShape(20.dp)
	Dialog(onDismissRequest = {
		if (picking) picking = false else if (confirm) { confirm = false; failed = false } else onClose()
	}) {
		Column(
			Modifier.width(322.dp).background(Color(0xFF17181B), panel)
				.border(0.75.dp, Color(0x24FFFFFF), panel).padding(22.dp),
			verticalArrangement = Arrangement.spacedBy(6.dp),
		) {
			if (!confirm && !picking) ProfileAvatar(avatar, name, image, Modifier.size(42.dp))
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
				Modifier.padding(bottom = 10.dp), color = Color(0xFFBEC0C7), fontSize = 13.sp,
			)
			key(confirm, picking) {
				if (picking) {
					for (options in Avatar.entries.chunked(5)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
						for (option in options) {
							ButtonBase(
								modifier = if (option == avatar) Modifier.focusRequester(initial) else Modifier,
								onClick = { onAvatar(option) }, shape = androidx.compose.foundation.shape.CircleShape,
								colors = navigationColors(Color(0x10FFFFFF)),
							) {
								ProfileAvatar(option, name, image, Modifier.padding(3.dp).size(36.dp))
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
					ProfileChoice("Settings", R.drawable.btr_nav_settings, onClick = onSettings)
					ProfileChoice("Sign out", R.drawable.ic_logout, danger = true) { guard { confirm = true } }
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
		colors = navigationColors(Color(0x0CFFFFFF), if (danger) Color(0xFFE6A49E) else CinemaIvory),
	) {
		Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
			Icon(painterResource(icon), null, Modifier.size(16.dp))
			Text(label, fontWeight = FontWeight.Medium, fontSize = 14.sp)
		}
	}
}
