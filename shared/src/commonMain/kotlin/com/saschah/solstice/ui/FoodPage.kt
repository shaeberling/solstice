package com.saschah.solstice.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saschah.solstice.PhotoPicker
import com.saschah.solstice.data.AppState
import com.saschah.solstice.data.Meal
import com.saschah.solstice.data.Store
import com.saschah.solstice.decodeImage
import com.saschah.solstice.model.*
import com.saschah.solstice.net.AiFood
import com.saschah.solstice.net.AiMeal
import com.saschah.solstice.net.FoodMatch
import com.saschah.solstice.net.ServiceException
import com.saschah.solstice.rememberPhotoPicker
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A meal being put together, whether by AI, by search or by editing a saved one. */
@Stable
private class Draft(val store: Store, val scope: CoroutineScope, val model: String, val meal: Meal) {
    var title by mutableStateOf(meal.title)
    var items by mutableStateOf(meal.items)
    var photo by mutableStateOf<ByteArray?>(null)
    var image by mutableStateOf<ImageBitmap?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private var retry: (() -> Unit)? = null
    private var job: Job? = null

    init {
        meal.photo?.let { name -> scope.launch { image = store.photo(name)?.let { b -> withContext(Dispatchers.Default) { decodeImage(b) } } } }
    }

    fun look(bytes: ByteArray?, text: String): Unit = run({ look(bytes, text) }) {
        if (bytes != null) { photo = bytes; image = withContext(Dispatchers.Default) { decodeImage(bytes) } }
        take(store.openRouter.analyze(model, bytes, text))
    }

    /** Sends the current list, so earlier edits by hand survive a correction in words. */
    fun correct(text: String): Unit = run({ correct(text) }) {
        val now = AiMeal(title, items.map { AiFood(it.name, it.grams, it.per100.kcal, it.per100.protein, it.per100.carbs, it.per100.fat, it.name) })
        take(store.openRouter.analyze(model, photo ?: meal.photo?.let { store.photo(it) }, text, now))
    }

    fun again() { retry?.invoke() }
    fun stop() { job?.cancel() }

    private suspend fun take(ai: AiMeal) {
        if (ai.items.isEmpty()) throw ServiceException("No food found. Try a description or search the database.")
        val old = items.associateBy { it.name to it.per100.kcal }
        // Anything the model left alone keeps its source; only new numbers are looked up.
        val fresh = store.usda.ground(ai.copy(items = ai.items.filter { (it.name to it.kcal) !in old })).iterator()
        items = ai.items.map { a -> old[a.name to a.kcal]?.copy(grams = a.grams) ?: fresh.next() }
        title = ai.title
    }

    private fun run(again: () -> Unit, block: suspend () -> Unit) {
        job?.cancel(); retry = again; busy = true; error = null
        job = scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: ServiceException) { error = e.message }
            catch (e: Exception) { error = "No connection" }
            busy = false
        }
    }
}

@Composable
fun FoodPage(store: Store, state: AppState) {
    val sheets = LocalSheets.current
    val scope = rememberCoroutineScope()
    val today = dayOf(LocalNow.current.value)
    var day by remember { mutableStateOf(today) }
    val hasKey by store.hasAiKey.collectAsState()
    val meals = state.mealsOn(day)
    val b = state.budget(day)

    fun draft(meal: Meal? = null) = Draft(
        store, scope, state.profile.model,
        meal ?: (if (day == today) nowMs() else day.atMs(12)).let { Meal(timeMs = it, day = day, title = "", items = emptyList()) },
    )
    fun open(d: Draft, search: Boolean = false) = sheets.open { MealSheet(d, search) }
    val picker = rememberPhotoPicker { bytes -> draft().let { it.look(bytes, ""); open(it) } }

    Page("Food", {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Glyph.Back, "Previous day", size = 44.dp) { if (day > today - 400) day-- }
            Label(when (day) { today -> "Today"; today - 1 -> "Yesterday"; else -> day.short() }, Modifier.width(88.dp), weight = FontWeight.Medium, align = androidx.compose.ui.text.style.TextAlign.Center)
            RoundButton(Glyph.Forward, "Next day", size = 44.dp, color = if (day < today) Tone.Ink else Tone.Faint) { if (day < today) day++ }
        }
    }) {
        BudgetCard(b, meals.flatMap { it.items }.totals())
        Composer(picker, hasKey, { draft().let { d -> open(d, true) } }) { text -> draft().let { it.look(null, text); open(it) } }

        if (meals.isEmpty()) Card(order = 2) { Note(if (day == today) "No meals logged" else "No meals logged") }
        else meals.forEachIndexed { i, m -> key(m.id) { MealCard(store, m, i + 2) { open(draft(m)) } } }

        val days = (today - 6..today).toList()
        val eaten = days.map { d -> state.mealsOn(d).sumOf { m -> m.items.sumOf { it.kcal } } }
        if (eaten.any { it > 0 }) Card(order = 5) {
            Heading("Eaten, last 7 days")
            val target = state.budget(today).target
            Bars(eaten, target.toDouble(), days.map { it.weekday() }, Tone.Leaf, { i -> "${days[i].weekday()} ${eaten[i].roundToInt().grouped()} kcal" }, goalLabel = "Today's target ${target.grouped()}")
        }
    }
}

