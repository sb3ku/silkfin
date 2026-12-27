// Modified for Reelshade on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.search

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.AndroidFragment
import androidx.fragment.compose.content
import androidx.leanback.app.RowsSupportFragment
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.CinemaNight
import org.jellyfin.androidtv.ui.base.CinemaText
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.home.CinemaVersionPicker
import org.jellyfin.androidtv.ui.home.CinemaVersions
import org.jellyfin.androidtv.ui.home.TitleActions
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.requests.LocalRequestAccess
import org.jellyfin.androidtv.ui.requests.requestSearchTerm
import org.jellyfin.androidtv.ui.search.composable.SearchTextInput
import org.jellyfin.androidtv.ui.search.composable.SearchVoiceInput
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaPage
import org.jellyfin.androidtv.ui.shared.toolbar.CinemaShell
import org.jellyfin.androidtv.ui.shared.toolbar.navigationColors
import org.jellyfin.androidtv.util.speech.rememberSpeechRecognizerAvailability
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

class SearchFragment : Fragment() {
	companion object {
		const val EXTRA_QUERY = "query"
	}

	// The results view is detached while Details is open. Keep the title identity
	// on this fragment, so a reordered row cannot restore a different film.
	private data class ResultAnchor(val profile: String, val item: java.util.UUID)
	private var returnTo: ResultAnchor? = null

	private fun rememberResult(card: BaseRowItem) {
		returnTo = ResultAnchor(SilkfinPrefs.current() ?: return, card.baseItem?.id ?: return)
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		val viewModel = koinViewModel<SearchViewModel>()
		val delegate = koinInject<SearchFragmentDelegate> { parametersOf(requireContext()) }
		val searchFragmentDelegate = remember { delegate }
		val navigation = koinInject<NavigationRepository>()
		val results by viewModel.searchResultsFlow.collectAsState()
		var atFirstCard by remember { mutableStateOf(true) }
		var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
		val textInputFocusRequester = remember { FocusRequester() }
		val resultFocusRequester = remember { FocusRequester() }
		var held by remember { mutableStateOf<BaseRowItem?>(null) }
		val speechRecognizerAvailability = rememberSpeechRecognizerAvailability()
		var rowsSupportFragment by remember { mutableStateOf<RowsSupportFragment?>(null) }
		val restoring = remember { returnTo }
		LaunchedEffect(rowsSupportFragment, results) {
			val rows = rowsSupportFragment ?: return@LaunchedEffect
			viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				val anchor = returnTo ?: return@repeatOnLifecycle
				// Enter the Compose focus group before selecting a Leanback child. Selection
				// alone can leave a poster without a focus ring until the next key press.
				repeat(36) {
					delay(40)
					if (returnTo !== anchor || anchor.profile != SilkfinPrefs.current()) return@repeatOnLifecycle
					val shelves = searchFragmentDelegate.rowsAdapter
					for (i in 0 until shelves.size()) {
						val list = (shelves[i] as? ListRow)?.adapter ?: continue
						val index = (0 until list.size()).firstOrNull {
							(list[it] as? BaseRowItem)?.baseItem?.id == anchor.item
						} ?: continue
						if (rows.view?.hasWindowFocus() != true) break
						if (rows.view?.hasFocus() != true) resultFocusRequester.requestFocus()
						if (rows.selectedPosition != i) rows.setSelectedPosition(i, false)
						val grid = (rows.findRowViewHolderByPosition(i) as? ListRowPresenter.ViewHolder)?.gridView ?: break
						if (grid.selectedPosition != index) grid.selectedPosition = index
						val card = grid.findViewHolderForAdapterPosition(index)?.itemView ?: break
						if (!card.hasFocus()) {
							card.requestFocus()
							break
						}
						if (returnTo === anchor) returnTo = null
						return@repeatOnLifecycle
					}
				}
				if (returnTo === anchor) {
					returnTo = null
					if (rows.view?.hasFocus() != true) textInputFocusRequester.requestFocus()
				}
			}
		}

		LaunchedEffect(Unit) {
			val extraQuery = arguments?.getString(EXTRA_QUERY)
			if (restoring != null) {
				viewModel.searchImmediately(query.text)
			} else if (!extraQuery.isNullOrBlank()) {
				query = query.copy(text = extraQuery)
				viewModel.searchImmediately(extraQuery)
				resultFocusRequester.requestFocus()
			} else {
				textInputFocusRequester.requestFocus()
			}

			viewModel.searchResultsFlow.collect { results ->
				searchFragmentDelegate.showResults(results) { held = it }
			}
		}

