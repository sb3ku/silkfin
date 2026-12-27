package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.rememberCurrentTime
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.AuthenticationRepository
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.TelemetryPreferences
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ClockBehavior
import org.jellyfin.androidtv.ui.NowPlayingComposable
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncherHelper
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.requests.LocalRequestAccess
import org.jellyfin.androidtv.ui.requests.rememberRequestAccess
import org.jellyfin.androidtv.ui.settings.AMBIENT
import org.jellyfin.androidtv.ui.settings.SPOTLIGHT_MODE
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.settings.libraryShortcuts
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.primaryImage
import org.jellyfin.androidtv.util.sdk.toPublicUser
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinActivityViewModel

internal enum class CinemaPage { Home, Search, Library, Genres, Requests, Favorites, Personal }
internal enum class CinemaDrawer { Closed, Menu, Genres }

internal val LocalCinemaDrawer = compositionLocalOf { CinemaDrawer.Closed }

internal fun BaseItemDto.libraryTitle(libraries: Collection<BaseItemDto>): String {
	// Keep distinct names for multiple libraries of the same kind.
	if (libraries.count { it.collectionType == collectionType } == 1) {
		when (collectionType) {
			CollectionType.MOVIES -> return "Movies"
			CollectionType.TVSHOWS -> return "TV Shows"
			CollectionType.MUSIC -> return "Music"
			CollectionType.BOXSETS -> return "Collections"
			CollectionType.LIVETV -> return "Live TV"
			CollectionType.PHOTOS -> return "Photos"
			else -> Unit
		}
	}
	return name?.takeIf { it.isNotBlank() } ?: "Library"
}

private val BaseItemDto.menuSection: String get() = when (collectionType) {
	CollectionType.MOVIES, CollectionType.TVSHOWS -> "Libraries"
	else -> "Other libraries"
}

// Fragment navigation detaches the whole Compose view while the grid is open.
private class LibraryOpener : ViewModel() {
	var pending: String? = null
}

