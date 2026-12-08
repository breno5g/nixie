package dev.breno5g.aovivo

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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Setup: notification access, running in the background, and the paired desktop. Also opens `aovivo://pair` links.
 * shortcut: plain framework widgets until the phone screen is designed (DESIGN.md).
 */
class MainActivity : Activity() {
    private lateinit var access: TextView
    private lateinit var accessButton: Button
    private lateinit var battery: TextView
    private lateinit var batteryButton: Button
    private lateinit var desktop: TextView
    private lateinit var forgetButton: Button
    private lateinit var status: TextView
    private val statusChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread(::refresh) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 3, pad, pad)
        }
        fun text() = TextView(this).also { it.setPadding(0, pad, 0, pad / 2); column.addView(it) }
        fun button(label: String, onClick: () -> Unit) = Button(this).also {
            it.text = label
            it.setOnClickListener { onClick() }
            column.addView(it)
        }
        access = text()
        accessButton = button("Allow notification access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, LiveListener::class.java).flattenToString()))
        }
        battery = text()
        batteryButton = button("Let it run in the background") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        desktop = text()
        forgetButton = button("Forget this desktop") {
            Pairing.forget(this)
            LiveListener.instance?.repaired()
            refresh()
        }
        status = text()
        setContentView(column)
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

    /** Any web page can open an aovivo:// link, so pairing always waits for the person to confirm. */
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
        access.text = if (listening) "Notification access: allowed" else "Notification access: needed to see live notifications"
        accessButton.visibility = if (listening) View.GONE else View.VISIBLE

        val unrestricted = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        battery.text = if (unrestricted) "Background: unrestricted" else "Background: Android may pause updates while the screen is off"
        batteryButton.visibility = if (unrestricted) View.GONE else View.VISIBLE

        val pairing = Pairing.load(this)
        desktop.text = pairing?.let { "Desktop: ${it.name}" }
            ?: "Desktop: not paired. On the computer, open Extensions › Ao Vivo › Settings and scan the QR code with the camera."
        forgetButton.visibility = if (pairing != null) View.VISIBLE else View.GONE
        status.text = if (pairing != null) Status.get(this) else ""
    }
}
