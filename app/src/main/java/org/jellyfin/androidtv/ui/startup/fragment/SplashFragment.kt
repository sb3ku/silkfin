// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.startup.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.background.AppBackground
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.koin.compose.koinInject

@Composable
fun SplashScreen() {
	val serverRepository = koinInject<ServerRepository>()
	val backgroundService = koinInject<BackgroundService>()
	val currentServer by serverRepository.currentServer.collectAsState()

	LaunchedEffect(currentServer) {
		if (currentServer != null) backgroundService.setBackground(currentServer!!)
		else backgroundService.clearBackgrounds()
	}

	AppBackground()
	val reduced = org.jellyfin.androidtv.ui.settings.SilkfinPrefs.reduceMotion(androidx.compose.ui.platform.LocalContext.current)
	val reveal = remember { Animatable(if (reduced) 1f else 0f) }
	LaunchedEffect(Unit) { if (!reduced) reveal.animateTo(1f, tween(640, easing = LinearEasing)) }

	// The vector already contains the mark. Split in the empty gap between
	// the ribbons and the lettering so both settle at their original positions.
	val artwork = painterResource(R.drawable.btr_nav_wordmark)
	val dimensions = Modifier.size(244.dp, 66.5.dp)
	val gap = .30f
	Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
		Image(
			painter = artwork, contentDescription = null,
			modifier = dimensions.graphicsLayer {
				val progress = LinearOutSlowInEasing.transform((reveal.value / .82f).coerceIn(0f, 1f))
				transformOrigin = TransformOrigin(.153f, .5f)
				alpha = .35f + .65f * progress
				scaleX = .87f + .13f * progress
				scaleY = scaleX
				translationX = size.width * .347f * (1f - progress)
			}.drawWithContent {
				clipRect(right = size.width * gap) { this@drawWithContent.drawContent() }
			},
		)
		Image(
			painter = artwork, contentDescription = stringResource(R.string.app_name),
			modifier = dimensions.graphicsLayer {
				val progress = LinearOutSlowInEasing.transform(((reveal.value - .27f) / .73f).coerceIn(0f, 1f))
				alpha = progress
				translationX = 12.dp.toPx() * (1f - progress)
			}.drawWithContent {
				clipRect(left = size.width * gap) { this@drawWithContent.drawContent() }
			},
		)
	}
}

class SplashFragment : Fragment() {
	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		JellyfinTheme {
			SplashScreen()
		}
	}
}
