package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import org.jellyfin.androidtv.ui.settings.profileAccent
import org.jellyfin.androidtv.ui.settings.spacing
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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

private val RailTint = Color(0xFFB5B7C0)
private val RailBackground = Brush.horizontalGradient(listOf(Color(0x40010205), Color.Transparent))
private val MenuBackground = Brush.linearGradient(listOf(Color(0xFF17191F), Color(0xFF0E0F13)))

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

// Measure each endpoint once. Drive only the two layers during the transition so the
// focused pill, scroll viewport and labels never have to fit an intermediate width.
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
	val reduced = org.jellyfin.androidtv.ui.settings.SilkfinPrefs.reduceMotion(androidx.compose.ui.platform.LocalContext.current)
	val tint = org.jellyfin.androidtv.ui.home.LocalHomeTint.current
	val reveal = if (open) 1f else 0f
	val progress = animateFloatAsState(
		reveal, tween(if (reduced) 0 else if (open) 195 else 150, easing = LinearOutSlowInEasing), label = "Navigation",
	)
	Box(modifier.fillMaxHeight().width(if (open) 201.dp else 66.5.dp).background(RailBackground)) {
		// Keep the panel at full width while it fades out behind the collapsed controls.
		val surface = if (drawer == CinemaDrawer.Genres) Modifier.background(Color(0xFF0B0C11)) else Modifier.background(MenuBackground)
		Box(Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true).width(201.dp)
			.graphicsLayer {
				alpha = progress.value
				translationX = (progress.value - 1f) * 18.dp.toPx()
			}.then(surface).drawBehind { drawRect(tint.value.copy(alpha = .27f)) })
		Column(
			Modifier.fillMaxSize().graphicsLayer {
				// Wait for the shelf to clear the wordmark before revealing labels.
				alpha = if (open) ((progress.value - .4f) / .6f).coerceIn(0f, 1f) else 1f - progress.value
				translationX = (progress.value - reveal) * 7.dp.toPx()
			}.padding(top = lerp(24.5.dp, 31.5.dp, reveal), bottom = lerp(27.5.dp, 26.25.dp, reveal)),
			horizontalAlignment = Alignment.CenterHorizontally,
		) {
			val appName = stringResource(R.string.app_name)
			Box(Modifier.fillMaxWidth().height(lerp(26.dp, 29.7.dp, reveal))) {
				if (open) Image(
					painterResource(R.drawable.btr_nav_wordmark), appName,
					Modifier.padding(start = 30.dp).size(109.dp, 29.7.dp),
				) else Image(
					painterResource(R.drawable.btr_nav_mark), appName,
					Modifier.padding(start = 20.5.dp).size(25.5.dp, 26.dp),
				)
			}
			Column(
				Modifier.weight(1f).padding(top = lerp(1.dp, 7.dp, reveal)).verticalScroll(rememberScrollState()),
				verticalArrangement = Arrangement.spacedBy(listOf(6.dp, 2.dp, 10.dp)[density], Alignment.CenterVertically),
			) {
				entries(reveal)
			}
			AccountControls(reveal, userName, userImage, avatar, onSettings, onSwitch)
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
	onHighlight: ((Boolean) -> Unit)? = null,
	onClick: () -> Unit,
) {
	var focused by remember { mutableStateOf(false) }
	val selected = active != null
	val filledHome = selected && icon == R.drawable.wave_home
	val nudge = animateFloatAsState(
		if (focused && !expanded) 1f else 0f, tween(if (org.jellyfin.androidtv.ui.settings.SilkfinPrefs.reduceMotion(androidx.compose.ui.platform.LocalContext.current)) 0 else 195, easing = LinearOutSlowInEasing), label = "Navigation label",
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
			.onFocusChanged {
				focused = it.isFocused
				onHighlight?.invoke(focused)
			}
			.onPreviewKeyEvent {
				// Nested shortcuts are horizontal. Only top-level destinations enter on Right.
				onHighlight != null && railRight(it.key, it.type == KeyEventType.KeyDown, it.nativeKeyEvent.repeatCount, onClick)
			},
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
						translationX = nudge.value * 5.dp.toPx()
					},
					fontSize = 14.5.sp, letterSpacing = (-0.35).sp, fontWeight = if (focused && !expanded) FontWeight.SemiBold else FontWeight.Medium,
					maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
				if (hasDrawer) Icon(
					painterResource(R.drawable.cinema_chevron), null,
					Modifier.padding(end = 14.dp).size(11.5.dp),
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
	Box(Modifier.size(lerp(33.dp, 165.dp, reveal), lerp(69.5.dp, 38.dp, reveal))) {
		ButtonBase(
			modifier = Modifier.align(Alignment.BottomStart).focusRequester(account)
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
					Modifier.padding(horizontal = 10.dp),
					fontSize = 12.5.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.175).sp,
					maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
			}
		}
		ButtonBase(
			modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.5.dp * reveal, end = 2.5.dp * reveal)
				.focusRequester(settings).onFocusChanged { gearFocused = it.isFocused }.onPreviewKeyEvent {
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
