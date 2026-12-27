// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.home

import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import org.jellyfin.androidtv.ui.settings.*
import org.jellyfin.androidtv.ui.shared.toolbar.LocalCinemaAmbient
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.getUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.CinemaNight
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.AndroidFragment
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.presentation.shelfTopDp
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.LoadingShelf
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaDrawer
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaPage
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaShell
import org.jellyfin.androidtv.ui.shared.toolbar.LocalCinemaDrawer
import org.jellyfin.androidtv.ui.shared.toolbar.libraryTitle
import org.jellyfin.androidtv.ui.shared.toolbar.navigationColors
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.android.ext.android.inject

class HomeFragment : Fragment() {
	companion object {
		const val LIBRARY = "library"
		const val GENRE = "genre"
		const val FAVORITES = "favorites"
	}

	// This fragment is detached while its grid is open. The returning view must restore
	// focus after Leanback has attached its first card, even if the rail focused Home first.
	internal data class ReturnCard(
		val profile: String, val shelf: String?, val item: BaseItemDto, val column: Int, val landscape: Boolean,
	) {
		inline fun restoreColumn(size: Int, loaded: Boolean, idAt: (Int) -> java.util.UUID?): Int? {
			for (i in 0 until size) if (idAt(i) == item.id) return i
			return if (loaded && size > 0) column.coerceIn(0, size - 1) else null
		}
	}
	internal var returnCard by mutableStateOf<ReturnCard?>(null, referentialEqualityPolicy())
	private var returnToLibraryAction = false
	private var restoringGrid by mutableStateOf(false)

	override fun onResume() {
		super.onResume()
		restoringGrid = returnToLibraryAction
		returnToLibraryAction = false
	}
	private val api by inject<ApiClient>()
	private val navigation by inject<NavigationRepository>()
	private val sessionRepository by inject<SessionRepository>()
	private val serverRepository by inject<ServerRepository>()
	private val notificationRepository by inject<NotificationsRepository>()

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		// Read once per new view. Saving a card as we leave must not hide the outgoing shelf.
		val returning = remember { returnCard?.takeIf { it.profile == SilkfinPrefs.current() } }
		val restoring = returning?.takeIf { it === returnCard }
		var interrupted by remember { mutableStateOf(false) }
		val rowsFocusRequester = remember { FocusRequester() }
		val heroFocus = remember { FocusRequester() }
		var heroFocused by remember { mutableStateOf(false) }
		var shelfFocused by remember { mutableStateOf(false) }

