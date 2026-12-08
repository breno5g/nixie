package dev.breno5g.nixie

import android.app.Notification

/** Which notifications are "live": the Android side of a Mac Live Activity. */
object Live {
    private val SYSTEM = setOf("android", "com.android.systemui")

    // Media has GSConnect's player controls; services and system notices are "X is running", not something happening.
    private val NOT_LIVE = setOf(Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_SERVICE, Notification.CATEGORY_SYSTEM)

    private val LIVE = setOf(
        Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_CALL,
        Notification.CATEGORY_STOPWATCH, Notification.CATEGORY_ALARM, Notification.CATEGORY_WORKOUT,
        Notification.CATEGORY_LOCATION_SHARING,
    )

    /** `nowBar`: the notification carries One UI's own live-notification extras (Samsung apps use them instead of Live Updates). */
    fun isLive(pkg: String, own: String, flags: Int, category: String?, hasProgress: Boolean, hasChrono: Boolean, nowBar: Boolean): Boolean {
        if (pkg == own || pkg in SYSTEM || flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        // Android 16 Live Updates, or One UI's Now Bar: the app itself says it's live.
        if (flags and Notification.FLAG_PROMOTED_ONGOING != 0 || nowBar) return true
        if (flags and Notification.FLAG_ONGOING_EVENT == 0 || category in NOT_LIVE) return false
        // A foreground service must show something moving; a plain ongoing one (a delivery being tracked) counts as is.
        return hasProgress || hasChrono || category in LIVE || flags and Notification.FLAG_FOREGROUND_SERVICE == 0
    }

    /** The app's text and One UI's second line, without saying the same thing twice. */
    fun joinText(text: String, secondary: String) =
        listOf(text, secondary).filter { it.isNotBlank() }.distinct().joinToString(" · ")

    /**
     * A One UI Chronometer's base as wall-clock ms, or null when paused (a stopped one shows a value its base doesn't explain).
     * Follows the text it shows: the Clock's timer reads a second less than its base says.
     */
    fun chronoBase(shown: Long, base: Long, elapsed: Long, wall: Long, down: Boolean): Long? {
        val derived = kotlin.math.abs(elapsed - base) / 1000
        if (kotlin.math.abs(shown - derived) > 2) return null
        val shift = (derived - shown) * 1000
        return wall - elapsed + base + if (down) -shift else shift
    }

    /** Seconds in a Chronometer's text ("04:51", "1:02:03", "−00:05" past a countdown), or null if it isn't a clock. */
    fun clockSeconds(text: CharSequence): Long? {
        val parts = text.toString().filter { it.isDigit() || it == ':' }.split(':')
        if (parts.size !in 2..3 || parts.any { it.isEmpty() }) return null
        return parts.fold(0L) { total, part -> total * 60 + part.toLong() }
    }
}

/** What the cards show, worked out from plain values so it's testable off-device (same rules as the extension's format.js). */
object Values {
    /** "04:51", or "1:02:03" past an hour; never negative: an ended countdown waits at 00:00. */
    fun clock(ms: Long): String {
        val s = maxOf(0L, ms / 1000)
        val (h, m, sec) = Triple(s / 3600, s / 60 % 60, s % 60)
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }

    fun timer(base: Long, down: Boolean, now: Long) = clock(if (down) base - now else now - base)

    fun percent(value: Int, max: Int): Int? = if (max > 0) Math.round(100f * value.coerceIn(0, max) / max) else null

    /** A value drawn as dots: its number and unit ("350 m" → "350", "m"), or null for words. */
    fun numberParts(value: String?): Pair<String, String>? {
        val match = Regex("^([\\d:.,%-]+)(?: ([a-zA-Z]+))?$").find(value ?: return null) ?: return null
        return match.groupValues[1] to match.groupValues[2]
    }

    /** The card's big value: the timer, else a numeric short text, else the progress; null leaves the line out. */
    fun card(timer: String?, short: String, percent: Int?): String? = timer ?: short.takeIf { numberParts(it) != null } ?: percent?.let { "$it%" }
}

/**
 * Reading an app's own notification layout (RemoteViews) when the standard fields are empty or partial, as
 * iFood and Mercado Livre do: their order status, delivery window and step bar only exist in the layout.
 */
object Layouts {
    /** A progress bar found in the layout, as plain values. */
    data class Bar(val progress: Int, val max: Int, val indeterminate: Boolean)

    /** "Previsão de entrega:" + "11:57 - 12:07" read as one line: a label ending in ":" takes the value after it. */
    fun joinLabels(texts: List<String>): List<String> {
        val out = mutableListOf<String>()
        var label: String? = null
        for (t in texts) {
            if (t.endsWith(":")) { label?.let(out::add); label = t; continue }
            out += label?.let { "$it $t" } ?: t
            label = null
        }
        label?.let(out::add)
        return out
    }

    /** The text under the title, one line per layout line: the collapsed layout's others, then the expanded's own. */
    fun text(title: String, collapsed: List<String>, expanded: List<String>): String {
        val key = { s: String -> s.trimEnd(':').trim().lowercase() }
        val known = (collapsed + title).map(key).toSet()
        val lines = joinLabels(collapsed).filter { key(it) != key(title) }
        val extra = expanded.filter { key(it) !in known }
        return (lines + extra).distinct().joinToString("\n")
    }

    /** A step bar as progress: done steps count whole, the one in progress (animated) half. Null without bars. */
    fun steps(bars: List<Bar>): Pair<Int, Int>? {
        if (bars.isEmpty()) return null
        if (bars.size == 1) return bars[0].takeIf { !it.indeterminate && it.max > 0 }?.let { it.progress to it.max }
        val done = bars.count { !it.indeterminate && it.max > 0 && it.progress >= it.max }
        val current = bars.count { it.indeterminate }
        return (done * 2 + current) to bars.size * 2
    }

    /** The latest time in the texts, for "arrives by": "11:57 - 12:07" → "12:07", "Chegará até as 11:25 h" → "11:25". */
    fun deadline(texts: List<String>): String? =
        texts.firstNotNullOfOrNull { t -> Regex("\\b([01]?\\d|2[0-3]):[0-5]\\d\\b").findAll(t).lastOrNull()?.value }
}
