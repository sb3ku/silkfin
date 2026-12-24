package org.jellyfin.androidtv.ui.settings.composable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.JellyfinTheme

@Composable
fun SettingsColumn(content: LazyListScope.() -> Unit) {
	val type = JellyfinTheme.typography
	JellyfinTheme(
		colorScheme = JellyfinTheme.colorScheme.copy(
			listButton = CinemaIvory.copy(alpha = .035f),
			listButtonFocused = Color(0xFF393937),
			listCaption = Color(0xFFC9C7C1),
		),
		typography = type.copy(
			listHeader = type.listHeader.copy(fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-.25).sp),
			listHeadline = type.listHeadline.copy(lineHeight = 20.sp, letterSpacing = (-.15).sp),
			listCaption = type.listCaption.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
		),
	) {
		LazyColumn(
			modifier = Modifier.padding(horizontal = 11.dp),
			contentPadding = PaddingValues(vertical = 12.dp),
			verticalArrangement = Arrangement.spacedBy(4.dp),
			content = content,
		)
	}
}
