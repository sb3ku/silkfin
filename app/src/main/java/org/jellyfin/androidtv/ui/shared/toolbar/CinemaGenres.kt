package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.genresApi
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.koin.compose.koinInject

internal fun genreNames(names: List<String?>) = names.filterNotNull().filter(String::isNotBlank)
	.toSortedSet(String.CASE_INSENSITIVE_ORDER).toList()

private data class GenreRow(val name: String, val count: Int?)

private suspend fun loadGenres(api: ApiClient) = withContext(Dispatchers.IO) {
	val items = api.genresApi.getGenres(
		includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
		fields = setOf(ItemFields.ITEM_COUNTS, ItemFields.CHILD_COUNT),
		enableImages = false,
	).content.items.associateBy { it.name }
	genreNames(items.keys.toList()).map { name ->
		val item = items.getValue(name)
		val count = if (item.movieCount != null || item.seriesCount != null) {
			(item.movieCount ?: 0) + (item.seriesCount ?: 0)
		} else item.childCount
		GenreRow(name, count)
	}
}

// Fade only unfocused rows. The last genre stays legible when the list reaches its end.
private fun Modifier.genreFade(list: LazyListState, position: Int) = graphicsLayer {
	compositingStrategy = CompositingStrategy.Offscreen
}.drawWithContent {
	drawContent()
	if (list.canScrollForward) {
		val selected = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == position }
		val bottom = selected?.let { it.offset + it.size } ?: 0
		val start = maxOf(size.height - 74.dp.toPx(), bottom.toFloat())
		if (start < size.height) drawRect(
			Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = start, endY = size.height),
			blendMode = BlendMode.DstIn,
		)
	}
}

@Composable
internal fun CinemaGenres(
	visible: Boolean,
	selectedGenre: String?,
	genreTrigger: FocusRequester,
	onDismiss: () -> Unit,
	onPreview: (String) -> Unit,
	onSelect: (String) -> Unit,
) {
	val api = koinInject<ApiClient>()
	var attempt by remember { mutableIntStateOf(0) }
	var result by remember(api, attempt) { mutableStateOf<Result<List<GenreRow>>?>(null) }

	LaunchedEffect(api, attempt) {
		result = try {
			Result.success(loadGenres(api))
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (error: Exception) {
			Result.failure(error)
		}
	}

	val first = remember { FocusRequester() }
	val genres = result?.getOrNull().orEmpty()
	val start = genres.indexOfFirst { it.name == selectedGenre }.coerceAtLeast(0)
	val listState = rememberLazyListState()
	var position by remember(genres) { mutableIntStateOf(start) }

	Column(
		modifier = Modifier
			.width(200.dp)
			.fillMaxHeight()
			.background(Brush.linearGradient(listOf(Color(0xF6232326), Color(0xFA17171A))))
			.drawerEdge()
			.padding(start = 18.dp, top = 34.dp, end = 18.dp)
			.onPreviewKeyEvent {
				when (it.key) {
					Key.DirectionLeft -> {
						if (it.type == KeyEventType.KeyDown) onDismiss()
						true
					}
					Key.DirectionRight -> true
					else -> false
				}
			}
			.focusGroup(),
		verticalArrangement = Arrangement.spacedBy(16.dp),
	) {
		Text(
			"Genres", Modifier.padding(start = 11.5.dp), color = Color(0xFFF9F8F3),
			fontWeight = FontWeight.SemiBold, fontSize = 17.5.sp, lineHeight = 22.sp, letterSpacing = (-0.61).sp,
		)
		when {
			result == null -> Text("Loading…", Modifier.padding(start = 12.dp), color = CinemaMuted)
			genres.isEmpty() -> {
				val failed = result?.isFailure == true
				Text(
					if (failed) "Couldn’t load genres." else "No genres found in your movies or TV shows.",
					modifier = Modifier.padding(horizontal = 12.dp), color = CinemaMuted,
				)
				Button(
					modifier = Modifier.focusRequester(first).focusProperties {
						canFocus = visible
						up = FocusRequester.Cancel
						down = FocusRequester.Cancel
					},
					onClick = {
						if (failed) {
							// The retry button disappears while loading. Keep D-pad input in the menu.
							genreTrigger.requestFocus()
							attempt++
						} else onDismiss()
					},
				) { Text(if (failed) "Try again" else "Close") }
			}
			else -> LazyColumn(
				modifier = Modifier.genreFade(listState, position),
				state = listState,
				verticalArrangement = Arrangement.spacedBy(2.5.dp),
			) {
				itemsIndexed(genres, key = { _, genre -> genre.name }) { index, genre ->
					var focused by remember { mutableStateOf(false) }
					ButtonBase(
						onClick = { onSelect(genre.name) },
						modifier = Modifier
							.then(if (index == start) Modifier.focusRequester(first) else Modifier)
							.focusProperties {
								canFocus = visible
								if (index == 0) up = FocusRequester.Cancel
								if (index == genres.lastIndex) down = FocusRequester.Cancel
							}
							.onFocusChanged {
								focused = it.isFocused
								if (focused) {
									position = index
									onPreview(genre.name)
								}
							},
						colors = navigationColors(foreground = Color(0xFFEBEBEC)),
					) {
						Row(
							Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 12.dp),
							verticalAlignment = Alignment.CenterVertically,
						) {
							Text(
								genre.name, Modifier.weight(1f).padding(end = 6.dp),
								fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
								fontSize = 13.sp, letterSpacing = (-0.25).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
							)
							if (genre.count != null) Text(
								genre.count.toString(), color = LocalTextStyle.current.color.copy(alpha = 0.82f),
								fontWeight = FontWeight.Medium, fontSize = 12.sp,
							)
						}
					}
				}
			}
		}
	}

	// Wait for the selected lazy row, and never steal focus during the exit animation.
	LaunchedEffect(visible, result) {
		if (visible && result != null) {
			if (genres.isNotEmpty()) {
				listState.scrollToItem((start - 2).coerceAtLeast(0))
				snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == start } }.first { it }
			}
			first.requestFocus()
		}
	}
}
