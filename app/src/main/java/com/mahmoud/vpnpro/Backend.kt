package com.mahmoud.vpnpro

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime

/** عميل Supabase (Auth + REST). مفتاح anon عام بطبيعته؛ الحماية الفعلية عبر سياسات RLS في قاعدة البيانات. */
object Backend {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private var token: String? = null

    val enabled: Boolean get() = BuildConfig.SUPABASE_URL.isNotBlank()
    val loggedIn: Boolean get() = token != null

    fun init(ctx: Context) {
        app = ctx.applicationContext
        prefs = app.getSharedPreferences("auth", 0)
        token = prefs.getString("access", null)
    }

    private fun uid() = prefs.getString("uid", "") ?: ""
    private fun iso(s: String) = OffsetDateTime.parse(s).toInstant().toEpochMilli()

    private fun call(method: String, path: String, body: String? = null, auth: Boolean = true, retry: Boolean = true): String {
        val c = URL(BuildConfig.SUPABASE_URL + path).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
        c.setRequestProperty("Authorization", "Bearer " + ((if (auth) token else null) ?: BuildConfig.SUPABASE_ANON_KEY))
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        if (code == 401 && auth && retry && refresh()) return call(method, path, body, auth, false)
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) {
            val m = runCatching {
                JSONObject(text).let { j -> listOf("msg", "message", "error_description", "error").map { j.optString(it) }.firstOrNull { it.isNotBlank() } }
            }.getOrNull()
            throw IOException(when {
                m == null -> "HTTP $code"
                m.contains("invalid_code") -> "الكود غير صالح أو مستخدم"
                m.contains("Invalid login") -> "بيانات الدخول غير صحيحة"
                else -> m
            })
        }
        return text
    }

    private fun save(r: JSONObject) {
        token = r.getString("access_token")
        prefs.edit().putString("access", token).putString("refresh", r.optString("refresh_token"))
            .putString("uid", r.getJSONObject("user").getString("id")).apply()
    }

    private fun refresh(): Boolean {
        val rt = prefs.getString("refresh", null) ?: return false
        return try {
            save(JSONObject(call("POST", "/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", rt).toString(), auth = false)))
            true
        } catch (e: Exception) { false }
    }

    fun login(email: String, pass: String) {
        val b = JSONObject().put("email", email).put("password", pass).toString()
        save(JSONObject(call("POST", "/auth/v1/token?grant_type=password", b, auth = false)))
    }

    fun signUp(email: String, pass: String) {
        val b = JSONObject().put("email", email).put("password", pass).toString()
        val r = JSONObject(call("POST", "/auth/v1/signup", b, auth = false))
        if (r.has("access_token")) save(r) else throw IOException("تم إنشاء الحساب. أكّد بريدك ثم سجّل الدخول")
    }

    fun logout() {
        token = null
        prefs.edit().clear().apply()
        app.getSharedPreferences("sub", 0).edit().remove("remote_expiry").apply()
    }

    fun serversRaw(): String =
        call("GET", "/rest/v1/servers?select=id,country,flag,name,protocol,host,port&order=sort.asc")

    fun secrets(serverId: String): JSONObject =
        JSONArray(call("GET", "/rest/v1/server_secrets?select=username,password,payload&server_id=eq.$serverId"))
            .let { if (it.length() > 0) it.getJSONObject(0) else throw IOException("لا توجد بيانات دخول لهذا السيرفر") }

    fun syncExpiry() {
        if (!enabled || !loggedIn) return
        val a = JSONArray(call("GET", "/rest/v1/profiles?select=expires_at&id=eq.${uid()}"))
        if (a.length() > 0)
            app.getSharedPreferences("sub", 0).edit().putLong("remote_expiry", iso(a.getJSONObject(0).getString("expires_at"))).apply()
    }

    fun redeem(code: String) {
        val r = call("POST", "/rest/v1/rpc/redeem_code", JSONObject().put("p_code", code).toString())
        app.getSharedPreferences("sub", 0).edit().putLong("remote_expiry", iso(r.trim().trim('"'))).apply()
    }

    fun notifications(): List<String> {
        if (!enabled) return emptyList()
        val a = JSONArray(call("GET", "/rest/v1/notifications?select=title,body&order=created_at.desc&limit=20"))
        return (0 until a.length()).map { a.getJSONObject(it).let { o -> o.optString("title") + "\n" + o.optString("body") } }
    }

    fun latestVersion(): JSONObject? {
        if (!enabled) return null
        val a = JSONArray(call("GET", "/rest/v1/app_versions?select=version_code,version_name,apk_url,notes&order=version_code.desc&limit=1"))
        return if (a.length() > 0) a.getJSONObject(0) else null
    }
}