@Composable
internal fun CinemaShell(
	page: CinemaPage,
	contentFocus: FocusRequester,
	libraries: Collection<BaseItemDto>? = null,
	libraryId: String? = null,
	selectedGenre: String? = null,
	restoreShortcut: FocusRequester? = null,
	onRemoteInput: () -> Unit = {},
	returningToCard: Boolean = false,
	spotlightItem: BaseItemDto? = null,
	content: @Composable (FocusRequester) -> Unit,
) {
	val navigation = koinInject<NavigationRepository>()
	val settings = koinActivityViewModel<SettingsViewModel>()
	val session = koinInject<SessionRepository>()
	val backgrounds = koinInject<org.jellyfin.androidtv.data.service.BackgroundService>()
	val media = koinInject<MediaManager>()
	val auth = koinInject<AuthenticationRepository>()
	val server by koinInject<ServerRepository>().currentServer.collectAsState()
	val telemetry = koinInject<TelemetryPreferences>()
	var profile by remember { mutableStateOf(false) }
	var personal by remember { mutableStateOf(false) }
	var surprise by remember { mutableStateOf(false) }
	val prefs = koinInject<UserPreferences>()
	val settingsVisible by settings.visible.collectAsState()
	val clock = remember(settingsVisible) { prefs[UserPreferences.clockBehavior] }
	val activity = LocalActivity.current
	val api = koinInject<ApiClient>()
	val user by koinInject<UserRepository>().currentUser.collectAsState()
	val access = rememberRequestAccess(api, session, user)
	val context = androidx.compose.ui.platform.LocalContext.current
	val preferences = org.jellyfin.androidtv.ui.settings.SilkfinPrefs.store(context)
	val order = remember(preferences, settingsVisible) {
		org.jellyfin.androidtv.ui.settings.sidebar(preferences.getString(org.jellyfin.androidtv.ui.settings.SIDEBAR, null))
	}
	val profiles = remember(context) { context.getSharedPreferences("cinema-profiles", android.content.Context.MODE_PRIVATE) }
	val avatarKey = session.currentSession.value?.let { "${it.serverId}/${it.userId}/avatar" }
	var avatar by remember(avatarKey) { mutableStateOf(
		Avatar.entries.firstOrNull { it.name == avatarKey?.let { key -> profiles.getString(key, null) } } ?: Avatar.Default
	) }
	var message by remember(avatarKey) { mutableStateOf<String?>(null) }
	val notify: (String) -> Unit = remember(avatarKey) { { message = it } }
	if (page == CinemaPage.Home && !settingsVisible) {
		org.jellyfin.androidtv.ui.settings.SilkfinUpdateNotice(notify)
		access.client?.let { org.jellyfin.androidtv.ui.requests.RequestNotices(it, notify) }
	}
	val views = koinInject<UserViewsRepository>()
	val handoff = (activity as? org.jellyfin.androidtv.ui.browsing.MainActivity)?.railHandoff
	val initialLibraries = remember(page, libraryId, selectedGenre) {
		handoff?.current?.takeIf { it.matches(page, libraryId, selectedGenre) }?.libraries
	}
	if (initialLibraries != null) SideEffect { handoff?.attached(page, libraryId, selectedGenre) }
	val searchLibraries by produceState(initialLibraries.orEmpty(), views, page) {
		if (page == CinemaPage.Search || page == CinemaPage.Requests) {
			value = views.views.catch { emit(emptyList()) }.first().toList()
		}
	}
	val showMusic = remember(settingsVisible) { prefs[UserPreferences.showMusicInMenu] }
	val items = remember(libraries, searchLibraries, showMusic, libraryId) {
		(libraries ?: searchLibraries).filter {
			showMusic || it.collectionType != CollectionType.MUSIC || it.id.toString() == libraryId
		}.sortedBy {
			when (it.collectionType) {
				CollectionType.MOVIES -> 0
				CollectionType.TVSHOWS -> 1
				else -> 2
			}
		}
	}
	val currentLibrary = items.firstOrNull { it.id.toString() == libraryId }
	val groups = remember(items) { items.groupBy { it.menuSection } }
	val shortcuts = order.order.filter {
		it in order.hidden && it in libraryShortcuts && (it != "Other libraries" || it in groups)
	}
	val activeEntry = when (page) {
		CinemaPage.Requests -> if (access.client != null) "Discover" else ""
		CinemaPage.Genres -> "Genres"
		CinemaPage.Search -> "Search"
		CinemaPage.Library -> currentLibrary?.menuSection.orEmpty()
		CinemaPage.Favorites -> "Favorites"
		CinemaPage.Personal -> "My library"
		CinemaPage.Home -> ""
	}
	val activeMenu = if (activeEntry in shortcuts) "My library" else activeEntry
	val menu = remember { FocusRequester() }
	val personalFocus = remember { FocusRequester() }
	val personalOpener = remember { FocusRequester() }
	val opener = viewModel { LibraryOpener() }
	var returning by remember { mutableStateOf<String?>(null) }
	LifecycleResumeEffect(opener) {
		returning = opener.pending
		onPauseOrDispose { returning = null }
	}
	val returnFocus = remember { FocusRequester() }
	// Switching between the Android grid and Compose can put focus on Home when the
	// outgoing view finally detaches. Restore the exact opener until the first remote input.
	val returnEntry = items.firstOrNull { it.id.toString() == returning }?.menuSection
	val restoreTarget = restoreShortcut ?: returnFocus.takeIf { returnEntry != null && returnEntry !in order.hidden }
	val restorePersonal = returnEntry in shortcuts && "My library" !in order.hidden
	LaunchedEffect(restorePersonal) {
		if (restorePersonal) {
			opener.pending = null
			personal = true
		}
	}
	var receivedInput by remember(restoreTarget) { mutableStateOf(false) }
	val genreTrigger = remember { FocusRequester() }
	var railFocused by remember { mutableStateOf(false) }
	var genres by remember { mutableStateOf(false) }
	var previewGenre by remember { mutableStateOf<String?>(null) }
	var highlighted by remember { mutableStateOf<RailTarget?>(null) }
	val rendered = remember { mutableStateOf<RailFrame?>(null) }
	fun enterShelf(target: RailTarget, genre: String? = null, navigate: () -> Unit) {
		val host = activity as? org.jellyfin.androidtv.ui.browsing.MainActivity
		if (host != null && !personal && (target == highlighted || genre != null)) {
			host.railHandoff.show(rendered.value.forSelection(target, genre, items),
				org.jellyfin.androidtv.ui.settings.SilkfinPrefs.current())
			backgrounds.clearBackgrounds()
		}
		navigate()
	}
	fun enterPage(destination: CinemaPage, navigate: () -> Unit) {
		if (page == destination) contentFocus.requestFocus()
		else {
			(activity as? org.jellyfin.androidtv.ui.browsing.MainActivity)?.railHandoff
				?.enterPage(rendered.value, RailTarget(destination))
			navigate()
		}
	}
	fun highlight(section: CinemaPage, library: BaseItemDto? = null): (Boolean) -> Unit {
		val target = RailTarget(section, library)
		return { focused ->
			if (focused) highlighted = target
			else if (highlighted == target) highlighted = null
		}
	}
	LaunchedEffect(restoreTarget, receivedInput, railFocused, highlighted?.library?.id) {
		if (receivedInput || restoreTarget == null) return@LaunchedEffect
		if (returning != null && highlighted?.library?.id?.toString() == returning) return@LaunchedEffect
		withFrameNanos { }
		if (!restoreTarget.requestFocus()) timber.log.Timber.w("Could not restore the library shortcut")
	}
	val drawer = when {
		genres -> CinemaDrawer.Genres
		railFocused || personal -> CinemaDrawer.Menu
		else -> CinemaDrawer.Closed
	}
	fun closeGenres() {
		genreTrigger.requestFocus()
		genres = false
		previewGenre = null
	}
	BackHandler(enabled = !personal && drawer != CinemaDrawer.Closed) {
		if (genres) closeGenres() else contentFocus.requestFocus()
	}

	val reduceMotion = org.jellyfin.androidtv.ui.settings.SilkfinPrefs.reduceMotion(context)
	val homeIdle = page == CinemaPage.Home && drawer == CinemaDrawer.Closed && !settingsVisible &&
		!profile && !personal && !surprise && message == null && user != null
	val feature = spotlightItem?.takeIf {
		homeIdle && preferences.getBoolean(SPOTLIGHT_MODE, true) && it.spotlightAction() != null &&
			!org.jellyfin.androidtv.ui.settings.SilkfinPrefs.hideEpisode(context, it)
	}
	val ambient = rememberHomeAmbient(feature, homeIdle && preferences.getBoolean(AMBIENT, false))
	val player = koinInject<PlaybackHelper>()
	fun activate(item: BaseItemDto) {
		if (item.id != feature?.id || !homeIdle) return
		when (item.spotlightAction()) {
			SpotlightAction.Details -> navigation.navigate(Destinations.itemDetails(item.id))
			SpotlightAction.Play, SpotlightAction.Resume -> player.retrieveAndPlay(item.id, false, context)
			null -> Unit
		}
	}
	// A sidebar preview already owns the entrance. Never translate the incoming page
	// underneath it or replay the animation when the cover goes away.
	val arrival = remember(page, libraryId, selectedGenre) {
		val covered = initialLibraries != null
		androidx.compose.animation.core.Animatable(if (reduceMotion || covered) 1f else 0f)
	}
	LaunchedEffect(arrival, reduceMotion) { if (reduceMotion) arrival.snapTo(1f) else if (arrival.value < 1f) arrival.animateTo(1f, tween(if (returningToCard) 140 else 185, easing = LinearOutSlowInEasing)) }
	Box(Modifier.fillMaxSize().graphicsLayer {
		alpha = 1f - (1f - arrival.value) * (if (returningToCard) .12f else .33f)
		translationY = if (returningToCard) 0f else (1f - arrival.value) * 4.dp.toPx()
	}.onPreviewKeyEvent {
		if (ambient?.handle(it, ::activate) == true) return@onPreviewKeyEvent true
		if (it.type == KeyEventType.KeyDown) {
			onRemoteInput()
			receivedInput = true
			if (returning != null) opener.pending = null
		}
		false
	}) {
		CompositionLocalProvider(
			LocalRequestAccess provides access,
			LocalCinemaNotice provides notify,
			LocalCinemaAmbient provides (ambient?.visible == true),
			LocalCinemaDrawer provides drawer,
		) {
			if (page == CinemaPage.Search || page == CinemaPage.Requests) {
				// Keep the full page in view, including the heading and actions at both edges.
				val extra = when (drawer) {
					CinemaDrawer.Closed -> 0f
					CinemaDrawer.Menu -> 148f
					CinemaDrawer.Genres -> 368f
				}
				val inset = animateFloatAsState(extra, tween(if (reduceMotion) 0 else 195, easing = LinearOutSlowInEasing), label = "Page inset")
				Box(Modifier.fillMaxSize().pageInset { inset.value }) { content(menu) }
			} else content(menu)
		}
		if (page != CinemaPage.Requests) Row(
			Modifier.align(Alignment.TopEnd).padding(top = 25.5.dp, end = 37.5.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			NowPlayingComposable(modifier = Modifier, onFocusableChange = {})
			if (clock == ClockBehavior.ALWAYS || clock == ClockBehavior.IN_MENUS) {
				val time by rememberCurrentTime()
				Text(time, Modifier.padding(start = 12.dp), color = Color(0xEFFFFFFF), fontSize = 14.5.sp,
					letterSpacing = (-0.35).sp, fontWeight = FontWeight.SemiBold)
			}
		}
		if (drawer != CinemaDrawer.Closed && (page == CinemaPage.Requests || page == CinemaPage.Search)) {
			Box(Modifier.matchParentSize().background(Color(0x7807080A)))
		}
		fun chooseProfile() {
			profile = false
			media.clearAudioQueue()
			backgrounds.clearBackgrounds()
			session.destroyCurrentSession()
			activity?.startActivity(ActivityDestinations.startup(activity))
			activity?.finishAfterTransition()
		}
		if (surprise) org.jellyfin.androidtv.ui.home.SurpriseMe { surprise = false }
		if (profile) CinemaProfile(
			name = user?.name.orEmpty(), server = server?.name,
			avatar = avatar, image = user?.primaryImage?.getUrl(api),
			onAvatar = { choice ->
				if (avatarKey != null) {
					profiles.edit().putString(avatarKey, choice.name).apply()
					avatar = choice
					profile = false
					notify("Profile picture updated")
				}
			},
			onClose = { profile = false },
			onSettings = { profile = false; settings.show() },
			onSwitch = { org.jellyfin.androidtv.ui.settings.ParentalControls.unlock(context, ::chooseProfile) },
			onSignOut = {
				val account = user?.toPublicUser()
				val signedOut = account != null && account.serverId == session.currentSession.value?.serverId &&
					account.id == session.currentSession.value?.userId && auth.logout(account)
				if (signedOut) {
					telemetry[TelemetryPreferences.crashReportToken] = ""
					telemetry[TelemetryPreferences.crashReportUrl] = ""
					chooseProfile()
				}
				signedOut
			},
		)

		@Composable
		fun MenuEntries(entries: List<String>, reveal: Float, nested: Boolean = false) {
			val button = if (nested) Modifier.background(Color(0x15FFFFFF), CircleShape) else Modifier
			for (entry in entries) key(entry) {
				val active = if (nested) personalFocus.takeIf { activeEntry == entry } else menu.takeIf { activeMenu == entry }
				when (entry) {
					"Search" -> {
						MenuEntry("Search", R.drawable.wave_search, reveal, active, onHighlight = highlight(CinemaPage.Search)) {
							enterPage(CinemaPage.Search) { navigation.navigate(Destinations.search()) }
						}
					}
					"Discover" -> {
						if (access.client != null) {
							MenuEntry("Discover", R.drawable.wave_discover, reveal, active, onHighlight = highlight(CinemaPage.Requests)) {
								enterPage(CinemaPage.Requests) { navigation.navigate(Destinations.requests) }
							}
						}
					}
					"Surprise Me" -> {
						MenuEntry("Surprise Me", R.drawable.ic_shuffle, reveal, modifier = button) {
							personal = false
							surprise = true
						}
					}
					"Libraries", "Other libraries" -> {
						for (item in groups[entry].orEmpty()) key(item.id) {
							val icon = when (item.collectionType) {
								CollectionType.MOVIES -> R.drawable.wave_film
								CollectionType.TVSHOWS -> R.drawable.btr_nav_series
								CollectionType.MUSIC -> R.drawable.wave_music
								else -> R.drawable.cinema_library
							}
							val label = item.libraryTitle(items)
							val selected = item.id.toString() == libraryId
							val cinematic = item.collectionType in setOf(CollectionType.MOVIES, CollectionType.TVSHOWS, CollectionType.MUSIC)
							fun openGrid() {
								personal = false
								opener.pending = item.id.toString()
								if (activity != null) ItemLauncherHelper.launchUserView(activity, item.copy(
									name = label, displayPreferencesId = item.displayPreferencesId ?: item.id.toString(),
								))
							}
							MenuEntry(
								label, icon, reveal, active.takeIf { selected },
								modifier = button.then(if (returning == item.id.toString()) Modifier.focusRequester(returnFocus) else Modifier),
								onHighlight = if (nested) null else highlight(CinemaPage.Library, item),
								onLongClick = if (cinematic) ::openGrid else null,
							) {
								personal = false
								when {
									selected -> contentFocus.requestFocus()
									cinematic -> enterShelf(RailTarget(CinemaPage.Library, item)) {
										navigation.navigate(Destinations.cinemaLibrary(item), replace = page == CinemaPage.Library)
									}
									else -> openGrid()
								}
							}
						}
					}
					"Genres" -> {
						MenuEntry(
							"Genres", R.drawable.wave_grid, reveal, active,
							modifier = if (nested) button else Modifier.focusRequester(genreTrigger).onPreviewKeyEvent {
								if (it.key != Key.DirectionRight || it.type != KeyEventType.KeyDown) false
								else { genres = true; true }
							},
							hasDrawer = !nested,
							expanded = genres,
						) {
							personal = false
							genres = true
						}
					}
					"Favorites" -> {
						MenuEntry("Favorites", R.drawable.wave_heart, reveal, active, button,
							onHighlight = if (nested) null else highlight(CinemaPage.Favorites)) {
							personal = false
							if (page == CinemaPage.Favorites) contentFocus.requestFocus() else enterShelf(RailTarget(CinemaPage.Favorites)) {
								navigation.navigate(Destinations.cinemaBrowse())
							}
						}
					}
					"My library" -> MenuEntry(
						"My Library", R.drawable.wave_chapters, reveal, active,
						onHighlight = highlight(CinemaPage.Personal),
						modifier = Modifier.focusRequester(personalOpener)
							.then(if ("Genres" in shortcuts) Modifier.focusRequester(genreTrigger) else Modifier),
						expanded = genres && "Genres" in shortcuts,
					) {
						returning = null
						personal = true
					}
				}
			}
		}

		// Keep the same History grid and image painters from hover through Right/OK and Back.
		val preview = when {
			personal -> RailTarget(CinemaPage.Personal)
			settingsVisible || profile || surprise -> null
			drawer == CinemaDrawer.Genres && previewGenre != null -> RailTarget(CinemaPage.Genres)
			drawer == CinemaDrawer.Menu -> highlighted?.takeIf { it.needsPreview(page, libraryId) }
			else -> null
		}
		if (preview != null) key(avatarKey) {
			CompositionLocalProvider(LocalRequestAccess provides access) {
				RailPreview(preview, items, previewGenre.takeIf { genres }, reduceMotion, personal, onFrame = { rendered.value = it }) {
					org.jellyfin.androidtv.ui.home.PersonalLibrary(
						preview = !personal,
						client = access.client.takeIf { user?.policy?.enableMediaPlayback == true },
						hasShortcuts = shortcuts.isNotEmpty(),
						close = {
							personalOpener.requestFocus()
							personal = false
						},
						shortcuts = {
							if (shortcuts.isNotEmpty()) {
								val first = remember { FocusRequester() }
								Row(
									Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()).focusRequester(first).focusGroup(),
									horizontalArrangement = Arrangement.spacedBy(8.dp),
								) { MenuEntries(shortcuts, 1f, nested = true) }
								if (personal) {
									val landing = when {
										restorePersonal -> returnFocus
										activeEntry in shortcuts -> personalFocus
										else -> first
									}
									LaunchedEffect(landing) {
										withFrameNanos { }
										landing.requestFocus()
									}
								}
							}
						},
					)
				}
			}
		}

		CinemaNavigation(
			modifier = Modifier
				.onFocusChanged { railFocused = it.hasFocus }
				.onPreviewKeyEvent {
					// Keep focus here until the genre list or a retry button is ready.
					if (!genres || it.type != KeyEventType.KeyDown) false
					else when (it.key) {
						Key.DirectionLeft -> { closeGenres(); true }
						Key.DirectionUp, Key.DirectionDown, Key.DirectionRight, Key.DirectionCenter, Key.Enter -> true
						else -> false
					}
				}
				.focusProperties { right = contentFocus }
				.focusGroup(),
			drawer = drawer,
			userName = user?.name.orEmpty(), avatar = avatar,
			userImage = user?.primaryImage?.getUrl(api),
			onSettings = { settings.show() },
			onSwitch = { profile = true },
		) { reveal ->
			val home = activeMenu.isEmpty() || activeMenu in order.hidden
			MenuEntry("Home", R.drawable.wave_home, reveal, menu.takeIf { home }, onHighlight = highlight(CinemaPage.Home)) {
				if (page == CinemaPage.Home) contentFocus.requestFocus() else enterShelf(RailTarget(CinemaPage.Home)) {
					navigation.reset(clearHistory = true)
				}
			}
			MenuEntries(order.order - order.hidden, reveal)
		}

		CinemaNotice(message) { message = null }

		AnimatedVisibility(
			visible = genres,
			modifier = Modifier.padding(start = 201.dp),
			enter = if (reduceMotion) androidx.compose.animation.EnterTransition.None
				else fadeIn(tween(160)) + slideInHorizontally(tween(210, easing = LinearOutSlowInEasing)) { -it / 8 },
			exit = if (reduceMotion) androidx.compose.animation.ExitTransition.None
				else fadeOut(tween(130)) + slideOutHorizontally(tween(130)) { -it / 12 },
		) {
			CinemaGenres(
				visible = genres,
				selectedGenre = selectedGenre,
				genreTrigger = genreTrigger,
				onDismiss = ::closeGenres,
				onPreview = { previewGenre = it },
			) { name ->
				closeGenres()
				if (name == selectedGenre) contentFocus.requestFocus()
				else enterShelf(RailTarget(CinemaPage.Genres), name) {
					navigation.navigate(Destinations.cinemaBrowse(name), replace = page == CinemaPage.Genres)
				}
			}
		}
		if (ambient != null) CompositionLocalProvider(LocalRequestAccess provides access) {
			CinemaAmbient(ambient, reduceMotion, ::activate)
		}
	}
}
