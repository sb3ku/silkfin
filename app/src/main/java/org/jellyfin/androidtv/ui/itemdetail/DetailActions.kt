package org.jellyfin.androidtv.ui.itemdetail

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.requests.RequestsClient
import org.jellyfin.androidtv.ui.requests.myListAction
import org.jellyfin.androidtv.util.dp
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.android.ext.android.inject
import org.jellyfin.androidtv.ui.home.personalActions

/** Never expose the Jellyfin delete operation as a fallback for a movie. */
internal fun BaseItemDto.deletionScope() = if (canDelete != true || name.isNullOrBlank()) null else when (type) {
	BaseItemKind.EPISODE -> R.string.detail_delete_episode to R.string.detail_delete_episode_scope
	BaseItemKind.SEASON -> R.string.detail_delete_season to R.string.detail_delete_season_scope
	BaseItemKind.SERIES -> R.string.detail_delete_series to R.string.detail_delete_series_scope
	BaseItemKind.PERSON -> R.string.detail_delete_person to R.string.detail_delete_person_scope
	else -> null
}

private suspend fun FullDetailsFragment.hasCompanionAccess(): Boolean {
	val users by inject<UserRepository>()
	val sessions by inject<SessionRepository>()
	val api by inject<ApiClient>()
	val session = sessions.currentSession.value ?: return false
	val user = users.currentUser.value ?: return false
	if (user.id != session.userId || user.policy?.isAdministrator != true) return false
	return try {
		RequestsClient(api, sessions, session).available()
	} catch (cancelled: CancellationException) {
		throw cancelled
	} catch (_: Exception) {
		false
	}
}

