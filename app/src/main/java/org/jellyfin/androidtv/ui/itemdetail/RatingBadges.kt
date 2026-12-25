package org.jellyfin.androidtv.ui.itemdetail

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text

@Composable
private fun Score(value: String, mark: @Composable () -> Unit) {
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
		mark()
		Text(value, color = CinemaIvory, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
	}
}

// Emit only the available pairs into the parent row, so missing values take no space.
@Composable
internal fun RowScope.RatingBadges(scores: DetailScores) {
	scores.tmdb?.let {
		Score(it) { Image(painterResource(R.drawable.silkfin_tmdb), "TMDB", Modifier.size(25.dp, 18.dp)) }
	}
	scores.audience?.let {
		Score(it) {
			if (scores.imdb) Text("IMDb", color = Color(0xFFF4D18C), fontSize = 11.sp, fontWeight = FontWeight.Bold)
			else Icon(painterResource(R.drawable.wave_star), "Community rating", Modifier.size(13.dp), Color(0xFFF4D18C))
		}
	}
	scores.critics?.let {
		Score(it) {
			val mark = scores.criticMark
			Text(when (mark) {
				CriticMark.Certified -> "RT Certified"
				null -> "Critics"
				else -> "RT $mark"
			}, color = when (mark) {
				CriticMark.Certified -> Color(0xFFF4D18C)
				CriticMark.Fresh -> Color(0xFFFF9687)
				CriticMark.Rotten -> Color(0xFFB4CF74)
				null -> Color(0xFFCCC8C6)
			},
				fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
		}
	}
	scores.popcorn?.let {
		Score("$it%") {
			Text("RT audience", color = if (scores.upright == true) Color(0xFFF6DEB2) else Color(0xFFBBB7B6), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
		}
	}
}
