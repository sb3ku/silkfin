package org.jellyfin.androidtv.ui.playback.segment

import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.extensions.ticks

internal data class SkipPrompt(val type: MediaSegmentType, val startMs: Long, val endMs: Long) {
	val label get() = when (type) {
		MediaSegmentType.INTRO -> "Skip Intro"
		MediaSegmentType.OUTRO -> "Skip Credits"
		MediaSegmentType.RECAP -> "Skip Recap"
		MediaSegmentType.PREVIEW -> "Skip Preview"
		MediaSegmentType.COMMERCIAL -> "Skip Ad"
		else -> "Skip"
	}

	fun contains(position: Long) = position >= startMs && position <= endMs - MediaSegmentRepository.SkipMinDuration.inWholeMilliseconds
}

// Only offer a manual button for an explicitly named chapter. Avoid inferring credits
// from a position alone, or replacing any server-detected segment of the same type.
internal fun chapterPrompts(
	chapters: List<ChapterInfo>,
	durationMs: Long,
	detected: Set<MediaSegmentType>,
): List<SkipPrompt> = chapters.mapIndexedNotNull { index, chapter ->
	val type = when (chapter.name?.trim()?.lowercase()) {
		"intro", "opening credits", "opening titles", "main titles", "title sequence" -> MediaSegmentType.INTRO
		"outro", "credits", "end credits", "closing credits", "end titles" -> MediaSegmentType.OUTRO
		else -> return@mapIndexedNotNull null
	}
	if (type in detected || durationMs <= 0) return@mapIndexedNotNull null
	val start = chapter.startPositionTicks.ticks.inWholeMilliseconds
	val end = chapters.getOrNull(index + 1)?.startPositionTicks?.ticks?.inWholeMilliseconds ?: durationMs
	if (start < 0 || end > durationMs || end - start < MediaSegmentRepository.AskToSkipMinDuration.inWholeMilliseconds)
		return@mapIndexedNotNull null
	if (type == MediaSegmentType.INTRO && (start > durationMs / 2 || end - start > 240_000L || end == durationMs))
		return@mapIndexedNotNull null
	if (type == MediaSegmentType.OUTRO && start < durationMs / 2) return@mapIndexedNotNull null
	SkipPrompt(type, start, end)
}
