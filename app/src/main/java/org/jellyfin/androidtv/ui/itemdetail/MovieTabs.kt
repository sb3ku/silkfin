package org.jellyfin.androidtv.ui.itemdetail

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.res.ResourcesCompat
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.ClassPresenterSelector
import androidx.leanback.widget.ItemBridgeAdapter
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ObjectAdapter
import androidx.leanback.widget.Row
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.TextUnderButton
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.databinding.MovieTabsBinding
import org.jellyfin.androidtv.databinding.ViewRowDetailsBinding
import org.jellyfin.androidtv.ui.home.cinemaRange
import org.jellyfin.androidtv.ui.home.movieIntro
import org.jellyfin.androidtv.ui.itemhandling.BaseItemPersonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.requests.RequestsClient
import org.jellyfin.androidtv.ui.requests.SeasonEpisode
import org.jellyfin.androidtv.ui.requests.SeasonPremiere
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.util.dp
import org.jellyfin.androidtv.util.stripHtml
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

// FullDetailsFragment keeps this small value across detaching and reattaching its view.
// Never retain a grid or a view holder after opening a person, another film or a chapter.
class MovieTabSelection {
	var section: Long? = null
		private set
	var card = 0
	var restoreCard = false
	internal var seasonId: UUID? = null
		private set
	private var episodeId: UUID? = null
	private var notice: Int? = null

	internal fun chooseSeason(id: UUID) {
		if (seasonId == id) return
		seasonId = id
		episodeId = null
		notice = null
		restoreCard = false
		card = 0
	}

	internal fun rememberEpisode(season: UUID, item: Any?) {
		seasonId = season
		episodeId = (item as? BaseRowItem)?.itemId
		notice = (item as? EpisodeNotice)?.start
	}

	// Guide notices are inserted after playback rows arrive. Positions alone go stale.
	internal fun episodePosition(cards: List<Any>, next: BaseItemDto?): Int {
		if (notice != null) {
			val gap = cards.indexOfFirst { it is EpisodeNotice && it.start == notice }
			if (gap >= 0) return gap
		}
		for (target in listOfNotNull(episodeId, next?.id)) {
			val match = cards.indexOfFirst { it is BaseRowItem && it.itemId == target }
			if (match >= 0) return match
		}
		return cards.indexOfFirst { it is BaseRowItem }.coerceAtLeast(0)
	}

	fun select(id: Long) {
		if (section == id) return
		section = id
		card = 0
		restoreCard = false
	}
}

private const val EPISODES = -5L
private const val CAST = 1L
private const val CHAPTERS = 2L
private const val SIMILAR = 5L
private const val DETAILS = -2L
private const val EXTRAS = -3L
private const val TIMELINE = -4L

internal fun movieTabOrder(id: Long) = when (id) {
	CAST -> 0
	CHAPTERS -> 1
	SIMILAR -> 2
	DETAILS -> 3
	EXTRAS -> 4
	TIMELINE -> 5
	else -> 6 // Additional parts, all seasons and optional media stream diagnostics.
}

private class Tab(val id: Long, val label: String, var items: ObjectAdapter?, var season: BaseItemDto? = null) {
	// Keep non-playable notices out of the media adapter and playback queue.
	var episodeSource: ItemRowAdapter? = null
	var guidePending = false
}

internal fun videoFormats(range: VideoRangeType?) = when (range) {
	VideoRangeType.DOVI_WITH_HDR10 -> "Dolby Vision / HDR10"
	VideoRangeType.DOVI_WITH_HDR10_PLUS, VideoRangeType.DOVI_WITH_ELHDR10_PLUS -> "Dolby Vision / HDR10+"
	VideoRangeType.DOVI_WITH_HLG -> "Dolby Vision / HLG"
	VideoRangeType.SDR -> "SDR"
	else -> cinemaRange(range)
}

internal fun formatMbps(bits: Int?) = bits?.takeIf { it > 0 }?.let {
	String.format(Locale.ENGLISH, "%.1f Mbps", it / 1_000_000.0)
}

