package org.jellyfin.androidtv.ui.itemdetail

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as ComposeRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.findViewTreeCompositionContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Row
import androidx.leanback.widget.RowPresenter
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.launch
import coil3.ImageLoader
import coil3.compose.rememberAsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.InfoItem
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.databinding.ViewRowDetailsBinding
import org.jellyfin.androidtv.ui.ClockUserView
import org.jellyfin.androidtv.ui.TextUnderButton
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.composable.inforow.InfoRowDate
import org.jellyfin.androidtv.ui.home.CinemaMetadata
import org.jellyfin.androidtv.ui.home.CinemaTitle
import org.jellyfin.androidtv.ui.home.cinemaRuntime
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.ui.presentation.cinemaShelfCaption
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.dp
import org.jellyfin.androidtv.util.getActivity
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject
import android.graphics.Color as AndroidColor

// Leanback measures detached rows, sometimes including the entire horizontal cast grid.
internal fun ComposeView.prepareMovieRow(parent: ViewGroup) {
	val host = if (parent.isAttachedToWindow) parent
	else parent.context.getActivity()?.findViewById<View>(android.R.id.content) ?: parent
	setParentCompositionContext(host.findViewTreeCompositionContext())
	setViewTreeLifecycleOwner(host.findViewTreeLifecycleOwner())
	setViewTreeSavedStateRegistryOwner(host.findViewTreeSavedStateRegistryOwner())
	descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
}

/** Reuse the background service's decoded artwork, slideshow and user preference. */
fun FullDetailsFragment.showMovieBackdrop(showArtwork: Boolean) {
	val root = view ?: return
	root.findViewById<ClockUserView>(R.id.fdClock).homeButton.isVisible = false
	val film = mBaseItem.type == BaseItemKind.MOVIE || mBaseItem.type == BaseItemKind.SERIES
	root.findViewById<View>(R.id.rowsFragment).updateLayoutParams<ViewGroup.MarginLayoutParams> {
		marginEnd = if (film) 0 else 20.dp(root.context)
	}
	val backdrop = root.findViewById<ComposeView>(R.id.fdMovieBackdrop)
	backdrop.isVisible = showArtwork
	if (!backdrop.isVisible) return
	backdrop.setContent {
		val service = koinInject<BackgroundService>()
		val image by service.currentBackground.collectAsState()
		val enabled by service.enabled.collectAsState()
		val black = if (film) Color(0xff0b0b0f) else Color(0xff090909)
		val reduced = org.jellyfin.androidtv.ui.settings.SilkfinPrefs.reduceMotion(root.context)
		val reveal = remember(mBaseItem.id) { Animatable(if (film && !reduced) 0f else 1f) }
		LaunchedEffect(reveal) { reveal.animateTo(1f, tween(if (reduced) 0 else 280)) }
		Box(Modifier.fillMaxSize().background(black)) {
			Crossfade(if (enabled) image else null, modifier = Modifier.fillMaxSize(), animationSpec = tween(if (reduced) 0 else 260), label = "Movie backdrop") { still ->
				if (still != null) {
					Image(
						still, null, contentScale = ContentScale.Crop,
						modifier = if (film) Modifier.offset(x = 222.dp, y = (-21.5).dp).size(790.dp, 444.5.dp)
							.graphicsLayer {
								alpha = reveal.value
								scaleX = .94f + .06f * reveal.value
								scaleY = scaleX
							}
						else Modifier.offset(x = 400.dp, y = (-11).dp).size(755.dp, 425.dp),
					)
				}
			}
			// Dissolve the library poster into the landscape art without another network request.
			if (film && enabled && (reveal.isRunning || reveal.value == 0f)) {
				val api = koinInject<ApiClient>()
				val cover = remember(mBaseItem.id) {
					ImageRequest.Builder(root.context)
						.data(mBaseItem.cinemaCardImage(false)?.getUrl(api, maxWidth = 510))
						.networkCachePolicy(CachePolicy.DISABLED)
						.build()
				}
				Image(rememberAsyncImagePainter(cover, koinInject<ImageLoader>()), null,
					Modifier.offset(578.dp, 44.dp).size(167.dp, 250.dp).graphicsLayer {
						alpha = 1f - reveal.value
						scaleX = 1f + .2f * reveal.value
						scaleY = scaleX
					}.clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
			}
			if (film) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
				0f to Color(0xa5100f20), .2f to Color.Transparent,
			)).background(Brush.horizontalGradient(
				0f to Color(0xff0e0d14), .232f to Color(0xff11101b), .31f to Color(0xe312101e),
				.42f to Color(0x96131123), .51f to Color(0x4712101e), .65f to Color.Transparent,
			)).background(Brush.verticalGradient(
				.42f to Color.Transparent, .56f to Color(0x730f0d16), .65f to Color(0xd90e0d14), .74f to black,
			)).background(Brush.horizontalGradient(
				.11f to Color.Transparent, .44f to Color(0x40100e1b), .6f to Color.Transparent,
			))) else Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
				0f to black, .417f to Color(0xff171614), .57f to Color.Transparent,
			)).background(Brush.verticalGradient(
				0f to black.copy(alpha = .21f), .22f to Color.Transparent, .42f to Color.Transparent,
				.63f to black.copy(alpha = .66f), .74f to black,
			)))
		}
	}
}

