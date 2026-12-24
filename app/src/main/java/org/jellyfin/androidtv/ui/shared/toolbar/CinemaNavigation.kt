package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import org.jellyfin.androidtv.ui.settings.profileAccent
import org.jellyfin.androidtv.ui.settings.spacing
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults

private val LocalMenuMarker = staticCompositionLocalOf<(Float) -> Unit> { {} }
private val RailTint = Color(0xFFB5B7C0)
private val RailBackground = Brush.horizontalGradient(listOf(Color(0x40010205), Color.Transparent))
private val MenuBackground = Brush.linearGradient(listOf(Color(0xFF17191F), Color(0xFF0E0F13)))

internal fun Modifier.drawerEdge() = drawWithContent {
	drawContent()
	val x = size.width - 0.5f
	drawLine(Color(0x0FFFFFFF), Offset(x, 0f), Offset(x, size.height))
}

@Composable
internal fun navigationColors(
	background: Color = Color.Transparent,
	foreground: Color = Color(0xFFDFDFE3),
) = ButtonDefaults.colors(
	containerColor = background,
	contentColor = foreground,
	focusedContainerColor = androidx.compose.ui.platform.LocalContext.current.profileAccent(),
	focusedContentColor = Color(0xFF141519),
)

// Keep the same focus targets as the rail expands. Only the overlay changes size.
@Composable
internal fun CinemaNavigation(
	modifier: Modifier,
	drawer: CinemaDrawer,
	userName: String,
	userImage: String?,
	avatar: Avatar,
	onSettings: () -> Unit,
	onSwitch: () -> Unit,
	entries: @Composable (Float) -> Unit,
) {
	val open = drawer != CinemaDrawer.Closed
	val density = androidx.compose.ui.platform.LocalContext.current.spacing()
	val accent = androidx.compose.ui.platform.LocalContext.current.profileAccent()
	val reduced = org.jellyfin.androidtv.ui.settings.SilkfinPrefs.reduceMotion(androidx.compose.ui.platform.LocalContext.current)
	val tint = org.jellyfin.androidtv.ui.home.LocalHomeTint.current.value
	val reveal by animateFloatAsState(
		if (open) 1f else 0f, tween(if (reduced) 0 else if (open) 200 else 145, easing = LinearOutSlowInEasing), label = "Navigation",
	)
	var rootTop by remember { mutableFloatStateOf(0f) }
	var marker by remember { mutableFloatStateOf(0f) }
	val locate: (Float) -> Unit = remember { { marker = it } }
	Box(modifier.fillMaxHeight().width(lerp(66.5.dp, 201.dp, reveal)).background(RailBackground)
		.onGloballyPositioned { rootTop = it.positionInRoot().y }) {
		if (reveal > 0f) {
			val surface = if (drawer == CinemaDrawer.Genres) Modifier.background(Color(0xFF0B0C11)) else Modifier.background(MenuBackground)
			Box(Modifier.matchParentSize().graphicsLayer { alpha = reveal }.then(surface).background(tint.copy(alpha = .27f)).drawerEdge())
		}
		Column(
			Modifier.fillMaxSize().padding(top = lerp(24.5.dp, 31.5.dp, reveal), bottom = lerp(27.5.dp, 26.25.dp, reveal)),
			horizontalAlignment = Alignment.CenterHorizontally,
		) {
			val appName = stringResource(R.string.app_name)
			Box(Modifier.fillMaxWidth().height(lerp(26.dp, 29.7.dp, reveal))) {
				if (reveal < 1f) Image(
					painterResource(R.drawable.btr_nav_mark), appName,
					Modifier.padding(start = 20.5.dp).size(25.5.dp, 26.dp).graphicsLayer { alpha = 1f - reveal },
				)
				if (reveal > 0f) Image(
					painterResource(R.drawable.btr_nav_wordmark), appName,
					Modifier.padding(start = 30.dp).size(109.dp, 29.7.dp).graphicsLayer { alpha = reveal },
				)
			}
			Column(
				Modifier.weight(1f).padding(top = lerp(1.dp, 7.dp, reveal)).verticalScroll(rememberScrollState()),
				verticalArrangement = Arrangement.spacedBy(lerp(listOf(6.dp, 2.dp, 10.dp)[density], listOf(1.5.dp, 0.dp, 4.dp)[density], reveal), Alignment.CenterVertically),
			) {
				CompositionLocalProvider(LocalMenuMarker provides locate) { entries(reveal) }
			}
			CompositionLocalProvider(LocalMenuMarker provides locate) {
				AccountControls(reveal, userName, userImage, avatar, onSettings, onSwitch)
			}
		}
		if (open && marker > rootTop) {
			val center = animateFloatAsState(marker - rootTop, tween(if (reduced) 0 else 210, easing = LinearOutSlowInEasing), label = "Selection")
			Box(Modifier.graphicsLayer {
				translationY = center.value - size.height / 2f
				alpha = reveal
			}.width(2.5.dp).height(19.dp).background(accent, CircleShape))
		}
	}
}

