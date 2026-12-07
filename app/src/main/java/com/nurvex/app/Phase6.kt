package com.nurvex.app
import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

val KINDS = listOf("history" to R.string.kind_history, "prescription" to R.string.kind_prescription, "allergy" to R.string.kind_allergy,
    "medication" to R.string.kind_medication, "lab" to R.string.kind_lab, "note" to R.string.kind_note)
val CATS = listOf("disease" to R.string.cat_disease, "nutrition" to R.string.cat_nutrition, "maternal" to R.string.cat_maternal,
    "mental" to R.string.cat_mental, "prevention" to R.string.cat_prevention)

// ---------- Medication reminders (local notifications) ----------
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("meds", "Medication reminders", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, "meds").setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(i.getStringExtra("med"))
            .setContentText(c.getString(R.string.reminder_text)).setContentIntent(open).setAutoCancel(true).build()
        if (Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            nm.notify(i.getIntExtra("id", 0), n)
    }
}

object Reminders {
    private fun pi(ctx: Context, id: String, med: String, flags: Int) = PendingIntent.getBroadcast(ctx, id.hashCode(),
        Intent(ctx, ReminderReceiver::class.java).putExtra("med", med).putExtra("id", id.hashCode()), flags or PendingIntent.FLAG_IMMUTABLE)
    fun schedule(ctx: Context, id: String, med: String, time: String) = runCatching {
        val (h, m) = time.split(":").map { it.toInt() }
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1) }
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setInexactRepeating(AlarmManager.RTC_WAKEUP, cal.timeInMillis,
            AlarmManager.INTERVAL_DAY, pi(ctx, id, med, PendingIntent.FLAG_UPDATE_CURRENT))
    }
    fun cancel(ctx: Context, id: String) { pi(ctx, id, "", PendingIntent.FLAG_NO_CREATE)?.let { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(it) } }
}

// ---------- UI ----------
@Composable fun TwoFieldDialog(title: String, l1: String, l2: String, onSave: (String, String) -> Unit, onClose: () -> Unit) {
    var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text(title) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(a, { a = it }, label = { Text(l1) }, singleLine = true); OutlinedTextField(b, { b = it }, label = { Text(l2) }) } },
        confirmButton = { TextButton({ if (a.isNotBlank()) { onSave(a.trim(), b.trim()); onClose() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } })
}

@Composable fun RecordDialog(onSave: (String, String, String) -> Unit, onClose: () -> Unit) {
    var kind by remember { mutableStateOf("history") }; var t by remember { mutableStateOf("") }; var d by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text(stringResource(R.string.records)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(KINDS) { (k, l) -> FilterChip(kind == k, { kind = k }, { Text(stringResource(l)) }) } }
            OutlinedTextField(t, { t = it }, label = { Text(stringResource(R.string.name)) }, singleLine = true)
            OutlinedTextField(d, { d = it }, label = { Text(stringResource(R.string.details)) }) } },
        confirmButton = { TextButton({ if (t.isNotBlank()) { onSave(kind, t.trim(), d.trim()); onClose() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } })
}

@Composable fun HealthTab() {
    var section by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(56.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.records, R.string.reminders, R.string.learn).forEachIndexed { i, l -> FilterChip(section == i, { section = i }, { Text(stringResource(l)) }) } }
        when (section) { 0 -> RecordsSection(); 1 -> RemindersSection(); else -> LearnSection() }
    }
}

