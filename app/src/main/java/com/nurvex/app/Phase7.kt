package com.nurvex.app
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

fun speechTag() = when (Prefs.lang) { "ha" -> "ha-NG"; "yo" -> "yo-NG"; "ig" -> "ig-NG"; else -> "en-NG" }

// Voice input through the phone's speech recogniser (no extra permission needed)
@Composable fun rememberVoice(onText: (String) -> Unit): () -> Unit {
    val l = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText) }
    return { runCatching { l.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechTag())) } }
}

// Read text aloud (voice quality depends on the voices installed on the phone)
@Composable fun rememberSpeaker(): (String, String) -> Unit {
    val ctx = LocalContext.current; var ready by remember { mutableStateOf(false) }
    val tts = remember { TextToSpeech(ctx) { ready = it == TextToSpeech.SUCCESS } }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    return { text, lang -> if (ready) {
        tts.language = when (lang) { "ha" -> Locale("ha"); "yo" -> Locale("yo"); "ig" -> Locale("ig"); else -> Locale("en", "NG") }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nvx") } }
}

// Voice-assisted navigation: spoken words -> screen
fun voiceRoute(said: String): String? {
    val s = said.lowercase()
    fun has(vararg w: String) = w.any { s.contains(it) }
    return when {
        has("emergency", "help", "112", "gaggawa", "pajawiri", "pàjáwìrì", "mberede", "taimako") -> "emergency"
        has("doctor", "likita", "dokita", "dókítà", "dọkịta", "dokịta") -> "tab1"
        has("message", "chat", "saƙo", "ozi", "ifiranṣẹ", "ìfiránṣẹ́") -> "tab2"
        has("health", "record", "reminder", "lafiya", "ilera", "ìlera", "ahụike") -> "tab3"
        has("plan", "subscribe", "pay", "biya", "san owo", "kwụọ") -> "plans"
        has("setting", "saituna", "ntọala") -> "settings"
        has("assistant", "symptom", "translate", "alamomi", "fassara") -> "assistant"
        has("home", "gida", "ile", "ụlọ") -> "tab0"
        else -> null
    }
}

@Composable fun AssistantScreen(onBack: () -> Unit, onDoctor: (String) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(end = 80.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
            Text(stringResource(R.string.assistant_title), style = MaterialTheme.typography.titleLarge) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.tab_ask, R.string.tab_symptoms, R.string.tab_translate).forEachIndexed { i, l -> FilterChip(tab == i, { tab = i }, { Text(stringResource(l)) }) } }
        Text(stringResource(R.string.ai_disclaimer), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        when (tab) { 0 -> AskSection(); 1 -> SymptomSection(onDoctor); else -> TranslateSection() }
    }
}

@Composable fun AskSection() {
    val scope = rememberCoroutineScope(); val speak = rememberSpeaker()
    var chat by remember { mutableStateOf(listOf<Pair<String, String>>()) }; var text by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val voice = rememberVoice { text = it }
    fun send() {
        if (text.isBlank() || busy) return
        val q = text.trim(); text = ""; val hist = chat.takeLast(6); chat = chat + ("user" to q); busy = true
        scope.launch {
            val a = runCatching { JSONObject(Api.req("POST", Api.API + "ai/assistant", JSONObject().put("message", q)
                .put("history", JSONArray(hist.map { JSONObject().put("role", it.first).put("text", it.second) })))).getString("reply") }.getOrElse { it.message ?: "Error" }
            chat = chat + ("model" to a); busy = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chat) { (role, t) -> val me = role == "user"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (me) Arrangement.End else Arrangement.Start) {
                    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), tonalElevation = 2.dp, color = if (me) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface) {
                        Column(Modifier.padding(12.dp).widthIn(max = 290.dp)) {
                            Text(t, color = if (me) Color.White else MaterialTheme.colorScheme.onSurface)
                            if (!me) TextButton({ speak(t, Prefs.lang ?: "en") }) { Text("🔊 " + stringResource(R.string.listen)) } } } } }
            if (busy) item { Text("…") }
        }
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ voice() }) { Text("🎤") }
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.ask_hint)) }, maxLines = 3)
            Spacer(Modifier.width(6.dp)); Button({ send() }) { Text(stringResource(R.string.send)) } }
    }
}

