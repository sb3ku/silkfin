// Modified for Silkfin on 2026-12-25. See CHANGES.md.
package org.jellyfin.androidtv.ui.home

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import androidx.leanback.app.RowsSupportFragment
import androidx.leanback.widget.BaseGridView
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.OnItemViewSelectedListener
import androidx.leanback.widget.Presenter
import androidx.leanback.widget.Row
import androidx.leanback.widget.RowPresenter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil3.ImageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import org.jellyfin.androidtv.ui.presentation.cinemaCardImage
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.model.api.BaseItemKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.constant.LiveTvOption
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.browsing.CompositeClickedListener
import org.jellyfin.androidtv.ui.browsing.CompositeSelectedListener
import org.jellyfin.androidtv.ui.browsing.MainActivity
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.itemhandling.refreshItem
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.AudioEventListener
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.presentation.CinemaShelfPresenter
import org.jellyfin.androidtv.ui.presentation.SHELF_GAP_DP
import org.jellyfin.androidtv.ui.presentation.SHELF_HEADER_DP
import org.jellyfin.androidtv.ui.requests.RequestAccess
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaPage
import kotlin.math.roundToInt
import org.jellyfin.androidtv.ui.shared.toolbar.libraryTitle
import org.jellyfin.androidtv.util.dp
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.LibraryChangedMessage
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import org.koin.android.ext.android.inject
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

class HomeRowsFragment : RowsSupportFragment(), AudioEventListener, View.OnKeyListener {
	private val api by inject<ApiClient>()
	private val backgroundService by inject<BackgroundService>()
	private val playbackManager by inject<PlaybackManager>()
	private val mediaManager by inject<MediaManager>()
	private val notificationsRepository by inject<NotificationsRepository>()
	private val userRepository by inject<UserRepository>()
	private val userPreferences by inject<UserPreferences>()
	private val userSettingPreferences by inject<UserSettingPreferences>()
	private val userViewsRepository by inject<UserViewsRepository>()
	private val dataRefreshService by inject<DataRefreshService>()
	private val customMessageRepository by inject<CustomMessageRepository>()
	private val navigationRepository by inject<NavigationRepository>()
	private val itemLauncher by inject<ItemLauncher>()
	private val keyProcessor by inject<KeyProcessor>()
	private val player by inject<PlaybackHelper>()

	private val images by inject<ImageLoader>()
	private var prefetch: Job? = null
	private var refresh: Job? = null
	private var continueAdapter: HomeResumeAdapter? = null
	private var restoration: Job? = null
	internal val requestAccess = MutableStateFlow(RequestAccess(checking = true))
	internal var continuing by mutableStateOf<BaseRowItem?>(null)
	internal val holdingResume get() = currentRow?.adapter is HomeResumeAdapter

	private fun holdTitle(card: BaseRowItem) {
		if (card.baseItem != null && continuing == null) continuing = card
	}

	internal fun openHeldTitle(card: BaseRowItem) {
		val media = card.baseItem ?: return
		rememberCard(media, currentRow)
		if (card is CinemaVersions) versions = card.choices
		else navigationRepository.navigate(Destinations.itemDetails(media.id))
	}
	internal var column by mutableStateOf(0)
		private set

	private val helper by lazy { HomeFragmentHelper(requireContext(), userRepository, userPreferences) }

	// Data
	internal var currentItem by mutableStateOf<BaseRowItem?>(null, referentialEqualityPolicy())
		private set
	internal var versions by mutableStateOf<List<BaseItemDto>>(emptyList())
	private var currentRow: ListRow? = null
	internal var libraries by mutableStateOf<Collection<BaseItemDto>>(emptyList())
		private set
	internal var landscapeRow by mutableStateOf(true)
		private set
	internal var atStartOfRow = true
		private set
	internal var emptyLibrary by mutableStateOf(false)
		private set
	private var justLoaded = true

