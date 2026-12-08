package dev.breno5g.nixie

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.RemoteViews
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Sends the desktop a snapshot of every live notification whenever one changes. Nothing is sent in between:
 * the desktop learns the phone is still there from TCP keepalive, which works while the phone sleeps.
 */
class LiveListener : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor()
    private lateinit var desktop: Desktop
    private val icons = HashMap<String, String>()
    /** Small icons by resource ("pkg/id"): an app re-posts every second while a timer runs, the icon rarely changes. */
    private val glyphs = HashMap<String, String>()
    private var sentKeys = emptySet<String>()
    private var pending = false
    private val publish = Runnable { pending = false; publish() }
    private val recheck = Runnable { publish(onlyIfChanged = true) }

    override fun onCreate() {
        super.onCreate()
        desktop = Desktop(this)
    }

    override fun onListenerConnected() {
        instance = this
        soon()
    }

    override fun onListenerDisconnected() {
        instance = null
        main.removeCallbacksAndMessages(null)
        pending = false
        network.execute { desktop.close() }
    }

    override fun onDestroy() {
        // NotificationListenerService.onDestroy calls onListenerDisconnected, which closes the connection on [network]:
        // shut the executor down only after it (the other way round, revoking access crashed the app).
        super.onDestroy()
        network.shutdown()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.key in sentKeys || isLive(sbn)) soon()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key in sentKeys) soon()
    }

    /** Called after pairing with another desktop. */
    fun repaired() {
        network.execute { desktop.close() }
        soon()
    }

    /** "Try again": dial now instead of waiting out the back-off. */
    fun retryNow() {
        network.execute { desktop.retryNow() }
        soon()
    }

    /** At most one snapshot every half second: progress bars can update many times a second. */
    private fun soon() {
        if (pending) return
        pending = true
        main.postDelayed(publish, 500)
    }

    private fun publish(onlyIfChanged: Boolean = false) {
        val live = runCatching { activeNotifications }.getOrNull().orEmpty().filter(::isLive)
        val items = JSONArray(live.map(::item))
        if (onlyIfChanged && items.toString() == snapshot) return
        // When the last live thing ends, the home screen's owl stays awake for a while, then naps.
        if (items.length() == 0 && snapshot != "[]")
            getSharedPreferences(LIVE_PREFS, MODE_PRIVATE).edit().putLong(ENDED_AT, System.currentTimeMillis()).apply()
        sentKeys = live.map { it.key }.toSet()
        val line = "${JSONObject().put("type", "snapshot").put("items", items)}\n"
        network.execute { desktop.send(line) }
        // The home screen shows exactly what was sent.
        snapshot = items.toString()
        watchers.forEach { it() }
        // A One UI timer that was just paused still looks like it runs (chronoOf): its frozen text only stops matching
        // its base a few seconds later, and apps don't post again while paused (Voice Recorder). Look once more then.
        if (!onlyIfChanged && live.any { it.notification.extras.containsKey(NOW_BAR + "chronometerRemoteView") }) {
            main.removeCallbacks(recheck)
            main.postDelayed(recheck, 3500)
        }
    }

    private fun isLive(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        val e = n.extras
        val hasChrono = e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) || e.containsKey(NOW_BAR + "chronometerRemoteView")
        return Live.isLive(sbn.packageName, packageName, n.flags, n.category, progressOf(n) != null, hasChrono, e.containsKey(NOW_BAR + "style"))
    }

    /** Visible texts (buttons skipped) and progress bars of an app's own layout, in reading order. */
    private fun readLayout(views: RemoteViews?): Pair<List<String>, List<Layouts.Bar>> {
        val root = views?.let { runCatching { it.apply(this, FrameLayout(this)) }.getOrNull() } ?: return emptyList<String>() to emptyList()
        val texts = mutableListOf<String>()
        val bars = mutableListOf<Layouts.Bar>()
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            when (v) {
                is Chronometer -> Unit  // timers are read by chronoOf
                is TextView -> if (!v.isClickable) v.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(texts::add)
                is ProgressBar -> bars += Layouts.Bar(v.progress, v.max, v.isIndeterminate)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return texts to bars
    }

    private fun item(sbn: StatusBarNotification): JSONObject {
        val n = sbn.notification
        val e = n.extras
        // Apps like iFood and Mercado Livre keep their status, delivery window and step bar only in their own layout.
        val (collapsed, bars) = readLayout(@Suppress("DEPRECATION") n.contentView)
        val (expanded, _) = readLayout(@Suppress("DEPRECATION") n.bigContentView)
        val custom = collapsed.isNotEmpty() || expanded.isNotEmpty()
        val title = text(e, Notification.EXTRA_TITLE_BIG, Notification.EXTRA_TITLE, NOW_BAR + "nowbarPrimaryInfo")
            .ifBlank { collapsed.firstOrNull().orEmpty() }
        // One UI's second line ("Paused", "5 m / 22:41") goes after the app's own text (Samsung Health: "00:27").
        val body = Live.joinText(text(e, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_TEXT), text(e, NOW_BAR + "secondaryInfo"))
            .ifBlank { Layouts.text(title, collapsed, expanded) }
        // What the status chip shows: Android 16's short text, or the Now Bar chip's (Samsung Health's duration);
        // else, for an app's own layout, the time it says it arrives by ("11:57 - 12:07" → 12:07).
        val short = ((if (Build.VERSION.SDK_INT >= 36) n.shortCriticalText else null) ?: text(e, NOW_BAR + "chipExpandedText"))
            .ifBlank { if (custom) Layouts.deadline(listOf(title) + collapsed + expanded).orEmpty() else "" }
        val progress = progressOf(n) ?: Layouts.steps(bars)?.let { (value, max) -> JSONObject().put("value", value).put("max", max) }
        return JSONObject()
            .put("key", sbn.key)
            .put("pkg", sbn.packageName)
            .put("app", label(sbn.packageName))
            .put("title", title)
            .put("text", body)
            .put("short", short)
            .put("progress", progress)
            .put("chrono", chronoOf(n))
            .put("color", if (n.color != Notification.COLOR_DEFAULT) "#%06x".format(n.color and 0xffffff) else "")
            .put("icon", icon(sbn.packageName))
            .put("glyph", glyph(n))
            .put("posted", sbn.postTime)
    }

    private fun progressOf(n: Notification): JSONObject? {
        if (n.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) return JSONObject().put("indeterminate", true)
        var value = n.extras.getInt(Notification.EXTRA_PROGRESS)
        var max = n.extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        // Android 16's ProgressStyle (Live Updates) measures progress in segments; the builder knows the total.
        if (Build.VERSION.SDK_INT >= 36 && n.extras.getString(Notification.EXTRA_TEMPLATE) == Notification.ProgressStyle::class.java.name) {
            runCatching { Notification.Builder.recoverBuilder(this, n).style as? Notification.ProgressStyle }.getOrNull()?.let {
                value = it.progress
                max = it.progressMax
            }
        }
        return if (max > 0) JSONObject().put("value", value).put("max", max) else null
    }

    /** The first of these extras that has text. */
    private fun text(e: Bundle, vararg keys: String) =
        keys.firstNotNullOfOrNull { e.getCharSequence(it)?.toString()?.takeIf(String::isNotBlank) } ?: ""

    /** When the timer started (or ends, counting down), as wall-clock ms, so the desktop can tick it on its own. */
    private fun chronoOf(n: Notification): JSONObject? {
        if (n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) && n.`when` > 0)
            return JSONObject().put("base", n.`when`).put("down", n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        // One UI keeps the Now Bar timer in a layout of its own (the Clock app's timer, for one): build it and read the Chronometer.
        val views = n.extras.getParcelable(NOW_BAR + "chronometerRemoteView", RemoteViews::class.java) ?: return null
        val chronometer = runCatching { find(views.apply(this, FrameLayout(this))) }.getOrNull() ?: return null
        val shown = Live.clockSeconds(chronometer.text) ?: return null
        val base = Live.chronoBase(shown, chronometer.base, SystemClock.elapsedRealtime(), System.currentTimeMillis(), chronometer.isCountDown) ?: return null
        return JSONObject().put("base", base).put("down", chronometer.isCountDown)
    }

    private fun find(view: View): Chronometer? = view as? Chronometer
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }

    private fun label(pkg: String) = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** The app's launcher icon as a 96 px PNG, encoded once per app. */
    private fun icon(pkg: String) = icons.getOrPut(pkg) {
        runCatching {
            val drawable = packageManager.getApplicationIcon(pkg)
            val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, 96, 96)
            drawable.draw(Canvas(bitmap))
            val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP)
        }.getOrDefault("")
    }

    /** The notification's small icon as a white mask (48 px PNG), which the desktop paints in its top bar's colour. */
    private fun glyph(n: Notification): String {
        val small = n.smallIcon ?: return ""
        val key = if (small.type == Icon.TYPE_RESOURCE) "${small.resPackage}/${small.resId}" else null
        key?.let(glyphs::get)?.let { return it }
        val encoded = runCatching {
            // Status bars use only the small icon's alpha; white keeps that shape whatever colours the app drew it in.
            val drawable = small.loadDrawable(this)!!.mutate().apply {
                setTint(Color.WHITE)
                setTintMode(PorterDuff.Mode.SRC_IN)
                setBounds(0, 0, 48, 48)
            }
            val bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
            drawable.draw(Canvas(bitmap))
            val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP)
        }.getOrDefault("")
        if (key != null) glyphs[key] = encoded
        return encoded
    }

    companion object {
        private const val LIVE_PREFS = "live"
        private const val ENDED_AT = "ended_at"

        /** When the last live notification ended (wall-clock ms), or 0 if never. */
        fun endedAt(context: android.content.Context) =
            context.getSharedPreferences(LIVE_PREFS, android.content.Context.MODE_PRIVATE).getLong(ENDED_AT, 0L)

        /** The last snapshot's items (JSON), and who wants to hear about the next one; both on the main thread. */
        var snapshot = "[]"
        val watchers = mutableSetOf<() -> Unit>()

        /** One UI's own live-notification extras, behind the Now Bar. */
        private const val NOW_BAR = "android.ongoingActivityNoti."

        @Volatile var instance: LiveListener? = null
    }
}
