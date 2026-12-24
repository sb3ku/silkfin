package org.jellyfin.androidtv.ui.settings

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.CinemaIvory
import org.jellyfin.androidtv.ui.base.CinemaMuted
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.shared.toolbar.navigationColors
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

class SilkfinUpdateProvider : FileProvider()

private const val RELEASE_API = "https://api.github.com/repos/sb3ku/silkfin/releases/latest"
private const val DOWNLOADS = "https://github.com/sb3ku/silkfin/releases/download"
private const val APK = "silkfin.apk"
private const val DAY = 86_400_000L
private const val MAX_APK = 200L * 1024 * 1024
private val updateLock = Mutex()
private val releaseJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class GitHubRelease(
	val tag_name: String, val draft: Boolean, val prerelease: Boolean, val assets: List<GitHubAsset>,
)

@Serializable
private data class GitHubAsset(
	val name: String, val browser_download_url: String, val size: Long, val digest: String? = null,
)

internal data class SilkfinRelease(val tag: String, val code: Int, val size: Long, val sha256: String) {
	val url get() = "$DOWNLOADS/$tag/$APK"
}

// The stable version-code format is shared with buildSrc/VersionUtils.kt.
internal fun silkfinReleaseCode(tag: String): Int? {
	if (!Regex("""v(?:0|[1-9]\d?)\.(?:0|[1-9]\d?)\.(?:0|[1-9]\d?)""").matches(tag)) return null
	val (major, minor, patch) = tag.drop(1).split('.').map(String::toInt)
	return major * 1_000_000 + minor * 10_000 + patch * 100 + 99
}

internal fun parseSilkfinRelease(body: String, installed: Int): SilkfinRelease? {
	val release = releaseJson.decodeFromString<GitHubRelease>(body)
	require(!release.draft && !release.prerelease)
	val tag = release.tag_name
	val code = requireNotNull(silkfinReleaseCode(tag))
	if (code <= installed) return null
	val apk = requireNotNull(release.assets.singleOrNull { it.name == APK })
	require(apk.browser_download_url == "$DOWNLOADS/$tag/$APK" && apk.size in 1..MAX_APK)
	val digest = requireNotNull(apk.digest)
	require(Regex("sha256:[0-9a-f]{64}").matches(digest))
	return SilkfinRelease(tag, code, apk.size, digest.substringAfter(':'))
}

internal fun isSilkfinAssetRedirect(uri: URI): Boolean =
	uri.scheme == "https" && uri.rawUserInfo == null && uri.rawFragment == null &&
		uri.rawAuthority in setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

internal fun updateCheckDue(previous: Long, now: Long) =
	previous <= 0L || now < previous || now - previous >= DAY

// Separate from the authenticated Jellyfin client. Only the two fixed endpoints
// above are initial destinations. Only an APK may follow a GitHub asset redirect.
private suspend fun fetch(
	release: SilkfinRelease?,
	output: OutputStream,
	progress: (Int) -> Unit = {},
) {
	val limit = release?.size ?: 512L * 1024
	val end = SystemClock.elapsedRealtime() + if (release == null) 15_000L else 180_000L
	var uri = URI(release?.url ?: RELEASE_API)
	for (hop in 0..3) {
		currentCoroutineContext().ensureActive()
		check(SystemClock.elapsedRealtime() < end)
		val connection = uri.toURL().openConnection() as HttpsURLConnection
		try {
			connection.instanceFollowRedirects = false
			connection.connectTimeout = 8_000
			connection.readTimeout = 10_000
			connection.useCaches = false
			connection.setRequestProperty("User-Agent", "Silkfin")
			connection.setRequestProperty("Accept-Encoding", "identity")
			if (connection.responseCode in listOf(301, 302, 303, 307, 308)) {
				check(release != null && hop < 3)
				uri = URI(requireNotNull(connection.getHeaderField("Location")))
				check(isSilkfinAssetRedirect(uri))
				continue
			}
			check(connection.responseCode == 200)
			val size = connection.getHeaderField("Content-Length")?.toLongOrNull()
			check(size == null || (size in 1..limit && (release == null || size == limit)))
			val buffer = ByteArray(64 * 1024)
			var received = 0L
			var last = -1
			connection.inputStream.use { input ->
				while (true) {
					currentCoroutineContext().ensureActive()
					check(SystemClock.elapsedRealtime() < end)
					val count = input.read(buffer)
					if (count < 0) break
					received += count
					check(received <= limit)
					output.write(buffer, 0, count)
					val percent = (received * 100 / limit).toInt()
					if (percent != last) progress(percent)
					last = percent
				}
			}
			check(release == null || received == limit)
			return
		} finally {
			connection.disconnect()
		}
	}
	error("Too many redirects")
}

