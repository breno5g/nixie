package dev.breno5g.nixie

import android.app.Activity
import android.app.Dialog
import android.app.LocaleManager
import android.app.UiModeManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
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
private const val SETTINGS_OPEN = "settings-open"
private const val THEME = "theme"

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
    private var liveLabel: View? = null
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
    /** The settings sheet, kept so it can come back after a theme or language change recreates the screen. */
    private var settingsSheet: Dialog? = null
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
            isFillViewport = true  // a short screen still puts "Forget …" at the bottom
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
        // A theme or language picked in the sheet recreates the screen: the sheet comes back where it was.
        if (savedInstanceState?.getBoolean(SETTINGS_OPEN) == true) scroll.post(::openSettings)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(SETTINGS_OPEN, settingsSheet?.isShowing == true)
    }

    override fun onDestroy() {
        settingsSheet?.dismiss()
        super.onDestroy()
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
            column.addView(header())
            gap(18)
            if (step != null) setup(step) else home(pairing!!)
        }
        // Also on coming back: the snapshot may have changed meanwhile, and onPause stopped the timers.
        if (step == null) { showLink(); showLive() }
    }

    /** The wordmark, and the settings button on the same line: on home and on every setup step. */
    private fun header() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(brand.wordmark("Nixie"), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(brand.iconButton(R.drawable.ic_settings, getString(R.string.settings), ::openSettings).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = -brand.dp(10)  // the glyph lines up with the content's edge
        })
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
                column.addView(brand.title(getString(R.string.step_1_title)))
                body.text = getString(R.string.step_1_body)
                full(body, 10)
                full(brand.button(getString(R.string.step_1_action), Brand.Kind.PRIMARY) {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, LiveListener::class.java).flattenToString()))
                }, 22)
                // Android blocks this setting for apps installed from a file; the person can't guess the way out.
                full(brand.body(muted = true).apply {
                    text = getString(R.string.step_1_hint)
                }, 18)
                full(brand.button(getString(R.string.step_1_app_info), Brand.Kind.SECONDARY) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }, 10)
            }
            2 -> {
                column.addView(brand.title(getString(R.string.step_2_title)))
                body.text = getString(R.string.step_2_body)
                full(body, 10)
                full(brand.button(getString(R.string.step_2_action), Brand.Kind.PRIMARY) {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                }, 22)
                full(brand.link(getString(R.string.step_2_skip)) {
                    settings.edit().putBoolean("battery-skipped", true).apply()
                    render()
                }, 8)
            }
            3 -> {
                column.addView(brand.title(getString(R.string.step_3_title)))
                body.text = getString(R.string.step_3_body)
                full(body, 10)
                full(brand.body(muted = true).apply {
                    text = getString(R.string.step_3_note)
                }, 14)
                // Waiting is the family's empty state: the owl awake, and what happens next. Nothing boxed, so nothing looks tappable.
                full(emptyState(OwlView(this, 6, brand.palette.muted).apply { mood = "idle" }, getString(R.string.step_3_waiting)), 22)
            }
        }
    }

    /** The family's empty state: the owl in its mood, then one line that says what happens next. */
    private fun emptyState(owl: OwlView, words: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(brand.dp(12), brand.dp(28), brand.dp(12), brand.dp(28))
        addView(owl, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = brand.dp(14) })
        addView(brand.body(muted = true).apply { text = words; gravity = Gravity.CENTER })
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
        batteryNotice = notice(brand.notice(false, getString(R.string.notice_battery_title), getString(R.string.notice_battery_body), getString(R.string.notice_battery_action)) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        })
        unreachableNotice = notice(brand.notice(true, getString(R.string.notice_unreachable_title, pairing.name),
            getString(R.string.notice_unreachable_body, pairing.port), getString(R.string.try_again)) {
            Status.set(this, Link.CONNECTING)
            LiveListener.instance?.retryNow()
        })
        refusedNotice = notice(brand.notice(true, getString(R.string.notice_refused_title, pairing.name),
            getString(R.string.notice_refused_body), getString(R.string.pair_again)) {
            pairAgain = true
            render()
        })

        // The computer, the hero.
        val hero = brand.card().apply { setPadding(brand.dp(18), brand.dp(16), brand.dp(18), brand.dp(18)) }
        hero.addView(brand.label(getString(R.string.computer)))
        hero.addView(brand.title(pairing.name).apply { setPadding(0, brand.dp(4), 0, brand.dp(8)) })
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
            addView(brand.body(muted = true).apply { text = " " + getString(R.string.live_count) })
        }
        row.addView(liveCountRow)
        hero.addView(row)
        full(hero)

        // What's live: the same cards as the computer's menu.
        // "Live now" only heads a list: the empty state says it on its own.
        liveLabel = brand.label(getString(R.string.live_now)).also { full(it, 22) }
        // The empty state: the owl (6 device px per owl pixel), awake, then asleep after NAP_AFTER without anything live.
        val owl = OwlView(this, 6, brand.palette.muted).also { emptyOwl = it }
        nothingLive = emptyState(owl, getString(R.string.nothing_live))
        full(nothingLive!!, 18)
        cardList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        full(cardList!!, 8)
        // The way into forgetting stays quiet and last: at the bottom of a short screen, below the list on a long one.
        column.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        full(brand.link(getString(R.string.forget_computer, pairing.name), brand.palette.dangerText) { forget(pairing) }, 18)
    }

    /** Where the connection stands, in the hero and the notices; changes text and visibility only. */
    private fun showLink() {
        val link = Status.get(this)
        batteryNotice?.visibility = if (unrestricted) View.GONE else View.VISIBLE
        unreachableNotice?.visibility = if (link == Link.UNREACHABLE) View.VISIBLE else View.GONE
        refusedNotice?.visibility = if (link == Link.REFUSED) View.VISIBLE else View.GONE
        val (color, words) = when (link) {
            Link.CONNECTED -> brand.palette.accentText to getString(R.string.status_connected)
            Link.CONNECTING -> brand.palette.muted to getString(R.string.status_connecting)
            Link.UNREACHABLE -> brand.palette.danger to getString(R.string.status_unreachable)
            Link.REFUSED -> brand.palette.danger to getString(R.string.status_refused)
            Link.IDLE, Link.PAIRED -> brand.palette.muted to getString(R.string.status_idle)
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
        liveLabel?.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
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

    // ---- Settings: theme and language, kept by Android itself ----

    private val themeChoice get() = settings.getInt(THEME, 0)
    /** Android keeps the app's language (13+); empty means the phone's. */
    private val languageChoice get() = getSystemService(LocaleManager::class.java).applicationLocales.takeIf { !it.isEmpty }?.get(0)?.toLanguageTag()

    private fun openSettings() {
        settingsSheet?.dismiss()
        settingsSheet = sheet { s, dialog -> fillSettings(s, dialog) }
    }

    /** The sheet's contents; rebuilt in place after a choice that doesn't recreate the screen. */
    private fun fillSettings(s: LinearLayout, dialog: Dialog) {
        s.removeAllViews()
        s.add(brand.title(getString(R.string.settings)), 0)
        s.add(brand.label(getString(R.string.settings_theme)), 18)
        s.add(brand.segmented(listOf(getString(R.string.option_system), getString(R.string.theme_light), getString(R.string.theme_dark)), themeChoice) { choice ->
            settings.edit().putInt(THEME, choice).apply()
            // Follow the phone, light, dark: Android keeps it and recreates the screen when the look changes.
            getSystemService(UiModeManager::class.java).setApplicationNightMode(
                when (choice) { 1 -> UiModeManager.MODE_NIGHT_NO; 2 -> UiModeManager.MODE_NIGHT_YES; else -> UiModeManager.MODE_NIGHT_AUTO })
            fillSettings(s, dialog)
        }, 8)
        if (themeChoice == 0)
            s.add(hint(getString(R.string.following_phone, getString(if (brand.dark) R.string.theme_is_dark else R.string.theme_is_light))), 8)
        // Before Android 13 an app can't set its own language: the sheet keeps to the theme.
        if (Build.VERSION.SDK_INT >= 33) {
            val chosen = languageChoice?.let { tag -> AppLanguage.TAGS.indexOfFirst { it.substringBefore('-') == tag.substringBefore('-') } + 1 } ?: 0
            s.add(brand.label(getString(R.string.settings_language)), 18)
            s.add(brand.segmented(listOf(getString(R.string.option_system)) + AppLanguage.TAGS.map(AppLanguage::nameOf), chosen) { choice ->
                getSystemService(LocaleManager::class.java).applicationLocales =
                    if (choice == 0) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(AppLanguage.TAGS[choice - 1])
                fillSettings(s, dialog)
            }, 8)
            val phone = getSystemService(LocaleManager::class.java).systemLocales.get(0)
            s.add(hint(when {
                chosen > 0 -> getString(R.string.chosen_here, AppLanguage.nameOf(AppLanguage.TAGS[chosen - 1]))
                AppLanguage.speaks(phone.language) -> getString(R.string.following_phone, AppLanguage.nameOf(AppLanguage.resolve(phone.language)))
                else -> getString(R.string.following_phone,
                    getString(R.string.language_fallback, AppLanguage.nameOf(AppLanguage.resolve(phone.language)), AppLanguage.nameOf(phone.toLanguageTag())))
            }), 8)
        }
        s.add(brand.button(getString(R.string.done), Brand.Kind.SECONDARY) { dialog.dismiss() }, 22)
    }

    private fun hint(words: String) = brand.body(muted = true).apply { text = words }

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
                s.add(brand.title(getString(R.string.not_a_link_title)), 0)
                s.add(brand.body().apply { text = getString(R.string.not_a_link_body) }, 8)
                s.add(brand.button(getString(R.string.close), Brand.Kind.SECONDARY) { dialog.dismiss() }, 20)
            }
            return
        }
        val current = Pairing.load(this)
        sheet { s, dialog ->
            s.add(brand.title(getString(R.string.pair_title, pairing.name)), 0)
            s.add(brand.body().apply {
                text = getString(R.string.pair_body, pairing.name, pairing.hosts.joinToString())
            }, 10)
            s.add(brand.body(muted = true).apply {
                text = listOfNotNull(
                    current?.takeIf { it.name != pairing.name || it.fingerprint != pairing.fingerprint }?.let { getString(R.string.pair_replaces, it.name) },
                    getString(R.string.pair_only_own),
                ).joinToString(" ")
            }, 8)
            s.add(brand.button(getString(R.string.pair), Brand.Kind.PRIMARY) {
                pairing.save(this)
                pairAgain = false
                LiveListener.instance?.repaired()
                dialog.dismiss()
                render()
            }, 22)
            s.add(brand.button(getString(R.string.cancel), Brand.Kind.SECONDARY) { dialog.dismiss() }, 10)
        }
    }

    private fun forget(pairing: Pairing) {
        sheet { s, dialog ->
            s.add(brand.title(getString(R.string.forget_title, pairing.name)), 0)
            s.add(brand.body().apply {
                text = getString(R.string.forget_body)
            }, 8)
            s.add(brand.button(getString(R.string.forget), Brand.Kind.DESTRUCTIVE) {
                Pairing.forget(this)
                LiveListener.instance?.repaired()
                dialog.dismiss()
                render()
            }, 22)
            s.add(brand.button(getString(R.string.cancel), Brand.Kind.SECONDARY) { dialog.dismiss() }, 10)
        }
    }
}