internal fun ViewRowDetailsBinding.bindMovie(row: MyDetailsOverviewRow, navigation: NavigationRepository) {
	val context = root.context
	val movie = row.movieTabs != null || row.item.type == BaseItemKind.MOVIE
	val inset = (if (movie) 47 else 51).dp(context)
	root.updatePadding(left = inset, right = inset)
	root.minimumHeight = 378.dp(context)
	fdMovieTabs.isVisible = movie
	if (movie) {
		val column = fdMovieHeader.parent as LinearLayout
		column.updatePadding(top = 79.dp(context))
		fdMovieBack.setImageResource(R.drawable.wave_back)
		fdMovieBack.rotation = 0f
		fdMovieBack.updateLayoutParams<FrameLayout.LayoutParams> {
			width = 33.dp(context)
			height = width
			marginStart = (-3).dp(context)
			topMargin = 21.dp(context)
		}
		if (column.indexOfChild(fdMovieCredit) > column.indexOfChild(fdActions)) {
			column.removeView(fdMovieCredit)
			column.addView(fdMovieCredit, column.indexOfChild(fdActions))
		}
		fdMovieCredit.textSize = 12f
		fdMovieCredit.includeFontPadding = false
		fdMovieCredit.updateLayoutParams<LinearLayout.LayoutParams> { topMargin = 12.dp(context) }
		row.movieTabs?.attach(this, row)
	}
	fdGenreRow.isVisible = false
	fdMainInfoRow.isVisible = false
	fdTitle.isVisible = false
	facts.isVisible = false
	fdMovieBack.isVisible = true
	fdMovieBack.setOnClickListener {
		if (!navigation.goBack()) navigation.reset(clearHistory = true)
	}

	val item = row.item
	val source = item.mediaSources?.getOrNull(row.selectedMediaSourceIndex)
	fdMovieHeader.isVisible = true
	fdMovieHeader.setContent {
		JellyfinTheme {
			Column(Modifier.fillMaxWidth()) {
				if (item.type == BaseItemKind.EPISODE || item.type == BaseItemKind.PERSON || item.type == BaseItemKind.SEASON) {
					Column(Modifier.size(405.dp, 80.dp), verticalArrangement = Arrangement.Center) {
						item.detailEyebrow()?.let { title ->
							Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xffc7c6c5),
								letterSpacing = .3.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
							Spacer(Modifier.height(5.dp))
						}
						val name = item.name.orEmpty()
						val size = when {
							name.length > 23 -> 23
							name.length > 15 -> 30
							else -> 38
						}
						Text(name, fontSize = size.sp, color = CinemaIvory, fontWeight = FontWeight.Bold,
							lineHeight = (size + 2).sp, letterSpacing = (-.7).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
					}
				} else CinemaTitle(item.name.orEmpty(), item, if (movie) Modifier.size(366.5.dp, 55.dp) else Modifier.size(379.dp, 80.dp))
				Spacer(Modifier.height(if (movie) 17.5.dp else 16.dp))
				if (item.type == BaseItemKind.PERSON) {
					Box(Modifier.height(20.dp)) { InfoRowDate(item) }
				} else Box(
					if (item.type == BaseItemKind.SERIES) Modifier.heightIn(min = 20.dp) else Modifier,
					contentAlignment = Alignment.CenterStart,
				) {
					CinemaMetadata(
						if (source != null && row.selectedMediaSourceIndex != 0) item.copy(mediaSources = listOf(source)) else item,
						details = true, focusedEpisode = row.movieTabs?.episodeHeader,
					)
				}
			}
		}
	}
	// Keep the gap above both lines. Baseline alignment in the bottom-aligned
	// Read More row can otherwise move a child’s top margin below its text.
	(fdSummaryText.parent as LinearLayout).apply {
		isBaselineAligned = !movie
		updateLayoutParams<LinearLayout.LayoutParams> { topMargin = if (movie) 14.dp(context) else 0 }
	}
	fdSummaryText.apply {
		maxWidth = (if (movie) 408 else 350).dp(context)
		maxLines = if (item.type == BaseItemKind.PERSON) 4 else 2
		if (movie) {
			textSize = 14.5f
			letterSpacing = -.016f
			minLines = 2
			setLineSpacing(3.dp(context).toFloat(), 1f)
			setTextColor(AndroidColor.rgb(237, 238, 241))
		} else letterSpacing = -.01f
		includeFontPadding = false
		updateLayoutParams<LinearLayout.LayoutParams> { topMargin = if (movie) 0 else 11.dp(context) }
	}
	fdReadMore.setText(if (item.type == BaseItemKind.PERSON) R.string.cinema_biography else R.string.detail_read_more)
	fdReadMore.setOnClickListener { fdSummaryText.performClick() }
	fdReadMore.isFocusable = false
	fdReadMore.alpha = if (movie && !fdSummaryText.isFocused) 0f else 1f
	fdSummaryText.setOnFocusChangeListener { _, focused ->
		if (movie) fdReadMore.alpha = if (focused) 1f else 0f
		fdReadMore.paint.isUnderlineText = focused
		fdReadMore.invalidate()
	}
	fdActions.updateLayoutParams<LinearLayout.LayoutParams> { topMargin = 17.dp(context) }
	bindCredits(row)
	val director = row.item.people?.firstOrNull { it.type == PersonKind.DIRECTOR && !it.name.isNullOrBlank() }
	if (row.item.type == BaseItemKind.MOVIE && director != null) {
		// Let the primary action take initial focus before enabling the shortcut above it.
		fdMovieCredit.setOnClickListener { navigation.navigate(Destinations.itemDetails(director.id)) }
		fdMovieCredit.isFocusable = false
		fdMovieCredit.post { fdMovieCredit.isFocusable = true }
		fdMovieCredit.setOnFocusChangeListener { _, focused ->
			fdMovieCredit.paint.isUnderlineText = focused
			fdMovieCredit.setTextColor(if (focused) AndroidColor.rgb(251, 220, 159) else AndroidColor.rgb(249, 248, 243))
			fdMovieCredit.invalidate()
		}
	}
}

