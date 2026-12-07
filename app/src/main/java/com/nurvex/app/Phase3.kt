package com.nurvex.app
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

fun JSONArray.objs() = (0 until length()).map { getJSONObject(it) }
fun JSONObject.s(k: String) = if (isNull(k)) "" else optString(k)
fun naira(kobo: Long) = "%,d".format(kobo / 100)
fun docName(o: JSONObject) = "Dr. " + (o.optJSONObject("profiles")?.s("full_name") ?: "")
val LAGOS: TimeZone = TimeZone.getTimeZone("Africa/Lagos")
fun fmt(iso: String): String = runCatching {
    val d = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(iso.replace(Regex("\\.\\d+"), ""))!!
    SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).apply { timeZone = LAGOS }.format(d)
}.getOrDefault(iso.take(16))

// ---------- Patient: find a doctor + my appointments ----------
@Composable fun DoctorsTab(onDoctor: (String) -> Unit) {
    var q by remember { mutableStateOf("") }; var mine by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf(listOf<JSONObject>()) }
    var subscribed by remember { mutableStateOf(false) }; var tick by remember { mutableIntStateOf(0) }
    OnReturnFromPayment { tick++ }
    LaunchedEffect(q, mine, tick) {
        delay(300)
        if (mine) subscribed = runCatching { JSONObject(Api.req("GET", Api.API + "subscription")).optBoolean("active") }.getOrDefault(false)
        rows = runCatching { JSONArray(Api.req("GET", Api.API + if (mine) "appointments" else "doctors?specialization=" + Uri.encode(q))).objs() }.getOrDefault(emptyList())
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(56.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!mine, { mine = false }, { Text(stringResource(R.string.find_doctor)) })
            FilterChip(mine, { mine = true }, { Text(stringResource(R.string.my_appointments)) })
        }
        if (!mine) OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), placeholder = { Text(stringResource(R.string.search_hint)) }, singleLine = true)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(rows) { o ->
                if (mine) AppointmentCard(o, subscribed, { Flow.followUpOf = o.s("id"); onDoctor(o.s("doctor_id")) }) { tick++ }
                else Card(Modifier.fillMaxWidth().clickable { Flow.followUpOf = null; onDoctor(o.getString("id")) }) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(docName(o), style = MaterialTheme.typography.titleMedium); Text(o.s("specialization"))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("★ " + o.optDouble("rating", 0.0))
                        Text("✔ " + stringResource(R.string.verified), color = MaterialTheme.colorScheme.secondary) }
                    Text(stringResource(R.string.fee_label, naira(o.optLong("fee_kobo")))) } }
            }
        }
    }
}

