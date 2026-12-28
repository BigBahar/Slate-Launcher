package com.bigbahar.slate.ui

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.bigbahar.slate.*
import com.bigbahar.slate.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Slides in from the side before the first page. */
@Composable fun TodayPanel(st: HomeState, geo: Geo) {
    if (!st.todayOpen && st.today.value <= 0.001f) return
    val d = LocalDensity.current; val dir = if (geo.rtl) -1 else 1; val w = minOf(440.dp, with(d) { geo.screen.width.toDp() } - 60.dp); val gap = 14.dp; val small = (w - gap) / 2; val h = small * 0.92f
    val list = Home.layout.today
    // Two small widgets that follow each other share a row.
    val rows = remember(list) { buildList<List<WidgetItem>> { for (i in list) { val l = lastOrNull(); if (i.size == Size.S && l?.size == 1 && l[0].size == Size.S) { removeAt(lastIndex); add(l + i) } else add(listOf(i)) } } }
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.25f * st.today.value.coerceIn(0f, 1f)) }.draggable(rememberDraggableState { st.moveToday(it * dir) }, Orientation.Horizontal, onDragStopped = { st.settleToday(it * dir) })) {
        Column(Modifier.fillMaxHeight().width(w + 80.dp).graphicsLayer { translationX = (st.today.value - 1) * size.width * dir; alpha = (st.today.value * 1.5f).coerceIn(0f, 1f) }
            .verticalScroll(rememberScrollState()).padding(start = 40.dp, end = 40.dp, top = with(d) { geo.top.toDp() } + 26.dp, bottom = with(d) { geo.bottom.toDp() } + 40.dp), Arrangement.spacedBy(gap)) {
            Words(Live.date("EEEEMMMMd"), Modifier.padding(start = 4.dp, bottom = 4.dp).semantics { heading() }, 28.sp, weight = FontWeight.SemiBold, lines = 1, onWallpaper = true)
            if (list.isEmpty()) Words("Widgets you add to Today View appear here.", Modifier.padding(start = 4.dp), onWallpaper = true)
            for (r in rows) key(r[0].id) { Row(horizontalArrangement = Arrangement.spacedBy(gap)) { for (i in r) key(i.id) { WidgetTile(st, Spot.InToday(i.id), i, if (i.size == Size.S) small else w, if (i.size == Size.L) h * 2 + gap else h) } } }
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)) { GlassButton("Add Widget") { st.addToToday = true; st.sheet = Sheet.WIDGETS } }
        }
    }
}

private class Offer(val kind: String, val name: String, val about: String, val size: Size, val provider: Widgets.Provider?)

