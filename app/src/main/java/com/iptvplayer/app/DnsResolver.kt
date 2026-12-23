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
 * Deux sources publiques sont essayees : GitHub (raw) puis jsDelivr.
 */
object DnsResolver {

    private val SOURCES = listOf(
        "https://raw.githubusercontent.com/misterozg-wq/oztv/main/dns.json",
        "https://cdn.jsdelivr.net/gh/misterozg-wq/oztv@main/dns.json"
    )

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

    private fun normHost(d: String): String? {
        val h = d.trim().trimEnd('/')
        if (h.isEmpty()) return null
        return if (h.startsWith("http://", true) || h.startsWith("https://", true)) h else "http://$h"
    }

    private fun hostFrom(source: String, key: String): String? {
        val url = "$source?t=${System.currentTimeMillis()}"
        return http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val body = r.body?.string() ?: return@use null
            val entry = JSONObject(body).optJSONObject("hosts")?.optJSONObject(key) ?: return@use null
            normHost(entry.optString("dns"))
        }
    }

    /** Retourne le dns_link pour ce username, ou null si introuvable / hors-ligne. */
    fun hostFor(username: String): String? {
        val u = username.trim().lowercase()
        if (u.isEmpty()) return null
        val key = sha256(u)
        for (source in SOURCES) {
            val h = try {
                hostFrom(source, key)
            } catch (e: Exception) {
                null
            }
            if (h != null) return h
        }
        return null
    }

    /** Met a jour le serveur enregistre pour l'utilisateur courant, si dns.json en donne un. */
    fun refreshHost(c: Context): String? {
        val h = hostFor(Prefs.user(c)) ?: return null
        Prefs.save(c, Prefs.TYPE_XTREAM, h, Prefs.user(c), Prefs.pass(c), "")
        return h
    }
}
