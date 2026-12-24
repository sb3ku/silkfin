// Modified for Silkfin on 2026-12-24. See CHANGES.md.
package org.jellyfin.androidtv.ui.playback

import android.content.Context
import android.media.audiofx.AudioEffect
import org.jellyfin.androidtv.ui.settings.SilkfinPrefs
import java.util.Calendar
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import androidx.core.net.toUri
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.playback.media3.exoplayer.mapping.getFfmpegSubtitleMimeType
import org.jellyfin.sdk.model.api.MediaStream
import timber.log.Timber

/**
 * Return the media type for the codec found in this media stream. First tries to infer the media type from the streams delivery URL and
 * falls back to the original stream codec.
 */
fun getSubtitleMediaStreamCodec(stream: MediaStream): String {
	val codec = requireNotNull(stream.codec)
	val codecMediaType = getFfmpegSubtitleMimeType(codec, "").ifBlank { null }

	val urlSubtitleExtension = stream.deliveryUrl?.toUri()?.lastPathSegment?.split('.')?.last()
	val urlExtensionMediaType = urlSubtitleExtension?.let { getFfmpegSubtitleMimeType(it, "") }?.ifBlank { null }

	return urlExtensionMediaType ?: codecMediaType ?: urlSubtitleExtension ?: codec
}

internal fun nightHour(hour: Int) = hour in 22..23 || hour in 0..6

fun useNightMode(context: Context, manual: Boolean): Boolean = manual ||
	(SilkfinPrefs.store(context).getBoolean("automatic_night", false) &&
		nightHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)))

fun releaseNightEffect(effect: AudioEffect?) {
	runCatching { effect?.release() }
}

// Never touch session zero (the global output). Some TV firmwares advertise
// effects they cannot actually apply, especially on passthrough outputs.
fun createNightEffect(audioSessionId: Int): AudioEffect? {
	if (audioSessionId <= 0) return null
	var created: AudioEffect? = null
	return try {
		val effect = if (AndroidVersion.isAtLeastP) {
			DynamicsProcessing(0, audioSessionId, null).apply {
				created = this
				setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 1, 30f, 300f, 10f, -24f, 3f))
			}
		} else {
			Equalizer(0, audioSessionId).apply {
				created = this
				val range = bandLevelRange
				for (band in 0 until numberOfBands) {
					val center = getCenterFreq(band.toShort())
					val gain = if (center in 300_000..3_400_000) 100 else -150
					setBandLevel(band.toShort(), gain.coerceIn(range[0].toInt(), range[1].toInt()).toShort())
				}
			}
		}
		if (effect.setEnabled(true) != AudioEffect.SUCCESS) {
			releaseNightEffect(effect)
			null
		} else effect
	} catch (_: RuntimeException) {
		releaseNightEffect(created)
		Timber.i("Night mode unavailable for this audio output")
		null
	}
}
