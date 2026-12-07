package com.nurvex.app
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

object Flow { var followUpOf: String? = null }   // set when booking a follow-up consultation

@Composable fun MessagesTab(onChat: (String) -> Unit) {
    var rows by remember { mutableStateOf(listOf<JSONObject>()) }
    LaunchedEffect(Unit) { rows = runCatching { JSONArray(Api.req("GET", Api.API + "appointments")).objs().filter { it.s("status") != "cancelled" } }.getOrDefault(emptyList()) }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(56.dp)); Text(stringResource(R.string.tab_messages), style = MaterialTheme.typography.headlineSmall)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            items(rows) { o -> Card(Modifier.fillMaxWidth().clickable { onChat(o.s("id")) }) { Column(Modifier.padding(16.dp)) {
                Text(docName(o.optJSONObject("doctors") ?: JSONObject()), style = MaterialTheme.typography.titleMedium)
                Text(fmt(o.s("scheduled_at")) + " · " + o.s("mode") + " · " + o.s("status")) } } }
        }
    }
}

@Composable fun ChatScreen(id: String, onBack: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val list = rememberLazyListState()
    var meId by remember { mutableStateOf("") }; var appt by remember { mutableStateOf<JSONObject?>(null) }
    var msgs by remember { mutableStateOf(listOf<JSONObject>()) }; var text by remember { mutableStateOf("") }; var note by remember { mutableStateOf<String?>(null) }; var tr by remember { mutableStateOf(mapOf<String, String>()) }
    suspend fun load() {
        runCatching { msgs = JSONArray(Api.req("GET", Api.API + "appointments/$id/messages")).objs(); note = null }
            .onFailure { note = ctx.getString(R.string.chat_locked) }
    }
    LaunchedEffect(id) {
        meId = runCatching { JSONObject(Api.req("GET", Api.API + "me")).s("id") }.getOrDefault("")
        appt = runCatching { JSONArray(Api.req("GET", Api.API + "appointments")).objs().first { it.s("id") == id } }.getOrNull()
        while (true) { load(); delay(if (Prefs.lowData) 8000L else 3000L) }   // simple polling; Realtime can replace this later
    }
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.size - 1) }
    fun open(path: String) = scope.launch { runCatching {
        val u = JSONObject(Api.req("GET", Api.API + "appointments/$id/files/url?path=" + Uri.encode(path))).getString("url")
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }.onFailure { note = it.message } }
    fun join() = scope.launch { runCatching {
        val u = JSONObject(Api.req("GET", Api.API + "appointments/$id/call")).getString("url")
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) }.onFailure { note = it.message } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            require(bytes.size <= 5_000_000) { "File too large (max 5 MB)" }
            Api.req("POST", Api.API + "appointments/$id/files", JSONObject().put("filename", uri.lastPathSegment?.substringAfterLast('/') ?: "file")
                .put("mime", ctx.contentResolver.getType(uri) ?: "application/octet-stream").put("content_base64", Base64.encodeToString(bytes, Base64.NO_WRAP)))
            load() }.onFailure { note = it.message } }
    }
    val title = if (Prefs.role == "doctor") appt?.optJSONObject("profiles")?.s("full_name") ?: "" else docName(appt?.optJSONObject("doctors") ?: JSONObject())
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.padding(end = 80.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1) }
        if (appt != null && appt!!.s("mode") != "text") OutlinedButton({ join() }, Modifier.padding(horizontal = 16.dp)) { Text(stringResource(R.string.join_call) + " (" + appt!!.s("mode") + ")") }
        note?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(msgs) { m -> val mine = m.s("sender_id") == meId
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Surface(shape = RoundedCornerShape(16.dp), color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                        Column(Modifier.padding(10.dp).widthIn(max = 280.dp)) {
                            if (m.s("file_url").isNotEmpty()) TextButton({ open(m.s("file_url")) }) { Text("📎 " + m.s("body")) }
                            else {
                                Text(m.s("body"), color = if (mine) Color.White else MaterialTheme.colorScheme.onSurface)
                                tr[m.s("id")]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
                                if (!mine && tr[m.s("id")] == null) TextButton({ scope.launch { runCatching {
                                    tr = tr + (m.s("id") to JSONObject(Api.req("POST", Api.API + "ai/translate", JSONObject().put("text", m.s("body")).put("target", Prefs.lang ?: "en"))).getString("text")) } } }) {
                                    Text("🌐 " + stringResource(R.string.tab_translate)) } } } } } }
        }
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ pick.launch("*/*") }) { Text("📎") }
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.type_message)) }, maxLines = 3)
            Spacer(Modifier.width(6.dp))
            Button({ if (text.isNotBlank()) { val t = text.trim(); text = ""
                scope.launch { runCatching { Api.req("POST", Api.API + "appointments/$id/messages", JSONObject().put("body", t)) }.onFailure { note = it.message }; load() } } }) {
                Text(stringResource(R.string.send)) } }
    }
}
