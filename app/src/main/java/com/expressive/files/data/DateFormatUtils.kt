package com.expressive.files.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Thread-safe date and compact KB/MB formatting helpers shared across repositories,
 * background workers, viewers, and UI components.
 */
object DateFormatUtils {
    private val shortDateFmt = ThreadLocal.withInitial {
        SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
    }
    private val mediumDateFmt = ThreadLocal.withInitial {
        SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    }
    private val dayMonthFmt = ThreadLocal.withInitial {
        SimpleDateFormat("dd MMM", Locale.getDefault())
    }
    private val dayTimeFmt = ThreadLocal.withInitial {
        SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
    }
    private val isoDateFmt = ThreadLocal.withInitial {
        SimpleDateFormat("yyyy-MM-dd", Locale.US)
    }
    private val clockTimeFmt = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm", Locale.getDefault())
    }

    fun formatShortDate(millis: Long): String =
        shortDateFmt.get()?.format(Date(millis)) ?: ""

    fun formatMediumDate(millis: Long): String =
        mediumDateFmt.get()?.format(Date(millis)) ?: ""

    fun formatDayMonth(millis: Long): String =
        dayMonthFmt.get()?.format(Date(millis)) ?: ""

    fun formatDayTime(millis: Long): String =
        dayTimeFmt.get()?.format(Date(millis)) ?: ""

    fun formatIsoDate(millis: Long): String =
        isoDateFmt.get()?.format(Date(millis)) ?: ""

    fun formatClockTime(millis: Long): String =
        clockTimeFmt.get()?.format(Date(millis)) ?: ""

    fun formatRelativeDate(millis: Long): String {
        if (millis <= 0L) return "Unknown"
        val diff = (System.currentTimeMillis() - millis).coerceAtLeast(0L)
        val minutes = diff / 60_000L
        val hours = minutes / 60L
        val days = hours / 24L
        return when {
            minutes < 2 -> "Just now"
            minutes < 60 -> "${minutes}m ago"
            hours < 24 -> "${hours}h ago"
            days == 1L -> "Yesterday"
            days < 7 -> "${days}d ago"
            else -> formatShortDate(millis)
        }
    }

    fun formatCompactKbLabel(kb: Int): String =
        if (kb >= 1024) "${kb / 1024} MB" else "$kb KB"
}
