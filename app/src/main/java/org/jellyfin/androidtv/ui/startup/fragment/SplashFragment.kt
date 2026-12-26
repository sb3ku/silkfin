// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.startup.fragment

import android.content.Context
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.doOnPreDraw
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.dp
import org.koin.android.ext.android.inject

internal const val EXTRA_HOME_REVEAL = "silkfin.showHomeReveal"

internal fun launchWordmark(context: Context, still: Boolean = true) = ImageView(context).apply {
	contentDescription = context.getString(R.string.app_name)
	setImageResource(if (still) R.drawable.btr_nav_wordmark else R.drawable.silkfin_arrival)
}

internal fun launchFrame(context: Context, wordmark: ImageView) = FrameLayout(context).apply {
	layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
	addView(wordmark, FrameLayout.LayoutParams(244.dp(context), 67.dp(context), Gravity.CENTER))
}

class SplashFragment : Fragment() {
	private val serverRepository by inject<ServerRepository>()
	private val backgroundService by inject<BackgroundService>()
	private val finished = CompletableDeferred<Unit>()
	private var logo: AnimatedVectorDrawable? = null

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val context = inflater.context
		val still = savedInstanceState != null || SilkfinPrefs.reduceMotion(context)
		val wordmark = launchWordmark(context, still)
		// One vector, one draw surface. Android can animate its ribbons while
		// the main thread prepares the library. Never replay on recreation.
		val motion = wordmark.drawable as? AnimatedVectorDrawable
		logo = motion
		if (motion == null) finished.complete(Unit)
		else wordmark.doOnPreDraw {
			motion.registerAnimationCallback(object : Animatable2.AnimationCallback() {
				override fun onAnimationEnd(drawable: Drawable?) { finished.complete(Unit) }
			})
			motion.start()
		}
		return launchFrame(context, wordmark)
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		// StartupActivity already owns the full-screen background.
		viewLifecycleOwner.lifecycleScope.launch {
			serverRepository.currentServer.collect { server ->
				if (server != null) backgroundService.setBackground(server)
				else backgroundService.clearBackgrounds()
			}
		}
	}

	suspend fun awaitReveal() {
		// Do not block sign-in if a device suppresses drawable callbacks.
		withTimeoutOrNull(775) { finished.await() }
	}

	override fun onDestroyView() {
		logo?.clearAnimationCallbacks()
		logo?.stop()
		logo = null
		finished.complete(Unit)
		super.onDestroyView()
	}
}