@Composable
private fun BudgetCard(b: DayBudget, totals: Totals) = Card(order = 0) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Rolling(abs(b.left).grouped(), 54.sp)
        Label(if (b.left >= 0) "kcal left" else "kcal over", Modifier.padding(bottom = 9.dp), 17.sp, color = Tone.Soft)
    }
    val fill by animateFloatAsState((b.eaten.toFloat() / b.target).coerceIn(0f, 1f), slow())
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(Color.White.copy(alpha = 0.1f), cornerRadius = r)
        if (fill > 0.001f) drawRoundRect(
            Brush.horizontalGradient(listOf(Tone.Leaf.copy(alpha = 0.6f), Tone.Leaf)),
            size = size.copy(width = (size.width * fill).coerceAtLeast(size.height)), cornerRadius = r,
        )
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Fact("Base", b.base.grouped())
        Fact(if (b.measured) "+ Active" else "+ Active (est.)", b.active.grouped())
        Fact("Goal", (if (b.goalGap > 0) "+" else "") + b.goalGap.grouped())
        Fact("= Target", b.target.grouped())
    }
    if (b.rides > 0) Note("Active includes ${b.rides.grouped()} kcal from biking")
    if (b.capped) Note("Your goal needs too large a deficit. Target is capped.")
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Fact("Eaten", b.eaten.grouped())
        Fact("Protein", "${totals.protein.roundToInt()} g"); Fact("Carbs", "${totals.carbs.roundToInt()} g"); Fact("Fat", "${totals.fat.roundToInt()} g")
    }
}

@Composable
private fun Composer(picker: PhotoPicker?, hasKey: Boolean, onSearch: () -> Unit, onText: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    fun send() { if (text.isNotBlank()) { onText(text.trim()); text = "" } }
    Column(Modifier.rise(1), Arrangement.spacedBy(10.dp)) {
        Field(text, { text = it }, "What did you eat?", Modifier.fillMaxWidth(), action = ImeAction.Send, onAction = ::send) {
            AnimatedVisibility(text.isNotBlank()) { RoundButton(Glyph.Up, "Send", size = 44.dp, color = Tone.Night, fill = Tone.Leaf) { send() } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (picker != null) {
                PrimaryButton("Take photo", Tone.Leaf, Modifier.weight(1.3f), glyph = Glyph.Camera, onClick = picker.camera)
                RoundButton(Glyph.Photo, "Pick a photo", size = 56.dp, onClick = picker.gallery)
            }
            RoundButton(Glyph.Search, "Search the food database", size = 56.dp, onClick = onSearch)
        }
        if (!hasKey) Note("Add an OpenRouter key in Settings to log by photo or text.", Modifier.padding(horizontal = 6.dp))
    }
}

@Composable
private fun MealCard(store: Store, meal: Meal, order: Int, onClick: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, meal.photo) { value = meal.photo?.let { store.photo(it) }?.let { b -> withContext(Dispatchers.Default) { decodeImage(b) } } }
    Card(order = order, onClick = onClick, label = "Edit ${meal.title}", padding = PaddingValues(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(18.dp)).background(Tone.Leaf.copy(alpha = 0.16f)), Alignment.Center) {
                image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Icon(Glyph.Bowl, color = Tone.Leaf, size = 26.dp)
            }
            Column(Modifier.weight(1f)) {
                Label(meal.title, weight = FontWeight.SemiBold, size = 16.sp, maxLines = 1)
                Label(meal.items.joinToString { it.name }, size = 13.sp, color = Tone.Soft, maxLines = 1)
                Note(meal.timeMs.clock())
            }
            Label(meal.items.totals().kcalInt.grouped(), size = 20.sp, weight = FontWeight.Medium)
        }
    }
}