// Reuse the server-backed adapters and the existing item launcher so chapter starts,
// long presses, playback permissions and returning from a cast detail page still work.
class MovieTabs @JvmOverloads constructor(
	private val host: FullDetailsFragment,
	rows: MutableObjectAdapter<Row>,
	private val selection: MovieTabSelection,
	private val seasons: List<BaseItemDto> = emptyList(),
) {
	private val api by host.inject<ApiClient>()
	private val refresh by host.inject<DataRefreshService>()
	private val episodePresenter by lazy { EpisodePresenter() }
	private var focusedEpisode by mutableStateOf<BaseItemDto?>(null)
	// Only the header observes scores. Loading them must not rebind the episode strip.
	private val episodeRatings = mutableStateMapOf<UUID, DetailScores>()
	internal val episodeHeader get() = focusedEpisode?.let { it to (episodeRatings[it.id] ?: it.episodeScores(emptyList(), emptyMap())) }
	private var reloadSeason: (() -> Unit)? = null
	private val companionClient by lazy {
		host.viewLifecycleOwner.lifecycleScope.async(start = CoroutineStart.LAZY) {
			val sessions by host.inject<SessionRepository>()
			val users by host.inject<UserRepository>()
			val session = sessions.currentSession.value ?: return@async null
			val user = users.currentUser.value ?: return@async null
			if (user.id != session.userId || user.policy?.isAdministrator != true ||
				SilkfinPrefs.kids(host.requireContext())) return@async null
			try {
				val client = RequestsClient(api, sessions, session)
				client.takeIf { it.available() && it.libraryTools }
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (_: Exception) { null }
		}
	}

	fun refreshEpisodes() = reloadSeason?.invoke()

	private val episodesTab = seasons.startingSeason(selection.seasonId, host.seriesNextEpisode)?.let {
		Tab(EPISODES, host.getString(R.string.lbl_episodes), null, it)
	}
	private val tabs = listOfNotNull(episodesTab) + buildList {
		rows.filterIsInstance<ListRow>().forEachIndexed { index, row ->
			val header = row.headerItem ?: return@forEachIndexed
			if (row.adapter is ItemRowAdapter || (host.mBaseItem.type == BaseItemKind.MOVIE && row.adapter.size() > 0)) {
				val id = header.id.takeIf { it >= 0 } ?: (100L + index)
				val label = if (id == SIMILAR && host.mBaseItem.type == BaseItemKind.SERIES)
					host.getString(R.string.series_similar) else header.name.orEmpty()
				add(Tab(id, label, row.adapter))
			}
		}
		add(Tab(DETAILS, host.getString(R.string.movie_tab_details), null))
		val item = host.mBaseItem
		if ((item.localTrailerCount ?: 0) > 0 || (item.specialFeatureCount ?: 0) > 0 || !item.remoteTrailers.isNullOrEmpty()) {
			add(Tab(EXTRAS, host.getString(R.string.cinema_details_extras), ArrayObjectAdapter(FeaturePresenter())))
		}
		val timeline = ClassPresenterSelector().apply {
			addClassPresenter(Franchise::class.java, FranchisePresenter())
			addClassPresenter(DetailFeature::class.java, FeaturePresenter())
		}
		add(Tab(TIMELINE, host.getString(R.string.cinema_details_timeline), ArrayObjectAdapter(timeline)))
	}.sortedBy { movieTabOrder(it.id) }

	fun attach(overview: ViewRowDetailsBinding, row: MyDetailsOverviewRow) {
		val container = overview.fdMovieTabs
		val context = container.context
		container.isVisible = true
		if (container.childCount != 0) {
			MovieTabsBinding.bind(container.getChildAt(0)).filmInfo.text = details(row)
			return
		}
		val ui = MovieTabsBinding.inflate(LayoutInflater.from(context), container, true)
		ui.filmInfo.text = details(row)
		val grid = ui.cards
		grid.setHorizontalSpacing((12.5f * context.resources.displayMetrics.density).toInt())
		grid.setNumRows(1)
		grid.itemAnimator = null

		val bridge = ItemBridgeAdapter()
		var current: Tab? = null
		var load: Job? = null
		var failed = false
		var enterWhenLoaded = false
		fun currentButton() = current?.let { ui.tabRow.getChildAt(tabs.indexOf(it)) }
		fun focusCard(): Boolean = grid.layoutManager?.findViewByPosition(grid.selectedPosition)?.requestFocus() == true || grid.requestFocus()
		fun enterSection(): Boolean {
			if (current?.season != null && current?.items == null) {
				enterWhenLoaded = true
				if (failed) reloadSeason?.invoke()
				return true
			}
			if (ui.filmInfo.isVisible) return ui.filmInfo.requestFocus()
			return bridge.itemCount > 0 && focusCard()
		}
		fun updateVisibility() {
			val populated = current?.items != null && bridge.itemCount > 0
			grid.isVisible = populated
			val season = current?.season != null
			ui.noResults.isVisible = (season || current?.items != null) && !populated
			ui.noResults.setText(when {
				!season -> R.string.movie_tab_unavailable
				failed -> R.string.series_episodes_error
				current?.items == null -> R.string.series_episodes_loading
				else -> R.string.series_no_episodes
			})
			ui.filmInfo.isVisible = !season && current?.items == null
			if (selection.restoreCard && populated) {
				if (!season) grid.selectedPosition = selection.card.coerceIn(0, bridge.itemCount - 1)
				grid.post {
					if (selection.restoreCard && grid.isAttachedToWindow && focusCard()) {
						selection.restoreCard = false
					}
				}
			}
		}

		fun fetchSeason(tab: Tab) {
			val season = tab.season ?: return
			load?.cancel()
			failed = false
			updateVisibility()
			load = host.viewLifecycleOwner.lifecycleScope.launch {
				val episodes = try {
					withContext(Dispatchers.IO) {
						api.tvShowsApi.getEpisodes(
							seriesId = row.item.id, seasonId = season.id, enableUserData = true,
							fields = ItemRepository.browseFields + ItemFields.TAGS + ItemFields.PROVIDER_IDS,
						).content.items
					}
				} catch (error: ApiClientException) {
					Timber.w(error, "Unable to load episodes")
					failed = true
					updateVisibility()
					return@launch
				}
				if (tab !== current || tab.season?.id != season.id || host.mBaseItem.id != row.item.id) return@launch
				val available = episodes.filter { it.locationType != LocationType.VIRTUAL }
				val source = ItemRowAdapter(context, available, episodePresenter, null, true)
				source.Retrieve()
				tab.episodeSource = source
				val display = MutableObjectAdapter<Any>(episodePresenter)
				fun render(schedule: List<SeasonEpisode>, review: Boolean, premiere: SeasonPremiere? = null) {
					val gaps = episodeNotices(season.indexNumber, episodes, schedule, LocalDate.now(), review, premiere)
					val cards = source.toMutableList()
					for (gap in gaps) {
						val index = cards.indexOfFirst { ((it as? BaseRowItem)?.baseItem?.indexNumber ?: 0) > gap.start }
						if (index < 0) cards.add(gap) else cards.add(index, gap)
					}
					val target = selection.episodePosition(cards, host.seriesNextEpisode)
					display.replaceAll(cards)
					if (tab.items !== display) {
						tab.items = display
						bridge.setAdapter(display)
					}
					if (cards.isNotEmpty()) grid.selectedPosition = target
					updateVisibility()
					if (enterWhenLoaded && cards.isNotEmpty()) grid.post {
						if (tab === current && tab.items === display && currentButton()?.hasFocus() == true) focusCard()
						enterWhenLoaded = false
					}
				}
				render(emptyList(), false)
				// Bind real episodes immediately. Metadata never blocks local playback.
				tab.guidePending = true
				try {
					delay(275)
					val client = companionClient.await() ?: return@launch
					val matches = available.filter {
						it.type == BaseItemKind.EPISODE && it.seriesId == row.item.id && it.seasonId == season.id &&
							it.parentIndexNumber == season.indexNumber
					}
					var guide = emptyList<SeasonEpisode>()
					var imdb = emptyMap<String, Double>()
					fun updateRatings() {
						if (current !== tab || tab.items !== display || host.mBaseItem.id != row.item.id || matches.isEmpty()) return
						episodeRatings.putAll(client.rememberEpisodes(matches, guide, imdb))
					}
					// IMDb uses episode IDs and works even when the show has no TMDB guide.
					val ratings = launch {
						try {
							if (matches.isNotEmpty()) {
								imdb = client.imdbScores(matches)
								if (imdb.isNotEmpty()) updateRatings()
							}
						} catch (cancelled: CancellationException) {
							throw cancelled
						} catch (_: Exception) {
							Timber.d("Optional episode IMDb scores unavailable")
						}
					}
					try {
						val number = season.indexNumber?.takeIf { it > 0 } ?: return@launch
						val show = row.item.tmdbNumber() ?: return@launch
						val year = row.item.productionYear ?: return@launch
						val preview = client.seasonPreview(show, year) ?: return@launch
						val latestSeason = seasons.mapNotNull { it.indexNumber }.maxOrNull()
						val premiere = preview.upcomingSeasons.firstOrNull { it.number > number && number == latestSeason }
						guide = client.episodes(show, number)
						if (current === tab && tab.items === display && host.mBaseItem.id == row.item.id) {
							render(guide, true, premiere)
							if (guide.isNotEmpty()) updateRatings()
						}
					} finally {
						ratings.join()
					}
				} catch (cancelled: CancellationException) {
					throw cancelled
				} catch (_: Exception) {
					Timber.d("Optional episode guide unavailable")
				} finally {
					if (current === tab && tab.items === display) tab.guidePending = false
				}
			}
		}

		reloadSeason = {
			if (current !== episodesTab) episodesTab?.items = null
			current?.let { fetchSeason(it) }
		}

		val observer = object : ObjectAdapter.DataObserver() {
			override fun onChanged() { grid.post { updateVisibility() } }
		}
		bridge.setAdapterListener(object : ItemBridgeAdapter.AdapterListener() {
			override fun onCreate(holder: ItemBridgeAdapter.ViewHolder) {
				val card = holder.itemView
				val presenterFocus = card.onFocusChangeListener
				var seriesSummary: CharSequence? = null
				var summaryVisible = false
				var seriesCredit: CharSequence? = null
				var creditVisibility = View.GONE
				card.setOnFocusChangeListener { view, hasFocus ->
					presenterFocus?.onFocusChange(view, hasFocus)
					if (hasFocus) {
						host.mCurrentItem = holder.item as? BaseRowItem
						selection.card = holder.bindingAdapterPosition.coerceAtLeast(0)
						current?.season?.let { selection.rememberEpisode(it.id, holder.item) }
						val person = (holder.item as? BaseItemPersonBaseRowItem)?.person
						val episode = host.mCurrentItem?.baseItem
						if (person != null || episode?.type == BaseItemKind.EPISODE) {
							seriesCredit = overview.fdMovieCredit.text
							creditVisibility = overview.fdMovieCredit.visibility
							overview.fdMovieCredit.isVisible = true
						}
						if (person != null) overview.fdMovieCredit.text = person.fullCredit()
						if (row.item.type == BaseItemKind.SERIES && episode?.type == BaseItemKind.EPISODE) {
							focusedEpisode = episode
							summaryVisible = overview.fdSummaryText.isVisible
							seriesSummary = overview.fdSummaryText.text
							val hidden = SilkfinPrefs.hideEpisode(context, episode)
							overview.fdMovieCredit.text = listOfNotNull(
								if (hidden) "Unwatched episode" else episode.name, episode.viewingHistory(),
							).joinToString("   ·   ")
							episode.overview?.takeIf { !hidden && it.isNotBlank() }?.let {
								overview.fdSummaryText.isVisible = true
								overview.fdSummaryText.text = movieIntro(null, null, it.stripHtml())
							}
						}
					} else {
						if (focusedEpisode?.id == (holder.item as? BaseRowItem)?.itemId) focusedEpisode = null
						if (host.mCurrentItem === holder.item) host.mCurrentItem = null
						seriesCredit?.let {
							overview.fdMovieCredit.text = it
							overview.fdMovieCredit.visibility = creditVisibility
						}
						seriesSummary?.let {
							overview.fdSummaryText.text = it
							overview.fdSummaryText.isVisible = summaryVisible
						}
						seriesCredit = null
						seriesSummary = null
					}
				}
			}

			override fun onBind(holder: ItemBridgeAdapter.ViewHolder) {
				val gap = holder.item as? EpisodeNotice
				if (gap != null) {
					holder.itemView.setOnClickListener {
						val name = row.item.name
						val id = row.item.tmdbNumber()
						if (gap.review && !name.isNullOrBlank() && id != null && !SilkfinPrefs.kids(context)) {
							selection.restoreCard = true
							host.navigationRepository.value.navigate(Destinations.requestSearch(name, id))
						} else Toast.makeText(context, gap.episodes + "  ·  " + gap.caption, Toast.LENGTH_SHORT).show()
					}
					return
				}
				val franchise = holder.item as? Franchise
				if (franchise != null) {
					holder.itemView.setOnClickListener {
						host.showFranchise(container, franchise) { selection.restoreCard = true }
					}
					return
				}
				val feature = holder.item as? DetailFeature
				if (feature != null) {
					holder.itemView.setOnClickListener {
						if (feature.number != null && feature.item.id == row.item.id) {
							overview.fdButtonRow.requestFocus()
						} else {
							selection.restoreCard = true
							host.openFeature(feature)
						}
					}
					return
				}
				val item = holder.item as? BaseRowItem ?: return
				val adapter = current?.episodeSource ?: current?.items as? ItemRowAdapter ?: return
				holder.itemView.setOnClickListener {
					selection.restoreCard = true
					host.openMovieCard(item, adapter)
				}
			}

			override fun onUnbind(holder: ItemBridgeAdapter.ViewHolder) {
				if (focusedEpisode?.id == (holder.item as? BaseRowItem)?.itemId) focusedEpisode = null
				holder.itemView.setOnClickListener(null)
			}
		})
		grid.adapter = bridge

		fun activate(tab: Tab) {
			if (current != tab) {
				// Reload an incomplete guide if focus returns to this season.
				current?.takeIf { it.guidePending }?.items = null
				load?.cancel()
				failed = false
				enterWhenLoaded = false
				selection.select(tab.id)
				current?.takeIf { it.season == null }?.items?.unregisterObserver(observer)
				current = tab
				bridge.setAdapter(tab.items)
				if (tab.season == null) tab.items?.registerObserver(observer)
				else if (tab.items == null) fetchSeason(tab)
				if ((!selection.restoreCard || tab.season != null) && bridge.itemCount > 0) {
					val cards = tab.items as? MutableObjectAdapter<*>
					grid.selectedPosition = if (tab.season != null && cards != null)
						selection.episodePosition(cards.toList(), host.seriesNextEpisode) else 0
				}
				updateVisibility()
			}
			val selectedButton = currentButton()
			ui.tabRow.children.forEach { child ->
				val active = child === selectedButton
				child.isSelected = active
				(child as TextView).setTextColor(when {
					child.isFocused -> Color.rgb(16, 17, 21)
					active -> Color.rgb(249, 248, 243)
					else -> Color.rgb(170, 169, 181)
				})
				child.background = when {
					child.isFocused -> GradientDrawable().apply {
						cornerRadius = 18.dp(context).toFloat()
						setColor(Color.rgb(249, 248, 243))
					}
					active -> context.getDrawable(R.drawable.movie_tab_active)
					else -> null
				}
			}
		}

		tabs.forEachIndexed { index, tab ->
			val label = TextView(context).apply {
				id = View.generateViewId()
				text = tab.label
				isFocusable = true
				isFocusableInTouchMode = true
				typeface = ResourcesCompat.getFont(context, R.font.inter_600)
				textSize = 15f
				letterSpacing = -.027f
				includeFontPadding = false
				setSingleLine()
				gravity = Gravity.CENTER
				val inset = 9.dp(context)
				setPadding(inset, 0, inset, 0)
				setOnFocusChangeListener { _, hasFocus ->
					if (hasFocus) {
						focusedEpisode = null
						host.mCurrentItem = null
						selection.restoreCard = false
						activate(tab)
					} else current?.let { activate(it) }
				}
				setOnClickListener {
					activate(tab)
					enterSection()
				}
				setOnKeyListener { _, code, event ->
					event.action == KeyEvent.ACTION_DOWN && when (code) {
						KeyEvent.KEYCODE_DPAD_DOWN -> enterSection()
						KeyEvent.KEYCODE_DPAD_UP -> overview.fdButtonRow.requestFocus()
						else -> false
					}
				}
			}
			ui.tabRow.addView(label, LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
			).apply { if (index > 0) marginStart = 7.dp(context) })
		}
		episodesTab?.let { tab ->
			ui.seasonPicker.apply {
				isVisible = true
				text = tab.season?.seasonLabel()
				val arrow = context.getDrawable(R.drawable.wave_down)?.mutate()
				arrow?.setBounds(0, 0, 15.dp(context), 15.dp(context))
				setCompoundDrawablesRelative(null, null, arrow, null)
				compoundDrawableTintList = textColors
				setOnFocusChangeListener { _, focused -> if (focused) activate(tab) }
				setOnClickListener {
					activate(tab)
					val active = tab.season ?: return@setOnClickListener
					host.showSeasonPicker(seasons, active) { choice ->
						if (choice.id != active.id) {
							selection.chooseSeason(choice.id)
							text = choice.seasonLabel()
							tab.season = choice
							tab.episodeSource = null
							tab.items = null
							bridge.setAdapter(null)
							fetchSeason(tab)
						}
						currentButton()?.requestFocus()
						enterSection()
					}
				}
				setOnKeyListener { _, code, event ->
					event.action == KeyEvent.ACTION_DOWN && when (code) {
						KeyEvent.KEYCODE_DPAD_DOWN -> {
							currentButton()?.requestFocus()
							enterSection()
						}
						KeyEvent.KEYCODE_DPAD_UP -> overview.fdButtonRow.requestFocus()
						else -> false
					}
				}
			}
		}
		// Share Timeline's verified membership and refreshes. A remote-only sequel
		// should never add a shortcut or displace the current focus.
		if (row.item.type == BaseItemKind.MOVIE) {
			val timeline = tabs.first { it.id == TIMELINE }.items
			row.collectionAction = TextUnderButton.create(context, R.drawable.wave_grid,
				label = context.getString(R.string.movie_open_collection)) {
				val group = timeline?.takeIf { it.size() > 0 }?.get(0) as? Franchise ?: return@create
				if (row.item.id == host.mBaseItem.id && group.containsLibraryGroup(row.item)) {
					host.showFranchise(container, group) { selection.restoreCard = false }
				}
			}.apply {
				styleMovieAction(R.drawable.wave_grid, primary = false)
				isVisible = false
			}
		}
		fun syncCollection(adapter: ArrayObjectAdapter) {
			val group = adapter.takeIf { it.size() > 0 }?.get(0) as? Franchise
			row.collectionAction?.isVisible = group?.containsLibraryGroup(row.item) == true
		}
		// Avoid empty tabs on servers without a collection, trailer or bonus clips.
		// Never move focus as a late response arrives. Restore focus only on a return.
		tabs.forEachIndexed { index, tab ->
			if (tab.id != EXTRAS && tab.id != TIMELINE) return@forEachIndexed
			val adapter = tab.items as ArrayObjectAdapter
			val button = ui.tabRow.getChildAt(index)
			button.isVisible = selection.section == tab.id || adapter.size() > 0
			if (tab.id == TIMELINE) syncCollection(adapter)
			if (adapter.size() > 0) return@forEachIndexed
			host.viewLifecycleOwner.lifecycleScope.launch {
				val client = if (tab.id == TIMELINE && row.item.type == BaseItemKind.MOVIE && row.item.tmdbNumber() != null)
					companionClient.await() else null
				suspend fun timeline() = api.completeFranchise(row.item, api.detailTimeline(row.item), client)
				val cards = try {
					withContext(Dispatchers.IO) {
						if (tab.id == EXTRAS) api.detailExtras(context, row.item)
						else timeline()?.let { franchise ->
							val members = franchise.releaseOrder().mapIndexedNotNull { position, entry ->
								val release = entry.local ?: return@mapIndexedNotNull null
								val year = release.productionYear ?: release.premiereDate?.year
								val here = if (release.id == row.item.id) context.getString(R.string.cinema_here) else null
								DetailFeature(release, release.name.orEmpty(), listOfNotNull(year, here).joinToString("  ·  "), position + 1)
							}
							listOf(franchise) + members
						}.orEmpty()
					}
				} catch (_: ApiClientException) {
					Timber.w("Optional detail section unavailable")
					emptyList()
				}
				if (host.mBaseItem.id != row.item.id || cards.isEmpty()) return@launch
				adapter.addAll(0, cards)
				button.isVisible = true
				if (tab === current) updateVisibility()
				if (tab.id != TIMELINE) return@launch
				syncCollection(adapter)
				// The detail fragment can survive playback. Refresh completion once
				// on return, keeping the rail and its selected card in place.
				var lastPlayback = refresh.lastPlayback
				host.viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
					if (lastPlayback == refresh.lastPlayback || host.mBaseItem.id != row.item.id) return@repeatOnLifecycle
					delay(750)
					val updated = try {
						withContext(Dispatchers.IO) { timeline() }
					} catch (_: ApiClientException) { null } ?: return@repeatOnLifecycle
					lastPlayback = refresh.lastPlayback
					adapter.replace(0, updated)
					syncCollection(adapter)
				}
			}
		}
		grid.setOnKeyInterceptListener { event ->
			event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
				currentButton()?.requestFocus() == true
		}
		ui.filmInfo.setOnKeyListener { _, code, event ->
			event.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_UP && currentButton()?.requestFocus() == true
		}
		for (button in row.actions) button.setOnKeyListener { _, code, event ->
			event.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_DOWN && currentButton()?.requestFocus() == true
		}
		activate(tabs.firstOrNull { it.id == selection.section } ?: tabs.first())
		currentButton()?.let { button ->
			ui.tabRow.post {
				val scroll = ui.tabRow.parent as android.widget.HorizontalScrollView
				if (button.right > scroll.width) scroll.scrollTo(button.left - scroll.width / 2, 0)
			}
		}
	}

	private fun details(row: MyDetailsOverviewRow) = buildSpannedString {
		val item = row.item
		val source = item.mediaSources?.getOrNull(row.selectedMediaSourceIndex)
		val streams = source?.mediaStreams?.takeIf { it.isNotEmpty() } ?: item.mediaStreams.orEmpty()
		val video = streams.firstOrNull { it.type == MediaStreamType.VIDEO }
		val audio = streams.filter { it.type == MediaStreamType.AUDIO }
		val selectedAudio = audio.firstOrNull { it.index == source?.defaultAudioStreamIndex } ?: audio.firstOrNull()
		bold { append(listOfNotNull(item.name, item.productionYear?.toString(), item.genres?.joinToString(", ")?.ifBlank { null }).joinToString("   ·   ")) }
		val format = listOfNotNull(
			source?.container?.uppercase(Locale.ROOT),
			video?.width?.let { width -> video.height?.let { height -> "$width × $height" } },
			video?.codec?.uppercase(Locale.ROOT),
			videoFormats(video?.videoRangeType),
			formatMbps(source?.bitrate?.takeIf { it > 0 } ?: video?.bitRate),
			selectedAudio?.codec?.uppercase(Locale.ROOT),
			selectedAudio?.channelLayout,
			selectedAudio?.audioBadge()?.takeIf { it == "Dolby Atmos" || it == "DTS:X" },
		)
		if (format.isNotEmpty()) color(Color.rgb(197, 197, 204)) { append("\n" + format.joinToString("   ·   ")) }
		item.viewingHistory()?.let { append("\n" + it) }
		item.overview?.takeIf(String::isNotBlank)?.let { append("\n\n" + it.stripHtml()) }
	}
}