		var rowsSupportFragment by remember { mutableStateOf<HomeRowsFragment?>(null) }
		val libraryId = arguments?.getString(LIBRARY)
		val genre = arguments?.getString(GENRE)
		val page = when {
			libraryId != null -> CinemaPage.Library
			genre != null -> CinemaPage.Genres
			arguments?.getBoolean(FAVORITES) == true -> CinemaPage.Favorites
			else -> CinemaPage.Home
		}
		val profile = SilkfinPrefs.store(requireContext())
		var featureRevision by remember(profile) { mutableIntStateOf(0) }
		val features = if (page == CinemaPage.Home) produceState<List<BaseItemDto>?>(null, profile, featureRevision) {
			value = api.featuredMovies(profile)
		}.value else emptyList()
		var index by rememberSaveable { mutableIntStateOf(0) }
		var featureId by rememberSaveable { mutableStateOf<String?>(null) }
		var preferHero by rememberSaveable { mutableStateOf(page == CinemaPage.Home && returnCard == null) }
		val selections = features.orEmpty()
		val selected = selections.indexOfFirst { it.id.toString() == featureId }.takeIf { it >= 0 }
			?: index.coerceIn(0, selections.lastIndex.coerceAtLeast(0))
		val spotlight = selections.getOrNull(selected).takeIf { preferHero && restoring == null }
		// The menu already knows the heading and active shortcut. Use them for
		// the initial layout only, while HomeRowsFragment refreshes the server list.
		val handoff = (activity as? org.jellyfin.androidtv.ui.browsing.MainActivity)?.railHandoff
		val entering = handoff?.current?.takeIf { it.matches(page, libraryId, genre) }
		val libraries = rowsSupportFragment?.libraries.orEmpty().ifEmpty {
			if (entering != null && handoff.liveShelf === entering && rowsSupportFragment?.emptyLibrary != true)
				entering.libraries else emptyList()
		}
		val section = libraries.firstOrNull { it.id.toString() == libraryId }
		val gridFocus = remember { FocusRequester() }
		val emptyFocus = remember { FocusRequester() }
		val empty = rowsSupportFragment?.emptyLibrary == true && page != CinemaPage.Home
		val available = libraries.filter { it.collectionType == CollectionType.MOVIES || it.collectionType == CollectionType.TVSHOWS }
		val activeFocus = when {
			spotlight != null -> heroFocus
			empty && section != null -> gridFocus
			empty -> emptyFocus
			else -> rowsFocusRequester
		}
		var layout by remember(profile) { mutableStateOf(profile.getString(HOME_LAYOUT, null)) }
		var appearance by remember(profile) { mutableIntStateOf(0) }
		var cards by remember(profile) { mutableIntStateOf(0) }
		DisposableEffect(profile, page) {
			val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, name ->
				if (page == CinemaPage.Home && name == HOME_LAYOUT) {
					returnCard = null
					layout = prefs.getString(name, null)
				}
				if (name in setOf(CAROUSEL, FEATURED, MUTED)) featureRevision++
				if (name in setOf("spoilers", "reduce_motion", DENSITY, ACCENT, MUTED) || name?.startsWith(STARS) == true) cards++
				if (name == ROTATE) appearance++
				if (name == "spoilers" || name == "reduce_motion" || name == "adaptive" || name == "trailer_previews")
					appearance++
			}
			profile.registerOnSharedPreferenceChangeListener(listener)
			onDispose { profile.unregisterOnSharedPreferenceChangeListener(listener) }
		}
		val versions = rowsSupportFragment?.versions.orEmpty()
		if (versions.isNotEmpty()) CinemaVersionPicker(versions, dismiss = { rowsSupportFragment?.versions = emptyList() }) {
			rowsSupportFragment?.versions = emptyList()
			navigation.navigate(Destinations.itemDetails(it))
		}
		val tint = remember { mutableStateOf(CinemaNight) }
		CompositionLocalProvider(LocalHomeTint provides tint) {
			CinemaShell(
				page, activeFocus, libraries, libraryId, genre,
				restoreShortcut = gridFocus.takeIf { restoringGrid && section != null },
				returningToCard = returning != null,
				onRemoteInput = {
					if (returning != null) interrupted = true
					returnCard = null
				},
				spotlightItem = if (versions.isNotEmpty() || rowsSupportFragment?.continuing != null) null
					else if (heroFocused) spotlight
					else if (spotlight == null) rowsSupportFragment?.currentItem?.takeUnless { it is CinemaVersions }?.baseItem
					else null,
			) { menu ->
				val access = org.jellyfin.androidtv.ui.requests.LocalRequestAccess.current
				SideEffect { rowsSupportFragment?.requestAccess?.value = access }
				rowsSupportFragment?.let { rows ->
					rows.continuing?.let { card ->
						val item = card.baseItem ?: return@let
						TitleActions({ rows.continuing = null }, { rows.openHeldTitle(card) }, local = item,
							remove = if (rows.holdingResume) { hide -> rows.dismissTitle(item, hide) } else null)
					}
				}
				val drawer = LocalCinemaDrawer.current
				val open = drawer != CinemaDrawer.Closed
				val current = rowsSupportFragment?.currentItem.takeIf { restoring == null }
				val initialTitle = restoring?.item ?: entering?.titles?.firstOrNull()?.takeIf { !empty && current == null && spotlight == null }
				val ambient = LocalCinemaAmbient.current
				val view = androidx.compose.ui.platform.LocalView.current
				val loader = org.koin.compose.koinInject<coil3.ImageLoader>()
				var interacted by remember { mutableStateOf(false) }
				LaunchedEffect(spotlight?.id, heroFocused, ambient, open, interacted, appearance, selections) {
					if (spotlight == null || !heroFocused || ambient || open || selections.size < 2) return@LaunchedEffect
					val next = (selected + 1) % selections.size
					val rotate = !interacted && profile.getBoolean(ROTATE, false) && !SilkfinPrefs.reduceMotion(view.context)
					kotlinx.coroutines.coroutineScope {
						launch {
							delay(650)
							if (!view.hasWindowFocus() || !isResumed) return@launch
							val art = selections[next].itemBackdropImages.firstOrNull() ?: return@launch
							val url = art.getUrl(api, maxWidth = view.resources.displayMetrics.widthPixels.coerceIn(1280, 1920))
							loader.execute(coil3.request.ImageRequest.Builder(view.context).data(url).build())
						}
						if (rotate) {
							delay(18_000)
							if (view.hasWindowFocus() && isResumed) {
								index = next
								featureId = selections[next].id.toString()
							}
						}
					}
				}
				// Leanback can take focus when it attaches the first card after the feature has loaded.
				LaunchedEffect(activeFocus, features != null, current != null, section?.id, restoringGrid, restoring) {
					if (restoring != null) return@LaunchedEffect
					if (activeFocus == rowsFocusRequester && (interrupted || rowsSupportFragment?.view?.hasFocus() == true)) return@LaunchedEffect
					if (!restoringGrid && !open && features != null) activeFocus.requestFocus()
				}
				// On return from details, Leanback can restore its own child after Compose has
				// requested the hero. Let focus settle before choosing which preview owns Home.
				LaunchedEffect(shelfFocused, heroFocused, spotlight?.id, current?.baseItem?.id, open) {
					if (spotlight == null || heroFocused || open || current == null) return@LaunchedEffect
					withFrameNanos { }
					withFrameNanos { }
					if (!heroFocused && (shelfFocused || rowsSupportFragment?.view?.hasFocus() == true)) {
						preferHero = false
					}
				}
				if (section != null && current == null && !empty && restoring == null) {
					LaunchedEffect(rowsSupportFragment, shelfFocused, entering) {
						withFrameNanos { }
						rowsSupportFragment?.syncLibrarySelection()
					}
				}
				val stage = key(appearance) { rememberHomeStage(current, spotlight ?: initialTitle, spotlight != null) }
				if (entering != null && (spotlight != null || current != null || empty)) {
					LaunchedEffect(entering, stage.image != null, empty) {
						// Let cached art bind before the cover lifts. Missing art must never block focus.
						if (!empty && stage.image == null && !entering.titles.isNullOrEmpty()) delay(100)
						if (handoff.liveShelf === entering && !empty && !SilkfinPrefs.reduceMotion(view.context)) {
							// Selection can be reported from the adapter before any child is drawn.
							withTimeoutOrNull(250L) {
								while (rowsSupportFragment?.hasBoundPoster() != true) withFrameNanos { }
							}
							view.awaitShelfDraw()
						}
						if (handoff.current === entering) handoff.arrived(page, libraryId, genre)
					}
				}
				if (current != null || empty || (spotlight != null && stage.image != null)) {
					LaunchedEffect(Unit) {
						withFrameNanos { }
						(activity as? org.jellyfin.androidtv.ui.browsing.MainActivity)?.revealHome()
					}
				}
				CinemaBackdrop(stage, drawer, spotlight != null,
					covered = entering?.libraryPreview != null,
					allowPreview = !ambient && heroFocused && versions.isEmpty() && !open)
				// Match the still preview underneath the cover. The first visible frame
				// belongs to the interactive row, so no fragment swap can interrupt its slide.
				val reduced = SilkfinPrefs.reduceMotion(view.context)
				val staged = !reduced && entering != null && handoff.liveShelf === entering
				val shift = animateFloatAsState(if (open || staged) 155.5f else 0f,
					tween(if (reduced) 0 else 195, easing = androidx.compose.animation.core.LinearOutSlowInEasing),
					label = "Shelf inset")
				Box(Modifier.fillMaxSize().graphicsLayer { translationX = shift.value.dp.roundToPx().toFloat() }) {
					val featureMode = spotlight != null
					val wide = page == CinemaPage.Home && (restoring?.landscape ?: rowsSupportFragment?.landscapeRow) != false
					val shelfTop = shelfTopDp(wide, LocalDensity.current.fontScale).dp
					val inset = 87.dp
					val heading = section?.libraryTitle(libraries) ?: genre ?: "Favorites".takeIf { page == CinemaPage.Favorites }
					if (page == CinemaPage.Home && features == null && current == null && initialTitle == null && !open) {
						Column(Modifier.padding(start = inset, end = 39.dp, top = 58.dp)) {
							Column(Modifier.width(235.dp)) { LoadingShelf(65.dp, 1) }
							Column(Modifier.width(354.dp)) { LoadingShelf(15.dp, 1); LoadingShelf(15.dp, 1) }
							Column(Modifier.width(232.dp)) { LoadingShelf(38.dp, 2) }
							Spacer(Modifier.height(96.dp))
							LoadingShelf(112.dp, 4)
						}
					}
					if (heading != null) Text(
						heading, Modifier.padding(start = inset, top = 25.dp), color = CinemaIvory,
						fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
					)
					if (!empty) Box(Modifier.padding(start = inset, top = if (featureMode) 26.dp else 58.dp)) {
						key(cards) { CinemaPreview(stage.row, stage.header, featureMode) }
					}
					if (section != null) {
						val music = section.collectionType == CollectionType.MUSIC
						ShelfAction(section.shelfActionLabel(), Modifier.padding(start = inset, top = 239.dp).focusRequester(gridFocus)
							.focusProperties { left = menu; down = if (empty) FocusRequester.Cancel else rowsFocusRequester }) {
							val view = section.copy(name = heading, displayPreferencesId = section.displayPreferencesId ?: section.id.toString())
							returnToLibraryAction = true
							navigation.navigate(if (music) Destinations.librarySmartScreen(view) else Destinations.libraryBrowser(view))
						}
					}
					if (empty) Column(Modifier.padding(start = inset, top = 123.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
						val favorites = page == CinemaPage.Favorites
						Text(if (favorites) "Your favorites will appear here" else "No titles here yet",
							color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 25.sp)
						if (favorites) Text("Select the heart on a movie, show or episode to save it here.", color = Color(0xFFCECED3))
						if (section == null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
							if (available.isEmpty()) ShelfAction("Browse Home", Modifier.focusRequester(emptyFocus)
								.focusProperties { left = menu }) { navigation.reset(clearHistory = true) }
							available.take(2).forEachIndexed { i, view ->
								ShelfAction("Browse " + view.libraryTitle(libraries),
									if (i == 0) Modifier.focusRequester(emptyFocus).focusProperties { left = menu } else Modifier,
								) { navigation.navigate(Destinations.cinemaLibrary(view)) }
							}
						}
					}
					if (spotlight != null) {
						Box(Modifier.fillMaxSize().padding(start = inset - 87.dp)
							.onFocusChanged { heroFocused = it.hasFocus; if (!it.hasFocus) interacted = false }
							.onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) interacted = true; false }
							.focusGroup()) {
							SpotlightControls(spotlight, selected, selections.size, heroFocus, rowsFocusRequester, menu,
								onStep = { index = it; featureId = selections[it].id.toString() }, onDown = { preferHero = false })
						}
					}
					// Leanback adds empty audio and live rows before the first video results.
					// Avoid flashing these transient headings during a cold start.
					var starting by remember(layout, cards) { mutableStateOf(page == CinemaPage.Home && returning == null) }
					LaunchedEffect(layout, cards, current != null, shelfFocused) {
						if (starting && current == null && !shelfFocused) delay(1500)
						starting = false
					}
					val waiting = starting && current == null && !shelfFocused
					if (waiting && featureMode && !open) {
						Column(Modifier.padding(start = inset, top = shelfTop + 29.dp, end = 38.dp)) { LoadingShelf(105.dp, 4) }
					}
					key(layout, cards) {
						AndroidFragment<HomeRowsFragment>(
							arguments = arguments ?: Bundle.EMPTY,
							modifier = Modifier
								.padding(start = inset - 16.dp, top = shelfTop, end = if (featureMode) 32.dp else 0.dp)
								.graphicsLayer { alpha = if (empty || restoring != null || waiting) 0f else 1f }
								.focusProperties { canFocus = !empty }
								.onFocusChanged { shelfFocused = it.hasFocus }
								.focusGroup()
								.focusRequester(rowsFocusRequester)
								.onPreviewKeyEvent {
									val rows = rowsSupportFragment
									if (it.type == KeyEventType.KeyDown) {
										if (it.key != Key.DirectionUp) preferHero = false
									}
									when {
										it.type != KeyEventType.KeyDown -> false
										it.key == Key.DirectionLeft && rows?.atStartOfRow == true -> menu.requestFocus()
										it.key == Key.DirectionUp && rows?.selectedPosition == 0 && section != null -> gridFocus.requestFocus()
										it.key == Key.DirectionUp && rows?.selectedPosition == 0 && selections.isNotEmpty() -> {
											if (spotlight == null) preferHero = true else heroFocus.requestFocus()
											true
										}
										else -> false
									}
								}
								.focusProperties {
									onExit = {
										val rows = rowsSupportFragment
										when {
											// Explicit transfers to Play and the drawer arrive as Enter.
											requestedFocusDirection == FocusDirection.Enter -> Unit
											requestedFocusDirection == FocusDirection.Left && rows?.atStartOfRow == true -> menu.requestFocus()
											requestedFocusDirection == FocusDirection.Up && rows?.selectedPosition == 0 -> Unit
											else -> cancelFocusChange()
										}
									}
								}
								.fillMaxSize(),
							maxLifecycle = Lifecycle.State.RESUMED,
							onUpdate = {
								it.requestAccess.value = access
								rowsSupportFragment = it
							},
						)
					}
				}
			}
		}
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		sessionRepository.currentSession
			.flowWithLifecycle(viewLifecycleOwner.lifecycle, Lifecycle.State.STARTED)
			.map { session ->
				if (session == null) null
				else serverRepository.getServer(session.serverId)
			}
			.onEach { server ->
				notificationRepository.updateServerNotifications(server)
			}
			.launchIn(viewLifecycleOwner.lifecycleScope)
	}
}

