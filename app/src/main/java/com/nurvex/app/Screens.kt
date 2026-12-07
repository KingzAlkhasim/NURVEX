package com.nurvex.app
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

val LANGS = listOf("en" to "English", "ha" to "Hausa", "yo" to "Yorùbá", "ig" to "Igbo", "pcm" to "Naijá (Pidgin)")
fun setLang(tag: String) { Prefs.lang = tag; AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag)) }
fun JSONArray.pairs(a: String, b: String) = (0 until length()).map { getJSONObject(it).let { o -> o.optString(a) to o.optString(b) } }

@Composable fun App() {
    var dark by remember { mutableStateOf(Prefs.dark) }
    NurvexTheme(dark) {
        val nav = rememberNavController()
        val route = nav.currentBackStackEntryAsState().value?.destination?.route
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize()) {
                NavHost(nav, startDestination = if (Prefs.token != null) (if (Prefs.role == "doctor") "portal" else "main") else if (Prefs.lang != null) "auth" else "language") {
                    composable("language") { LanguageScreen { nav.navigate("auth") { popUpTo("language") { inclusive = true } } } }
                    composable("auth") { AuthScreen { nav.navigate(if (Prefs.role == "doctor") "portal" else "main") { popUpTo("auth") { inclusive = true } } } }
                    composable("main") { MainScreen({ nav.navigate("settings") }, { nav.navigate("plans") }, { nav.navigate("chat/$it") }, { nav.navigate(it) }) { nav.navigate("doctor/$it") } }
                    composable("doctor/{id}") { DoctorProfileScreen(it.arguments?.getString("id") ?: "") { nav.popBackStack() } }
                    composable("portal") { DoctorPortal({ nav.navigate("chat/$it") }) { Prefs.token = null; Api.token = null; Prefs.role = null; nav.navigate("auth") { popUpTo("portal") { inclusive = true } } } }
                    composable("emergency") { EmergencyScreen { nav.popBackStack() } }
                    composable("plans") { PlansScreen { nav.popBackStack() } }
                    composable("assistant") { AssistantScreen({ nav.popBackStack() }) { nav.navigate("doctor/$it") } }
                    composable("chat/{id}") { ChatScreen(it.arguments?.getString("id") ?: "") { nav.popBackStack() } }
                    composable("settings") {
                        SettingsScreen(dark, { dark = it; Prefs.dark = it }, { nav.popBackStack() }, { nav.navigate("plans") }) {
                            Prefs.token = null; Api.token = null; Prefs.role = null; nav.navigate("auth") { popUpTo("main") { inclusive = true } }
                        }
                    }
                }
                // SOS is on every screen (login, language, tabs, settings), no login or subscription needed
                if (route != "emergency") SosPill(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp)) { nav.navigate("emergency") }
            }
        }
    }
}

@Composable fun SosPill(mod: Modifier, onClick: () -> Unit) = Surface(mod.clickable(onClick = onClick), shape = CircleShape, color = SosRed, shadowElevation = 6.dp) {
    Text(stringResource(R.string.sos), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = Color.White, style = MaterialTheme.typography.titleSmall)
}

@Composable fun LanguageScreen(onDone: () -> Unit) {
    var sel by rememberSaveable { mutableStateOf(Prefs.lang ?: "en") }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Nurvex", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.welcome), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.choose_language), style = MaterialTheme.typography.titleSmall)
        LANGS.forEach { (tag, label) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(sel == tag, { sel = tag; setLang(tag) }); Text(label)
            }
        }
        Spacer(Modifier.height(16.dp))
        Button({ setLang(sel); onDone() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_continue)) }
    }
}