@Composable fun WidgetGallery(st: HomeState, geo: Geo, activity: HomeActivity) {
    val ink = LocalInk.current; val d = LocalDensity.current
    val all by produceState<List<Widgets.Provider>?>(null, Widgets.version) { value = withContext(Dispatchers.IO) { Widgets.all() } }
    var group by remember { mutableStateOf("") } // empty: Slate's own
    val shown = if (group.isEmpty()) Own.entries.map { Offer(it.kind, it.label, it.about, if (it == Own.WEATHER || it == Own.CALENDAR) Size.M else Size.S, null) }
        else all.orEmpty().filter { it.pkg == group }.map { Offer(it.kind, it.label, it.app, it.size, it) }
    var picked by remember(group) { mutableStateOf<String?>(null) }; val now = shown.firstOrNull { it.kind == picked } ?: shown.firstOrNull()
    var size by remember(now?.kind) { mutableStateOf(now?.size ?: Size.S) }
    val height = minOf(560.dp, with(d) { (geo.screen.height - geo.top - geo.bottom).toDp() } - 150.dp)
    Row(Modifier.fillMaxWidth().height(height), Arrangement.spacedBy(18.dp)) {
        LazyColumn(Modifier.weight(0.30f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item { Source("Slate", group.isEmpty(), { Icon(Sign.WIDGETS, ink.accent, 26.dp) }) { group = "" } }
            items(all.orEmpty().distinctBy { it.pkg }, key = { it.pkg }) { p ->
                val key = Home.apps.values.firstOrNull { it.meta.pkg == p.pkg }?.key
                Source(p.app, group == p.pkg, { if (key != null) AppPicture(key, 30.dp) else Icon(Sign.WIDGETS, ink.soft, 26.dp) }) { group = p.pkg }
            }
        }
        Column(Modifier.weight(0.70f).fillMaxHeight(), Arrangement.spacedBy(12.dp)) {
            if (now == null) return@Column
            if (shown.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxLines = 2) { for (c in shown) PushButton(c.name, Modifier.semantics { selected = c == now }, strong = c.kind == now.kind) { picked = c.kind } }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                if (now.provider != null) {
                    val pic by produceState<ImageBitmap?>(null, now.kind) { value = withContext(Dispatchers.IO) { Widgets.preview(now.provider)?.asImageBitmap() } }
                    pic?.let { Image(it, now.name, Modifier.fillMaxSize().padding(12.dp), contentScale = ContentScale.Fit) }
                } else {
                    // The real widget, in its real proportions, made smaller to fit.
                    val r = geo.widgetRect(Pos(0, 0, 0), minOf(size.w, geo.side.cols), size.h); val w = with(d) { r.width.toDp() }; val h = with(d) { r.height.toDp() }
                    val k = minOf(maxWidth / w, maxHeight / h, 1f)
                    Box(Modifier.requiredSize(w, h).graphicsLayer { scaleX = k; scaleY = k }.clearAndSetSemantics { contentDescription = "${now.name}, size $size" }) { WidgetFace(WidgetRef("preview", now.kind), w, h) }
                }
            }
            Words(now.about, size = 14.sp, color = ink.soft, lines = 1)
            Choice(Size.entries.filter { !st.addToToday || it != Size.XL }.map { it to sizeName(it) }, size, Modifier.fillMaxWidth()) { size = it }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                fun add(today: Boolean) { if (now.provider == null) st.placeWidget(now.kind, 0, size, today) else Widgets.connect(activity, now.provider) { st.placeWidget(now.kind, it, size, today) } }
                PushButton("Add to Home Screen", Modifier.weight(1f), strong = !st.addToToday) { add(false) }
                PushButton("Add to Today View", Modifier.weight(1f), strong = st.addToToday) { add(true) }
            }
        }
    }
}

private fun sizeName(s: Size) = when (s) { Size.S -> "Small"; Size.M -> "Medium"; Size.L -> "Large"; Size.XL -> "Extra large" }

@Composable private fun Source(name: String, on: Boolean, picture: @Composable () -> Unit, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().press(name, radius = 16.dp, onClick = onClick).semantics { selected = on }.background(if (on) LocalInk.current.fill else Color.Transparent, Smooth(16.dp)).heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 7.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(30.dp), Alignment.Center) { picture() }; Words(name, Modifier.weight(1f), weight = if (on) FontWeight.SemiBold else FontWeight.Normal, lines = 1)
    }