@Composable
private fun ColumnScope.MealSheet(d: Draft, startSearch: Boolean) {
    val sheets = LocalSheets.current
    var search by remember(d) { mutableStateOf(startSearch) }
    DisposableEffect(d) { onDispose { d.stop() } }

    d.image?.let { Scanned(it, d.busy) }
    AnimatedContent(Triple(d.busy, d.error, d.items.isEmpty())) { (busy, error, empty) ->
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                busy -> { Heading("Analyzing…"); repeat(3) { Shimmer(it) } }
                error != null -> {
                    Heading("Couldn't analyze this meal"); Note(error)
                    GlassButton("Try again", Modifier.fillMaxWidth(), Glyph.Undo) { d.again() }
                }
                !empty -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Heading(d.title.ifBlank { "Your meal" }, Modifier.weight(1f))
                    Rolling("${d.items.totals().kcalInt.grouped()} kcal", 22.sp, weight = FontWeight.Medium)
                }
            }
        }
    }
    if (!d.busy) {
        d.items.forEachIndexed { i, item ->
            key(d, i, item.name) { ItemRow(item, i, { new -> d.items = d.items.toMutableList().also { it[i] = new } }, { d.items = d.items.filterIndexed { n, _ -> n != i } }) }
        }
        if (search) FoodSearch(d.store) { m ->
            d.items += FoodItem(m.name, m.servingGrams ?: 100.0, m.per100, listOf(m.name, m.detail).joinToString(", "))
            if (d.title.isBlank()) d.title = m.name.substringBefore(",").take(40)
            search = false
        } else GlassButton("Add from food database", Modifier.fillMaxWidth(), Glyph.Search) { search = true }
        if (d.items.isNotEmpty() || d.error != null) {
            var words by remember(d) { mutableStateOf("") }
            fun send() { if (words.isNotBlank()) { if (d.items.isEmpty()) d.look(d.photo, words.trim()) else d.correct(words.trim()); words = "" } }
            Field(words, { words = it }, if (d.items.isEmpty()) "Describe the meal" else "Correction, e.g. half the rice", Modifier.fillMaxWidth(), action = ImeAction.Send, onAction = ::send) {
                AnimatedVisibility(words.isNotBlank()) { RoundButton(Glyph.Spark, "Send correction", size = 44.dp, color = Tone.Night, fill = Tone.Leaf) { send() } }
            }
        }
        if (d.items.isNotEmpty()) PrimaryButton(if (d.meal.id == 0L) "Add ${d.items.totals().kcalInt.grouped()} kcal" else "Save changes", Tone.Leaf, Modifier.fillMaxWidth(), glyph = Glyph.Check) {
            d.store.saveMeal(d.meal.copy(title = d.title.ifBlank { d.items.first().name }, items = d.items), d.photo)
            sheets.close()
        }
        if (d.meal.id != 0L) {
            var sure by remember(d) { mutableStateOf(false) }
            GlassButton(if (sure) "Tap again to delete" else "Delete meal", Modifier.fillMaxWidth(), Glyph.Trash) { if (sure) { d.store.deleteMeal(d.meal); sheets.close() } else sure = true }
        }
    }
}

