package com.iptvplayer.app

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Recupere le serveur (dns_link) a jour de la ligne depuis dns.json,
 * fichier publie automatiquement par GitHub Actions depuis l'API MEGA OTT.
 * dns.json ne contient que des empreintes SHA-256 des identifiants et les DNS.
 */
object DnsResolver {

    private const val URL = "https://raw.githubusercontent.com/misterozg-wq/oztv/main/dns.json"

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun sha256(s: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder()
        for (b in d) sb.append(String.format("%02x", b))
        return sb.toString()
    }

    /** Retourne le dns_link pour ce username, ou null si introuvable / hors-ligne. */
    fun hostFor(username: String): String? {
        val u = username.trim().lowercase()
        if (u.isEmpty()) return null
        return try {
            val url = "$URL?t=${System.currentTimeMillis()}"
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return null
                val body = r.body?.string() ?: return null
                val entry = JSONObject(body).optJSONObject("hosts")?.optJSONObject(sha256(u)) ?: return null
                entry.optString("dns").ifBlank { null }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Met a jour le serveur enregistre pour l'utilisateur courant, si dns.json en donne un. */
    fun refreshHost(c: Context): String? {
        val h = hostFor(Prefs.user(c)) ?: return null
        Prefs.save(c, Prefs.TYPE_XTREAM, h, Prefs.user(c), Prefs.pass(c), "")
        return h
    }
}