	// Special rows
	private val notificationsRow by lazy { NotificationsHomeFragmentRow(lifecycleScope, notificationsRepository) }
	private val nowPlaying by lazy { HomeFragmentNowPlayingRow(lifecycleScope, playbackManager, mediaManager) }

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)

		adapter = MutableObjectAdapter<Row>(CinemaShelfPresenter(bottomPadding = 0, library = arguments?.getString(HomeFragment.LIBRARY) != null))
		val emptyTitle = getString(org.jellyfin.androidtv.R.string.lbl_empty)
		adapter.registerObserver(object : androidx.leanback.widget.ObjectAdapter.DataObserver() {
			override fun onChanged() {
				val onlyRow = (adapter.get(0) as? ListRow)?.headerItem
				emptyLibrary = adapter.size() == 1 && onlyRow?.name == emptyTitle
			}
		})

		val libraryId = arguments?.getString(HomeFragment.LIBRARY)
		val preview = (activity as? MainActivity)?.railHandoff?.current
			?.takeIf { libraryId != null && it.matches(CinemaPage.Library, libraryId, null) }?.libraryPreview
		lifecycleScope.launch(Dispatchers.IO) {
			val currentUser = withTimeout(30.seconds) {
				userRepository.currentUser.filterNotNull().first()
			}

			val views = userViewsRepository.views.catch { emit(emptyList()) }.first()
			val genre = arguments?.getString(HomeFragment.GENRE)
			val favorites = arguments?.getBoolean(HomeFragment.FAVORITES) == true
			val library = views.firstOrNull { it.id.toString() == libraryId }

			// Make sure the rows are empty
			val rows = mutableListOf<HomeFragmentRow>()

			// Check for coroutine cancellation
			if (!isActive) return@launch

			// Actually add the sections
			if (libraryId != null && library == null) {
				withContext(Dispatchers.Main) {
					libraries = views
					emptyLibrary = true
				}
				return@launch
			}
			if (library != null) rows.addAll(helper.libraryRows(library, library.libraryTitle(views), preview))
			else if (genre != null || favorites) rows.addAll(helper.browseVideos(genre, favorites))
			var deferredPicks = emptyList<String>()
			val home = !favorites && libraryId == null && genre == null
			// Library, favorite and genre pages never use the Home configuration.
			val profile by lazy { SilkfinPrefs.store(requireContext()) }
			val homesections by lazy { userSettingPreferences.activeHomesections }
			val layout by lazy { HomeLayout.decode(homeSections(homesections), profile.getString(HOME_LAYOUT, null)) }
			suspend fun picks() = api.homePicks(layout.hidden, profile) {
				// Reuse the session and pairing checks already made by the drawer. Other shelves
				// stay usable even if the optional companion is slow or missing.
				withTimeoutOrNull(4.seconds) {
					requestAccess.first { !it.checking }.client?.completedTitles()
				}.orEmpty()
			}
			if (home) {
				val groups = mutableMapOf<String, List<HomeFragmentRow>>()
				for (section in homesections) {
					val label = section.shelf ?: continue
					if (label in layout.hidden || label in groups) continue
					val rows = mutableListOf<HomeFragmentRow>()
					when (section) {
						HomeSectionType.LATEST_MEDIA -> rows.add(helper.loadRecentlyAdded(views))
						HomeSectionType.LIBRARY_TILES_SMALL, HomeSectionType.LIBRARY_BUTTONS -> Unit // Libraries live in the rail.
						HomeSectionType.RESUME, HomeSectionType.NEXT_UP -> rows.add(helper.loadResumeVideo(homesections))
						HomeSectionType.RESUME_AUDIO -> rows.add(helper.loadResumeAudio())
						HomeSectionType.RESUME_BOOK -> Unit // Books are not (yet) supported
						HomeSectionType.ACTIVE_RECORDINGS -> rows.add(helper.loadLatestLiveTvRecordings())
						HomeSectionType.LIVE_TV -> if (currentUser.policy?.enableLiveTvAccess == true) {
							rows.add(HomeFragmentLiveTVRow(requireActivity(), userRepository))
							rows.add(helper.loadOnNow())
						}

						HomeSectionType.NONE -> Unit
					}
					groups[label] = rows
				}
				if (homesections.none { it.shelf != null } && "Recently Added" !in layout.hidden)
					groups["Recently Added"] = listOf(helper.loadRecentlyAdded(views))

				// Only wait for recommendations if the user moved them ahead of an existing row.
				val visible = layout.shelves.filterNot { it in layout.hidden }
				val deferred = visible.dropWhile { it in groups }
				if (deferred.any { it in groups }) {
					for (pick in picks()) groups[pick.shelf] = listOf(pick)
				}
				rows.addAll(visible.flatMap { groups[it].orEmpty() })
				if (deferred.none { it in groups }) deferredPicks = deferred
			} else if (rows.isEmpty()) rows.add(helper.loadRecentlyAdded(views))

			// Add sections to layout
			withContext(Dispatchers.Main) {
				if (!isAdded || currentUser.id != userRepository.currentUser.value?.id) return@withContext
				libraries = views
				val cardPresenter = CardPresenter().apply { onHold = ::holdTitle }

				// Add rows in order
				if (home) {
					notificationsRow.addToRowsAdapter(requireContext(), cardPresenter, adapter as MutableObjectAdapter<Row>)
					nowPlaying.addToRowsAdapter(requireContext(), cardPresenter, adapter as MutableObjectAdapter<Row>)
				}
				for (row in rows) {
					row.addToRowsAdapter(requireContext(), cardPresenter, adapter as MutableObjectAdapter<Row>)
				}

				// Wire up Live TV sibling rows so the On Now row removes the buttons row when empty
				@Suppress("UNCHECKED_CAST")
				val rowsAdapter = adapter as MutableObjectAdapter<Row>
				for (i in 0 until rowsAdapter.size()) {
					val listRow = rowsAdapter.get(i) as? ListRow ?: continue
					val itemAdapter = listRow.adapter as? ItemRowAdapter ?: continue
					if (itemAdapter is HomeResumeAdapter) {
						// Retain the adapter even when empty, so the first playback can bring this shelf back.
						continueAdapter = itemAdapter
						itemAdapter.onRefresh = {
							if (currentRow === listRow) {
								val selected = currentItem?.baseItem?.storyId
								val updated = itemAdapter.firstOrNull { (it as? ContinueCard)?.title?.storyId == selected }
								if (updated is ContinueCard) {
									column = itemAdapter.indexOf(updated)
									if (currentItem != updated) currentItem = updated
								}
							}
						}
					}
					if (itemAdapter.queryType == QueryType.LiveTvProgram && i > 0) {
						val previousRow = rowsAdapter.get(i - 1)
						if (previousRow != null) itemAdapter.setSiblingRow(previousRow)
					}
				}
			}

			// Let the existing shelves render before asking for watch history.
			if (deferredPicks.isNotEmpty()) {
				val picks = picks().sortedBy { deferredPicks.indexOf(it.shelf) }
				withContext(Dispatchers.Main) {
					if (!isAdded || currentUser.id != userRepository.currentUser.value?.id) return@withContext
					val presenter = CardPresenter().apply { onHold = ::holdTitle }
					for (pick in picks) pick.addToRowsAdapter(requireContext(), presenter, adapter as MutableObjectAdapter<Row>)
				}
			}
		}

		onItemViewClickedListener = CompositeClickedListener().apply {
			registerListener(ItemViewClickedListener())
			registerListener(notificationsRow::onItemClicked)
		}

		onItemViewSelectedListener = CompositeSelectedListener().apply {
			registerListener(ItemViewSelectedListener())
		}

		customMessageRepository.message
			.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
			.onEach { message ->
				when (message) {
					CustomMessage.RefreshCurrentItem -> refreshCurrentItem()
					else -> Unit
				}
			}.launchIn(lifecycleScope)

		lifecycleScope.launch {
			lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				api.webSocket.subscribe<UserDataChangedMessage>()
					.onEach { refreshRows(force = true, delayed = false) }
					.launchIn(this)

				api.webSocket.subscribe<LibraryChangedMessage>()
					.onEach { refreshRows(force = true, delayed = false) }
					.launchIn(this)
			}
		}

		// Subscribe to Audio messages
		mediaManager.addAudioEventListener(this)
	}

	override fun onKey(v: View?, keyCode: Int, event: KeyEvent?): Boolean {
		if (event?.action != KeyEvent.ACTION_UP) return false
		return keyProcessor.handleKey(keyCode, currentItem, activity)
	}

	override fun onStart() {
		super.onStart()
		// Keep the full row heading above the tallest posters on a 540dp TV canvas.
		verticalGridView?.apply {
			if (arguments?.getString(HomeFragment.LIBRARY) != null) itemAnimator = null
			windowAlignment = BaseGridView.WINDOW_ALIGN_LOW_EDGE
			windowAlignmentOffsetPercent = 0f
			windowAlignmentOffset = (SHELF_HEADER_DP * resources.displayMetrics.density).roundToInt()
			itemAlignmentOffsetPercent = 0f
			itemAlignmentOffset = 0
			setItemAlignmentOffsetWithPadding(false)
			// Keep the next heading clear of captions without taking height from the cards.
			setVerticalSpacing(SHELF_GAP_DP.dp(context))
			setPadding(0, 0, 0, 0)
		}
		backgroundService.homeVisible.value = true
	}

	override fun onStop() {
		prefetch?.cancel()
		restoration?.cancel()
		backgroundService.homeVisible.value = false
		super.onStop()
	}

	override fun onResume() {
		super.onResume()

		//React to deletion
		if (currentRow != null && currentItem != null && currentItem?.baseItem != null && currentItem!!.baseItem!!.id == dataRefreshService.lastDeletedItemId) {
			(currentRow!!.adapter as ItemRowAdapter).remove(currentItem)
			currentItem = null
			dataRefreshService.lastDeletedItemId = null
		}

		if (!justLoaded) {
			//Re-retrieve anything that needs it but delay slightly so we don't take away gui landing
			if (currentRow?.adapter !is HomeResumeAdapter) refreshCurrentItem()
			refreshRows()
		} else {
			justLoaded = false
		}

		restoreCard()
		// Update audio queue
		Timber.i("Updating audio queue in HomeFragment (onResume)")
		if (arguments?.getBoolean(HomeFragment.FAVORITES) != true && arguments?.getString(HomeFragment.GENRE) == null &&
			arguments?.getString(HomeFragment.LIBRARY) == null) nowPlaying.update(requireContext(), adapter as MutableObjectAdapter<Row>)
	}

	override fun onQueueStatusChanged(hasQueue: Boolean) {
		if (activity == null || requireActivity().isFinishing) return

		Timber.i("Updating audio queue in HomeFragment (onQueueStatusChanged)")
		if (arguments?.getBoolean(HomeFragment.FAVORITES) != true && arguments?.getString(HomeFragment.GENRE) == null &&
			arguments?.getString(HomeFragment.LIBRARY) == null) nowPlaying.update(requireContext(), adapter as MutableObjectAdapter<Row>)
	}

	private fun refreshRows(force: Boolean = false, delayed: Boolean = true) {
		if (!force && refresh?.isActive == true) return
		refresh?.cancel()
		refresh = lifecycleScope.launch {
			delay(280L)
			continueAdapter?.Retrieve()
			if (delayed) delay(1220L)
			val loaded = (0 until adapter.size()).mapNotNull { (adapter[it] as? ListRow)?.adapter as? ItemRowAdapter }
			withContext(Dispatchers.IO) {
				for (row in loaded) {
					if (row is HomeResumeAdapter) continue
					if (force) row.Retrieve() else row.ReRetrieveIfNeeded()
				}
			}
		}
	}

	internal fun dismissTitle(item: BaseItemDto, hide: Boolean) {
		continuing = null
		val row = currentRow ?: return
		val resume = row.adapter as? HomeResumeAdapter ?: return
		resume.dismiss(item, hide)
	}

	private fun rememberCard(media: BaseItemDto, row: ListRow?) {
		(parentFragment as? HomeFragment)?.returnCard = HomeFragment.ReturnCard(
			SilkfinPrefs.current() ?: return, row?.headerItem?.name, media, column, landscapeRow,
		)
	}

	private fun restoreCard() {
		val parent = parentFragment as? HomeFragment ?: return
		val target = parent.returnCard ?: return
		if (target.profile != SilkfinPrefs.current()) return
		restoration?.cancel()
		restoration = viewLifecycleOwner.lifecycleScope.launch {
			// Try immediately on a warm return. On a cold return the shelf, its items and
			// their holders attach separately. Never leave a selection task queued after input.
			repeat(31) { attempt ->
				if (attempt > 0) delay(40)
				if (parent.returnCard !== target || !isResumed) return@launch
				if (emptyLibrary || target.profile != SilkfinPrefs.current()) {
					parent.returnCard = null
					return@launch
				}
				for (i in 0 until adapter.size()) {
					val row = adapter[i] as? ListRow ?: continue
					if (row.headerItem?.name != target.shelf) continue
					val items = row.adapter as? ItemRowAdapter ?: continue
					val loaded = items.totalItems > 0 && items.itemsLoaded >= items.totalItems
					val position = target.restoreColumn(items.size(), loaded || attempt >= 28) {
						val media = (items[it] as? BaseRowItem)?.baseItem
						if (items is HomeResumeAdapter && media?.storyId == target.item.storyId) target.item.id else media?.id
					}
					if (position == null) {
						if (items.size() in 1..target.column) items.loadMoreItemsIfNeeded(items.size() - 1)
						continue
					}
					if (selectedPosition != i) setSelectedPosition(i, false)
					val grid = (findRowViewHolderByPosition(i) as? ListRowPresenter.ViewHolder)?.gridView ?: break
					if (grid.selectedPosition != position) grid.selectedPosition = position
					val card = grid.findViewHolderForAdapterPosition(position)?.itemView ?: break
					if (!card.requestFocus()) break
					if (currentItem?.baseItem?.id != (items[position] as? BaseRowItem)?.baseItem?.id) break
					parent.returnCard = null
					return@launch
				}
			}
			parent.returnCard = null
		}
	}

	private fun preloadNext(items: ItemRowAdapter, position: Int, landscape: Boolean) {
		prefetch?.cancel()
		if (position < 0) return
		prefetch = lifecycleScope.launch {
			delay(180)
			val context = this@HomeRowsFragment.context ?: return@launch
			// Warm the first poster just outside the viewport. Cancel on further navigation.
			val next = (items.get(position + if (landscape) 4 else 6) as? BaseRowItem)?.baseItem ?: return@launch
			val image = next.cinemaCardImage(landscape, SilkfinPrefs.hideEpisode(context, next)) ?: return@launch
			val url = image.getUrl(api, maxWidth = if (landscape) 780 else 510)
			images.execute(ImageRequest.Builder(context).data(url).build())
		}
	}

	private fun refreshCurrentItem() {
		val adapter = currentRow?.adapter as? ItemRowAdapter ?: return
		val item = currentItem ?: return
		if (item is CinemaVersions) return
		if (adapter is HomeResumeAdapter) {
			// A single-item refresh would overwrite the story marker and cannot resolve a successor.
			if (refresh?.isActive != true) adapter.Retrieve()
			return
		}

		Timber.i("Refresh item ${item.getFullName(requireContext())}")
		adapter.refreshItem(api, this, item)
	}

	override fun onDestroyView() {
		// The back stack can retain the adapter after Leanback detaches its views.
		val first = adapter?.get(0) as? ListRow
		super.onDestroyView()
		(first?.adapter?.presenterSelector as? PreviewPosterSelector)?.posters?.clear()
	}

	override fun onDestroy() {
		super.onDestroy()

		mediaManager.removeAudioEventListener(this)
	}

	private inner class ItemViewClickedListener : OnItemViewClickedListener {
		override fun onItemClicked(
			itemViewHolder: Presenter.ViewHolder?,
			item: Any?,
			rowViewHolder: RowPresenter.ViewHolder?,
			row: Row?,
		) {
			if (item is GridButton) {
				when (item.id) {
					LiveTvOption.LIVE_TV_GUIDE_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvGuide)
					LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvSchedule)
					LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvRecordings)
					LiveTvOption.LIVE_TV_SERIES_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvSeriesRecordings)
				}
			}

			if (item !is BaseRowItem) return
			if (row !is ListRow) return
			item.baseItem?.let { media ->
				rememberCard(media, row)
				if (row.adapter is HomeResumeAdapter && item !is CinemaVersions && media.canResumeDirectly((item as? ContinueCard)?.nextUp == true)) {
					player.retrieveAndPlay(media.id, false, requireContext())
					return
				}
				if (item !is CinemaVersions && media.type in setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE))
					backgroundService.setBackground(media)
			}
			if (item is CinemaVersions) {
				versions = item.choices
				return
			}
			@Suppress("UNCHECKED_CAST")
			itemLauncher.launch(item, row.adapter as MutableObjectAdapter<Any>, requireContext())
		}
	}

	internal fun hasBoundPoster(): Boolean {
		if (!isAdded || view == null) return false
		val row = findRowViewHolderByPosition(selectedPosition.coerceAtLeast(0)) as? ListRowPresenter.ViewHolder
		val poster = row?.gridView?.getChildAt(0) ?: return false
		return poster.isLaidOut && poster.isShown && poster.alpha == 1f
	}

	// A fully populated library may get focus before Leanback sends its first
	// selection. Read the bound row after layout without moving the remote focus.
	internal fun syncLibrarySelection() {
		if (currentItem != null || !isAdded || view == null) return
		val index = selectedPosition.coerceAtLeast(0)
		val row = adapter[index] as? ListRow ?: return
		val cards = row.adapter as? CinemaLibraryAdapter ?: return
		val holder = findRowViewHolderByPosition(index) as? ListRowPresenter.ViewHolder
		val position = holder?.gridView?.selectedPosition?.coerceAtLeast(0) ?: 0
		val item = cards[position] as? BaseRowItem ?: return
		ItemViewSelectedListener().onItemSelected(null, item, holder, row)
	}

	private inner class ItemViewSelectedListener : OnItemViewSelectedListener {
		override fun onItemSelected(
			itemViewHolder: Presenter.ViewHolder?,
			item: Any?,
			rowViewHolder: RowPresenter.ViewHolder?,
			row: Row?,
		) {
			atStartOfRow = (rowViewHolder as? ListRowPresenter.ViewHolder)?.gridView?.selectedPosition?.let { it <= 0 } ?: true
			if (item !is BaseRowItem) {
				currentItem = null
			} else {
				currentItem = item
				currentRow = row as ListRow

				val itemRowAdapter = row.adapter as? ItemRowAdapter
				landscapeRow = itemRowAdapter is HomeResumeAdapter || itemRowAdapter?.queryType == QueryType.NextUp ||
					row.headerItem?.name == NEW_EPISODES
				if (itemRowAdapter != null) {
					column = itemRowAdapter.indexOf(item)
					itemRowAdapter.loadMoreItemsIfNeeded(column)
					if (landscapeRow || itemRowAdapter is CinemaLibraryAdapter) preloadNext(itemRowAdapter, column, landscapeRow)
				}
			}
		}
	}
}