		CinemaShell(CinemaPage.Search, textInputFocusRequester, onRemoteInput = { returnTo = null }, returningToCard = restoring != null) { menu ->
			val access = LocalRequestAccess.current
			val canSearchAll = access.client != null
			LaunchedEffect(access.checking) {
				if (!access.checking) (activity as? org.jellyfin.androidtv.ui.browsing.MainActivity)
					?.railHandoff?.arrived(CinemaPage.Search, null, null)
			}
			val canRequest = canSearchAll && requestSearchTerm(query.text) != null
			val keyboard = LocalSoftwareKeyboardController.current
			val requestFocus = remember { FocusRequester() }
			// Never send partial speech, typeahead or deep-link queries to Seerr.
			fun submit() {
				val term = requestSearchTerm(query.text)
				if (canSearchAll && term != null) {
					if (canRequest) requestFocus.requestFocus()
					keyboard?.hide()
					navigation.navigate(Destinations.requestSearch(term))
				} else {
					viewModel.searchImmediately(query.text)
					resultFocusRequester.requestFocus()
				}
			}
			var versions by remember { mutableStateOf<CinemaVersions?>(null) }
			held?.let { card ->
				card.baseItem?.let { item ->
					TitleActions({ held = null }, {
						if (card is CinemaVersions) versions = card else {
							rememberResult(card)
							navigation.navigate(Destinations.itemDetails(item.id))
						}
					}, local = item)
				}
			}
			versions?.let { row ->
				CinemaVersionPicker(row.choices, { versions = null }) {
					versions = null
					rememberResult(row)
					navigation.navigate(Destinations.itemDetails(it))
				}
			}
			Column(Modifier.fillMaxSize().background(CinemaNight).padding(start = 32.dp, top = 32.dp)) {
				Text("Search", Modifier.padding(start = 56.dp, bottom = 20.dp), color = CinemaText,
					fontWeight = FontWeight.SemiBold, fontSize = 34.sp, letterSpacing = (-1.6).sp)
				Row(
					horizontalArrangement = Arrangement.spacedBy(16.dp),
					verticalAlignment = Alignment.CenterVertically,
					modifier = Modifier
						.focusProperties { left = menu }
						.focusRestorer()
						.focusGroup()
						.padding(horizontal = 56.dp)
				) {
					if (speechRecognizerAvailability) {
						SearchVoiceInput(
							onQueryChange = { query = query.copy(text = it) },
							onQuerySubmit = {
								viewModel.searchImmediately(query.text)
								resultFocusRequester.requestFocus()
							}
						)
					}

					SearchTextInput(
						query = query.text,
						placeholder = if (canSearchAll) "Search library & Seerr" else "Search your library",
						onQueryChange = {
							query = query.copy(text = it)
							viewModel.searchDebounced(query.text)
						},
						onQuerySubmit = ::submit,
						modifier = Modifier
							.weight(1f)
							.focusRequester(textInputFocusRequester)
							.onKeyEvent {
								if (it.type != KeyEventType.KeyDown) false
								else when {
									it.key == Key.DirectionRight && canRequest -> requestFocus.requestFocus()
									it.key == Key.DirectionLeft -> menu.requestFocus()
									else -> false
								}
							}
							.onPreviewKeyEvent {
								when {
									it.type != KeyEventType.KeyDown -> false
									it.key == Key.DirectionDown && results.any { group -> group.items.isNotEmpty() } ->
										resultFocusRequester.requestFocus()
									it.key == Key.DirectionDown && canRequest -> requestFocus.requestFocus()
									it.key == Key.DirectionLeft && query.text.isEmpty() -> menu.requestFocus()
									else -> false
								}
							},
					)
					if (canRequest) {
						ButtonBase(
							modifier = Modifier.height(48.dp).focusRequester(requestFocus),
							colors = navigationColors(Color(0xFF2A2B30)),
							onClick = ::submit,
						) {
							Text("Search all", Modifier.padding(horizontal = 16.dp).align(Alignment.Center), fontWeight = FontWeight.SemiBold)
						}
					}
				}

				if (canSearchAll && query.text.isBlank()) {
					Text("Type to browse your library. Submit a title to include Seerr results.",
						Modifier.padding(start = 56.dp, top = 20.dp), color = CinemaMuted, fontSize = 14.sp)
				}
				if (query.text.isNotBlank() && results.isNotEmpty() && results.all { it.items.isEmpty() }) {
					Text("No matches in your library", Modifier.padding(start = 56.dp, top = 20.dp), color = CinemaMuted, fontSize = 14.sp)
				}
				// The leanback code has its own awful focus handling that doesn't work properly with Compose view inteop to workaround this
				// issue we add custom behavior that only allows focus exit when the current selected row is the first one. Additionally when
				// we do switch the focus, we reset the leanback state so it won't cause weird behavior when focus is regained

				AndroidFragment<RowsSupportFragment>(
					modifier = Modifier
						.focusGroup()
						.focusRequester(resultFocusRequester)
						.onPreviewKeyEvent {
							it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft && atFirstCard && menu.requestFocus()
						}
						.focusProperties {
							onExit = {
								val isFirstRowSelected = rowsSupportFragment?.selectedPosition?.let { it <= 0 } ?: false
								if (requestedFocusDirection == FocusDirection.Enter) Unit
								else if (requestedFocusDirection == FocusDirection.Left && atFirstCard) {
									menu.requestFocus()
								} else if (requestedFocusDirection != FocusDirection.Up || !isFirstRowSelected) {
									cancelFocusChange()
								} else {
									rowsSupportFragment?.selectedPosition = 0
									rowsSupportFragment?.verticalGridView?.clearFocus()
								}
							}
						}
						.padding(top = 12.dp)
						.fillMaxSize(),
					maxLifecycle = Lifecycle.State.RESUMED,
					onUpdate = { fragment ->
						rowsSupportFragment = fragment
						fragment.adapter = searchFragmentDelegate.rowsAdapter
						fragment.setOnItemViewClickedListener { holder, item, rowHolder, row ->
							if (item is CinemaVersions) versions = item
							else {
								if (item is BaseRowItem) rememberResult(item)
								searchFragmentDelegate.onItemViewClickedListener.onItemClicked(holder, item, rowHolder, row as? androidx.leanback.widget.Row)
							}
						}
						fragment.setOnItemViewSelectedListener { holder, item, rowHolder, row ->
							val grid = (rowHolder as? ListRowPresenter.ViewHolder)?.gridView
							atFirstCard = (grid?.selectedPosition ?: 0) <= 0
							searchFragmentDelegate.onItemViewSelectedListener.onItemSelected(holder, item, rowHolder, row as? androidx.leanback.widget.Row)
						}
					}
				)
			}
		}
	}
}
