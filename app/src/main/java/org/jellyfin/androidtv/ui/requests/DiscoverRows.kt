package org.jellyfin.androidtv.ui.requests

import androidx.activity.compose.LocalActivity
import org.jellyfin.androidtv.ui.browsing.MainActivity
import org.jellyfin.androidtv.ui.base.LoadingShelf
import org.jellyfin.androidtv.ui.itemdetail.RatingBadges
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.sdk.model.api.BaseItemDto

internal class DiscoverShelfLayout(width: Dp, height: Dp) {
	val header = 22.dp
	val gap = 12.dp
	val rowSpace = 20.dp
	val top = header + gap + 5.dp
	val bottom = 12.dp
	// Fit two complete shelves when possible. Leave a small allowance for pixel rounding.
	private val available = height - top - bottom - rowSpace - header - gap - 4.dp
	val tileWidth = minOf((width - 12.dp * 6) / 7, maxOf(90.dp, available / 3))
	val tileHeight = tileWidth * 1.5f
	val spacing = (width - tileWidth * 7) / 6
	val rankWidth = (width - tileWidth * 5 - spacing * 4) / 4

	fun viewAllInset(size: Int, ranked: Boolean): Dp {
		val missing = ((if (ranked) 4 else 6) - size).coerceAtLeast(0)
		return (tileWidth + spacing + if (ranked) rankWidth else 0.dp) * missing
	}
}

// Leave the column in place whenever the focused tile's heading and shadow fit.
internal class DiscoverScrollSpec(private val heading: Float, private val bottom: Float) : BringIntoViewSpec {
	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
		val spare = containerSize - size
		if (spare <= 0f) return 0f
		val top = heading.coerceAtMost(spare)
		return offset - offset.coerceIn(top, (spare - bottom).coerceAtLeast(top))
	}
}

internal object DiscoverRowScroll : BringIntoViewSpec {
	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
		offset - (containerSize - size) / 2f
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DiscoverViewport(position: ScrollState, content: @Composable ColumnScope.(DiscoverShelfLayout) -> Unit) {
	BoxWithConstraints(Modifier.fillMaxSize()) {
		val layout = remember(maxWidth, maxHeight) { DiscoverShelfLayout(maxWidth, maxHeight) }
		val density = LocalDensity.current
		val scroll = remember(density, layout) {
			with(density) { DiscoverScrollSpec(layout.top.toPx(), layout.bottom.toPx()) }
		}
		CompositionLocalProvider(LocalBringIntoViewSpec provides scroll) {
			Column(Modifier.fillMaxWidth().verticalScroll(position)) { content(layout) }
		}
	}
}

internal fun initialShelfCount(total: Int, entering: Boolean, feature: Boolean, collections: Boolean) = when {
	!entering -> total
	feature && collections -> 0
	else -> minOf(2, total)
}

internal fun adjacentShelf(sizes: List<Int>, index: Int, direction: Int, mounted: Int = sizes.size): Int? {
	require(direction == -1 || direction == 1)
	var next = index + direction
	while (next in sizes.indices && next < mounted) {
		if (sizes[next] > 0) return next
		next += direction
	}
	return null
}

internal fun shelfPosterIndex(saved: Int?, size: Int) =
	if (size <= 0) null else saved?.takeIf { it in 0 until size } ?: 0

internal fun DiscoveryShelf.posterIndex(identity: String?) =
	shelfPosterIndex(items.indexOfFirst { it.discoverIdentity == identity }, items.size)

// A single rail selection may straddle two compositions. Only its catalog data
// is handed over, after the new screen has checked capabilities for itself.
internal class DiscoverPreview(
	val client: RequestsClient,
	private val started: TimeMark = TimeSource.Monotonic.markNow(),
) {
	val feed = DiscoverFeed()
	private var claimed = false

	fun take(current: RequestsClient): DiscoverFeed? {
		if (claimed) return null
		claimed = true
		return feed.takeIf { started.elapsedNow() < 5.seconds && current.acceptsPreviewFrom(client) }
	}
}

internal class DiscoverFeed {
	var shelves by mutableStateOf<List<DiscoveryShelf>?>(null)
		private set
	var library by mutableStateOf<List<BaseItemDto>?>(null)
		private set
	var picks by mutableStateOf(emptyList<FeaturePick>())
		private set
	var error by mutableStateOf<String?>(null)
		private set
	private var history: List<BaseItemDto>? = null
	private val loading = Mutex()

