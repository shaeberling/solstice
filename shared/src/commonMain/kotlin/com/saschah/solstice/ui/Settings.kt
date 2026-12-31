package com.saschah.solstice.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saschah.solstice.HealthStatus
import com.saschah.solstice.data.AppState
import com.saschah.solstice.data.KEY_OPENROUTER
import com.saschah.solstice.data.KEY_USDA
import com.saschah.solstice.data.Store
import com.saschah.solstice.model.*
import com.saschah.solstice.net.ModelInfo
import com.saschah.solstice.net.ServiceException
import com.saschah.solstice.rememberGoogleSignIn
import com.saschah.solstice.rememberHealthConnector
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun ColumnScope.Settings(store: Store, state: AppState) {
    Title("Settings")
    HealthRow(store)
    CloudRow(store)
    Heading("AI services")
    AiSettings(store, state.profile.model) { m -> store.update { it.copy(model = m) } }
    KeyField(store, KEY_USDA, "USDA key (recommended)", "Free at fdc.nal.usda.gov. Without a key, food search is limited to about 10 lookups an hour.") { }
    Heading("You")
    BodyFields(state.profile) { p -> store.update { p(it) } }
    val rest = bmr(state.profile, state.currentKg, today().date().year).roundToInt()
    Note("Base load: ${rest.grouped()} kcal/day (Mifflin-St Jeor)")
}

@Composable
fun BodyFields(p: Profile, change: ((Profile) -> Profile) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Segments(listOf(false, true), p.imperial, { if (it) "lb, ft" else "kg, cm" }, Modifier.fillMaxWidth()) { v -> change { it.copy(imperial = v) } }
    Segments(listOf(Sex.Female, Sex.Male), p.sex, { it.name }, Modifier.fillMaxWidth()) { v -> change { it.copy(sex = v) } }
    val year = today().date().year
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Note("Born in"); Rolling("${p.birthYear}", 24.sp, weight = FontWeight.Medium) }
    Ruler(p.birthYear.toDouble(), { v -> change { it.copy(birthYear = v.toInt()) } }, (year - 100).toDouble(), (year - 14).toDouble(), 1.0, Tone.Sun, "Birth year", { "${it.toInt()}" })
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Note("Height"); Rolling(Units(p.imperial).height(p.heightCm), 24.sp, weight = FontWeight.Medium) }
    if (p.imperial) Ruler(p.heightCm / 2.54, { v -> change { it.copy(heightCm = v * 2.54) } }, 48.0, 90.0, 1.0, Tone.Sky, "Height", { Units(true).height(it * 2.54) }, major = 12)
    else Ruler(p.heightCm, { v -> change { it.copy(heightCm = v) } }, 120.0, 230.0, 1.0, Tone.Sky, "Height", { "${it.toInt()} cm" })
}

@Composable
fun HealthRow(store: Store) {
    val status by store.healthStatus.collectAsState()
    val error by store.syncError.collectAsState()
    val ridesOff by store.ridesOff.collectAsState()
    val connect = rememberHealthConnector { store.sync() }
    LaunchedEffect(Unit) { store.sync() }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).card(24.dp).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Glyph.Heart, color = Tone.Ember)
            Column(Modifier.weight(1f)) {
                Heading("Health Connect")
                Note(
                    when (status) {
                        HealthStatus.Connected -> error?.let { "Last sync failed: $it" } ?: "Connected"
                        HealthStatus.Disconnected -> "Weight, burned calories and bike rides"
                        HealthStatus.NeedsUpdate -> "Install or update Health Connect first."
                        HealthStatus.Unavailable -> "Not available on this device"
                    }
                )
            }
            if (status == HealthStatus.Connected) Icon(Glyph.Check, color = Tone.Leaf)
        }
        when (status) {
            HealthStatus.Disconnected, HealthStatus.NeedsUpdate -> GlassButton(if (status == HealthStatus.NeedsUpdate) "Open Play Store" else "Connect", Modifier.fillMaxWidth(), onClick = connect)
            HealthStatus.Connected -> {
                Note("Sync also has to be on in the apps the data comes from, like Withings, Google Health or Strava.")
                if (ridesOff) GlassButton("Allow bike rides", Modifier.fillMaxWidth(), Glyph.Bike, onClick = connect)
            }
            else -> Unit
        }
    }
}

