package com.nurvex.app
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

object Prefs {
    private lateinit var sp: android.content.SharedPreferences
    fun init(c: Context) { sp = c.getSharedPreferences("nurvex", Context.MODE_PRIVATE) }
    var token: String? get() = sp.getString("token", null); set(v) = sp.edit().putString("token", v).apply()
    var lang: String? get() = sp.getString("lang", null); set(v) = sp.edit().putString("lang", v).apply()
    var dark: Boolean get() = sp.getBoolean("dark", false); set(v) = sp.edit().putBoolean("dark", v).apply()
    var role: String? get() = sp.getString("role", null); set(v) = sp.edit().putString("role", v).apply()
    var pendingRef: String? get() = sp.getString("pendingRef", null); set(v) = sp.edit().putString("pendingRef", v).apply()
    var lowData: Boolean get() = sp.getBoolean("lowData", false); set(v) = sp.edit().putBoolean("lowData", v).apply()
}

object Api {
    const val API = BuildConfig.API_URL
    private val client = OkHttpClient()
    private val JSON = "application/json".toMediaType()
    var token: String? = null

    suspend fun req(method: String, url: String, body: JSONObject? = null, auth: Boolean = true, supabase: Boolean = false): String =
        withContext(Dispatchers.IO) {
            val b = Request.Builder().url(url)
            if (supabase) b.header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            if (auth && token != null) b.header("Authorization", "Bearer $token")
            b.method(method, if (method == "GET") null else (body?.toString() ?: "{}").toRequestBody(JSON))
            client.newCall(b.build()).execute().use { r ->
                val s = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    val j = runCatching { JSONObject(s) }.getOrDefault(JSONObject())
                    throw Exception(j.optString("error_description", j.optString("error", j.optString("msg", "Error ${r.code}"))))
                }
                s
            }
        }

    suspend fun login(email: String, pw: String) {
        val s = req("POST", "${BuildConfig.SUPABASE_URL}/auth/v1/token?grant_type=password",
            JSONObject().put("email", email).put("password", pw), auth = false, supabase = true)
        token = JSONObject(s).getString("access_token"); Prefs.token = token; refreshRole()
    }

    suspend fun refreshRole() { Prefs.role = runCatching { JSONObject(req("GET", API + "me")).optString("role", "patient") }.getOrDefault(Prefs.role ?: "patient") }

    suspend fun register(email: String, pw: String, name: String, phone: String, lang: String, role: String = "patient") {
        req("POST", "${BuildConfig.SUPABASE_URL}/auth/v1/signup",
            JSONObject().put("email", email).put("password", pw), auth = false, supabase = true)
        login(email, pw) // needs "Confirm email" OFF in Supabase while testing
        req("POST", API + "auth/profile", JSONObject().put("full_name", name).put("phone", phone).put("language", lang).put("role", role))
        refreshRole()
    }
}