private fun Context.updatePrefs() = getSharedPreferences("silkfin_updates", Context.MODE_PRIVATE)

private fun SharedPreferences.cachedUpdate(): SilkfinRelease? {
	val tag = getString("tag", null) ?: return null
	val code = silkfinReleaseCode(tag) ?: return null
	val size = getLong("size", 0L)
	val sha256 = getString("sha256", null) ?: return null
	if (code <= BuildConfig.VERSION_CODE || size !in 1..MAX_APK || !Regex("[0-9a-f]{64}").matches(sha256)) return null
	return SilkfinRelease(tag, code, size, sha256)
}

private suspend fun checkRelease(prefs: SharedPreferences, manual: Boolean) = withContext(Dispatchers.IO) {
	updateLock.withLock {
		val now = System.currentTimeMillis()
		if (!manual && !prefs.getBoolean("daily", true)) return@withLock null
		if (!manual && !updateCheckDue(prefs.getLong("checked", 0L), now)) return@withLock prefs.cachedUpdate()
		// Throttle failed background checks too. A manual retry is always available.
		prefs.edit().putLong("checked", now).apply()
		val output = ByteArrayOutputStream()
		fetch(null, output)
		val release = parseSilkfinRelease(output.toString("UTF-8"), BuildConfig.VERSION_CODE)
		prefs.edit().putString("tag", release?.tag).putString("sha256", release?.sha256)
			.putLong("size", release?.size ?: 0L).apply()
		release
	}
}

@Suppress("DEPRECATION")
private fun PackageInfo.signers(): Set<Signature> =
	if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners?.toSet().orEmpty()
	else signatures?.toSet().orEmpty()

@Suppress("DEPRECATION")
private suspend fun verifyUpdate(context: Context, file: File, release: SilkfinRelease) {
	check(file.length() == release.size)
	val sha = MessageDigest.getInstance("SHA-256")
	file.inputStream().use { input ->
		val buffer = ByteArray(64 * 1024)
		while (true) {
			currentCoroutineContext().ensureActive()
			val count = input.read(buffer)
			if (count < 0) break
			sha.update(buffer, 0, count)
		}
	}
	val expected = release.sha256.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
	check(MessageDigest.isEqual(sha.digest(), expected))
	val pm = context.packageManager
	val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
	val installed = pm.getPackageInfo(context.packageName, flags)
	val archive = checkNotNull(pm.getPackageArchiveInfo(file.absolutePath, flags))
	check(archive.packageName == installed.packageName)
	check(PackageInfoCompat.getLongVersionCode(archive) == release.code.toLong())
	check(PackageInfoCompat.getLongVersionCode(archive) > PackageInfoCompat.getLongVersionCode(installed))
	check(installed.signers().isNotEmpty() && installed.signers() == archive.signers())
}

private fun Context.apkFile(release: SilkfinRelease) = File(cacheDir, "silkfin_updates/verified/${release.code}.apk")

private suspend fun downloadUpdate(context: Context, release: SilkfinRelease, progress: (Int) -> Unit) =
	withContext(Dispatchers.IO) {
		val verified = context.apkFile(release)
		val dir = checkNotNull(verified.parentFile)
		check(dir.isDirectory || dir.mkdirs())
		val pending = File.createTempFile("silkfin", ".apk", dir.parentFile)
		try {
			pending.outputStream().use { fetch(release, it, progress) }
			verifyUpdate(context, pending, release)
			currentCoroutineContext().ensureActive()
			check(pending.renameTo(verified))
			dir.listFiles()?.filter { it != verified && it.extension == "apk" }?.forEach { it.delete() }
		} finally {
			pending.delete()
		}
	}

private suspend fun startInstall(context: Context, release: SilkfinRelease): String {
	val file = context.apkFile(release)
	try {
		withContext(Dispatchers.IO) { verifyUpdate(context, file, release) }
	} catch (cancelled: CancellationException) {
		throw cancelled
	} catch (_: Exception) {
		withContext(Dispatchers.IO) { file.delete() }
		return "Couldn’t verify this APK. Download the release again."
	}
	if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
		context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
		return "Allow installs from Silkfin, then return and select Install again."
	}
	val content = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
	context.startActivity(Intent(Intent.ACTION_VIEW).apply {
		setDataAndType(content, "application/vnd.android.package-archive")
		addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
	})
	return "Confirm the update in Android’s installer."
}

