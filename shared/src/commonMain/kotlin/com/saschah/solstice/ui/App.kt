package com.saschah.solstice.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saschah.solstice.OnBack
import com.saschah.solstice.OnResume
import com.saschah.solstice.data.AppState
import com.saschah.solstice.data.Store
import com.saschah.solstice.model.localDateTime
import com.saschah.solstice.model.nowMs
import com.saschah.solstice.reduceMotion
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay

enum class Tab(val title: String, val glyph: Glyph, val tone: Color) {
    Today("Today", Glyph.Sun, Tone.Sun),
    Fast("Fast", Glyph.Ring, Tone.Sun),
    Food("Food", Glyph.Bowl, Tone.Leaf),
    Weight("Weight", Glyph.Scale, Tone.Sky),
    Moves("Exercise", Glyph.Dumbbell, Tone.Ember),
}

/** The clock, refreshed on the second. */
val LocalNow = staticCompositionLocalOf<State<Long>> { error("no clock") }

@Composable
fun App(store: Store, startTab: Int = 0) {
    val calm = reduceMotion()
    val haze = remember { HazeState() }
    val now = remember { mutableLongStateOf(nowMs()) }
    LaunchedEffect(Unit) { while (true) { now.longValue = nowMs(); delay(1000 - now.longValue % 1000) } }
    OnResume { store.sync(); store.syncCloud() }
    CompositionLocalProvider(LocalCalm provides calm, LocalHaze provides haze, LocalNow provides now) {
        val loaded by store.loaded.collectAsState()
        var tab by remember { mutableStateOf(Tab.entries[startTab.coerceIn(Tab.entries.indices)]) }
        val hour by remember { derivedStateOf { now.longValue.localDateTime().let { it.hour + it.minute / 15 * 0.25f } } }
        val ready = loaded
        Box(Modifier.fillMaxSize().background(Tone.Night)) {
            AnimatedContent(ready?.let { it.state == null }, Modifier.fillMaxSize(), transitionSpec = { fadeIn(spring(stiffness = 120f)) togetherWith fadeOut() }) { setup ->
                when (setup) {
                    null -> Unit
                    true -> { Backdrop(hour, Tone.Sun, Modifier.hazeSource(haze)); Onboarding(store) }
                    false -> ready?.state?.let { Main(store, it, tab, hour, haze) { t -> tab = t } }
                }
            }
        }
    }
}

@Composable
private fun Main(store: Store, state: AppState, tab: Tab, hour: Float, haze: HazeState, onTab: (Tab) -> Unit) {
    var settings by remember { mutableStateOf(false) }
    val sheets = remember { SheetHost() }
    OnBack(tab != Tab.Today && sheets.top == null) { onTab(Tab.Today) }
    val covered by animateFloatAsState(if (settings || sheets.top != null) 1f else 0f, smooth())
    CompositionLocalProvider(LocalSheets provides sheets) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().hazeSource(haze)) {
                Backdrop(hour, tab.tone)
                // The page steps back a little while a sheet is up.
                AnimatedContent(
                    tab, Modifier.fillMaxSize().graphicsLayer { val s = 1 - 0.05f * covered; scaleX = s; scaleY = s },
                    transitionSpec = {
                        val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                        (slideInHorizontally(spring(0.85f, 320f)) { dir * it / 5 } + fadeIn(spring(stiffness = 300f)) + scaleIn(spring(0.85f, 320f), 0.96f)) togetherWith
                            (slideOutHorizontally(spring(1f, 400f)) { -dir * it / 6 } + fadeOut(spring(stiffness = 900f)) + scaleOut(targetScale = 0.97f))
                    },
                ) { t ->
                    when (t) {
                        Tab.Today -> TodayPage(store, state, onTab) { settings = true }
                        Tab.Fast -> FastPage(store, state)
                        Tab.Food -> FoodPage(store, state)
                        Tab.Weight -> WeightPage(store, state)
                        Tab.Moves -> MovesPage(store, state)
                    }
                }
            }
            TabBar(tab, Modifier.align(Alignment.BottomCenter), onTab)
            Sheet(settings, { settings = false }) { Settings(store, state) }
            // Keeps the last sheet's content while it slides away.
            var last by remember { mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null) }
            sheets.top?.let { last = it }
            Sheet(sheets.top != null, { sheets.close() }) { last?.invoke(this) }
        }
    }
}

/** Pages open sheets through this, so sheets float above the tab bar whichever page asked. */
class SheetHost {
    var top by mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null); private set
    fun open(content: @Composable ColumnScope.() -> Unit) { top = content }
    fun close() { top = null }
}

val LocalSheets = staticCompositionLocalOf<SheetHost> { error("no sheets") }

@Composable
private fun TabBar(tab: Tab, modifier: Modifier, onTab: (Tab) -> Unit) {
    var width by remember { mutableStateOf(0) }
    val slot = with(LocalDensity.current) { (width / Tab.entries.size).toDp() }
    val (left, right) = stretch(slot, tab.ordinal)
    Box(
        modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp).widthIn(max = 460.dp).fillMaxWidth()
            .floatingGlass(34.dp, Color(0xB80E1B29)).padding(6.dp).onSizeChanged { width = it.width },
    ) {
        Box(Modifier.matchParentSize()) {
            if (width > 0) Box(
                Modifier.graphicsLayer { translationX = left().toPx() }.width((right() - left()).coerceAtLeast(0.dp)).fillMaxHeight()
                    .clip(CircleShape).background(tab.tone.copy(alpha = 0.2f)).card(28.dp),
            )
        }
        Row {
            Tab.entries.forEach { t ->
                val on by animateFloatAsState(if (t == tab) 1f else 0f, bouncy())
                Column(
                    Modifier.weight(1f).tappable(role = Role.Tab, squeeze = 0.88f) { onTab(t) }.semantics { selected = t == tab }.height(56.dp),
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) {
                    Icon(
                        t.glyph, Modifier.graphicsLayer { translationY = -2.dp.toPx() * on; val s = 1 + 0.1f * on; scaleX = s; scaleY = s },
                        color = androidx.compose.ui.graphics.lerp(Tone.Soft, t.tone, on.coerceIn(0f, 1f)),
                    )
                    Label(t.title, size = 11.sp, weight = FontWeight.Medium, color = if (t == tab) Tone.Ink else Tone.Soft)
                }
            }
        }
    }
}

/** A scrolling page with its title, clear of the status bar and the floating tab bar. */
@Composable
fun Page(title: String, trailing: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().imePadding(),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 12.dp).heightIn(min = 52.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Title(title, Modifier.weight(1f)); trailing()
        }
        content()
        Spacer(Modifier.navigationBarsPadding().height(104.dp))
    }
}
