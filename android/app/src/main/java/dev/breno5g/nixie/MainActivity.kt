package dev.breno5g.nixie

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Setup: notification access, running in the background, and the paired desktop. Also opens `nixie://pair` links.
 * Styled with the app family's tokens (Brand); one card per thing the app needs.
 */
class MainActivity : Activity() {
    private lateinit var brand: Brand
    private lateinit var access: TextView
    private lateinit var accessButton: TextView
    private lateinit var battery: TextView
    private lateinit var batteryButton: TextView
    private lateinit var desktop: TextView
    private lateinit var forgetButton: TextView
    private lateinit var status: TextView
    private val statusChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread(::refresh) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)  // the screen's own title replaces the platform's bar
        brand = Brand(this)
        val b = brand
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun gap(dp: Int) = View(this).also { column.addView(it, LinearLayout.LayoutParams(1, b.dp(dp))) }
        fun section(label: String, vararg views: View) {
            val card = b.card()
            card.addView(b.label(label))
            views.forEach { view ->
                card.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = b.dp(if (view is TextView && view.isClickable) 14 else 6) })
            }
            column.addView(card)
            gap(10)
        }

        column.addView(b.title("", "Nixie"))
        gap(20)
        access = b.body()
        accessButton = b.button("Allow notification access", primary = true) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, LiveListener::class.java).flattenToString()))
        }
        section("Notification access", access, accessButton)
        battery = b.body()
        batteryButton = b.button("Let it run in the background", primary = false) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        section("Background", battery, batteryButton)
        desktop = b.body()
        status = b.body(muted = true)
        forgetButton = b.button("Forget this desktop", primary = false) {
            Pairing.forget(this)
            LiveListener.instance?.repaired()
            refresh()
        }
        section("Desktop", desktop, status, forgetButton)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(b.palette.bg)
            addView(column)
            // Edge to edge: keep clear of the status and navigation bars.
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                column.setPadding(b.dp(20), bars.top + b.dp(24), b.dp(20), bars.bottom + b.dp(24))
                insets
            }
        }
        window.decorView.setBackgroundColor(b.palette.bg)
        window.insetsController?.setSystemBarsAppearance(
            if (b.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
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
        Pairing.prefs(this).registerOnSharedPreferenceChangeListener(statusChanged)
        refresh()
    }

    override fun onPause() {
        Pairing.prefs(this).unregisterOnSharedPreferenceChangeListener(statusChanged)
        super.onPause()
    }

    /** Any web page can open an nixie:// link, so pairing always waits for the person to confirm. */
    private fun handle(intent: Intent?) {
        val link = intent?.data?.toString() ?: return
        setIntent(Intent())
        val pairing = Pairing.parse(link)
        if (pairing == null) {
            Toast.makeText(this, "That isn't a valid pairing link", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Pair with ${pairing.name}?")
            .setMessage("Live notifications from this phone will show on ${pairing.name} (${pairing.hosts.joinToString()}). Only pair with a QR code from your own computer.")
            .setPositiveButton("Pair") { _, _ ->
                pairing.save(this)
                Status.set(this, "Paired")
                LiveListener.instance?.repaired()
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refresh() {
        val listening = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
            .contains(ComponentName(this, LiveListener::class.java).flattenToString())
        access.text = if (listening) "Allowed. Live notifications reach the app." else "Needed, so the app can see what's live on this phone."
        accessButton.visibility = if (listening) View.GONE else View.VISIBLE

        val unrestricted = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        battery.text = if (unrestricted) "Unrestricted. Updates keep coming with the screen off." else "Android may pause updates while the screen is off."
        batteryButton.visibility = if (unrestricted) View.GONE else View.VISIBLE

        val pairing = Pairing.load(this)
        desktop.text = pairing?.name ?: "Not paired yet."
        status.text = if (pairing != null) Status.get(this)
            else "On the computer, open Extensions › Nixie › Settings and scan the QR code with the camera."
        forgetButton.visibility = if (pairing != null) View.VISIBLE else View.GONE
    }
}