/** Size, order in the stack, and what each widget lets you choose. */
@Composable fun WidgetEditor(st: HomeState, activity: HomeActivity) {
    val id = st.widget; val item = id?.let { Home.layout.widget(it) }
    LaunchedEffect(item == null) { if (item == null && st.sheet == Sheet.WIDGET) st.sheet = null }
    if (id == null || item == null) return
    val today = Home.layout.today.any { it.id == id }
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
        Choice(Size.entries.filter { !today || it != Size.XL }.map { it to sizeName(it) }, item.size, Modifier.fillMaxWidth()) { v -> Home.edit { it.resize(id, v, st.side) } }
        if (item.widgets.size > 1) Panel {
            Words("In this stack", Modifier.padding(18.dp, 14.dp, 18.dp, 4.dp), weight = FontWeight.SemiBold)
            for ((i, w) in item.widgets.withIndex()) key(w.id) {
                val name = remember(w.kind) { Widgets.name(w) }
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Words(name, Modifier.weight(1f), lines = 1)
                    if (i > 0) RoundButton(Sign.UP, "Move $name up") { Home.edit { it.stackOrder(id, w.id, i - 1) } }
                    if (i < item.widgets.lastIndex) RoundButton(Sign.LOWER, "Move $name down") { Home.edit { it.stackOrder(id, w.id, i + 1) } }
                    RoundButton(Sign.MINUS, "Remove $name from the stack") { Home.edit { it.unstack(id, w.id) } }
                }
            }
        }
        for (w in item.widgets.distinctBy { if (Widgets.isAndroid(it.kind)) it.id else it.kind }) key(w.id) { when (Own.of(w.kind)) {
            Own.WEATHER -> City()
            Own.PHOTOS -> Panel {
                Words("Photos", Modifier.padding(18.dp, 14.dp, 18.dp, 0.dp), weight = FontWeight.SemiBold)
                Words(if (Photos.files.isEmpty()) "Slate keeps small copies of the pictures you choose." else "${Photos.files.size} chosen, up to ${Photos.MAX}.", Modifier.padding(horizontal = 18.dp), 14.sp, LocalInk.current.soft)
                FlowRow(Modifier.padding(14.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
                    PushButton("Add photos", strong = Photos.files.isEmpty(), sign = Sign.PLUS, enabled = Photos.files.size < Photos.MAX) { st.askPhotos() }
                    if (Photos.files.isNotEmpty()) PushButton("Remove all") { Thread { Photos.clear() }.start() }
                }
            }
            Own.CALENDAR -> if (!Live.calendarAllowed) PushButton("Allow Slate to read your calendar", Modifier.fillMaxWidth(), strong = true) { st.askCalendar() }
            null -> if (remember(w.androidId, Widgets.version) { Widgets.canSetUp(w) }) PushButton("Set up ${Widgets.name(w)}", Modifier.fillMaxWidth(), strong = true) { Widgets.setUp(activity, w) }
            else -> {}
        } }
        PushButton(if (item.widgets.size > 1) "Remove stack" else "Remove widget", Modifier.fillMaxWidth(), sign = Sign.TRASH) { Home.edit { it.remove(id) }; st.sheet = null }
    }
}

@Composable private fun City() = Panel {
    var q by remember { mutableStateOf("") }; val s = Home.settings; var note by remember { mutableStateOf<String?>(null) }
    val found by produceState(emptyList<Place>(), q) {
        value = emptyList(); note = null
        if (q.trim().length > 1) { delay(400); note = "Looking…"; val r = withContext(Dispatchers.IO) { runCatching { Weather.find(q) } }; value = r.getOrDefault(emptyList()); note = if (r.isFailure) "The city list could not be reached" else if (value.isEmpty()) "No city matches “$q”" else null }
    }
    Words("Weather", Modifier.padding(18.dp, 14.dp, 18.dp, 0.dp), weight = FontWeight.SemiBold)
    Words(s.city?.let { "Showing ${it.name}${if (it.area.isEmpty()) "" else ", ${it.area}"}" } ?: "Type the name of your city.", Modifier.padding(horizontal = 18.dp), 14.sp, LocalInk.current.soft)
    Field(q, "Search for a city", Modifier.fillMaxWidth().padding(14.dp, 10.dp), onDone = { found.firstOrNull()?.let { Weather.choose(it); q = "" } }) { q = it.take(60) }
    note?.let { Words(it, Modifier.padding(horizontal = 18.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14.sp, LocalInk.current.soft) }
    Column(Modifier.padding(horizontal = 6.dp)) { for (p in found) MenuRow(p.name + if (p.area.isEmpty()) "" else ", ${p.area}", Sign.PART) { Weather.choose(p); q = "" } }
    Choice(listOf(false to "Celsius", true to "Fahrenheit"), s.fahrenheit, Modifier.fillMaxWidth().padding(14.dp, 6.dp)) { v -> Home.change { it.copy(fahrenheit = v) } }
    Words("Weather data by Open-Meteo.com. It is sent only the place of this city.", Modifier.padding(18.dp, 4.dp, 18.dp, 14.dp), 13.sp, LocalInk.current.soft)
}