@Composable fun AuthScreen(onDone: () -> Unit) {
    var login by rememberSaveable { mutableStateOf(true) }
    var email by rememberSaveable { mutableStateOf("") }; var pw by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }; var phone by rememberSaveable { mutableStateOf("") }
    var asDoctor by rememberSaveable { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        Text("Nurvex", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
        if (!login) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.full_name)) }, singleLine = true)
            OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.phone)) }, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(asDoctor, { asDoctor = it }); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.i_am_doctor)) }
        }
        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.email)) }, singleLine = true)
        OutlinedTextField(pw, { pw = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button({
            busy = true; err = null
            scope.launch {
                try { if (login) Api.login(email.trim(), pw) else Api.register(email.trim(), pw, name.trim(), phone.trim(), Prefs.lang ?: "en", if (asDoctor) "doctor" else "patient"); onDone() }
                catch (e: Exception) { err = e.message } finally { busy = false }
            }
        }, Modifier.fillMaxWidth(), enabled = !busy) { Text(stringResource(if (login) R.string.login else R.string.register)) }
        TextButton({ login = !login; err = null }) { Text(stringResource(if (login) R.string.register else R.string.login)) }
    }
}

@Composable fun AddDialog(title: Int, second: Int, onSave: (String, String) -> Unit, onClose: () -> Unit) {
    var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text(stringResource(title)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(a, { a = it }, label = { Text(stringResource(R.string.name)) }, singleLine = true)
            OutlinedTextField(b, { b = it }, label = { Text(stringResource(second)) }, singleLine = true) } },
        confirmButton = { TextButton({ if (a.isNotBlank()) { onSave(a.trim(), b.trim()); onClose() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } })
}

@Composable fun SettingsScreen(dark: Boolean, onDark: (Boolean) -> Unit, onBack: () -> Unit, onPlans: () -> Unit, onLogout: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var contacts by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var family by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var lowData by remember { mutableStateOf(Prefs.lowData) }
    suspend fun load() = runCatching {
        name = JSONObject(Api.req("GET", Api.API + "me")).optString("full_name")
        contacts = JSONArray(Api.req("GET", Api.API + "me/contacts")).pairs("name", "phone")
        family = JSONArray(Api.req("GET", Api.API + "me/family")).pairs("name", "relationship")
    }
    LaunchedEffect(Unit) { load() }
    fun post(path: String, k2: String, a: String, b: String) = scope.launch {
        runCatching { Api.req("POST", Api.API + path, JSONObject().put("name", a).put(k2, b)) }; load()
    }
    if (dialog == "contact") AddDialog(R.string.my_contacts, R.string.phone, { a, b -> post("me/contacts", "phone", a, b) }) { dialog = null }
    if (dialog == "family") AddDialog(R.string.family, R.string.relationship, { a, b -> post("me/family", "relationship", a, b) }) { dialog = null }

    Scaffold { pad ->
        LazyColumn(Modifier.padding(pad).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleLarge) } }
            item { Text(stringResource(R.string.hello, name), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) }
            item { PlansCard(onPlans) }
            item { Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = .15f))) {
                Text(stringResource(R.string.emergency_hint), Modifier.padding(16.dp).fillMaxWidth()) } }
            item { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(stringResource(R.string.my_contacts), style = MaterialTheme.typography.titleMedium)
                TextButton({ dialog = "contact" }) { Text(stringResource(R.string.add)) } } }
            items(contacts) { (n, p) -> ListItem(headlineContent = { Text(n) }, supportingContent = { Text(p) }) }
            item { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(stringResource(R.string.family), style = MaterialTheme.typography.titleMedium)
                TextButton({ dialog = "family" }) { Text(stringResource(R.string.add)) } } }
            items(family) { (n, r) -> ListItem(headlineContent = { Text(n) }, supportingContent = { Text(r) }) }
            item { HorizontalDivider(); Text(stringResource(R.string.language), style = MaterialTheme.typography.titleMedium) }
            item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LANGS.forEach { (tag, label) -> FilterChip(Prefs.lang == tag, {
                    setLang(tag); scope.launch { runCatching { Api.req("PUT", Api.API + "me", JSONObject().put("language", tag)) } } },
                    { Text(label.substringBefore(" "), maxLines = 1) }) } } }
            item { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(stringResource(R.string.dark_mode)); Switch(dark, onDark) } }
            item { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(stringResource(R.string.low_data)); Switch(lowData, { lowData = it; Prefs.lowData = it }) } }
            item { OutlinedButton(onLogout, Modifier.fillMaxWidth()) { Text(stringResource(R.string.logout)) }; Spacer(Modifier.height(96.dp)) }
        }
    }
}