@Composable fun DoctorProfileScreen(id: String, onBack: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var d by remember { mutableStateOf<JSONObject?>(null) }
    val days = remember { (0..6).map { i -> Calendar.getInstance(LAGOS).apply { add(Calendar.DAY_OF_YEAR, i) }.time } }
    val df = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = LAGOS } }
    val lf = remember { SimpleDateFormat("EEE d", Locale.getDefault()).apply { timeZone = LAGOS } }
    var date by remember { mutableStateOf(df.format(days[0])) }
    var slots by remember { mutableStateOf(listOf<JSONObject>()) }; var slot by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf("text") }; var msg by remember { mutableStateOf<String?>(null) }
    suspend fun loadSlots() { slot = null; slots = runCatching { JSONArray(Api.req("GET", Api.API + "doctors/$id/slots?date=$date")).objs() }.getOrDefault(emptyList()) }
    LaunchedEffect(id) { d = runCatching { JSONObject(Api.req("GET", Api.API + "doctors/$id")) }.getOrNull() }
    LaunchedEffect(date) { loadSlots() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } }
        item { d?.let { o -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(docName(o), style = MaterialTheme.typography.headlineSmall); Text(o.s("specialization"))
            Text("✔ " + stringResource(R.string.verified) + "   ★ " + o.optDouble("rating", 0.0), color = MaterialTheme.colorScheme.secondary)
            Text(stringResource(R.string.years_exp, o.optInt("experience_years"))); Text(o.s("qualifications"))
            Text(o.optJSONArray("languages")?.let { a -> (0 until a.length()).joinToString(", ") { a.getString(it) } } ?: "")
            Text(stringResource(R.string.fee_label, naira(o.optLong("fee_kobo"))), style = MaterialTheme.typography.titleMedium) } } } }
        item { Text(stringResource(R.string.choose_date), style = MaterialTheme.typography.titleMedium) }
        item { LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(days) { day -> val k = df.format(day)
            FilterChip(date == k, { date = k }, { Text(lf.format(day)) }) } } }
        item { Text(stringResource(R.string.choose_time), style = MaterialTheme.typography.titleMedium) }
        item { if (slots.isEmpty()) Text(stringResource(R.string.no_slots)) else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(slots) { sl ->
            FilterChip(slot == sl.s("iso"), { slot = sl.s("iso") }, { Text(sl.s("time")) }) } } }
        item { Text(stringResource(R.string.consult_mode), style = MaterialTheme.typography.titleMedium) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("text" to R.string.mode_text, "voice" to R.string.mode_voice, "video" to R.string.mode_video).forEach { (m, l) ->
                FilterChip(mode == m, { mode = m }, { Text(stringResource(l)) }) } } }
        item { Button({ scope.launch {
            msg = runCatching { Api.req("POST", Api.API + "appointments", JSONObject().put("doctor_id", id).put("mode", mode).put("scheduled_at", slot).put("follow_up_of", Flow.followUpOf ?: JSONObject.NULL))
                Flow.followUpOf = null; loadSlots(); ctx.getString(R.string.booked_ok) }.getOrElse { it.message } } }, Modifier.fillMaxWidth(), enabled = slot != null) {
            Text(stringResource(R.string.book_now)) } }
        msg?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
        d?.optJSONArray("reviews")?.objs()?.let { rv -> items(rv) { r -> ListItem(headlineContent = { Text("★ " + r.optInt("rating")) }, supportingContent = { Text(r.s("comment")) }) } }
    }
}

// ---------- Doctor portal (English for now) ----------
@Composable fun F(v: String, set: (String) -> Unit, label: String) = OutlinedTextField(v, set, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true)