// A Compose frame can begin while the TV is still rendering the preceding
// frame. Don't spend the slide's animation clock preparing that first buffer.
// Only motion waits here. The shelf already has focus and handles remote input.
private suspend fun View.awaitShelfDraw() {
	if (Build.VERSION.SDK_INT < 29 || !isHardwareAccelerated || !isAttachedToWindow) return
	val observer = viewTreeObserver
	val submitted = CompletableDeferred<Unit>()
	val callback = Runnable { submitted.complete(Unit) }
	observer.registerFrameCommitCallback(callback)
	try {
		invalidate()
		// A paused or hidden window may never submit a buffer.
		withTimeoutOrNull(150L) { submitted.await() }
	} finally {
		if (observer.isAlive) observer.unregisterFrameCommitCallback(callback)
	}
}

internal fun BaseItemDto.shelfActionLabel() = when (collectionType) {
	CollectionType.MUSIC -> "Music views"
	CollectionType.TVSHOWS -> "All TV shows"
	else -> "All movies"
}

@Composable
internal fun ShelfAction(label: String, modifier: Modifier, onClick: (() -> Unit)? = null) {
	if (onClick == null) {
		Box(modifier.height(34.dp).background(Color(0xFF292A2F), androidx.compose.foundation.shape.CircleShape),
			contentAlignment = Alignment.Center) {
			Text(label, Modifier.padding(horizontal = 16.dp), color = Color(0xFFDFDFE3),
				fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
		}
		return
	}
	ButtonBase(
		onClick = onClick, modifier = modifier.height(34.dp),
		colors = navigationColors(Color(0xFF292A2F)),
	) {
		Text(label, Modifier.padding(horizontal = 16.dp).align(Alignment.Center), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
	}
}