/** The photo with a band of light passing over it while the model looks. */
@Composable
private fun Scanned(image: ImageBitmap, busy: Boolean) {
    val drift = rememberDrift()
    val on by animateFloatAsState(if (busy) 1f else 0f)
    Image(
        image, "Your photo",
        Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(24.dp)).drawWithContent {
            drawContent()
            if (on > 0f) {
                val y = size.height * ((drift.value * 0.55f) % 1.4f - 0.2f)
                drawRect(Color(0xFF061018).copy(alpha = 0.3f * on))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Tone.Leaf.copy(alpha = 0.55f * on), Color.Transparent), y - 60.dp.toPx(), y + 8.dp.toPx()))
                drawLine(Color.White.copy(alpha = 0.9f * on), Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx())
            }
        },
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun Shimmer(order: Int) {
    val drift = rememberDrift()
    Canvas(Modifier.fillMaxWidth(1f - 0.12f * order).height(52.dp).clip(RoundedCornerShape(18.dp))) {
        val x = size.width * ((drift.value * 0.8f - order * 0.12f) % 1.6f - 0.3f)
        drawRect(Color.White.copy(alpha = 0.07f))
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.16f), Color.Transparent), x - 90.dp.toPx(), x + 90.dp.toPx()))
    }
}

@Composable
private fun ItemRow(item: FoodItem, order: Int, onChange: (FoodItem) -> Unit, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.rise(order).clip(RoundedCornerShape(22.dp)).card(22.dp, strength = 0.8f).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().tappable("Edit ${item.name}", squeeze = 0.98f) { open = !open }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(item.name, weight = FontWeight.Medium, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (item.manual) Glyph.Pencil else if (item.reference.isNotEmpty()) Glyph.Database else Glyph.Spark, size = 13.dp, color = Tone.Soft)
                    Label(if (item.manual) "Edited" else item.reference.ifEmpty { "AI estimate" }, size = 12.sp, color = Tone.Soft, maxLines = 1)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Label("${item.kcal.roundToInt().grouped()} kcal", weight = FontWeight.Medium); Note("${item.grams.roundToInt()} g")
            }
        }
        AnimatedVisibility(open) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Ruler(item.grams.coerceIn(1.0, 1500.0), { onChange(item.copy(grams = it)) }, 1.0, 1500.0, 1.0, Tone.Leaf, "Amount of ${item.name}", { "${it.toInt()} grams" })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    var kcal by remember(item.grams) { mutableStateOf(item.kcal.roundToInt().toString()) }
                    Field(kcal, { v -> kcal = v.filter(Char::isDigit).take(5); kcal.toDoubleOrNull()?.let { onChange(item.withKcal(it)) } }, "Calories", Modifier.weight(1f), number = true) { Note("kcal", Modifier.padding(end = 14.dp)) }
                    RoundButton(Glyph.Trash, "Remove ${item.name}", color = Tone.Soft, onClick = onRemove)
                }
            }
        }
    }
}

@Composable
private fun FoodSearch(store: Store, onPick: (FoodMatch) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<FoodMatch>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun go() {
        if (query.isBlank() || busy) return
        busy = true; error = null
        scope.launch {
            try { results = store.usda.search(query.trim(), branded = true) }
            catch (e: CancellationException) { throw e }
            catch (e: ServiceException) { error = e.message }
            catch (e: Exception) { error = "No connection" }
            busy = false
        }
    }
    Field(query, { query = it }, "Search foods and brands", Modifier.fillMaxWidth(), action = ImeAction.Search, onAction = ::go) {
        RoundButton(Glyph.Search, "Search", size = 44.dp, color = Tone.Night, fill = Tone.Leaf) { go() }
    }
    if (busy) Shimmer(0)
    error?.let { Note(it) }
    results?.let { list ->
        if (list.isEmpty()) Note("No results")
        list.take(12).forEachIndexed { i, m ->
            Row(Modifier.rise(i).fillMaxWidth().tappable("Add ${m.name}", squeeze = 0.98f) { onPick(m) }.clip(RoundedCornerShape(18.dp)).card(18.dp, strength = 0.6f).padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Label(m.name, maxLines = 2); Label(m.detail, size = 12.sp, color = Tone.Soft, maxLines = 1) }
                Note("${m.per100.kcal.roundToInt()} kcal / 100 g")
            }
        }
    }
}
