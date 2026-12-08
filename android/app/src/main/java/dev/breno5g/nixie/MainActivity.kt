package dev.breno5g.nixie

import android.app.Activity
import android.app.Dialog
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import graticule.OwlView

/** How long the home screen's owl stays awake after the last live thing ends. */
private const val NAP_AFTER = 5 * 60_000L

/**
 * Nixie on the phone (design picked 2026-12-08, "Conexão"): the computer is the hero, what's live sits below as the
 * family's live cards, and problems show as notices only when they exist. Until it's set up, a three-step setup
 * takes its place. Also opens `nixie://pair` links, always behind a confirmation sheet.
 */
class MainActivity : Activity() {
    private lateinit var brand: Brand
    private lateinit var column: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private val cards = LinkedHashMap<String, LiveCard>()
    private var cardList: LinearLayout? = null
    private var liveCount: DotsView? = null
    private var liveCountRow: View? = null
    private var nothingLive: View? = null
    private var emptyOwl: OwlView? = null
    /** Puts the empty state's owl to sleep once nothing has been live for [NAP_AFTER]. */
    private val napSwitch = Runnable { showLive() }
    private var pairAgain = false
    /** Which screen is built ("setup:2", "home:<computer>"); anything else changes in place, so taps never move. */
    private var shown: String? = null
    private var batteryNotice: View? = null
    private var unreachableNotice: View? = null
    private var refusedNotice: View? = null
    private var statusSquare: View? = null
    private var statusWords: TextView? = null
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread(::render) }
    private val onSnapshot: () -> Unit = { runOnUiThread(::showLive) }
    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            cards.values.forEach { it.tick(now) }
            if (cards.values.any { it.ticks }) main.postDelayed(this, 1000 - now % 1000 + 5)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)  // the screen's own title replaces the platform's bar
        brand = Brand(this)
        column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(brand.palette.bg)
            addView(column)
            // Edge to edge: keep clear of the status and navigation bars.
            setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                column.setPadding(brand.dp(18), bars.top + brand.dp(18), brand.dp(18), bars.bottom + brand.dp(24))
                insets
            }
        }
        window.decorView.setBackgroundColor(brand.palette.bg)
        window.insetsController?.setSystemBarsAppearance(
            if (brand.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
        setContentView(scroll)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        Pairing.prefs(this).registerOnSharedPreferenceChangeListener(changed)
        LiveListener.watchers += onSnapshot
        render()
    }

    override fun onPause() {
        Pairing.prefs(this).unregisterOnSharedPreferenceChangeListener(changed)
        LiveListener.watchers -= onSnapshot
        main.removeCallbacks(tick)
        main.removeCallbacks(napSwitch)
        super.onPause()
    }

    private val listening
        get() = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
            .contains(ComponentName(this, LiveListener::class.java).flattenToString())
    private val unrestricted get() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    // Kept apart from the pairing, so forgetting a computer doesn't ask about the battery again.
    private val settings get() = getSharedPreferences("settings", MODE_PRIVATE)
    private val batterySkipped get() = settings.getBoolean("battery-skipped", false)

    /** The first setup step still to do, or null when the home screen can show. */
    private fun setupStep(pairing: Pairing?): Int? = when {
        !listening -> 1
        !unrestricted && !batterySkipped -> 2
        pairing == null || pairAgain -> 3
        else -> null
    }

    private fun render() {
        val pairing = Pairing.load(this)
        val step = setupStep(pairing)
        val screen = if (step != null) "setup:$step" else "home:${pairing!!.name}:${pairing.fingerprint}"
        if (screen != shown) {
            shown = screen
            column.removeAllViews()
            cards.clear()
            cardList = null
            column.addView(brand.title("", "Nixie"))
            gap(18)
            if (step != null) setup(step) else home(pairing!!)
        }
        // Also on coming back: the snapshot may have changed meanwhile, and onPause stopped the timers.
        if (step == null) { showLink(); showLive() }
    }

    private fun gap(dp: Int) = column.addView(View(this), LinearLayout.LayoutParams(1, brand.dp(dp)))

    private fun full(view: View, topDp: Int = 0) = column.addView(view,
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = brand.dp(topDp) })

    // ---- Setup: three steps, the current one only ----

    private fun setup(step: Int) {
        column.addView(brand.steps(step, 3))
        gap(14)
        val body = brand.body()
        when (step) {
            1 -> {
                column.addView(brand.title("See what's", "live"))
                body.text = "Nixie reads live notifications (timers, deliveries, rides, navigation) and sends only those to your computer. Everything else stays on this phone."
                full(body, 10)
                full(brand.button("Allow notification access", primary = true) {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, LiveListener::class.java).flattenToString()))
                }, 22)
                // Android blocks this setting for apps installed from a file; the person can't guess the way out.
                full(brand.body(muted = true).apply {
                    text = "Nothing happens? If Nixie came from a file, open App info › ⋮ › Allow restricted settings, then try again."
                }, 18)
                full(brand.button("Open app info", primary = false) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }, 10)
            }
            2 -> {
                column.addView(brand.title("Keep it", "running"))
                body.text = "Android pauses apps in the background to save battery. Let Nixie run, so updates keep coming with the screen off."
                full(body, 10)
                full(brand.button("Let it run in the background", primary = true) {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                }, 22)
                full(brand.link("Skip: updates may stop while the screen is off") {
                    settings.edit().putBoolean("battery-skipped", true).apply()
                    render()
                }, 8)
            }
            3 -> {
                column.addView(brand.title("Pair a", "computer"))
                body.text = "On your computer, open Extensions › Nixie › Settings and scan the QR code with this phone's camera."
                full(body, 10)
                full(brand.body(muted = true).apply {
                    text = "The computer needs the Nixie extension and the same Wi-Fi as this phone."
                }, 14)
                full(brand.card().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    orientation = LinearLayout.HORIZONTAL
                    addView(brand.square(brand.palette.muted))
                    addView(brand.body(muted = true).apply { text = "Waiting for the QR code…" })
                }, 22)
            }
        }
    }

    // ---- Home: notices, the computer, what's live ----

    /** A notice that's always there, shown or hidden by [showLink]; its own margin, so a hidden one leaves no gap. */
    private fun notice(view: View): View {
        view.visibility = View.GONE
        column.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = brand.dp(10) })
        return view
    }

    private fun home(pairing: Pairing) {
        batteryNotice = notice(brand.notice(false, "Updates may pause", "Android can pause Nixie while the screen is off.", "Let it run") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        })
        unreachableNotice = notice(brand.notice(true, "Can't reach ${pairing.name}",
            "Check that both are on the same Wi-Fi, and that the computer's firewall allows port ${pairing.port}.", "Try again") {
            Status.set(this, Link.CONNECTING)
            LiveListener.instance?.retryNow()
        })
        refusedNotice = notice(brand.notice(true, "${pairing.name} doesn't know this phone anymore",
            "It was unpaired on the computer. Scan its QR code again.", "Pair again") {
            pairAgain = true
            render()
        })

        // The computer, the hero.
        val hero = brand.card().apply { setPadding(brand.dp(18), brand.dp(16), brand.dp(18), brand.dp(18)) }
        hero.addView(brand.label("Computer"))
        hero.addView(TextView(this).apply {
            text = pairing.name
            typeface = brand.displayFont
            textSize = 34f
            setTextColor(brand.palette.text)
            setPadding(0, brand.dp(4), 0, brand.dp(8))
        })
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        statusSquare = brand.square(brand.palette.muted).also { row.addView(it) }
        statusWords = brand.body(muted = true).also { row.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
        val count = DotsView(this, 14, brand.palette.accentText, brand.palette.unlit)
        liveCount = count
        liveCountRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            // The family owl, busy, left of the count so a wider number doesn't move it (3 device px per owl pixel).
            addView(OwlView(this@MainActivity, 3, brand.palette.muted).apply { mood = "busy" },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { marginEnd = brand.dp(6) })
            addView(count)
            addView(brand.body(muted = true).apply { text = " live" })
        }
        row.addView(liveCountRow)
        hero.addView(row)
        full(hero)

        // What's live: the same cards as the computer's menu.
        full(brand.label("Live now"), 22)
        // The empty state: the owl (6 device px per owl pixel), awake, then asleep after NAP_AFTER without anything live.
        val owl = OwlView(this, 6, brand.palette.muted).also { emptyOwl = it }
        nothingLive = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(brand.dp(12), brand.dp(28), brand.dp(12), brand.dp(28))
            addView(owl, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = brand.dp(14) })
            addView(brand.body(muted = true).apply {
                text = "Nothing live right now. Your phone will check in when something starts."
                gravity = Gravity.CENTER
            })
        }
        full(nothingLive!!, 8)
        cardList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        full(cardList!!, 8)
        full(brand.link("Forget ${pairing.name}") { forget(pairing) }, 18)
    }

    /** Where the connection stands, in the hero and the notices; changes text and visibility only. */
    private fun showLink() {
        val link = Status.get(this)
        batteryNotice?.visibility = if (unrestricted) View.GONE else View.VISIBLE
        unreachableNotice?.visibility = if (link == Link.UNREACHABLE) View.VISIBLE else View.GONE
        refusedNotice?.visibility = if (link == Link.REFUSED) View.VISIBLE else View.GONE
        val (color, words) = when (link) {
            Link.CONNECTED -> brand.palette.accentText to "Connected on Wi-Fi"
            Link.CONNECTING -> brand.palette.muted to "Connecting…"
            Link.UNREACHABLE -> brand.palette.danger to "Not connected"
            Link.REFUSED -> brand.palette.danger to "Not paired anymore"
            Link.IDLE, Link.PAIRED -> brand.palette.muted to "Connects when something is live"
        }
        statusSquare?.setBackgroundColor(color)
        statusWords?.text = words
    }

    /** Cards are kept by key and updated in place; new ones go where the phone put them. */
    private fun showLive() {
        val list = cardList ?: return
        val items = LiveItem.parse(LiveListener.snapshot)
        val now = System.currentTimeMillis()
        val keys = items.map { it.key }.toSet()
        cards.keys.filter { it !in keys }.forEach { list.removeView(cards.remove(it)!!.view) }
        items.forEachIndexed { index, item ->
            val card = cards.getOrPut(item.key) {
                LiveCard(this, brand).also { card ->
                    list.addView(card.view, index, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = brand.dp(8) })
                }
            }
            card.update(item, now)
        }
        nothingLive?.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        main.removeCallbacks(napSwitch)
        if (items.isEmpty()) {
            val awakeFor = LiveListener.endedAt(this) + NAP_AFTER - now
            emptyOwl?.mood = if (awakeFor > 0) "idle" else "nap"
            if (awakeFor > 0) main.postDelayed(napSwitch, awakeFor)
        }
        liveCountRow?.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        liveCount?.text = items.size.toString()
        main.removeCallbacks(tick)
        if (cards.values.any { it.ticks }) main.post(tick)
    }

    // ---- Sheets: pairing and forgetting, both confirmed by the person ----

    /** A sheet from the bottom, the family's surface and corners; returns the dialog to dismiss. */
    private fun sheet(build: (LinearLayout, Dialog) -> Unit): Dialog {
        val dialog = Dialog(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(brand.palette.surface)
                val r = brand.dp(20).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(brand.dp(20), brand.dp(22), brand.dp(20), brand.dp(28))
        }
        build(content, dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(content)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            // Down to the screen's edge, behind the navigation bar, with the buttons kept clear of it.
            setDecorFitsSystemWindows(false)
            attributes = attributes.apply { fitInsetsTypes = 0 }  // else the window itself stops above the bar: a dark band
        }
        content.setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(brand.dp(20), brand.dp(22), brand.dp(20), brand.dp(20) + insets.getInsets(WindowInsets.Type.navigationBars()).bottom)
            insets
        }
        dialog.show()
        return dialog
    }

    private fun LinearLayout.add(view: View, topDp: Int) = addView(view,
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = brand.dp(topDp) })

    /** Any web page can open a nixie:// link, so pairing always waits for the person to confirm. */
    private fun handle(intent: Intent?) {
        val link = intent?.data?.toString() ?: return
        setIntent(Intent())
        val pairing = Pairing.parse(link)
        if (pairing == null) {
            sheet { s, dialog ->
                s.add(brand.label("Pairing"), 0)
                s.add(brand.title("That isn't a", "pairing link"), 6)
                s.add(brand.body(muted = true).apply { text = "Scan the QR code in Extensions › Nixie › Settings on your computer." }, 8)
                s.add(brand.button("Close", primary = false) { dialog.dismiss() }, 20)
            }
            return
        }
        val current = Pairing.load(this)
        sheet { s, dialog ->
            s.add(brand.label("Pairing"), 0)
            s.add(brand.title("Pair with", "${pairing.name}?"), 6)
            s.add(brand.body().apply {
                text = "Live notifications from this phone will show on ${pairing.name} (${pairing.hosts.joinToString()})."
            }, 10)
            s.add(brand.body(muted = true).apply {
                text = listOfNotNull(
                    current?.takeIf { it.name != pairing.name || it.fingerprint != pairing.fingerprint }?.let { "This replaces ${it.name}." },
                    "Only pair with a QR code from your own computer.",
                ).joinToString(" ")
            }, 8)
            s.add(brand.button("Pair", primary = true) {
                pairing.save(this)
                pairAgain = false
                LiveListener.instance?.repaired()
                dialog.dismiss()
                render()
            }, 22)
            s.add(brand.button("Cancel", primary = false) { dialog.dismiss() }, 10)
        }
    }

    private fun forget(pairing: Pairing) {
        sheet { s, dialog ->
            s.add(brand.label("Computer"), 0)
            s.add(brand.title("Forget", "${pairing.name}?"), 6)
            s.add(brand.body(muted = true).apply {
                text = "Live notifications stop showing there until you pair again."
            }, 8)
            s.add(brand.button("Forget", primary = true) {
                Pairing.forget(this)
                LiveListener.instance?.repaired()
                dialog.dismiss()
                render()
            }, 22)
            s.add(brand.button("Cancel", primary = false) { dialog.dismiss() }, 10)
        }
    }
}
