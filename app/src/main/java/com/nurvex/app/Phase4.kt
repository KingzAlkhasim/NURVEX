package com.nurvex.app
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// Opens Paystack checkout in the browser. The server confirms the payment (webhook); the app re-checks on return.
fun startPay(ctx: Context, scope: CoroutineScope, path: String, body: JSONObject, onError: (String?) -> Unit) {
    scope.launch {
        runCatching {
            val r = JSONObject(Api.req("POST", Api.API + path, body))
            Prefs.pendingRef = r.getString("reference")
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.getString("authorization_url"))))
        }.onFailure { onError(it.message) }
    }
}

@Composable fun OnReturnFromPayment(onChecked: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val obs = LifecycleEventObserver { _, e ->
            val ref = Prefs.pendingRef
            if (e == Lifecycle.Event.ON_RESUME && ref != null) {
                Prefs.pendingRef = null
                scope.launch { runCatching { Api.req("GET", Api.API + "pay/verify/$ref") }; onChecked() }
            }
        }
        val lc = (ctx as LifecycleOwner).lifecycle
        lc.addObserver(obs); onDispose { lc.removeObserver(obs) }
    }
}

@Composable fun AppointmentCard(o: JSONObject, subscribed: Boolean, onFollowUp: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var err by remember { mutableStateOf<String?>(null) }
    val doc = o.optJSONObject("doctors") ?: JSONObject(); val status = o.s("status")
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(docName(doc), style = MaterialTheme.typography.titleMedium)
        Text(fmt(o.s("scheduled_at")) + " · " + o.s("mode") + " · " + status)
        if (status == "paid" || status == "completed") Text("✔ " + stringResource(R.string.paid), color = MaterialTheme.colorScheme.secondary)
        if (status == "completed") TextButton(onFollowUp) { Text(stringResource(R.string.follow_up)) }
        if (status == "booked") {
            if (subscribed) Text("✔ " + stringResource(R.string.covered_sub), color = MaterialTheme.colorScheme.secondary)
            else Button({ startPay(ctx, scope, "pay/consult", JSONObject().put("appointment_id", o.s("id"))) { err = it } }) {
                Text(stringResource(R.string.pay_now, naira(doc.optLong("fee_kobo")))) }
            TextButton({ scope.launch { runCatching { Api.req("POST", Api.API + "appointments/" + o.s("id") + "/cancel") }; onChanged() } }) { Text(stringResource(R.string.cancel)) }
        }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    } }
}

@Composable fun PlansScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var sub by remember { mutableStateOf<JSONObject?>(null) }; var pays by remember { mutableStateOf(listOf<JSONObject>()) }
    var open by remember { mutableStateOf<String?>(null) }; var err by remember { mutableStateOf<String?>(null) }
    suspend fun load() {
        sub = runCatching { JSONObject(Api.req("GET", Api.API + "subscription")) }.getOrNull()
        pays = runCatching { JSONArray(Api.req("GET", Api.API + "payments")).objs() }.getOrDefault(emptyList())
    }
    LaunchedEffect(Unit) { load() }
    OnReturnFromPayment { scope.launch { load() } }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { Row { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } } }
        item { Text(stringResource(R.string.plans_title), style = MaterialTheme.typography.headlineSmall) }
        if (sub?.optBoolean("active") == true) item { Card(Modifier.fillMaxWidth()) {
            Text("✔ " + stringResource(R.string.active_until, fmt(sub!!.s("expires_at"))), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.secondary) } }
        item { Button({ startPay(ctx, scope, "pay/subscribe", JSONObject().put("plan", "weekly")) { err = it } }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.subscribe) + " · " + stringResource(R.string.weekly_plan)) } }
        item { Button({ startPay(ctx, scope, "pay/subscribe", JSONObject().put("plan", "monthly")) { err = it } }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.subscribe) + " · " + stringResource(R.string.monthly_plan)) } }
        err?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        item { HorizontalDivider(); Text(stringResource(R.string.payment_history), style = MaterialTheme.typography.titleMedium) }
        if (pays.isEmpty()) item { Text(stringResource(R.string.no_payments)) }
        items(pays) { p -> Card(Modifier.fillMaxWidth().clickable { open = if (open == p.s("reference")) null else p.s("reference") }) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("₦" + naira(p.optLong("amount_kobo")) + " · " + (if (p.s("purpose") == "subscription") p.s("plan") else "consultation") + " · " + p.s("status"),
                    style = MaterialTheme.typography.titleSmall)
                Text(fmt(p.s("created_at")), style = MaterialTheme.typography.bodySmall)
                if (open == p.s("reference")) Text("Receipt no: " + p.s("reference"), style = MaterialTheme.typography.bodySmall) } } }
    }
}
