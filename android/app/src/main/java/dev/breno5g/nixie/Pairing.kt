package dev.breno5g.nixie

import android.content.Context
import java.net.URI
import java.net.URLDecoder

/** Where the desktop is, which certificate it must present, and the token that proves this phone to it. */
data class Pairing(val hosts: List<String>, val port: Int, val fingerprint: String, val token: String, val name: String) {

    fun save(context: Context) {
        prefs(context).edit()
            .putString("link", Link.PAIRED.name)
            .putString("hosts", hosts.joinToString(","))
            .putInt("port", port)
            .putString("fingerprint", fingerprint)
            .putString("token", token)
            .putString("name", name)
            .apply()
    }

    companion object {
        private val HEX64 = Regex("^[0-9a-f]{64}$")
        private val HOST = Regex("^[0-9A-Za-z.:-]{1,253}$")

        fun prefs(context: Context) = context.getSharedPreferences("pairing", Context.MODE_PRIVATE)

        fun load(context: Context): Pairing? {
            val p = prefs(context)
            return of(
                p.getString("hosts", null) ?: return null, p.getInt("port", 0),
                p.getString("fingerprint", null), p.getString("token", null), p.getString("name", null),
            )
        }

        fun forget(context: Context) = prefs(context).edit().clear().apply()

        /** The pairing in an `nixie://pair?h=…&p=…&fp=…&t=…&n=…` link, or null if anything is missing or malformed. */
        fun parse(link: String): Pairing? {
            val uri = runCatching { URI(link) }.getOrNull() ?: return null
            if (uri.scheme != "nixie" || uri.host != "pair") return null
            val q = (uri.rawQuery ?: return null).split('&').associate {
                val (k, v) = (it.split('=', limit = 2) + "").take(2)
                k to URLDecoder.decode(v, "UTF-8")
            }
            return of(q["h"] ?: return null, q["p"]?.toIntOrNull() ?: 0, q["fp"], q["t"], q["n"])
        }

        private fun of(hosts: String, port: Int, fingerprint: String?, token: String?, name: String?): Pairing? {
            val list = hosts.split(',').filter { it.matches(HOST) }
            if (list.isEmpty() || port !in 1..65535) return null
            if (fingerprint == null || !fingerprint.matches(HEX64) || token == null || !token.matches(HEX64)) return null
            return Pairing(list, port, fingerprint, token, name?.take(60)?.ifBlank { null } ?: list[0])
        }
    }
}