@Composable
internal fun FocusedEpisodeMetadata(item: BaseItemDto, scores: DetailScores) {
	val duration = cinemaRuntime(item.runTimeTicks?.ticks?.inWholeSeconds?.let { (it + 30) / 60 })
	ComposeRow(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.5.dp)) {
		Text(item.detailNumber() ?: "Episode", color = CinemaIvory, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
		if (!SilkfinPrefs.hideEpisode(LocalContext.current, item)) RatingBadges(scores)
		if (duration != null) Text(duration, color = Color(0xffc7c6c5), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
	}
}

internal fun ViewRowDetailsBinding.bindCredits(row: MyDetailsOverviewRow, endTime: String? = null) {
	val credits = buildList {
		if (row.item.type == BaseItemKind.EPISODE) {
			row.infoItem3?.let { add(if (endTime != null) it.copy(value = endTime) else it) }
			val source = row.item.mediaSources?.getOrNull(row.selectedMediaSourceIndex)
			val tracks = source?.mediaStreams.orEmpty().filter { it.type == MediaStreamType.AUDIO }
			val audio = tracks.firstOrNull { it.index == source?.defaultAudioStreamIndex } ?: tracks.firstOrNull()
			val format = listOfNotNull(audio?.codec?.uppercase(), audio?.channelLayout).joinToString(" ")
			if (format.isNotBlank()) add(InfoItem(root.context.getString(R.string.playback_info_audio_title), format))
		}
		row.infoItem1?.let { add(it) }
	}
	val history = row.item.viewingHistory()
	fdMovieCredit.isVisible = credits.isNotEmpty() || history != null
	fdMovieCredit.text = buildSpannedString {
		credits.forEachIndexed { index, credit ->
			if (index > 0) append("     ")
			if (row.item.type == BaseItemKind.SERIES) {
				append(if (credit.value == "1") "1 season available" else "${credit.value} seasons available")
				return@forEachIndexed
			}
			color(AndroidColor.rgb(193, 190, 203)) { append(credit.label) }
			append("  ")
			if (row.item.type == BaseItemKind.MOVIE) bold { append(credit.value) } else append(credit.value)
		}
		if (history != null) {
			if (credits.isNotEmpty()) append("     ")
			color(AndroidColor.rgb(193, 190, 203)) { append(history) }
		}
	}
}

/** Retain TextUnderButton's activation state, listener and content description. */
private fun TextUnderButton.styleMovieAction(@DrawableRes icon: Int, labelled: Boolean = false, film: Boolean = false) {
	val button = binding.root
	val diameter = (if (film) 38 else 36).dp(context)
	button.setBackgroundResource(if (film) R.drawable.movie_tab_action else R.drawable.movie_detail_action)
	button.minimumWidth = if (labelled) (if (film) 92 else 106).dp(context) else diameter
	val inset = if (labelled) (if (film) 18 else 15).dp(context) else 0
	button.setPadding(inset, 0, inset, 0)
	button.updateLayoutParams<ViewGroup.MarginLayoutParams> {
		width = if (labelled) ViewGroup.LayoutParams.WRAP_CONTENT else diameter
		height = diameter
		marginEnd = 9.dp(context)
	}
	setIcon(icon)
	setPadding(0)
	binding.imageButton.updateLayoutParams<LinearLayout.LayoutParams> {
		width = (if (labelled && !film) 15 else 17).dp(context)
		height = width
	}
	if (film) {
		binding.label.maxWidth = 280.dp(context)
		binding.label.maxLines = 1
		binding.label.textSize = 14f
		binding.label.letterSpacing = -.03f
		binding.label.updateLayoutParams<LinearLayout.LayoutParams> { marginStart = 7.dp(context) }
	}
	binding.label.isVisible = labelled
	if (!labelled) setOnFocusChangeListener { _, focused ->
		binding.label.isVisible = focused
		val padding = if (focused) 13.dp(context) else 0
		button.setPadding(padding, 0, padding, 0)
		button.updateLayoutParams<ViewGroup.MarginLayoutParams> {
			width = if (focused) ViewGroup.LayoutParams.WRAP_CONTENT else diameter
		}
	}
}

fun FullDetailsFragment.styleMovieActions() {
	val film = mBaseItem.type == BaseItemKind.MOVIE || mBaseItem.type == BaseItemKind.SERIES
	playButton?.styleMovieAction(R.drawable.wave_play, labelled = true, film = film)
	mResumeButton?.styleMovieAction(R.drawable.wave_play, labelled = true, film = film)
	moreButton.setLabel(getString(R.string.detail_more))
	trailerButton?.setLabel(getString(R.string.detail_trailer))
	updateFavoriteLabel()
	trailerButton?.styleMovieAction(R.drawable.wave_trailer, labelled = film, film = film)
	favButton?.styleMovieAction(R.drawable.movie_detail_favorite, film = film)
	moreButton.styleMovieAction(R.drawable.wave_dots, film = film)
}

fun FullDetailsFragment.updateMovieActions() {
	val resume = mResumeButton?.isVisible == true
	playButton?.isVisible = !resume
	mVersionsButton?.isVisible = false
	mWatchedToggleButton?.isVisible = false
	mPrevButton?.isVisible = false
	goToSeriesButton?.isVisible = false
	shuffleButton?.isVisible = false
	moreButton.isVisible = (resume && playButton != null) || mVersionsButton != null || goToSeriesButton != null ||
		shuffleButton != null || mWatchedToggleButton != null || mBaseItem.canDelete == true ||
		mBaseItem.type == BaseItemKind.MOVIE || mBaseItem.type == BaseItemKind.SERIES
}

fun BaseItemDto.usesCinemaDetails() = when (type) {
	BaseItemKind.MOVIE, BaseItemKind.PERSON, BaseItemKind.SERIES, BaseItemKind.SEASON, BaseItemKind.EPISODE -> true
	else -> false
}

internal fun BaseItemDto.detailNumber() = listOfNotNull(
	parentIndexNumber?.let { "S$it" }, indexNumber?.let { "E$it" },
).joinToString(" ").ifBlank { null }

internal fun BaseItemDto.detailEyebrow() = when (type) {
	BaseItemKind.EPISODE -> listOfNotNull(seriesName?.takeIf(String::isNotBlank), detailNumber()).joinToString("  ·  ").ifBlank { null }
	BaseItemKind.SEASON -> seriesName
	BaseItemKind.PERSON -> listOfNotNull(
		if (overview.isNullOrBlank()) "Cast & crew" else "Biography",
		productionLocations?.firstOrNull { it.isNotBlank() },
	).joinToString("  ·  ")
	else -> null
}

internal fun FullDetailsFragment.updateFavoriteLabel() {
	favButton?.let {
		it.setLabel(getString(if (it.isActivated) R.string.lbl_remove_favorite else R.string.lbl_add_favorite))
		it.binding.label.isVisible = it.isFocused
	}
}

fun FullDetailsFragment.loadNextUpLabel() {
	val series = mBaseItem.id
	viewLifecycleOwner.lifecycleScope.launch {
		val next = getNextUpEpisode()
		if (series == mBaseItem.id) applyNextUpLabel(next)
	}
}

internal fun FullDetailsFragment.applyNextUpLabel(next: BaseItemDto?) {
	val resume = mResumeButton ?: return
	val originalPlay = playButton ?: return
	val moveFocus = originalPlay.hasFocus() || resume.hasFocus()
	val position = next?.userData?.playbackPositionTicks ?: 0L
	seriesNextEpisode = next
	resume.isVisible = next != null && (mBaseItem.userData?.played != true || position > 0L)
	if (next != null) {
		val duration = next.runTimeTicks ?: 0L
		val action = if (position > 0L) R.string.series_resume else R.string.detail_play_next
		val label = next.detailNumber()?.let { getString(action, it) } ?: getString(R.string.lbl_play_next_up)
		resume.setLabel(cinemaShelfCaption(label, duration, if (duration > 0) position.toFloat() / duration else 0f))
	}
	updateMovieActions()
	if (moveFocus) (if (resume.isVisible) resume else originalPlay).requestFocus()
}

fun FullDetailsFragment.updateFocusedShelf(holder: RowPresenter.ViewHolder?, row: Row?, selected: Any?) {
	val shade = view?.findViewById<View>(R.id.fdShelfShade) ?: return
	val shelf = row as? ListRow
	val dim = shelf != null
	if (shade.isSelected != dim) {
		shade.isSelected = dim
		shade.animate().alpha(if (dim) 1f else 0f).setDuration(180).start()
	}
	val media = (selected as? BaseRowItem)?.baseItem ?: return
	val header = holder?.headerViewHolder?.view as? TextView ?: return
	val detail = when {
		mBaseItem.type == BaseItemKind.PERSON ->
			listOfNotNull(
				media.seriesName, media.detailNumber(), media.name, media.productionYear?.toString(),
				media.people?.firstOrNull { it.id == mBaseItem.id }?.role?.takeIf(String::isNotBlank),
			).joinToString("  ·  ")
		media.type == BaseItemKind.SEASON -> {
			val total = media.childCount?.takeIf { it > 0 }
			val unwatched = media.userData?.unplayedItemCount?.takeIf { it >= 0 && (total == null || it <= total) }
			listOfNotNull(
				media.name, unwatched?.let { getString(R.string.detail_unwatched, it) },
				total?.let { resources.getQuantityString(R.plurals.episodes, it, it) },
			).joinToString("  ·  ")
		}
		else -> return
	}
	header.text = listOfNotNull(shelf?.headerItem?.name, detail).joinToString("    /    ")
}