internal fun FullDetailsFragment.showCinemaMenu(anchor: View, media: BaseItemDto) {
	val context = requireContext()
	val lifecycle = viewLifecycleOwner.lifecycle
	val sheet = Dialog(context)
	sheet.requestWindowFeature(Window.FEATURE_NO_TITLE)
	sheet.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
	val stack = LinearLayout(context).apply {
		orientation = LinearLayout.VERTICAL
		setPadding(18.dp(context))
	}
	val scroll = ScrollView(context).apply {
		setBackgroundResource(R.drawable.movie_removal_panel)
		addView(stack)
	}
	sheet.setContentView(scroll)
	val face = ResourcesCompat.getFont(context, R.font.inter_600)
	fun heading(title: Int) = stack.addView(TextView(context).apply {
		setText(title)
		ViewCompat.setAccessibilityHeading(this, true)
		textSize = 11f
		typeface = face
		isAllCaps = true
		letterSpacing = .09f
		setTextColor(context.getColor(R.color.cinema_muted))
		setPadding(10.dp(context), 8.dp(context), 0, 6.dp(context))
	})
	fun action(label: Int, icon: Int, danger: Boolean = false, callback: () -> Unit): Button {
		val button = Button(context).apply {
			isAllCaps = false
			typeface = face
			textSize = 13f
			letterSpacing = -.01f
			gravity = Gravity.START or Gravity.CENTER_VERTICAL
			setText(label)
			val textColors = context.getColorStateList(if (danger) R.color.movie_removal_button_text else R.drawable.button_default_text)
			setTextColor(textColors)
			setBackgroundResource(if (danger) R.drawable.movie_removal_hold else R.drawable.movie_detail_action)
			stateListAnimator = null
			setPadding(15.dp(context), 0, 10.dp(context), 0)
			val symbol = context.getDrawable(icon)?.mutate()
			symbol?.setBounds(0, 0, 16.dp(context), 16.dp(context))
			setCompoundDrawablesRelative(symbol, null, null, null)
			compoundDrawableTintList = textColors
			compoundDrawablePadding = 12.dp(context)
			setOnClickListener {
				sheet.dismiss()
				fun runAction() { if (isResumed && mBaseItem.id == media.id) callback() }
				if (danger) org.jellyfin.androidtv.ui.settings.ParentalControls.guard(context, ::runAction)
				else runAction()
			}
		}
		stack.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 38.dp(context)).apply {
			topMargin = 5.dp(context)
		})
		return button
	}

	if (playButton?.isVisible == false || trailerButton != null || mVersionsButton != null || shuffleButton != null || mPrevItemId != null) {
		heading(R.string.detail_playback)
		if (playButton?.isVisible == false) {
			seriesNextEpisode?.takeIf { it.seriesId == media.id && (it.userData?.playbackPositionTicks ?: 0L) > 0L }?.let { episode ->
				action(R.string.lbl_from_beginning, R.drawable.movie_detail_play) { play(episode, 0, false) }
					.text = getString(R.string.detail_play_episode_start, episode.detailNumber() ?: episode.name)
			}
			action(if (media.type == BaseItemKind.SERIES) R.string.lbl_play_all else R.string.lbl_from_beginning,
				R.drawable.movie_detail_play) { playButton.performClick() }
		}
		trailerButton?.let {
			val local = media.localTrailerCount ?: 0
			if (local > 0) action(R.string.detail_trailer, R.drawable.wave_trailer) { playTrailers(preview = true) }
			else action(R.string.cinema_remote_trailer, R.drawable.wave_trailer) { it.performClick() }
			if (local > 1) action(R.string.detail_play_trailers, R.drawable.movie_detail_play) { it.performClick() }
		}
		if (mVersionsButton != null) action(R.string.select_version, R.drawable.ic_guide) { addVersionsMenu(anchor) }
		shuffleButton?.let { action(R.string.lbl_shuffle_all, R.drawable.ic_shuffle) { it.performClick() } }
		if (mPrevItemId != null) mPrevButton?.let { action(R.string.lbl_previous_episode, R.drawable.ic_previous_episode) { it.performClick() } }
	}
	if (media.type == BaseItemKind.MOVIE || media.type == BaseItemKind.SERIES) {
		val summary = view?.findViewById<org.jellyfin.androidtv.ui.ExpandableTextView>(R.id.fdSummaryText)
		if (summary != null && !summary.text.isNullOrBlank()) {
			action(R.string.full_synopsis, R.drawable.wave_info) { summary.performClick() }
		}
	}
	heading(R.string.detail_manage)
	favButton?.let {
		val label = if (it.isActivated) R.string.lbl_remove_favorite else R.string.lbl_add_favorite
		action(label, R.drawable.movie_detail_favorite) { it.performClick() }.isActivated = it.isActivated
	}
	if (media.type == BaseItemKind.MOVIE || media.type == BaseItemKind.SERIES) {
		action(R.string.detail_manage, R.drawable.wave_star) { personalActions(media) }.text = "Lists & rating"
	}
	goToSeriesButton?.let { action(R.string.lbl_goto_series, R.drawable.btr_nav_series) { it.performClick() } }
	mWatchedToggleButton?.let {
		val label = if (it.isActivated) R.string.movie_mark_unwatched else R.string.mark_watched
		action(label, if (it.isActivated) R.drawable.ic_unwatch else R.drawable.ic_watch) { it.performClick() }
	}
	val title = media.name.orEmpty()
	val privateActions = mutableListOf<Button>()
	myListAction(media) { saved, toggle ->
		privateActions += action(if (saved) R.string.detail_list_remove else R.string.detail_list_add,
			if (saved) R.drawable.wave_check else R.drawable.wave_plus, callback = toggle)
	}
	if (media.type == BaseItemKind.SERIES && title.isNotBlank()) {
		val link = action(R.string.detail_check_seasons, R.drawable.btr_nav_requests) {
			val tmdb = media.providerIds?.entries?.firstOrNull { it.key.equals("tmdb", true) }?.value?.toIntOrNull()
			navigationRepository.value.navigate(Destinations.requestSearch(title, tmdb))
		}
		privateActions += link
	}
	privateActions.forEach { it.isVisible = false }
	if (privateActions.isNotEmpty()) viewLifecycleOwner.lifecycleScope.launch {
		if (hasCompanionAccess() && sheet.isShowing) privateActions.forEach { it.isVisible = true }
	}
	val safe = stack.touchables.firstOrNull { it.isVisible && it.isFocusable }
	media.deletionScope()?.let { (label, _) ->
		action(label, R.drawable.btr_status_deleted, danger = true) { requestScopedDeletion(media) }
	}
	val cancel = action(R.string.lbl_cancel, R.drawable.cinema_chevron) {}
	val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) sheet.dismiss() }
	lifecycle.addObserver(observer)
	sheet.setOnDismissListener { lifecycle.removeObserver(observer) }
	sheet.show()
	sheet.window?.setLayout(334.dp(context), ViewGroup.LayoutParams.WRAP_CONTENT)
	(safe ?: cancel).requestFocus()
}