@Composable fun DoctorPortal(onChat: (String) -> Unit, onLogout: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("none") }; var hasLicense by remember { mutableStateOf(false) }
    var spec by remember { mutableStateOf("") }; var quals by remember { mutableStateOf("") }; var years by remember { mutableStateOf("") }
    var langs by remember { mutableStateOf("en") }; var fee by remember { mutableStateOf("") }; var bio by remember { mutableStateOf("") }
    var slots by remember { mutableStateOf(listOf<JSONObject>()) }
    var wd by remember { mutableIntStateOf(1) }; var st by remember { mutableStateOf("09:00") }; var en by remember { mutableStateOf("17:00") }
    var earn by remember { mutableStateOf("0") }; var appts by remember { mutableStateOf(listOf<JSONObject>()) }; var msg by remember { mutableStateOf<String?>(null) }
    val dayNames = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    suspend fun load() = runCatching {
        val me = JSONObject(Api.req("GET", Api.API + "doctor/me")); val p = me.optJSONObject("profile")
        if (p != null) { status = p.s("status"); hasLicense = p.s("license_url").isNotEmpty(); spec = p.s("specialization"); quals = p.s("qualifications")
            years = p.s("experience_years"); bio = p.s("bio"); fee = (p.optLong("fee_kobo") / 100).toString()
            p.optJSONArray("languages")?.let { a -> langs = (0 until a.length()).joinToString(",") { a.getString(it) } } }
        slots = me.optJSONArray("availability")?.objs() ?: emptyList()
        val e = JSONObject(Api.req("GET", Api.API + "doctor/earnings"))
        earn = naira((e.optDouble("total_naira") * 100).toLong()) + " (+₦" + naira((e.optDouble("pending_naira") * 100).toLong()) + " pending)"
        appts = JSONArray(Api.req("GET", Api.API + "doctor/appointments")).objs()
    }
    LaunchedEffect(Unit) { load() }
    var rx by remember { mutableStateOf<String?>(null) }
    rx?.let { rid -> TwoFieldDialog("Prescription", "Medicine and dose", "Instructions", { a, b -> scope.launch { msg = runCatching {
        Api.req("POST", Api.API + "appointments/$rid/prescription", JSONObject().put("medication", a).put("instructions", b)); "Prescription sent" }.getOrElse { it.message } } }) { rx = null } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { msg = runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            require(bytes.size <= 5_000_000) { "File too large (max 5 MB)" }
            Api.req("POST", Api.API + "doctor/license", JSONObject().put("filename", "licence").put("mime", ctx.contentResolver.getType(uri) ?: "application/octet-stream")
                .put("content_base64", Base64.encodeToString(bytes, Base64.NO_WRAP)))
            load(); "Licence uploaded" }.getOrElse { it.message } }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { Spacer(Modifier.height(56.dp)); Text("Doctor portal", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) }
        item { Card(Modifier.fillMaxWidth()) { Text(when (status) {
            "approved" -> "✔ Approved. Patients can find and book you."
            "pending" -> "Awaiting admin approval. You will appear to patients once approved."
            "rejected" -> "Application rejected. Check your details and licence, then contact support."
            else -> "Complete your profile and upload your licence to apply." }, Modifier.padding(16.dp)) } }
        item { F(spec, { spec = it }, "Specialisation") }; item { F(quals, { quals = it }, "Qualifications") }
        item { F(years, { years = it }, "Years of experience") }; item { F(langs, { langs = it }, "Languages (en,ha,yo,ig,pcm)") }
        item { F(fee, { fee = it }, "Consultation fee (₦)") }; item { F(bio, { bio = it }, "Short bio") }
        item { Button({ scope.launch { msg = runCatching {
            Api.req("POST", Api.API + "doctor/register", JSONObject().put("specialization", spec).put("qualifications", quals).put("experience_years", years.toIntOrNull() ?: 0)
                .put("languages", JSONArray(langs.split(",").map { it.trim() }.filter { it.isNotEmpty() })).put("fee_naira", fee.toDoubleOrNull() ?: 0.0).put("bio", bio))
            load(); "Profile saved" }.getOrElse { it.message } } }, Modifier.fillMaxWidth()) { Text("Save profile") } }
        item { OutlinedButton({ pick.launch("*/*") }, Modifier.fillMaxWidth()) { Text(if (hasLicense) "✔ Licence uploaded (replace)" else "Upload practising licence") } }
        msg?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
        item { HorizontalDivider(); Text("Availability", style = MaterialTheme.typography.titleMedium) }
        items(slots) { o -> Text(dayNames[o.optInt("weekday")] + "  " + o.s("start_time").take(5) + " – " + o.s("end_time").take(5)) }
        item { LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(7) { i -> FilterChip(wd == i, { wd = i }, { Text(dayNames[i]) }) } } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(st, { st = it }, Modifier.weight(1f), label = { Text("From") }, singleLine = true)
            OutlinedTextField(en, { en = it }, Modifier.weight(1f), label = { Text("To") }, singleLine = true) } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ slots = slots + JSONObject().put("weekday", wd).put("start_time", st).put("end_time", en) }) { Text("Add slot") }
            Button({ scope.launch { msg = runCatching {
                Api.req("POST", Api.API + "doctor/availability", JSONObject().put("slots", JSONArray(slots.map { JSONObject().put("weekday", it.optInt("weekday")).put("start_time", it.s("start_time")).put("end_time", it.s("end_time")) })))
                load(); "Availability saved" }.getOrElse { it.message } } }) { Text("Save availability") } } }
        item { HorizontalDivider(); Text("Earnings: ₦$earn", style = MaterialTheme.typography.titleMedium) }
        item { Text("Appointments", style = MaterialTheme.typography.titleMedium) }
        items(appts) { o -> ListItem(headlineContent = { Text(o.optJSONObject("profiles")?.s("full_name") ?: "Patient") },
            supportingContent = { Text(fmt(o.s("scheduled_at")) + " · " + o.s("mode") + " · " + o.s("status")) },
            trailingContent = { Row {
                TextButton({ onChat(o.s("id")) }) { Text("Chat") }
                TextButton({ rx = o.s("id") }) { Text("Rx") }
                if (o.s("status") != "completed" && o.s("status") != "cancelled") TextButton({ scope.launch { runCatching { Api.req("POST", Api.API + "appointments/" + o.s("id") + "/complete") }; load() } }) { Text("Done") } } }) }
        item { OutlinedButton(onLogout, Modifier.fillMaxWidth()) { Text(stringResource(R.string.logout)) } }
    }
}