@Composable fun SymptomSection(onDoctor: (String) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val speak = rememberSpeaker()
    var text by remember { mutableStateOf("") }; var res by remember { mutableStateOf<JSONObject?>(null) }; var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf<String?>(null) }
    val voice = rememberVoice { text = it }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ voice() }) { Text("🎤") }
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.describe_symptoms)) }, minLines = 3) } }
        item { Button({ busy = true; err = null; scope.launch {
            runCatching { res = JSONObject(Api.req("POST", Api.API + "ai/triage", JSONObject().put("symptoms", text.trim()))) }.onFailure { err = it.message }; busy = false } },
            Modifier.fillMaxWidth(), enabled = text.isNotBlank() && !busy) { Text(stringResource(R.string.check_btn)) } }
        err?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        res?.let { r ->
            val u = r.s("urgency")
            item { Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = when (u) {
                "emergency" -> SosRed; "urgent" -> Color(0xFFF57C00); "routine" -> Teal; else -> Blue })) {
                Text(stringResource(when (u) { "emergency" -> R.string.urgency_emergency; "urgent" -> R.string.urgency_urgent; "routine" -> R.string.urgency_routine; else -> R.string.urgency_selfcare }),
                    Modifier.padding(16.dp), color = Color.White, style = MaterialTheme.typography.titleMedium) } }
            if (u == "emergency") item { Button({ ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))) }, Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = SosRed)) { Text(stringResource(R.string.call_112)) } }
            item { Text(r.s("advice")); TextButton({ speak(r.s("advice"), Prefs.lang ?: "en") }) { Text("🔊 " + stringResource(R.string.listen)) } }
            r.optJSONArray("red_flags")?.let { a -> items((0 until a.length()).map { a.getString(it) }) { Text("• $it", style = MaterialTheme.typography.bodySmall) } }
            val docs = r.optJSONArray("doctors")?.objs() ?: emptyList()
            if (docs.isNotEmpty()) item { Text(stringResource(R.string.suggested_doctors), style = MaterialTheme.typography.titleMedium) }
            items(docs) { d -> Card(Modifier.fillMaxWidth().clickable { Flow.followUpOf = null; onDoctor(d.s("id")) }) { Column(Modifier.padding(16.dp)) {
                Text(docName(d), style = MaterialTheme.typography.titleMedium); Text(d.s("specialization") + " · ★ " + d.optDouble("rating", 0.0)) } } }
        }
    }
}

@Composable fun TranslateSection() {
    val scope = rememberCoroutineScope(); val speak = rememberSpeaker()
    var text by remember { mutableStateOf("") }; var target by remember { mutableStateOf("en") }; var out by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    val voice = rememberVoice { text = it }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ voice() }) { Text("🎤") }
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), minLines = 3) }
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(LANGS) { (tag, label) -> FilterChip(target == tag, { target = tag }, { Text(label.substringBefore(" ")) }) } }
        Button({ busy = true; scope.launch {
            out = runCatching { JSONObject(Api.req("POST", Api.API + "ai/translate", JSONObject().put("text", text.trim()).put("target", target))).getString("text") }.getOrElse { it.message }; busy = false } },
            Modifier.fillMaxWidth(), enabled = text.isNotBlank() && !busy) { Text(stringResource(R.string.tab_translate)) }
        out?.let { Text(it, style = MaterialTheme.typography.titleMedium); TextButton({ speak(it, target) }) { Text("🔊 " + stringResource(R.string.listen)) } }
    }
}
