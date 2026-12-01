package com.mahmoud.vpnpro

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object Repository {
    private val countries = listOf("Japan" to "🇯🇵", "Singapore" to "🇸🇬", "Germany" to "🇩🇪", "USA" to "🇺🇸",
        "UK" to "🇬🇧", "France" to "🇫🇷", "Netherlands" to "🇳🇱", "Canada" to "🇨🇦")
    private val protos = listOf("OpenVPN", "WebSocket", "SSH", "V2Ray")

    fun sampleServers() = countries.flatMapIndexed { ci, (c, f) ->
        (1..3).map { Server("$c-$it", c, f, "$c VIP $it", protos[(ci + it) % 4], "example.invalid", 443) }
    }
    fun sampleConfigs() = listOf(
        NetConfig("1", "Network A", "🇺🇸", "Carrier A", "Unlimited", "WebSocket", true),
        NetConfig("2", "Network B", "🇬🇧", "Carrier B", "Social", "SSH", true),
        NetConfig("3", "Network C", "🇫🇷", "Carrier C", "Basic", "V2Ray", false))

    /** مع Supabase: السيرفرات الحقيقية للمشترك فقط. بدونه: بيانات تجريبية. */
    suspend fun servers(ctx: Context): List<Server> {
        val imp = Imported.servers(ctx)
        return if (imp.isNotEmpty() && !Backend.enabled && BuildConfig.SERVERS_URL.isBlank()) imp else imp + baseServers(ctx)
    }

    private suspend fun baseServers(ctx: Context): List<Server> = withContext(Dispatchers.IO) {
        if (!Backend.enabled) {
            if (BuildConfig.SERVERS_URL.isBlank()) return@withContext sampleServers()
            val cache = ctx.getSharedPreferences("cache", 0)
            return@withContext try {
                val c = URL(BuildConfig.SERVERS_URL).openConnection() as HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 15000
                val raw = c.inputStream.bufferedReader().readText()
                cache.edit().putString("servers", raw).apply()
                Parser.servers(raw)
            } catch (e: Exception) {
                cache.getString("servers", null)?.let { runCatching { Parser.servers(it) }.getOrNull() } ?: emptyList()
            }
        }
        if (!Backend.loggedIn) return@withContext emptyList()
        val cache = ctx.getSharedPreferences("cache", 0)
        try {
            val raw = Backend.serversRaw()
            cache.edit().putString("servers", raw).apply()
            Parser.servers(raw)
        } catch (e: Exception) {
            cache.getString("servers", null)?.let { runCatching { Parser.servers(it) }.getOrNull() } ?: emptyList()
        }
    }

    fun expiry(ctx: Context): Long {
        val p = ctx.getSharedPreferences("sub", 0)
        if (Backend.enabled) return p.getLong("remote_expiry", 0)
        if (BuildConfig.SERVERS_URL.isNotBlank()) return System.currentTimeMillis() + 86_400_000L * 3650
        if (!p.contains("expiry")) p.edit().putLong("expiry", System.currentTimeMillis() + 3_600_000).apply()
        return p.getLong("expiry", 0)
    }
}