	// When the preview is disposed, its unfinished requests are cancelled. The
	// live page can continue from the last successful response without a reset.
	suspend fun load(client: RequestsClient): Unit = loading.withLock {
		coroutineScope {
			val watched = launch {
				if (history == null) history = try {
					client.watched()
				} catch (cancelled: CancellationException) {
					throw cancelled
				} catch (_: Exception) { emptyList() }
			}
			val titles = launch {
				if (library == null) library = try {
					client.library()
				} catch (cancelled: CancellationException) {
					throw cancelled
				} catch (_: Exception) { emptyList() }
			}
			if (shelves == null) try {
				val rows = client.discover().filter { it.items.isNotEmpty() }
				// Let near-simultaneous responses settle before choosing the hero.
				// Slow history must neither block browsing nor swap a visible title.
				withTimeoutOrNull(180) {
					watched.join()
					titles.join()
				}
				val local = library.orEmpty()
				val recent = history.orEmpty()
				picks = withContext(Dispatchers.Default) {
					featurePicks(DiscoverySection.ForYou.shelves(rows), local, recent)
				}
				error = null
				shelves = rows
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (failure: Exception) {
				error = requestError(failure)
			}
		}
	}
}

@Composable
internal fun DiscoverRows(
	client: RequestsClient, tab: FocusRequester, menu: FocusRequester,
	onSearch: () -> Unit, onRequests: () -> Unit, onSelect: (RequestTitle) -> Unit,
	preview: DiscoverPreview? = null,
) {
	val sections = remember(client) { discoverySections(client.filtersAvailable, client.advancedFilters) }
	var selectedSection by rememberSaveable { mutableStateOf(DiscoverySection.ForYou) }
	val section = selectedSection.takeIf { it in sections } ?: DiscoverySection.ForYou
	var retry by remember { mutableIntStateOf(0) }
	val host = LocalActivity.current as? MainActivity
	val feed = remember(client, retry, preview) {
		val opening = if (retry == 0 && preview == null) host?.railHandoff?.current?.discover else null
		preview?.feed ?: opening?.take(client) ?: DiscoverFeed()
	}
	LaunchedEffect(feed) { feed.load(client) }
	val shelves = feed.shelves
	val library = feed.library
	val error = feed.error
	val collections = remember(library) { discoveryCollections(library.orEmpty()) }
	val local = rememberLibraryOpener()
	val open = rememberDiscoverPlayer(client, onSelect)
	fun select(item: RequestTitle) {
		if (preview == null) open(item, library.orEmpty().availableVersions(item))
	}
	val rows = remember(section, shelves) { section.shelves(shelves.orEmpty()) }
	val forYou = section == DiscoverySection.ForYou
	val picks = if (forYou) feed.picks else emptyList()
	// The feature and collection strip together fill the first viewport. Do not
	// measure every LazyRow on the same frame as the permissions result.
	val entering = forYou && (preview != null || host?.railHandoff?.current?.discover != null)
	val previews = remember(rows) { rows.previews() }
	var mounted by remember(section, previews) {
		mutableIntStateOf(initialShelfCount(previews.size, entering, picks.isNotEmpty(), collections.isNotEmpty()))
	}
	LaunchedEffect(entering, section, previews) {
		if (!entering) while (mounted < previews.size) {
			withFrameNanos { }
			mounted++
		}
	}
	val catalogState = rememberSaveableStateHolder()
	val scroll = key(section, retry) { rememberScrollState() }
	val selection = rememberSaveable { mutableStateOf<String?>(null) }
	Box(Modifier.fillMaxSize()) {
		picks.getOrNull(picks.featureIndex(selection.value))?.let { DiscoverBackdrop(it.item, scroll) }
		Column(requestScreen) {
			DiscoverHeader(
				section, sections, tab, menu,
				onSection = {
					if (it == section) retry++ else selectedSection = it
				},
				onSearch = onSearch, onRequests = onRequests,
			)
			if (section == DiscoverySection.Seasons) {
				key(retry) { LibrarySeasons(client, tab, menu, onSelect) }
				return@Column
			}
			if (section == DiscoverySection.Calendar || section == DiscoverySection.Filters || section == DiscoverySection.Streaming) {
				catalogState.SaveableStateProvider(section.name) {
					BrowseCatalog(client, section == DiscoverySection.Calendar, shelves?.firstOrNull { it.key == "upcoming" },
						tab, menu, ::select, streaming = section == DiscoverySection.Streaming, reload = retry)
				}
				return@Column
			}
			if (section == DiscoverySection.Saved) {
				val saved = rememberSavedTitles(client)
				if (saved.titles.isEmpty()) {
					LaunchedEffect(Unit) { tab.requestFocus() }
					Text("No saved titles yet", color = CinemaText, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
					Text("Open a title and select Add to My List. Your list stays on this TV for this profile.",
						Modifier.padding(top = 8.dp), color = CinemaMuted, fontSize = 14.sp)
				} else {
					val titles = saved.titles
					PosterGrid { cell ->
						posterRows(titles, { "${it.type}-${it.tmdbId}" }) { index, item ->
							val matches = library.orEmpty().matchingVersions(item)
							val modifier = cell.focusProperties {
								if (index % 5 == 0) left = menu
								if (index < 5) up = tab
							}
							if (matches.isEmpty()) RequestTile(item, modifier) { onSelect(item) }
							else LibraryTile(matches, modifier) { local(matches) }
						}
					}
				}
				return@Column
			}
			val feature = remember { FocusRequester() }
			val above = if (picks.isNotEmpty()) feature else tab
			var expanded by remember { mutableStateOf<DiscoveryShelf?>(null) }
			// Keep requesters stable as rows attach. Never direct Down at an unbound row.
			val sizes = remember(previews) { previews.map { it.items.size } }
			val posters = remember(previews) { List(previews.size) { FocusRequester() } }
			var returnTo by remember(previews) { mutableStateOf<FocusRequester?>(null) }
			LaunchedEffect(expanded) {
				if (expanded == null) {
					returnTo?.requestFocus()
					returnTo = null
				}
			}
			key(section, retry) {
				DiscoverViewport(scroll) { layout ->
					if (forYou) {
						val height = 221.dp
						if (picks.isNotEmpty()) DiscoveryFeature(picks, tab, menu, feature, height, ::select, library.orEmpty(), selection)
						else if (shelves == null && error == null) LoadingShelf(height, 1)
						if (library == null) {
							LoadingShelf(146.5.dp, 3)
							Spacer(Modifier.height(7.dp)) // Match the collection strip’s 25 dp bottom inset.
						} else if (collections.isNotEmpty()) CollectionStrip(collections, menu, above)
						if (rows.isNotEmpty() && (picks.isNotEmpty() || collections.isNotEmpty())) {
							Row(Modifier.fillMaxWidth().padding(bottom = 15.dp), verticalAlignment = Alignment.CenterVertically) {
								Text("BROWSE", Modifier.padding(end = 14.dp), color = CinemaMuted,
									fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp)
								Box(Modifier.weight(1f).height(1.dp).background(Color(0x22FFFFFF)))
							}
						}
					} else {
						Spacer(Modifier.height(5.dp))
						if (shelves == null && error == null) LoadingShelf(layout.tileHeight, 7)
					}
					if (rows.isEmpty() && (shelves != null || error != null)) {
						Text(
							error ?: "No titles available.",
							color = CinemaMuted, fontSize = 15.sp,
						)
						RequestButton("Try again", Modifier.padding(top = 12.dp)) {
							tab.requestFocus()
							retry++
						}
					}
					previews.forEachIndexed { index, shelf ->
						if (index >= mounted) return@forEachIndexed
						key(shelf.key) {
							val previous = adjacentShelf(sizes, index, -1)?.let { posters[it] }
								?: above.takeIf { !forYou || collections.isEmpty() }
							val next = adjacentShelf(sizes, index, 1, mounted)?.let { posters[it] }
							PagedShelf(client, rows[index], preview = shelf) { page, full, status, onFocus ->
								DiscoverRow(
									page, layout, previous, menu, posters[index], next, library.orEmpty(),
									status, onFocus, onExpand = { returnTo = it; expanded = full }, onSelect = ::select,
								)
							}
						}
					}
				}
			}
			expanded?.let { category ->
				DialogBase(visible = true, onDismissRequest = { expanded = null }) {
					val back = remember { FocusRequester() }
					PagedShelf(client, category) { page, _, status, onFocus ->
						Column(Modifier.fillMaxSize().background(CinemaNight).padding(start = 44.dp, end = 44.dp, top = 27.dp)) {
							Row(
								Modifier.fillMaxWidth().padding(bottom = 16.dp),
								verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(17.dp),
							) {
								RequestButton("Back", Modifier.focusRequester(back)) { expanded = null }
								Text(page.title, Modifier.weight(1f), color = CinemaText, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
								if (status != null) Text(status, color = CinemaMuted, fontSize = 13.sp)
							}
							RequestPosterGrid(page.items, back, onFocus = onFocus, onSelect = ::select)
						}
					}
				}
			}
		}
	}
}

// Keep View all within two pages on the remote. The grid can continue to the server's page limit.
internal fun DiscoveryShelf.shouldLoadMore(index: Int, preview: Boolean) =
	hasMore && page < (if (preview) 2 else 500) && index in items.indices && index >= items.size - 5

// Append against the unfiltered feed so a suppressed first-page title cannot reappear on a later page.
internal fun DiscoveryShelf.previewWithPages(first: DiscoveryShelf, full: DiscoveryShelf) =
	if (first == full) this else full.copy(items = items + full.items.drop(first.items.size))

@Composable
private fun PagedShelf(
	client: RequestsClient, first: DiscoveryShelf, preview: DiscoveryShelf? = null,
	content: @Composable (DiscoveryShelf, DiscoveryShelf, String?, (Int) -> Unit) -> Unit,
) {
	var shelf by remember { mutableStateOf(first) }
	var requested by remember { mutableIntStateOf(first.page) }
	var failed by remember { mutableStateOf(false) }

	val visible = remember(shelf, preview) { preview?.previewWithPages(first, shelf) ?: shelf }
	// Crossing the threshold repeatedly must not cancel and restart the same request.
	LaunchedEffect(requested) {
		if (requested <= shelf.page) return@LaunchedEffect
		try {
			val next = client.discover(shelf.key, requested).single()
			shelf = shelf.append(next)
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			failed = true
		}
	}
	val status = when {
		failed && preview != null -> "Try View all for more"
		failed -> "Select the active tab to reload."
		requested > shelf.page -> "Loading more…"
		else -> null
	}
	content(visible, shelf, status) { index ->
		if (visible.shouldLoadMore(index, preview != null)) requested = visible.page + 1
	}
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DiscoverRow(
	shelf: DiscoveryShelf, layout: DiscoverShelfLayout, top: FocusRequester?, menu: FocusRequester,
	landing: FocusRequester, below: FocusRequester?, library: List<BaseItemDto>,
	status: String?, onFocus: (Int) -> Unit, onExpand: (FocusRequester) -> Unit, onSelect: (RequestTitle) -> Unit,
) {
	var poster by remember { mutableStateOf<RequestTitle?>(null) }
	var lastPoster by rememberSaveable { mutableStateOf<String?>(null) }
	val target = shelf.posterIndex(lastPoster)
	// Restore by title rather than a saved pixel offset when the feed has changed.
	val rail = remember { LazyListState(firstVisibleItemIndex = target ?: 0) }
	val restore = remember { FocusRequester() }
	val ranked = shelf.key == "trending"
	// A late page must not move View all under a remote press.
	var held by remember { mutableStateOf<DiscoveryShelf?>(null) }
	val titles = (held ?: shelf).items
	val vertical = Modifier.focusProperties {
		if (top != null) up = top
		down = below ?: FocusRequester.Cancel
	}
	Column(
		Modifier.fillMaxWidth().focusRequester(landing)
			.focusProperties {
				// Vertical navigation always targets an attached group, even during a horizontal fling.
				onEnter = {
					if (rail.layoutInfo.visibleItemsInfo.any { it.index == target }) restore.requestFocus()
				}
			}
			.focusGroup().padding(bottom = layout.rowSpace),
	) {
		Row(
			Modifier.fillMaxWidth().height(layout.header),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Text(
				shelf.title.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) },
				color = CinemaText, fontSize = 17.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp,
				letterSpacing = (-0.65).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
			)
			Spacer(Modifier.width(18.dp))
			poster?.let { item ->
				val badge = LocalRequestProgress.current.resolve(item)
				val scores = item.visibleScores(library)
				val caption = listOfNotNull(
					item.title, item.kind, item.year?.toString(), releaseLabel(item.releaseDate), badge.status, etaLabel(badge.etaSeconds),
				).filter(String::isNotBlank).joinToString("  ·  ")
				Text(
					caption, Modifier.weight(1f).padding(end = 9.dp), color = CinemaMuted,
					fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
				Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					RatingBadges(scores)
				}
			}
			if (status != null) Text(status, Modifier.padding(start = 9.dp), color = CinemaMuted, fontSize = 13.sp)
		}
		Spacer(Modifier.height(layout.gap))
		val tile = vertical.width(layout.tileWidth).height(layout.tileHeight)
		CompositionLocalProvider(LocalBringIntoViewSpec provides DiscoverRowScroll) {
			LazyRow(Modifier.fillMaxWidth(), state = rail, horizontalArrangement = Arrangement.spacedBy(layout.spacing)) {
				itemsIndexed(titles, key = { _, item -> item.discoverIdentity }) { position, item ->
					Row(verticalAlignment = Alignment.Bottom) {
						if (ranked) Text(
							(position + 1).toString(), Modifier.width(layout.rankWidth), color = Color(0xFFB8B8BE),
							fontSize = if (position < 9) 66.sp else 44.sp, fontWeight = FontWeight.Bold,
							letterSpacing = (-4).sp, lineHeight = 72.sp, maxLines = 1,
						)
						DiscoveryTile(
							item, tile.then(if (position == target) Modifier.focusRequester(restore) else Modifier)
								.onFocusChanged {
									if (it.isFocused) {
										lastPoster = item.discoverIdentity
										poster = item
										onFocus(position)
									} else if (poster == item) poster = null
								}.focusProperties { if (position == 0) left = menu },
						) { onSelect(item) }
					}
				}
				item(key = "view-all") {
					Box(Modifier.padding(start = layout.viewAllInset(titles.size, ranked))) {
						ViewAllTile(tile.focusProperties { right = FocusRequester.Cancel }.onFocusChanged {
							held = if (it.isFocused) shelf else null
						}) {
							// The row still owns focus under the dialog. Requesting the group
							// again would bypass onEnter and choose its leftmost visible tile.
							onExpand(if (rail.layoutInfo.visibleItemsInfo.any { it.index == target }) restore else landing)
						}
					}
				}
			}
		}
	}
}

@Composable
internal fun ViewAllTile(modifier: Modifier, onClick: () -> Unit) {
	val shape = RoundedCornerShape(8.dp)
	var focused by remember { mutableStateOf(false) }
	val ink = if (focused) CinemaNight else CinemaIvory
	ButtonBase(
		onClick = onClick, shape = shape,
		modifier = modifier.onFocusChanged { focused = it.isFocused }
			.border(1.dp, if (focused) CinemaIvory else Color(0x24FFFFFF), shape),
		colors = ButtonDefaults.colors(containerColor = Color(0xFF202126), focusedContainerColor = CinemaIvory),
	) {
		Column(
			Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.spacedBy(8.dp),
		) {
			Icon(painterResource(R.drawable.wave_right), null, Modifier.size(23.dp), tint = ink)
			Text("View all", color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
		}
	}
}
