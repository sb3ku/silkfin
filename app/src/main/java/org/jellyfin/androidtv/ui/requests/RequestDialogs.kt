package org.jellyfin.androidtv.ui.requests

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.freshOk
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.search.composable.SearchTextInput
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaNotice
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun availabilityMessage(title: RequestTitle) = when {
	title.status == "Available" -> "Already available in your library."
	title.status == "Pending" || title.status == "Processing" -> "Already requested."
	title.status == "Blocked" -> "Requests are blocked for this title."
	title.isSeries && title.status == "Partial" -> "No whole seasons left to request. Individual missing episodes aren’t listed here."
	title.isSeries && title.availableSeasons.isEmpty() -> "No released seasons are available to request."
	else -> "This title can’t be requested."
}

private val PanelShape = RoundedCornerShape(18.dp)
private val PanelBackground = Brush.linearGradient(listOf(Color(0xFF282930), Color(0xFF121318)))

private fun Modifier.requestPanel() = background(PanelBackground, PanelShape)
	.border(0.7.dp, Color(0x25FFFFFF), PanelShape).padding(25.dp)

@Composable
internal fun RequestSearchDialog(initial: String, onDismiss: () -> Unit, onSearch: (String) -> Unit) {
	var query by remember { mutableStateOf(initial) }
	val close = remember { FocusRequester() }
	val search = remember { FocusRequester() }
	DialogBase(visible = true, onDismissRequest = onDismiss, contentAlignment = Alignment.TopCenter) {
		val keyboard = LocalSoftwareKeyboardController.current
		val term = requestSearchTerm(query)
		fun submit() {
			if (term == null) return
			// Transfer focus off the field before closing full-screen TV keyboards.
			close.requestFocus()
			keyboard?.hide()
			onSearch(term)
		}
		Column(
			Modifier.width(540.dp).padding(top = 30.dp).requestPanel(),
			verticalArrangement = Arrangement.spacedBy(13.dp),
		) {
			Text("Search library & Seerr", color = CinemaText, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
			SearchTextInput(
				query = query,
				placeholder = "Movies and TV shows",
				onQueryChange = { query = it.take(150) },
				onQuerySubmit = ::submit,
				modifier = Modifier.fillMaxWidth().onPreviewKeyEvent {
					if (it.type != KeyEventType.KeyDown) false
					else when (it.key) {
						Key.DirectionDown -> (if (term == null) close else search).requestFocus()
						Key.Enter, Key.NumPadEnter -> { submit(); true }
						else -> false
					}
				},
			)
			Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
				RequestButton("Search", Modifier.focusRequester(search), enabled = term != null, onClick = ::submit)
				RequestButton("Close", Modifier.focusRequester(close), onClick = onDismiss)
			}
		}
	}
}

internal fun RequestTitle.movieRequestProfile(profileId: Int?): QualityProfile? =
	if (type == "movie" && !usesExistingProfile && permits(RequestAction.Create))
		qualityProfiles.singleOrNull { it.id == profileId }
	else null

internal fun RequestTitle.requestMovie(profileId: Int?, guard: (() -> Unit) -> Unit, submit: (Int) -> Unit) {
	val quality = movieRequestProfile(profileId) ?: return
	guard { submit(quality.id) }
}

@Composable
private fun MovieRequestButton(sending: Boolean, request: () -> Unit) {
	val input = Modifier.freshOk(!sending, request)
	RequestButton(if (sending) "Requesting…" else "Request", input, enabled = !sending, onClick = request)
}

