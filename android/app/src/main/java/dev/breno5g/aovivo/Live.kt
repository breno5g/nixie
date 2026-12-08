package dev.breno5g.aovivo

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

    /** Seconds in a Chronometer's text ("04:51", "1:02:03", "−00:05" past a countdown), or null if it isn't a clock. */
    fun clockSeconds(text: CharSequence): Long? {
        val parts = text.toString().filter { it.isDigit() || it == ':' }.split(':')
        if (parts.size !in 2..3 || parts.any { it.isEmpty() }) return null
        return parts.fold(0L) { total, part -> total * 60 + part.toLong() }
    }
}