@Composable
internal fun SilkfinUpdateNotice(notify: (String) -> Unit) {
	val context = LocalContext.current
	val onNotice by rememberUpdatedState(notify)
	LaunchedEffect(Unit) {
		val prefs = context.updatePrefs()
		try {
			val release = checkRelease(prefs, manual = false) ?: return@LaunchedEffect
			if (prefs.getBoolean("daily", true) && prefs.getString("notified", null) != release.tag) {
				onNotice("Silkfin ${release.tag} available   ·   Settings → Updates")
				prefs.edit().putString("notified", release.tag).apply()
			}
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (_: Exception) {
			// A background GitHub failure must never interrupt the library.
		}
	}
}

@Composable
internal fun SilkfinUpdateSettings() {
	val context = LocalContext.current
	val prefs = remember(context) { context.updatePrefs() }
	var open by remember { mutableStateOf(false) }
	var daily by remember { mutableStateOf(prefs.getBoolean("daily", true)) }
	ListButton(
		leadingContent = { Icon(painterResource(R.drawable.wave_download), contentDescription = null) },
		headingContent = { Text("Updates") },
		captionContent = { Text("Silkfin ${BuildConfig.VERSION_NAME}   ·   " + if (daily) "Daily checks" else "Manual checks") },
		trailingContent = { Icon(painterResource(R.drawable.wave_right), null, Modifier.size(15.dp), CinemaMuted) },
		onClick = { open = true },
		modifier = Modifier.focusKey("silkfin_updates"),
	)
	if (open) UpdateDialog(prefs, daily, {
		daily = !daily
		prefs.edit().putBoolean("daily", daily).apply()
	}, { open = false })
}

@Composable
private fun UpdateDialog(prefs: SharedPreferences, daily: Boolean, toggle: () -> Unit, close: () -> Unit) {
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val first = remember { FocusRequester() }
	var release by remember { mutableStateOf(prefs.cachedUpdate()) }
	var ready by remember { mutableStateOf(release?.let { context.apkFile(it).isFile } == true) }
	var message by remember { mutableStateOf("Checks GitHub for public releases. Downloads only start when you choose.") }
	var busy by remember { mutableStateOf(false) }
	var progress by remember { mutableIntStateOf(-1) }

	fun runAction(failure: String, action: suspend () -> String) {
		if (busy) return
		busy = true
		scope.launch {
			try {
				message = action()
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (_: Exception) {
				message = failure
			} finally {
				progress = -1
				busy = false
			}
		}
	}

	Dialog(onDismissRequest = close) {
		Column(
			Modifier.width(398.dp).background(Color(0xFF17181B), RoundedCornerShape(18.dp))
				.verticalScroll(rememberScrollState()).padding(22.dp),
			verticalArrangement = Arrangement.spacedBy(9.dp),
		) {
			Text("Silkfin updates", color = CinemaIvory, fontWeight = FontWeight.SemiBold, fontSize = 21.sp)
			val latest = release
			val update = if (latest != null) "   ·   ${latest.tag} available" else ""
			Text("Installed  v${BuildConfig.VERSION_NAME}$update", color = Color(0xFFDDDBD5), fontSize = 14.sp)
			val status = when (progress) {
				-1 -> message
				100 -> "Verifying the APK and signing certificate…"
				else -> "Downloading   $progress%"
			}
			Text(status, color = Color(0xFFBCBCC3), fontSize = 13.sp, lineHeight = 18.sp,
				modifier = Modifier.heightIn(min = 40.dp))
			UpdateButton("Check now", Modifier.focusRequester(first)) {
				if (!busy) message = "Checking GitHub…"
				runAction("Couldn’t check GitHub for a verified release. Try again later.") {
					val candidate = checkRelease(prefs, manual = true)
					release = candidate
					ready = candidate != null && context.apkFile(candidate).isFile
					if (candidate == null) "Silkfin is up to date." else "A new release is available."
				}
			}
			if (latest != null) {
				if (ready) {
					UpdateButton("Install ${latest.tag}") {
						if (!busy) message = "Checking the installer…"
						runAction("Couldn’t open the installer. Check your TV’s install permissions.") {
							val result = startInstall(context, latest)
							ready = context.apkFile(latest).isFile
							result
						}
					}
				} else {
					UpdateButton("Download ${latest.tag}    ·    ${(latest.size + 999_999) / 1_000_000} MB") {
						if (!busy) progress = 0
						runAction("Download or verification failed. Check your connection and free space.") {
							downloadUpdate(context, latest) { progress = it }
							ready = true
							"Verified. Android will ask you to confirm installation."
						}
					}
				}
			}
			UpdateButton("Daily checks    ·    " + if (daily) "On" else "Off", onClick = toggle)
			UpdateButton(if (busy) "Cancel" else "Close", onClick = close)
			LaunchedEffect(Unit) { first.requestFocus() }
		}
	}
}

@Composable
private fun UpdateButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
	ButtonBase(
		onClick = onClick,
		modifier = modifier.fillMaxWidth(),
		colors = navigationColors(Color(0x14FFFFFF)),
		shape = RoundedCornerShape(12.dp),
	) { Text(label, Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) }
}
