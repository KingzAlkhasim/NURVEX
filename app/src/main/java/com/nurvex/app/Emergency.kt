package com.nurvex.app
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationListener
import android.os.Build
import android.os.Looper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import org.json.JSONObject

class Topic(val id: String, val title: String, val steps: List<String>)

fun loadTopics(ctx: Context, lang: String): List<Topic> {
    val arr = JSONObject(ctx.assets.open("first_aid.json").bufferedReader().use { it.readText() }).getJSONArray("topics")
    return (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i); val t = o.getJSONObject("title"); val st = o.getJSONObject("steps")
        val steps = st.optJSONArray(lang) ?: st.getJSONArray("en")   // falls back to English
        Topic(o.getString("id"), t.optString(lang, t.getString("en")), (0 until steps.length()).map { steps.getString(it) })
    }
}

@SuppressLint("MissingPermission")
fun locate(ctx: Context, cb: (Location?) -> Unit) {
    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return cb(null)
    val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val last = lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
    if (last != null && System.currentTimeMillis() - last.time < 120_000) return cb(last)
    val p = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).firstOrNull { lm.isProviderEnabled(it) } ?: return cb(last)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        // Use the Android framework API on Android 11+; avoids the ambiguous
        // AndroidX LocationManagerCompat overload seen in the CI build.
        lm.getCurrentLocation(p, null, ContextCompat.getMainExecutor(ctx)) { loc ->
            cb(loc ?: last)
        }
    } else {
        // Android 7–10 fallback: request one location update on the main thread.
        @Suppress("DEPRECATION")
        lm.requestSingleUpdate(p, object : LocationListener {
            override fun onLocationChanged(location: Location) {
                cb(location)
            }
            override fun onProviderDisabled(provider: String) {
                cb(last)
            }
            override fun onProviderEnabled(provider: String) {}
            @Suppress("DEPRECATION")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
        }, Looper.getMainLooper())
    }
}

@Composable fun EmergencyScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf("alert") }
    val topics = remember { runCatching { loadTopics(ctx, Prefs.lang ?: "en") }.getOrDefault(emptyList()) }

    fun act(a: String) {
        status = ctx.getString(R.string.locating)
        locate(ctx) { loc ->
            val link = loc?.let { "https://maps.google.com/?q=${it.latitude},${it.longitude}" }
            status = null
            when (a) {
                "share" -> ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "EMERGENCY! I need help. " + (link ?: "")), null))
                "hospitals" -> runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse(if (loc != null) "geo:${loc.latitude},${loc.longitude}?q=hospital" else "geo:0,0?q=hospital near me"))) }
                else -> if (Api.token == null) status = ctx.getString(R.string.login_to_alert) else scope.launch {
                    val body = JSONObject().apply { if (loc != null) put("lat", loc.latitude).put("lng", loc.longitude) }
                    status = runCatching { ctx.getString(R.string.contacts_alerted, JSONObject(Api.req("POST", Api.API + "emergency/notify", body)).optInt("notified")) }.getOrElse { it.message }
                }
            }
        }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { act(pending) } // proceeds even if denied
    fun start(a: String) {
        pending = a
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) act(a)
        else perm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
            Text(stringResource(R.string.emergency), style = MaterialTheme.typography.headlineSmall, color = SosRed) } }
        item { Button({ ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))) }, Modifier.fillMaxWidth().height(68.dp),
            colors = ButtonDefaults.buttonColors(containerColor = SosRed, contentColor = Color.White)) {
            Text(stringResource(R.string.call_112), style = MaterialTheme.typography.titleLarge) } }
        item { OutlinedButton({ start("alert") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.alert_contacts)) } }
        item { OutlinedButton({ start("share") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.share_location)) } }
        item { OutlinedButton({ start("hospitals") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.nearby_hospitals)) } }
        status?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
        item { Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.first_aid), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.first_aid_note), style = MaterialTheme.typography.bodySmall) }
        items(topics) { t -> Card(Modifier.fillMaxWidth().clickable { open = if (open == t.id) null else t.id }) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t.title, style = MaterialTheme.typography.titleMedium)
                if (open == t.id) t.steps.forEachIndexed { i, st -> Text("${i + 1}. $st") } } } }
    }
}
