package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.ProfilePicture
import org.jellyfin.androidtv.ui.base.Text
import java.time.LocalTime

internal enum class Avatar(val label: String, val icon: Int, val light: Color, val dark: Color) {
	Default("Original", 0, Color(0xFF878798), Color(0xFF434451)),
	Festival("Festival", R.drawable.wave_film, Color(0xFFE0A17D), Color(0xFF6D3036)),
	Orbit("Orbit", R.drawable.wave_star, Color(0xFF9990CC), Color(0xFF343660)),
	Explorer("Explorer", R.drawable.wave_discover, Color(0xFF6AAEAD), Color(0xFF163F4D)),
	Studio("Studio", R.drawable.wave_music, Color(0xFFBF7E99), Color(0xFF572D4C)),
	Noir("Noir", R.drawable.btr_nav_mark, Color(0xFF61646C), Color(0xFF151621)),
	Classic("Classic", R.drawable.wave_tv, Color(0xFFC09964), Color(0xFF51322A)),
	Heart("Heart", R.drawable.wave_heart_active, Color(0xFFD58D80), Color(0xFF76394A)),
	Midnight("Midnight", R.drawable.wave_play, Color(0xFF597EBA), Color(0xFF1F2C51)),
	Matinee("Matinee", R.drawable.wave_trailer, Color(0xFF90AA82), Color(0xFF234A49)),
}

internal fun greeting(name: String, hour: Int = LocalTime.now().hour): String {
	val welcome = when (hour) {
		in 5..11 -> "Good morning"
		in 12..17 -> "Good afternoon"
		else -> "Good evening"
	}
	return if (name.isBlank()) welcome else "$welcome, $name"
}

@Composable
internal fun ProfileAvatar(avatar: Avatar, name: String, image: String?, modifier: Modifier, initialSize: Int = 12) {
	Box(modifier.clip(CircleShape).background(Brush.linearGradient(listOf(avatar.light, avatar.dark)))
		.border(.5.dp, Color(0x30FFFFFF), CircleShape).semantics { contentDescription = avatar.label },
		contentAlignment = Alignment.Center,
	) {
		when {
			avatar.icon != 0 -> Icon(painterResource(avatar.icon), null, Modifier.fillMaxSize(.54f), tint = Color.White)
			image != null -> ProfilePicture(image, Modifier.fillMaxSize())
			else -> Text(name.take(1).uppercase().ifBlank { "?" }, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = initialSize.sp)
		}
	}
}