@Composable fun PlansCard(onClick: () -> Unit = {}) = Card(onClick, Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary)) {
    Text(stringResource(R.string.plans_card), Modifier.padding(20.dp), color = Color.White, style = MaterialTheme.typography.titleMedium)
}


@Composable fun MainScreen(onSettings: () -> Unit, onPlans: () -> Unit, onChat: (String) -> Unit, onRoute: (String) -> Unit, onDoctor: (String) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val labels = listOf(R.string.tab_home, R.string.tab_doctors, R.string.tab_messages, R.string.tab_health)
    val icons = listOf(Icons.Default.Home, Icons.Default.Face, Icons.Default.Email, Icons.Default.Favorite)
    Scaffold(bottomBar = {
        NavigationBar { labels.forEachIndexed { i, l -> NavigationBarItem(tab == i, { tab = i }, { Icon(icons[i], null) }, label = { Text(stringResource(l)) }) } }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (tab == 0) HomeTab(onSettings, onPlans, onRoute) { tab = it }
            else if (tab == 1) DoctorsTab(onDoctor)
            else if (tab == 2) MessagesTab(onChat)
            else if (tab == 3) HealthTab()
            else Box(Modifier.fillMaxSize(), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(labels[tab]), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.coming_soon)) } }
        }
    }
}

@Composable fun HomeTab(onSettings: () -> Unit, onPlans: () -> Unit, onRoute: (String) -> Unit, onTab: (Int) -> Unit) {
    var name by remember { mutableStateOf("") }
    var tips by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    val voice = rememberVoice { txt -> voiceRoute(txt)?.let { r -> if (r.startsWith("tab")) onTab(r.last().digitToInt()) else onRoute(r) } }
    LaunchedEffect(Unit) { runCatching {
        name = JSONObject(Api.req("GET", Api.API + "me")).optString("full_name")
        tips = JSONArray(Api.req("GET", Api.API + "articles")).pairs("title", "category") } }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp))
                .background(Brush.verticalGradient(listOf(Teal.copy(alpha = .5f), MaterialTheme.colorScheme.background)))
                .padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable { onSettings() }, Alignment.Center) {
                    Text(name.take(1).uppercase().ifEmpty { "N" }, color = Color.White, style = MaterialTheme.typography.titleMedium) }
                    Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface).clickable { voice() }, Alignment.Center) { Text("🎤") } }
                Spacer(Modifier.height(24.dp))
                Text(stringResource(R.string.hello, name), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.welcome), style = MaterialTheme.typography.titleMedium)
                Button({ onTab(1) }, shape = CircleShape) { Text(stringResource(R.string.find_doctor)) }
                Spacer(Modifier.height(12.dp))
            }
        }
        item { Text(stringResource(R.string.tips_today), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium) }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (tips.isEmpty()) item { Card(Modifier.size(170.dp, 110.dp)) { Text(stringResource(R.string.coming_soon), Modifier.padding(16.dp)) } }
                items(tips) { (title, cat) -> Card(Modifier.size(170.dp, 110.dp)) { Column(Modifier.padding(16.dp)) {
                    Text(cat, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium)
                    Text(title, maxLines = 3, style = MaterialTheme.typography.titleSmall) } } }
            }
        }
        item { Card(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clickable { onRoute("assistant") }) {
            Text("✨ " + stringResource(R.string.assistant_title), Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium) } }
        item { Card(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = SosRed.copy(alpha = .12f))) {
            Text(stringResource(R.string.emergency_hint), Modifier.padding(16.dp)) } }
        item { Box(Modifier.padding(horizontal = 20.dp)) { PlansCard(onPlans) } }
    }
}