@Composable
internal fun MenuEntry(
	label: String,
	icon: Int,
	reveal: Float,
	active: FocusRequester? = null,
	modifier: Modifier = Modifier,
	hasDrawer: Boolean = false,
	expanded: Boolean = false,
	onLongClick: (() -> Unit)? = null,
	onClick: () -> Unit,
) {
	var focused by remember { mutableStateOf(false) }
	var center by remember { mutableFloatStateOf(0f) }
	val locate = LocalMenuMarker.current
	LaunchedEffect(focused, expanded, center) { if (focused || expanded) locate(center) }
	val selected = active != null
	val filledHome = selected && icon == R.drawable.wave_home
	val nudge = animateFloatAsState(
		if (focused && !expanded) 1f else 0f, tween(if (org.jellyfin.androidtv.ui.settings.SilkfinPrefs.reduceMotion(androidx.compose.ui.platform.LocalContext.current)) 0 else 160, easing = LinearOutSlowInEasing), label = "Navigation label",
	)
	val colors = when {
		expanded -> navigationColors(Color(0x16FFFFFF), Color.White)
		selected -> navigationColors(Color(0x1AFFFFFF), Color(0xFFF9F8F3))
		reveal == 0f -> navigationColors(foreground = RailTint)
		else -> navigationColors()
	}
	ButtonBase(
		onClick = onClick,
		onLongClick = onLongClick,
		modifier = modifier.then(if (active != null) Modifier.focusRequester(active) else Modifier)
			.onFocusChanged { focused = it.isFocused }
			.onGloballyPositioned { center = it.positionInRoot().y + it.size.height / 2f }
			.drawBehind {
				if (selected && reveal < 1f) drawRect(
					Color(0xFFF9F8F3).copy(alpha = 1f - reveal),
					Offset((-17.75).dp.toPx(), (size.height - 17.dp.toPx()) / 2f),
					Size(2.5.dp.toPx(), 17.dp.toPx()),
				)
			}
			.then(if (selected) Modifier.border(0.5.dp, Color(0x11FFFFFF), CircleShape) else Modifier),
		shape = CircleShape,
		colors = if (expanded) colors.copy(focusedContainerColor = colors.containerColor, focusedContentColor = colors.contentColor) else colors,
	) {
		Row(
			Modifier.size(lerp(31.dp, 165.dp, reveal), lerp(31.dp, 38.dp, reveal)),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Box(Modifier.width(lerp(31.dp, 44.5.dp, reveal)), contentAlignment = Alignment.Center) {
				Icon(
					painterResource(if (filledHome) R.drawable.wave_home_active else icon),
					if (reveal == 0f) label else null,
					Modifier.size(16.5.dp),
				)
			}
			if (reveal > 0f) {
				Text(
					label,
					Modifier.weight(1f).padding(start = 14.dp, end = 12.dp).graphicsLayer {
						alpha = reveal
						translationX = ((reveal - 1f) * 10 + nudge.value * 4).dp.toPx()
					},
					fontSize = 14.5.sp, letterSpacing = (-0.35).sp, fontWeight = if (focused && !expanded) FontWeight.SemiBold else FontWeight.Medium,
					maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
				if (selected && !focused) Box(
					Modifier.padding(end = if (hasDrawer) 5.dp else 13.dp).size(5.dp)
						.background(Color(0xDDF9F8F3), CircleShape),
				)
				if (hasDrawer) Icon(
					painterResource(R.drawable.cinema_chevron), null,
					Modifier.padding(end = 14.dp).size(11.5.dp).graphicsLayer { alpha = reveal },
					tint = if (focused && !expanded) Color(0xFF141519) else Color(0xFFAEAFB5),
				)
			}
		}
	}
}

@Composable
private fun AccountControls(
	reveal: Float,
	userName: String,
	userImage: String?,
	avatar: Avatar,
	onSettings: () -> Unit,
	onSwitch: () -> Unit,
) {
	val account = remember { FocusRequester() }
	val settings = remember { FocusRequester() }
	var gearFocused by remember { mutableStateOf(false) }
	val locate = LocalMenuMarker.current
	Box(Modifier.size(lerp(33.dp, 165.dp, reveal), lerp(69.5.dp, 38.dp, reveal))) {
		ButtonBase(
			modifier = Modifier.align(Alignment.BottomStart).focusRequester(account)
				.onFocusChanged { if (it.isFocused) locate(0f) }
				.semantics { contentDescription = "Profile options, $userName" }
				.onPreviewKeyEvent {
					it.type == KeyEventType.KeyDown && (it.key == Key.DirectionRight || it.key == Key.DirectionDown) && settings.requestFocus()
				},
			onClick = onSwitch,
			colors = navigationColors(foreground = Color(0xFFF9F8F3)),
		) {
			Row(
				Modifier.size(lerp(33.dp, 124.dp, reveal), lerp(27.5.dp, 38.dp, reveal)).padding(start = lerp(2.75.dp, 11.dp, reveal)),
				verticalAlignment = Alignment.CenterVertically,
			) {
				ProfileAvatar(avatar, userName, userImage, Modifier.size(lerp(27.5.dp, 26.5.dp, reveal)))
				if (reveal > 0f) Text(
					if (gearFocused) "Settings" else userName.ifBlank { "Profile" },
					Modifier.padding(horizontal = 10.dp).graphicsLayer { alpha = reveal },
					fontSize = 12.5.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.175).sp,
					maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
			}
		}
		ButtonBase(
			modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.5.dp * reveal, end = 2.5.dp * reveal)
				.focusRequester(settings).onFocusChanged { gearFocused = it.isFocused; if (it.isFocused) locate(0f) }.onPreviewKeyEvent {
					it.type == KeyEventType.KeyDown && (it.key == Key.DirectionLeft || it.key == Key.DirectionUp) && account.requestFocus()
				},
			onClick = onSettings,
			colors = navigationColors(foreground = RailTint),
		) {
			Box(Modifier.size(33.dp), contentAlignment = Alignment.Center) {
				Icon(painterResource(R.drawable.wave_settings), "Settings", Modifier.size(lerp(16.5.dp, 16.dp, reveal)))
			}
		}
	}
}