/** Google sign-in and the state of cloud sync. In [setup] it brings back an earlier phone's data. */
@Composable
fun CloudRow(store: Store, setup: Boolean = false) {
    val clientId = store.cloudClientId ?: return
    val account by store.account.collectAsState()
    val busy by store.cloudBusy.collectAsState()
    val error by store.cloudError.collectAsState()
    val syncedMs by store.cloudSyncedMs.collectAsState(null)
    var deleting by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    val google = rememberGoogleSignIn(clientId, { token -> if (deleting) store.deleteCloud(token) else store.signIn(token); deleting = false; sure = false }) { store.cloudError.value = it; deleting = false }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).card(24.dp).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Glyph.Cloud, color = Tone.Sky)
            Column(Modifier.weight(1f)) {
                Heading("Cloud sync")
                Note(
                    when {
                        busy -> "Syncing…"
                        error != null -> error!!
                        account == null -> if (setup) "Restore data from another phone" else "Off"
                        else -> syncedMs?.takeIf { it > 0 }?.let { "Last sync ${it.whenLabel()}" } ?: "On"
                    }
                )
            }
            if (account != null && error == null) Icon(Glyph.Check, color = Tone.Leaf)
        }
        val a = account
        if (a == null) {
            GlassButton("Sign in with Google", Modifier.fillMaxWidth()) { if (!busy) google() }
            Note("Syncs settings, goals, fasts, meals, exercises and manual weights. Health Connect data, photos and keys stay on this phone.")
        } else {
            Note(a.email)
            if (setup) return@Column
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("Sync now", Modifier.weight(1f)) { store.syncCloud() }
                GlassButton("Sign out", Modifier.weight(1f)) { store.signOut() }
            }
            GlassButton(if (sure) "Sign in to confirm" else "Delete cloud data", Modifier.fillMaxWidth(), Glyph.Trash) { if (sure) { deleting = true; google() } else sure = true }
        }
    }
}

/** Shown while Health Connect works but the scale's own app hasn't written anything to it. */
@Composable
fun ScaleHint(store: Store, hasScale: Boolean) {
    val status by store.healthStatus.collectAsState()
    if (hasScale || status != HealthStatus.Connected) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Note("No Withings data in Health Connect. Turn on Health Connect sync in the Withings app and allow weight.")
        GlassButton("Open Withings", Modifier.fillMaxWidth()) { store.openWithings() }
    }
}

@Composable
private fun KeyField(store: Store, name: String, hint: String, about: String, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(store.key(name) != null) }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    if (saved) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Label(if (name == KEY_USDA) "USDA key saved" else "OpenRouter key saved")
        GlassButton("Remove") { store.setKey(name, null); saved = false }
    } else {
        fun save() {
            if (text.isBlank() || busy) return
            busy = true; error = null
            scope.launch {
                try {
                    if (name == KEY_OPENROUTER) store.openRouter.check(text.trim())
                    store.setKey(name, text); text = ""; saved = true; onSaved()
                } catch (e: CancellationException) { throw e }
                catch (e: ServiceException) { error = e.message }
                catch (e: Exception) { error = "Couldn't check the key. No connection." }
                busy = false
            }
        }
        Field(text, { text = it }, hint, Modifier.fillMaxWidth(), secret = true, onAction = ::save) {
            RoundButton(Glyph.Check, "Save key", size = 44.dp, color = Tone.Night, fill = Tone.Leaf) { save() }
        }
        Note(error ?: if (busy) "Checking…" else about)
    }
}

@Composable
fun AiSettings(store: Store, model: String, onModel: (String) -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).card(24.dp).padding(16.dp), Arrangement.spacedBy(12.dp),
) {
    var models by remember { mutableStateOf<List<ModelInfo>?>(null) }
    var picking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }
    LaunchedEffect(picking) {
        if (picking && models == null) try { models = store.openRouter.models() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "The model list didn't load." }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(Glyph.Spark, color = Tone.Leaf); Heading("OpenRouter") }
    KeyField(store, KEY_OPENROUTER, "OpenRouter key", "Get one at openrouter.ai/keys. Stored encrypted on this phone.") { }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Note("Model"); Label(models?.firstOrNull { it.id == model }?.name ?: model, maxLines = 1) }
        GlassButton(if (picking) "Close" else "Change") { picking = !picking }
    }
    if (picking) {
        error?.let { Note(it) }
        if (models == null && error == null) Note("Loading models…")
        models?.let { all ->
            Field(filter, { filter = it }, "Search models", Modifier.fillMaxWidth())
            val hits = all.filter { it.name.contains(filter, true) || it.id.contains(filter, true) }
            hits.take(12).forEach { m ->
                Row(Modifier.fillMaxWidth().tappable("Use ${m.name}", squeeze = 0.98f) { onModel(m.id); picking = false }.heightIn(min = 48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Label(m.name, Modifier.weight(1f), maxLines = 1, weight = if (m.id == model) FontWeight.SemiBold else FontWeight.Normal)
                    Note("~${m.centsPerPhoto.fixed(2)}¢ a photo")
                }
            }
            if (hits.size > 12) Note("${hits.size - 12} more")
        }
    }
}