@Composable
internal fun RequestDetailsDialog(
	item: RequestTitle,
	client: RequestsClient,
	onDismiss: () -> Unit,
	onSuccess: (String) -> Unit,
) {
	val scope = rememberCoroutineScope()
	val safe = remember { FocusRequester() }
	var details by remember(item) { mutableStateOf<RequestTitle?>(null) }
	var selection by remember { mutableStateOf(emptySet<Int>()) }
	var profileId by remember(item) { mutableStateOf<Int?>(null) }
	var choosingQuality by remember(item) { mutableStateOf(false) }
	var reading by remember(item) { mutableStateOf(false) }
	var truncated by remember(item) { mutableStateOf(false) }
	val profile = details?.let { title ->
		title.qualityProfiles.firstOrNull { it.id == (profileId ?: title.defaultProfileId) }
	}
	var confirmation by remember { mutableStateOf<RequestAction?>(null) }
	var failure by remember { mutableStateOf<String?>(null) }
	var sending by remember { mutableStateOf(false) }
	LaunchedEffect(item) {
		// Refresh permissions before displaying any actions, including on an existing request.
		try {
			details = client.details(item)
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (error: Exception) {
			failure = requestError(error)
		}
	}
	fun dismiss() {
		if (sending) return
		when {
			reading -> reading = false
			choosingQuality -> choosingQuality = false
			confirmation != null -> confirmation = null
			else -> onDismiss()
		}
	}
	fun cleanup(target: CleanupScope, ticket: String) {
		val info = details ?: return
		if (sending || failure != null || confirmation != null) return
		sending = true
		val combined = target == CleanupScope.WithRadarr
		scope.launch {
			try {
				client.cleanup(info, combined, "Execute", ticket)
				onSuccess(if (combined) "Removed from Seerr and Radarr" else "Request deleted")
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (error: Exception) {
				failure = (error as? CleanupFailure)?.message
					?: "Removal could not be confirmed. Refresh and check the affected services before trying again."
			} finally {
				sending = false
			}
		}
	}
	val guard = org.jellyfin.androidtv.ui.settings.rememberAdminGuard()
	fun send(action: RequestAction, movieProfileId: Int? = null) {
		val info = details ?: return
		if (sending || failure != null) return
		if (movieProfileId != null) {
			if (action != RequestAction.Create || confirmation != null || choosingQuality || reading ||
				info.movieRequestProfile(profileId ?: info.defaultProfileId)?.id != movieProfileId) return
		} else if (action != confirmation) return
		val quality = if (action == RequestAction.Create && !info.usesExistingProfile) {
			profile?.id ?: return
		} else null
		sending = true
		safe.requestFocus()
		scope.launch {
			try {
				client.submit(info, action, selection, quality)
				onSuccess(action.success)
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (error: Exception) {
				failure = requestError(error, writing = true)
				confirmation = null
			} finally {
				sending = false
			}
		}
	}

	DialogBase(visible = true, onDismissRequest = ::dismiss) {
		val title = details ?: item
		val action = confirmation
		if (item.id == null && !choosingQuality && !reading && action == null) {
			val saved = rememberSavedTitles(client)
			var listNotice by remember { mutableStateOf<String?>(null) }
			val inList = saved.titles.any { it.key == title.key }
			val requestable = details != null && failure == null && title.permits(RequestAction.Create)
			val movieProfile = if (requestable) title.movieRequestProfile(profile?.id) else null
			val ready = requestable && (title.usesExistingProfile || profile != null) &&
				(!title.isSeries || selection.isNotEmpty())
			Box(Modifier.fillMaxSize()) {
				DiscoveryArt(title, Modifier.fillMaxSize())
				Column(
					Modifier.fillMaxHeight().width(620.dp).verticalScroll(rememberScrollState())
						.padding(start = 49.dp, top = 40.dp, bottom = 36.dp, end = 38.dp),
					verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
				) {
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
						RequestStatusBadge(LocalRequestProgress.current.resolve(title))
						val date = title.releaseDate?.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))
						Text(
							if (date != null) "RELEASE  ·  ${date.uppercase(Locale.ENGLISH)}" else title.kind.uppercase(Locale.ENGLISH),
							color = CinemaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
						)
					}
					Text(title.title, color = CinemaText, fontSize = 36.sp, fontWeight = FontWeight.Bold,
						letterSpacing = (-1.3).sp, lineHeight = 38.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
					title.upcomingSeasons.firstOrNull()?.let { season ->
						Text("Season ${season.number}  ·  ${season.airDate.format(calendarDate)}", color = CinemaText, fontSize = 14.sp)
					}
					Text(title.facts, color = CinemaText, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
					title.tagline?.let {
						Text(it, color = CinemaText, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1,
							overflow = TextOverflow.Ellipsis)
					}
					if (title.overview.isNotBlank()) Text(
						title.overview, color = CinemaMuted, fontSize = 14.sp, lineHeight = 20.sp,
						maxLines = if (title.isSeries) 3 else 4, overflow = TextOverflow.Ellipsis,
						onTextLayout = { truncated = it.hasVisualOverflow },
					)
					val credits = listOfNotNull(
						title.director?.let { "Directed by  $it" },
						title.cast.take(4).joinToString(", ").takeIf { it.isNotBlank() }?.let { "Starring  $it" },
					)
					if (credits.isNotEmpty()) Text(credits.joinToString("\n"), color = CinemaMuted, fontSize = 13.sp,
						lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
					when {
						failure != null -> Text(failure.orEmpty(), color = CinemaText, fontSize = 14.sp)
						details == null -> Text("Checking availability…", color = CinemaMuted, fontSize = 14.sp)
						!requestable -> Text(availabilityMessage(title), color = CinemaText, fontSize = 14.sp)
						else -> {
							when {
								title.usesExistingProfile -> Text("New seasons keep this show’s existing quality profile.",
									color = CinemaText, fontSize = 14.sp)
								title.qualityProfiles.isEmpty() -> Text("Quality profiles are unavailable. Reopen this title to try again.",
									color = CinemaText, fontSize = 14.sp)
								else -> RequestButton("Quality   ·   ${profile?.label ?: "Choose a profile"}   ›", enabled = !sending) { choosingQuality = true }
							}
							if (movieProfile != null) {
								Text("The download may start immediately.", color = CinemaText, fontSize = 14.sp)
							}
							if (title.isSeries) SeasonChoices(title, selection) { selection = it }
						}
					}
					Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						RequestButton("Close", Modifier.focusRequester(safe), onClick = ::dismiss)
						if (movieProfile != null) {
							MovieRequestButton(sending) {
								title.requestMovie(movieProfile.id, guard) { send(RequestAction.Create, it) }
							}
						} else if (requestable) {
							RequestButton("Request", enabled = ready && title.isSeries) { confirmation = RequestAction.Create }
						}
						if (inList || details != null) RequestButton(
							if (inList) "Remove from My List" else "Add to My List", active = inList, enabled = !sending,
							icon = if (inList) R.drawable.wave_check else R.drawable.wave_plus,
						) {
							saved.toggle(title)
							listNotice = if (inList) "Removed from My List" else "Added to My List"
						}
						if (truncated && details != null) RequestButton("Full synopsis", enabled = !sending) { reading = true }
					}
					LaunchedEffect(details, failure) { safe.requestFocus() }
				}
				CinemaNotice(listNotice) { listNotice = null }
			}
			return@DialogBase
		}
		Row(
			Modifier.width(if (title.id != null) 790.dp else 740.dp).requestPanel(), horizontalArrangement = Arrangement.spacedBy(24.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			RequestPoster(title, Modifier.width(165.dp), showBadge = title.id == null)
			if (choosingQuality) {
				QualityChoices(title, profile, onBack = ::dismiss) {
					profileId = it.id
					choosingQuality = false
				}
				return@Row
			}
			if (reading) {
				Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(13.dp)) {
					Text(
						title.title, color = CinemaText, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
						maxLines = 1, overflow = TextOverflow.Ellipsis,
					)
					Text(
						title.overview, Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
						color = CinemaText, fontSize = 15.sp, lineHeight = 22.sp,
					)
					RequestButton("Back", Modifier.focusRequester(safe), onClick = ::dismiss)
					LaunchedEffect(Unit) { safe.requestFocus() }
				}
				return@Row
			}
			Column(
				Modifier.weight(1f),
				verticalArrangement = Arrangement.spacedBy(11.dp),
			) {
				Text(
					title.title, color = CinemaText, fontSize = 25.sp, fontWeight = FontWeight.SemiBold,
					letterSpacing = (-0.65).sp, lineHeight = 29.sp,
					maxLines = 2, overflow = TextOverflow.Ellipsis,
				)
				Text(title.metadata, color = CinemaMuted, fontSize = 14.sp)
				val seasons = if (title.id != null) title.seasons else if (action != null) selection.sorted() else emptyList()
				if (seasons.isNotEmpty()) Text(
					seasonLabel(seasons), color = CinemaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
				)
				if (sending && action == null) {
					Text("Removing…", color = CinemaMuted, fontSize = 14.sp)
					return@Column
				}
				when {
					failure != null -> Text(failure.orEmpty(), color = CinemaText, fontSize = 14.sp)
					details == null -> Text(
						if (item.id == null) "Checking availability…" else "Checking request…",
						color = CinemaMuted, fontSize = 14.sp,
					)
					action != null -> Text(
						if (sending) "Saving…" else when (action) {
							RequestAction.Create -> if (title.usesExistingProfile) {
								"Request these seasons with the existing quality profile? The download may start immediately."
							} else {
								"Use the ${profile?.name} profile? The download may start immediately."
							}
							RequestAction.Approve -> "Approve this request and allow it to download?"
							RequestAction.Decline -> "Decline this request?"
							RequestAction.Cancel -> "Cancel this request?"
						},
						color = CinemaText, fontSize = 16.sp, fontWeight = FontWeight.Medium,
					)
					else -> RequestInfo(title)
				}
				val manage = details != null && title.id != null && action == null && failure == null && title.canDeleteRequest
				if (manage && title.canManage) {
					Row(Modifier.padding(top = RequestActionPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						for (option in listOf(RequestAction.Approve, RequestAction.Decline).filter(title::permits)) {
							RequestButton(option.label) { confirmation = option }
						}
					}
				}
				if (manage) {
					RequestCleanupActions(title, client, safe, ::dismiss, ::cleanup) { failure = it }
				} else Row(
					Modifier.fillMaxWidth().padding(top = if (title.id != null) RequestActionPadding else 5.dp),
					horizontalArrangement = Arrangement.spacedBy(8.dp),
				) {
					val dismissLabel = if (action == null) "Close" else "Back"
					RequestButton(dismissLabel, Modifier.focusRequester(safe), onClick = ::dismiss)
					if (action != null) {
						RequestButton(action.label, enabled = !sending) {
							if (action == RequestAction.Create) guard { send(action) } else send(action)
						}
					} else if (details != null && failure == null) {
						for (option in RequestAction.entries.filter(title::permits)) {
							val ready = option != RequestAction.Create ||
								((title.usesExistingProfile || profile != null) && (!title.isSeries || selection.isNotEmpty()))
							RequestButton(option.label, enabled = ready) { confirmation = option }
						}
					}
				}
				// Enter the confirmation on Back, never on a write action.
				LaunchedEffect(action, failure, details) { safe.requestFocus() }
			}
		}
	}
}

@Composable
private fun RequestInfo(title: RequestTitle) {
	val progress = LocalRequestProgress.current
	val atOpen = remember(title) { progress }
	val badge = if (progress === atOpen) RequestProgress().resolve(title) else progress.resolve(title)
	val indicator = badge.takeIf { it.status in requestBadges }
	val fallback = badge.status.ifBlank { title.requestState.orEmpty() }
	val date = remember(title.requestedAt) {
		title.requestedAt?.let {
			try {
				Instant.parse(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
			} catch (_: DateTimeException) {
				null
			}
		}
	}
	val requester = title.requestedBy?.takeIf(String::isNotBlank)
	Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
		if (fallback.isNotBlank()) RequestField("Status", fallback, indicator)
		badge.transferLabel()?.let { RequestField("Transfer", it) }
		RequestField("Quality", title.profileName?.takeIf(String::isNotBlank) ?: "Server default")
		if (date != null) RequestField("Requested", if (requester != null) "$date by $requester" else date)
		else if (requester != null) RequestField("Requested by", requester)
	}
}

@Composable
private fun RequestField(label: String, value: String, badge: DownloadBadge? = null) {
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
		Text(label, Modifier.width(108.dp), color = CinemaMuted, fontSize = 13.sp)
		if (badge != null) {
			RequestStatusBadge(badge, if (badge.downloadPercent != null) Modifier.width(132.dp) else Modifier)
			etaLabel(badge.etaSeconds)?.let { Text(it, Modifier.padding(start = 11.dp), color = CinemaMuted, fontSize = 13.sp) }
		} else Text(
			value, color = CinemaText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
			maxLines = 1, overflow = TextOverflow.Ellipsis,
		)
	}
}

@Composable
private fun QualityChoices(
	title: RequestTitle,
	current: QualityProfile?,
	onBack: () -> Unit,
	onSelect: (QualityProfile) -> Unit,
) {
	val focus = remember { FocusRequester() }
	var highlighted by remember { mutableStateOf(current) }
	Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
		Text("Choose quality", color = CinemaText, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
		Text(
			highlighted?.description ?: "Choose a profile for this request.", color = CinemaMuted,
			fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
		)
		Column(
			Modifier.heightIn(max = 322.dp).verticalScroll(rememberScrollState()),
			verticalArrangement = Arrangement.spacedBy(6.dp),
		) {
			for (profile in title.qualityProfiles) {
				val selected = profile == current
				val label = if (profile.id == title.defaultProfileId) "${profile.label}   ·   Default" else profile.label
				val modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) highlighted = profile }
				RequestButton(
					label, if (selected) modifier.focusRequester(focus) else modifier,
					active = selected, icon = if (selected) R.drawable.cinema_check else null,
				) { onSelect(profile) }
			}
		}
		RequestButton("Back", if (current == null) Modifier.focusRequester(focus) else Modifier, onClick = onBack)
		LaunchedEffect(Unit) { focus.requestFocus() }
	}
}