@Composable fun RecordsSection() {
    val scope = rememberCoroutineScope()
    var recs by remember { mutableStateOf(listOf<JSONObject>()) }; var past by remember { mutableStateOf(listOf<JSONObject>()) }; var dlg by remember { mutableStateOf(false) }
    suspend fun load() {
        recs = runCatching { JSONArray(Api.req("GET", Api.API + "records")).objs() }.getOrDefault(emptyList())
        past = runCatching { JSONArray(Api.req("GET", Api.API + "appointments")).objs().filter { it.s("status") == "completed" } }.getOrDefault(emptyList())
    }
    LaunchedEffect(Unit) { load() }
    if (dlg) RecordDialog({ k, t, d -> scope.launch {
        runCatching { Api.req("POST", Api.API + "records", JSONObject().put("kind", k).put("data",
            JSONObject().put("title", t).put("details", d).put("date", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())))) }; load() } }) { dlg = false }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        item { Button({ dlg = true }) { Text("+ " + stringResource(R.string.add)) } }
        if (recs.isEmpty()) item { Text(stringResource(R.string.no_records)) }
        items(recs) { r -> val d = r.optJSONObject("data") ?: JSONObject()
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(stringResource(KINDS.firstOrNull { it.first == r.s("kind") }?.second ?: R.string.kind_note), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium)
                    TextButton({ scope.launch { runCatching { Api.req("DELETE", Api.API + "records/" + r.s("id")) }; load() } }) { Text("✕") } }
                Text(d.s("title").ifEmpty { d.s("medication") }, style = MaterialTheme.typography.titleMedium)
                Text(d.s("details").ifEmpty { d.s("instructions") }); Text(d.s("date"), style = MaterialTheme.typography.bodySmall) } } }
        item { HorizontalDivider(); Text(stringResource(R.string.past_consultations), style = MaterialTheme.typography.titleMedium) }
        items(past) { o -> ListItem(headlineContent = { Text(docName(o.optJSONObject("doctors") ?: JSONObject())) }, supportingContent = { Text(fmt(o.s("scheduled_at"))) }) }
    }
}

@Composable fun RemindersSection() {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf(listOf<JSONObject>()) }; var dlg by remember { mutableStateOf(false) }; var err by remember { mutableStateOf<String?>(null) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    suspend fun load() {
        rows = runCatching { JSONArray(Api.req("GET", Api.API + "reminders")).objs() }.getOrDefault(emptyList())
        rows.forEach { Reminders.schedule(ctx, it.s("id"), it.s("medication"), it.s("time_of_day").take(5)) }  // alarms are re-set each time the app opens
    }
    LaunchedEffect(Unit) { load() }
    if (dlg) TwoFieldDialog(stringResource(R.string.reminders), stringResource(R.string.medication_name), stringResource(R.string.reminder_time), { a, b ->
        if (!Regex("([01]\\d|2[0-3]):[0-5]\\d").matches(b)) err = "Use HH:MM, for example 08:30" else {
            err = null
            if (Build.VERSION.SDK_INT >= 33) perm.launch(Manifest.permission.POST_NOTIFICATIONS)
            scope.launch { runCatching { Api.req("POST", Api.API + "reminders", JSONObject().put("medication", a).put("time_of_day", b)) }; load() } } }) { dlg = false }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        item { Button({ dlg = true }) { Text("+ " + stringResource(R.string.add)) } }
        err?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        if (rows.isEmpty()) item { Text(stringResource(R.string.no_records)) }
        items(rows) { r -> ListItem(headlineContent = { Text(r.s("medication")) }, supportingContent = { Text(r.s("time_of_day").take(5)) },
            trailingContent = { TextButton({ scope.launch { Reminders.cancel(ctx, r.s("id")); runCatching { Api.req("DELETE", Api.API + "reminders/" + r.s("id")) }; load() } }) { Text("✕") } }) }
    }
}

@Composable fun LearnSection() {
    val ctx = LocalContext.current
    var cat by remember { mutableStateOf<String?>(null) }; var rows by remember { mutableStateOf(listOf<JSONObject>()) }; var open by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(cat) { rows = runCatching { JSONArray(Api.req("GET", Api.API + "articles" + (cat?.let { "?category=$it" } ?: ""))).objs() }.getOrDefault(emptyList()) }
    Column {
        LazyRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChip(cat == null, { cat = null }, { Text(stringResource(R.string.all)) }) }
            items(CATS) { (k, l) -> FilterChip(cat == k, { cat = k }, { Text(stringResource(l)) }) } }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (rows.isEmpty()) item { Text(stringResource(R.string.no_records)) }
            items(rows) { a -> Card(Modifier.fillMaxWidth().clickable { open = if (open == a.s("id")) null else a.s("id") }) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(CATS.firstOrNull { it.first == a.s("category") }?.second ?: R.string.learn), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium)
                    Text(a.s("title"), style = MaterialTheme.typography.titleMedium)
                    if (open == a.s("id")) {
                        Text(a.s("body"))
                        if (a.s("video_url").isNotEmpty()) OutlinedButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.s("video_url")))) }) { Text(stringResource(R.string.watch_video)) } } } } }
        }
    }
}
