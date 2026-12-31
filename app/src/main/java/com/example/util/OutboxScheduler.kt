package com.example.util

import java.util.Calendar
import java.util.Locale

data class SendLaterPreset(
    val key: String,
    val triggerAtMs: Long
)

/**
 * Pure Kotlin helpers for scheduled send ("Send later"), outbox due-time checks,
 * and idempotent email signature appending.
 */
object OutboxScheduler {

    fun isDueToSend(scheduledAtMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        scheduledAtMs <= 0L || scheduledAtMs <= nowMs

    fun computePresetTimes(nowMs: Long = System.currentTimeMillis()): List<SendLaterPreset> {
        val presets = mutableListOf<SendLaterPreset>()
        presets.add(SendLaterPreset("plus_1h", nowMs + 60L * 60L * 1000L))

        val todayEvening = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 18)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        if (todayEvening > nowMs + 15L * 60L * 1000L) {
            presets.add(SendLaterPreset("today_18", todayEvening))
        }

        val tomorrowMorning = Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 8)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        presets.add(SendLaterPreset("tomorrow_8", tomorrowMorning))

        val nextMonday = Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, 1)
            while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        presets.add(SendLaterPreset("next_monday_9", nextMonday))

        return presets
    }

    /**
     * Appends [signature] to [body] only if not already present (idempotent on draft edits/resends).
     */
    fun appendSignatureIfMissing(body: String, signature: String): String {
        val cleanSig = signature.trim()
        if (cleanSig.isBlank()) return body
        val trimmedBody = body.trimEnd()
        if (trimmedBody.endsWith(cleanSig)) return body
        if (body.isBlank()) return "\n\n$cleanSig"
        return "$trimmedBody\n\n$cleanSig"
    }

    /**
     * Checks whether the app lock grace window has elapsed since backgrounding.
     */
    fun shouldRelockAfterBackground(
        enabled: Boolean,
        backgroundedAtMs: Long,
        nowMs: Long,
        graceMs: Long = 30_000L
    ): Boolean {
        if (!enabled || backgroundedAtMs <= 0L) return false
        return (nowMs - backgroundedAtMs) >= graceMs
    }

    /**
     * Validates and sanitizes a new IMAP folder name before sending CREATE.
     */
    fun sanitizeFolderName(raw: String): String? {
        val cleaned = raw.trim()
            .replace("\r", "")
            .replace("\n", "")
            .replace("\u0000", "")
            .replace("\"", "")
        if (cleaned.isBlank() || cleaned.length > 64) return null
        val reserved = setOf("inbox", "sent", "drafts", "outbox", "trash", "archive")
        if (cleaned.lowercase(Locale.ROOT) in reserved) return null
        return cleaned
    }
}