@Composable
private fun SeasonChoices(title: RequestTitle, selected: Set<Int>, onChange: (Set<Int>) -> Unit) {
	val available = title.availableSeasons
	val missing = title.status == "Partial" || title.usesExistingProfile
	Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
		Text(
			if (missing) "Missing seasons" else "Choose seasons",
			color = CinemaText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
		)
		Spacer(Modifier.weight(1f))
		Text("Whole seasons only   ·   ${selected.size} of ${available.size} selected", color = CinemaMuted, fontSize = 12.sp)
	}
	Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
		val all = available.size == selected.size
		if (available.size > 1) RequestButton(
			if (missing) "All missing" else "All released", Modifier.width(132.dp), active = all, icon = if (all) R.drawable.cinema_check else null,
		) {
			onChange(if (all) emptySet() else available.toSet())
		}
		for (season in available) {
			val chosen = season in selected
			RequestButton(
				"S$season", Modifier.width(if (season > 99) 99.dp else 84.dp),
				active = chosen, icon = if (chosen) R.drawable.cinema_check else null,
			) {
				onChange(if (chosen) selected - season else selected + season)
			}
		}
	}
}

internal fun seasonLabel(seasons: List<Int>): String {
	val groups = mutableListOf<String>()
	var start = 0
	for (index in seasons.indices) {
		if (index != seasons.lastIndex && seasons[index + 1] == seasons[index] + 1) continue
		groups += if (start == index) seasons[index].toString() else "${seasons[start]}–${seasons[index]}"
		start = index + 1
	}
	return (if (seasons.size == 1) "Season " else "Seasons ") + groups.joinToString()
}
