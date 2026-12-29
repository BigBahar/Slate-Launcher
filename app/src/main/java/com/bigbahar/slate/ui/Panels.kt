package com.bigbahar.slate.ui

import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.provider.Settings as Android
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GSize
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import androidx.core.graphics.drawable.toBitmap
import com.bigbahar.slate.*
import com.bigbahar.slate.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 0 to 1 while [open], and keeps the last content on screen while it leaves. */
@Composable private fun <T : Any> Stay(value: T?, springy: Boolean = false, draw: @Composable (T, () -> Float) -> Unit) {
    var last by remember { mutableStateOf(value) }
    val p = remember { Animatable(0f) }
    LaunchedEffect(value) { if (value != null) { last = value; p.animateTo(1f, if (springy && Motion.on) spring(0.84f, 330f) else calm(0.32f)) } else { p.animateTo(0f, calm(0.22f)); last = null } }
    (value ?: last)?.let { draw(it) { p.value } }
}

private fun Modifier.grow(p: () -> Float, from: Rect, to: () -> Rect, motion: Boolean) = graphicsLayer {
    val v = p(); alpha = (v * 1.4f).coerceIn(0f, 1f)
    if (motion) {
        val r = to(); val k = 0.12f + 0.88f * v; scaleX = k; scaleY = k
        if (r.width > 0) transformOrigin = TransformOrigin(((from.center.x - r.left) / r.width).coerceIn(-0.5f, 1.5f), ((from.center.y - r.top) / r.height).coerceIn(-0.5f, 1.5f))
    }
}

// --- folders ---

/** Keeps every touch from what is behind. The home screen's own gestures, which it lies in, still get them. */
private fun Modifier.shield(on: Boolean) = if (on) pointerInput(Unit) { } else this

@Composable fun FolderPanel(st: HomeState, geo: Geo) = Stay(st.folder, true) { id, p ->
    val f = Home.layout.items[id] as? FolderItem
    LaunchedEffect(f == null) { if (f == null && st.folder == id) st.folder = null }
    if (f == null) return@Stay
    val from = remember(id) { st.spots[Spot.OnPage(id)] ?: Rect(Offset(geo.screen.width / 2, geo.screen.height / 2), 1f) }
    val (icon, cw, ch) = tile(geo); val cols = 4; val rows = 3
    // The keyboard would cover a panel in the middle.
    Column(Modifier.fillMaxSize().shield(st.folder != null).grow(p, from, { Rect(Offset.Zero, geo.screen) }, LocalMotion.current).padding(top = if (st.renaming) with(LocalDensity.current) { geo.top.toDp() } + 24.dp else 0.dp), if (st.renaming) Arrangement.Top else Arrangement.Center, Alignment.CenterHorizontally) {
        if (st.renaming) {
            var name by remember { mutableStateOf(f.name) }; val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            // Kept however it ends: Done, a tap beside it, Back or Home.
            DisposableEffect(Unit) { onDispose { if (name.isNotBlank() && name != f.name && Home.layout.items[id] is FolderItem) Home.edit { it.rename(id, name) } } }
            CompositionLocalProvider(LocalInk provides remember { Ink(true) }) { Box(Modifier.clear(24.dp, Color(0x59000000))) { Field(name, "Folder name", Modifier.width(cw * 3).focusRequester(focus), null, 20.sp, ImeAction.Done, plain = true, all = true, onDone = { st.renaming = false }) { name = it.take(40) } } }
        } else Words(f.name, Modifier.press("Rename folder") { st.renaming = true }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp), 30.sp, weight = FontWeight.SemiBold, lines = 1, onWallpaper = true)
        Spacer(Modifier.height(12.dp))
        val apps = f.apps.filter { it in Home.apps }; val pages = apps.chunked(cols * rows); val pager = rememberPagerState { pages.size }
        Column(Modifier.onGloballyPositioned { st.folderRect = it.boundsInRoot() }.glass(48.dp).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalPager(pager, Modifier.size(cw * cols, ch * minOf(rows, (pages.maxOfOrNull { (it.size + cols - 1) / cols } ?: 1).coerceAtLeast(2))), verticalAlignment = Alignment.Top) { n ->
                Column { for (row in pages[n].chunked(cols)) Row { for (a in row) key(a) {
                    Box(Modifier.size(cw, ch).jiggle(st.editing && !st.lifted(Spot.InFolder(id, a)), a.hashCode()), Alignment.TopCenter) { AppTile(st, Spot.InFolder(id, a), icon, true, Modifier.padding(top = 10.dp), onWallpaper = false) }
                } } }
            }
            if (pages.size > 1) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.5.dp)) { for (i in pages.indices) Box(Modifier.size(7.5.dp).background(LocalInk.current.main.copy(alpha = if (i == pager.currentPage) 0.9f else 0.35f), CircleShape)) }
        }
    }
}

/** The size of an icon in an open folder, and of the place it has there. */
@Composable private fun tile(geo: Geo): Triple<Dp, Dp, Dp> { val icon = with(LocalDensity.current) { geo.icon.toDp() }.coerceIn(56.dp, 72.dp); return Triple(icon, icon * 1.85f, icon + 42.dp) }

/** All apps of a group of the App Library, opened the way a folder is. */
@Composable fun GroupPanel(st: HomeState, geo: Geo) {
    val metas = remember(Home.apps) { Home.metas() }; val groups = remember(metas, Home.usage) { Library.groups(metas, Home.usage.opens) }
    Stay(groups.firstOrNull { it.name == st.group }, true) { g, p ->
        val (icon, cw, ch) = tile(geo); val at = rememberLazyGridState(); val rows = (g.apps.size + 3) / 4
        val from = remember(g.name) { st.spots.find("group ${g.name}") ?: Rect(Offset(geo.screen.width / 2, geo.screen.height / 2), 1f) }
        Column(Modifier.fillMaxSize().shield(st.group != null).grow(p, from, { Rect(Offset.Zero, geo.screen) }, LocalMotion.current), Arrangement.Center, Alignment.CenterHorizontally) {
            Words(g.name, Modifier.padding(bottom = 18.dp).semantics { heading() }, 30.sp, weight = FontWeight.SemiBold, lines = 1, onWallpaper = true)
            LazyVerticalGrid(GridCells.Fixed(4), Modifier.glass(48.dp).padding(20.dp).width(cw * 4).height(ch * if (rows > 3) 3.5f else rows.coerceAtLeast(2).toFloat()).fades(at), at) {
                items(g.apps, key = { it }) { a -> Box(Modifier.size(cw, ch), Alignment.TopCenter) { AppTile(st, Spot.InLibrary(a, "open " + g.name), icon, true, Modifier.padding(top = 10.dp), onWallpaper = false) } }
            }
        }
    }
}

// --- hold menu ---

@Composable fun MenuPanel(st: HomeState, geo: Geo) = Stay(st.menu, true) { (s, r), p ->
    val c = LocalContext.current; val d = LocalDensity.current; val app = s.app?.let { Home.apps[it] }
    val folder = (s as? Spot.OnPage)?.let { Home.layout.items[it.id] as? FolderItem }
    val widget = st.widgetOf(s)
    val shortcuts by produceState(emptyList<Pair<ShortcutInfo, ImageBitmap?>>(), s) { if (app != null) value = withContext(Dispatchers.IO) { Find.shortcuts(app).take(4).map { it to picture(it) } } }
    var height by remember(s) { mutableFloatStateOf(0f) }
    fun done(f: () -> Unit) { st.menu = null; f() }
    // absolute places are measured from the left, in right-to-left languages too
    // What is behind only gets darker. The held icon keeps its light.
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.22f * p().coerceIn(0f, 1f)) }.then(if (st.menu != null) Modifier.catchTaps { st.menu = null } else Modifier), AbsoluteAlignment.TopLeft) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.offset { IntOffset(r.left.toInt(), r.top.toInt()) }.graphicsLayer { alpha = p().coerceIn(0f, 1f); val k = 1 + (if (widget != null) 0.03f else 0.15f) * p(); scaleX = k; scaleY = k }) {
                val size = with(d) { r.width.toDp() }
                if (widget != null) WidgetFace(st.front(widget), size, with(d) { r.height.toDp() }, still = true) else if (folder != null) FolderPicture(folder, size) else s.app?.let { AppPicture(it, size) }
            }
        }
        val gap = (if (widget != null) 16 else 18) * geo.density; val rtl = LocalLayoutDirection.current
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.offset {
                val w = 276.dp.toPx(); val h = height
                // Beside a widget that leaves no room above or below it.
                val beside = widget != null && r.bottom + gap + h >= geo.screen.height - geo.bottom - gap && r.top - gap - h < geo.top + gap
                val x = (if (beside) (if (r.right + gap + w < geo.screen.width - gap) r.right + gap else r.left - gap - w) else if (r.center.x < geo.screen.width / 2) r.left else r.right - w).coerceIn(gap, geo.screen.width - w - gap)
                val y = if (beside) r.center.y - h / 2 else if (r.bottom + gap + h < geo.screen.height - geo.bottom - gap) r.bottom + gap else (r.top - gap - h).coerceAtLeast(geo.top + gap)
                IntOffset(x.toInt(), y.toInt())
            }) {
                CompositionLocalProvider(LocalLayoutDirection provides rtl) {
                    Column(Modifier.width(276.dp).onGloballyPositioned { height = it.size.height.toFloat() }.graphicsLayer {
                        val v = p(); alpha = (v * 1.6f).coerceIn(0f, 1f); val k = 0.25f + 0.75f * v; scaleX = k; scaleY = k; transformOrigin = TransformOrigin(if (r.center.x < geo.screen.width / 2) 0.1f else 0.9f, if (r.center.y < geo.screen.height / 2) 0f else 1f)
                    }.glass(27.dp).catchTaps().padding(vertical = 6.dp)) {
                        if (widget != null) Sizes(widget, st)
                        for ((sc, pic) in shortcuts) MenuRow(Find.name(sc), null, leading = { if (pic != null) Image(pic, null, Modifier.size(24.dp).clip(CircleShape)) else Spacer(Modifier.size(24.dp)) }) { done { Find.start(sc); app?.let { Home.opened(it.key) } } }
                        if (shortcuts.isNotEmpty()) Rule()
                        if (folder != null) MenuRow("Rename", Sign.F_BRUSH) { done { st.folder = folder.id; st.renaming = true } }
                        if (widget != null) MenuRow(if (widget.widgets.size > 1) "Edit Stack" else "Edit Widget", Sign.GEAR) { done { st.editWidget(widget.id) } }
                        if (s !is Spot.InToday) MenuRow("Edit Home Screen", Sign.HOME) { done { st.editing = true } }
                        if (app != null) MenuRow("App Info", Sign.INFO) { done { Find.info(app) } }
                        if (s !is Spot.InLibrary && s !is Spot.Recent) Rule()
                        when (s) {
                            is Spot.OnPage -> MenuRow(if (folder != null) "Remove Folder" else if (widget != null) (if (widget.widgets.size > 1) "Remove Stack" else "Remove Widget") else "Remove from Home Screen", Sign.MINUS, danger = true) { done { st.away(s.id) { it.remove(s.id) } } }
                            is Spot.InToday -> {
                                val i = Home.layout.today.indexOfFirst { it.id == s.id }
                                if (i > 0) MenuRow("Move Up", Sign.UP) { done { Home.edit { it.moveToday(s.id, i - 1) } } }
                                if (i in 0 until Home.layout.today.lastIndex) MenuRow("Move Down", Sign.LOWER) { done { Home.edit { it.moveToday(s.id, i + 1) } } }
                                MenuRow(if ((widget?.widgets?.size ?: 0) > 1) "Remove Stack" else "Remove Widget", Sign.MINUS, danger = true) { done { Home.edit { it.remove(s.id) } } }
                            }
                            is Spot.InDock -> MenuRow("Remove from Dock", Sign.MINUS, danger = true) { done { st.away("dock ${s.app}") { it.undock(s.app) } } }
                            is Spot.InFolder -> MenuRow("Remove from Folder", Sign.MINUS, danger = true) { done { Home.edit { it.addApp(s.app) } } }
                            is Spot.InLibrary, is Spot.Recent -> if (!Home.layout.hasApp(s.app!!)) MenuRow("Add to Home Screen", Sign.PLUS) { done { Home.edit { it.addApp(s.app!!) } } }
                            else -> {}
                        }
                        if (app != null && Find.canUninstall(app)) MenuRow("Uninstall", Sign.TRASH, danger = true) {
                            done { c.startActivity(Find.uninstall(app)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable fun Rule() = Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).height(1.dp).background(LocalInk.current.line))

/** The sizes a widget can have, each drawn as its shape. */
@Composable private fun Sizes(w: WidgetItem, st: HomeState) {
    val ink = LocalInk.current; val today = Home.layout.today.any { it.id == w.id }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).selectableGroup(), Arrangement.SpaceAround) { for (z in Size.entries.filter { !today || it != Size.XL }) {
        val on = z == w.size; val c = if (on) ink.main else ink.soft.copy(alpha = 0.75f)
        Box(Modifier.size(52.dp, 48.dp).press(sizeName(z), radius = 14.dp, role = Role.RadioButton) { Home.edit { it.resize(w.id, z, st.side) }; st.menu = null }.semantics { contentDescription = sizeName(z); selected = on }, Alignment.Center) {
            val (a, b) = when (z) { Size.S -> 15 to 15; Size.M -> 32 to 15; Size.L -> 26 to 26; Size.XL -> 40 to 22 }
            Box(Modifier.size(a.dp, b.dp).then(if (on) Modifier.background(c, Smooth(4.dp)) else Modifier.border(1.75.dp, c, Smooth(4.dp))))
        }
    } }
    Rule()
}

private fun picture(s: ShortcutInfo): ImageBitmap? = runCatching { Home.app.getSystemService(LauncherApps::class.java).getShortcutIconDrawable(s, 320)?.toBitmap(72, 72)?.asImageBitmap() }.getOrNull()

// --- App Library ---

@Composable fun LibraryPage(st: HomeState, geo: Geo) {
    val d = LocalDensity.current; var query by remember { mutableStateOf("") }; val wide = with(d) { geo.screen.width.toDp() }
    val metas = remember(Home.apps) { Home.metas() }; val groups = remember(metas, Home.usage) { Library.groups(metas, Home.usage.opens) }
    LaunchedEffect(st.finding) { if (!st.finding) { query = ""; st.unfocus() } }
    val n = if (geo.side == Side.LAND) 4 else 3; val gap = 38.dp; val pod = minOf(162.dp, (wide - 48.dp - gap * (n - 1)) / n)
    Column(Modifier.fillMaxSize().padding(top = with(d) { geo.top.toDp() } + 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.padding(horizontal = 24.dp).width(343.dp).clear(24.dp, Color(0x38000000))) {
            // White on the clear glass, whatever the theme, like the names under the groups.
            CompositionLocalProvider(LocalInk provides remember { Ink(true) }) {
                Field(query, "App Library", Modifier.fillMaxWidth(), plain = true, middle = true, onFocus = { if (it) st.finding = true }, onDone = { Search.apps(query, metas, Home.usage.opens).firstOrNull()?.let { st.unfocus(); Home.open(st.context, it.key) } }) { query = it }
                if (st.finding && query.isEmpty()) Box(Modifier.align(Alignment.CenterEnd).size(48.dp).press(radius = 24.dp) { st.finding = false }.semantics { contentDescription = "Close search" }, Alignment.Center) { Icon(Sign.CLOSE, Color.White, 17.dp) }
            }
        }
        Spacer(Modifier.height(22.dp))
        val hits = if (query.isBlank()) emptyList() else Search.apps(query, metas, Home.usage.opens)
        when {
            query.isNotBlank() && hits.isEmpty() -> Words("No app matches “$query”", Modifier.padding(top = 40.dp), 17.sp, onWallpaper = true)
            st.finding -> Alphabet(st, if (query.isBlank()) Library.alphabet(metas) else listOf(' ' to hits))
            else -> { val at = rememberLazyGridState(); LazyVerticalGrid(GridCells.Fixed(n), Modifier.width(pod * n + gap * (n - 1)).fillMaxHeight().fades(at), at, contentPadding = PaddingValues(top = 8.dp, bottom = 48.dp), horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                items(groups, key = { it.name }) { g -> GroupTile(st, g, pod) }
            } }
        }
    }
}

/** Three big icons open their app; the fourth corner opens the whole group. */
@Composable private fun GroupTile(st: HomeState, g: Group, pod: Dp) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    DisposableEffect(g.name) { onDispose { st.spots.forget("group ${g.name}") } }
    Box(Modifier.size(pod).onGloballyPositioned { st.spots.mark("group ${g.name}", it) }.clear(32.dp).padding(12.dp)) {
        val gap = 13.dp; val size = (pod - 24.dp - gap) / 2; val whole = g.apps.size <= 4
        for ((i, a) in g.apps.take(if (whole) 4 else 3).withIndex()) key(a) { AppTile(st, Spot.InLibrary(a, g.name), size, false, Modifier.offset((size + gap) * (i % 2), (size + gap) * (i / 2))) }
        if (!whole) Box(Modifier.offset(size + gap, size + gap).size(size).press(radius = 18.dp) { st.group = g.name }.semantics { contentDescription = "Show all ${g.name}" }) {
            val s = (size - 7.dp) / 2; for ((i, a) in g.apps.drop(3).take(4).withIndex()) AppPicture(a, s, Modifier.offset((s + 7.dp) * (i % 2), (s + 7.dp) * (i / 2)))
        }
    }
    Words(g.name, Modifier.padding(top = 6.dp), 12.5.sp, weight = FontWeight.Medium, lines = 1, onWallpaper = true)
}

/** Every app in one list, or those that match. */
@Composable private fun Alphabet(st: HomeState, parts: List<Pair<Char, List<AppMeta>>>) {
    val at = androidx.compose.foundation.lazy.rememberLazyListState(); val line = Color(0x33FFFFFF)
    LazyColumn(Modifier.widthIn(max = 520.dp).fillMaxHeight().imePadding().padding(horizontal = 24.dp).fades(at), at, contentPadding = PaddingValues(bottom = 40.dp)) {
        for ((c, apps) in parts) {
            if (c != ' ') item(key = "$c") { Words("$c", Modifier.padding(start = 6.dp, top = 14.dp, bottom = 4.dp).semantics { heading() }, 14.sp, weight = FontWeight.SemiBold, onWallpaper = true) }
            items(apps, key = { it.key }) { a ->
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).drawBehind { drawRect(line, Offset(58.dp.toPx(), 0f), GSize(size.width - 58.dp.toPx(), 0.5.dp.toPx())) }.press("Open", radius = 14.dp) { st.unfocus(); Home.open(st.context, a.key) }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { AppPicture(a.key, 44.dp); Words(a.label, size = 16.sp, lines = 1, onWallpaper = true) }
            }
        }
    }
}

// --- search ---

@Composable fun SearchPanel(st: HomeState, geo: Geo, activity: HomeActivity) {
    if (!st.searching && st.pull.value <= 0.01f) return
    val d = LocalDensity.current; val ink = LocalInk.current; var q by remember { mutableStateOf("") }; val focus = remember { FocusRequester() }
    var allowed by remember { mutableStateOf(activity.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == 0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(st.searching) { if (st.searching) focus.requestFocus() }
    val metas = Home.metas(); val apps = remember(q, Home.apps, Home.usage) { if (q.isBlank()) Library.groups(metas, Home.usage.opens).first().apps + Home.usage.recent else Search.apps(q, metas, Home.usage.opens).map { it.key } }.distinct().take(8)
    val sum = remember(q) { Search.sum(q) }; val settings = remember(q) { Find.settings(q) }
    val every by produceState(emptyList<ShortcutInfo>()) { value = withContext(Dispatchers.IO) { Find.shortcuts() } }
    val inApps by produceState(emptyList<Pair<ShortcutInfo, ImageBitmap?>>(), q, every) { value = withContext(Dispatchers.IO) { Find.shortcuts(q, every).map { it to picture(it) } } }
    val people by produceState(emptyList<Pair<String, Uri>>(), q, allowed) { value = if (allowed && q.length > 1) { delay(120); withContext(Dispatchers.IO) { Find.contacts(activity, q) } } else emptyList() }
    fun go(i: Intent) { runCatching { activity.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onSuccess { st.closeSearch() }.onFailure { android.widget.Toast.makeText(activity, "Nothing on this tablet can open that", android.widget.Toast.LENGTH_SHORT).show() } }
    fun open(k: String) { if (Home.open(activity, k)) st.closeSearch() }
    fun web() = go(Find.web(activity, q))
    Box(Modifier.fillMaxSize().then(if (st.searching) Modifier.catchTaps { st.closeSearch() } else Modifier).imePadding(), Alignment.TopCenter) {
        Column(Modifier.padding(top = with(d) { geo.top.toDp() } + 36.dp, start = 24.dp, end = 24.dp, bottom = 16.dp).widthIn(max = 500.dp).fillMaxWidth().graphicsLayer { val v = st.pull.value; alpha = v.coerceIn(0f, 1f); translationY = (v - 1) * 60.dp.toPx() }
            .glass(30.dp).catchTaps().padding(6.dp)) {
            Field(q, "Search", Modifier.fillMaxWidth().focusRequester(focus), size = 19.sp, plain = true, action = ImeAction.Go, onDone = { if (sum == null) apps.firstOrNull()?.takeIf { q.isNotBlank() }?.let(::open) ?: if (q.isNotBlank()) web() else Unit }) { q = it }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
                if (sum != null) Row(Modifier.padding(horizontal = 10.dp, vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Icon(Sign.SUM, ink.soft); Words(sum, size = 30.sp, weight = FontWeight.SemiBold) }
                if (apps.isNotEmpty()) {
                    Heading(if (q.isBlank()) "Suggestions" else "Apps")
                    for (row in apps.chunked(4)) Row(Modifier.fillMaxWidth()) {
                        for (a in row) Column(Modifier.weight(1f).press("Open") { open(a) }.padding(vertical = 8.dp).semantics(true) { contentDescription = Home.apps[a]?.label ?: "" }, horizontalAlignment = Alignment.CenterHorizontally) { AppPicture(a, 60.dp); Words(Home.apps[a]?.label ?: "", Modifier.padding(top = 5.dp).clearAndSetSemantics { }, 12.5.sp, lines = 1) }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (inApps.isNotEmpty()) {
                    Heading("In apps")
                    for ((sc, pic) in inApps) MenuRow(Home.apps.values.firstOrNull { it.meta.pkg == sc.`package` }?.let { "${Find.name(sc)} · ${it.label}" } ?: Find.name(sc), null, leading = { if (pic != null) Image(pic, null, Modifier.size(24.dp).clip(CircleShape)) else Spacer(Modifier.size(24.dp)) }) { if (Find.start(sc)) st.closeSearch() }
                }
                if (people.isNotEmpty()) { Heading("Contacts"); for ((n, u) in people) MenuRow(n, Sign.PERSON) { go(Intent(Intent.ACTION_VIEW, u)) } }
                if (settings.isNotEmpty() || Search.rank(q, "Slate Settings") != null) { Heading("Settings"); for (s in settings) MenuRow(s.name, Sign.GEAR) { go(Intent(s.action)) }; if (Search.rank(q, "Slate Settings") != null) MenuRow("Slate Settings", Sign.GEAR) { st.closeSearch(); st.sheet = Sheet.SETTINGS } }
                if (q.isNotBlank()) { Heading("More"); MenuRow("Search the web for “$q”", Sign.WEB) { web() }; if (!allowed) MenuRow("Search contacts too", Sign.PERSON) { ask.launch(android.Manifest.permission.READ_CONTACTS) } }
            }
        }
    }
}

@Composable private fun Heading(t: String) = Words(t, Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp).semantics { heading() }, 13.5.sp, LocalInk.current.soft, FontWeight.SemiBold)

// --- sheets ---

/** Scrolls, and fades out where there is more instead of cutting it off. */
@Composable internal fun Modifier.scrolls(): Modifier = rememberScrollState().let { fades(it).verticalScroll(it) }
private fun Modifier.fades(s: ScrollableState) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent(); val e = 30.dp.toPx()
    if (s.canScrollBackward) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, e), size = GSize(size.width, e), blendMode = BlendMode.DstIn)
    if (s.canScrollForward) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - e, size.height), Offset(0f, size.height - e), GSize(size.width, e), blendMode = BlendMode.DstIn)
}

@Composable fun Sheets(st: HomeState, geo: Geo, activity: HomeActivity) = Stay(st.sheet) { sheet, p ->
    val low = sheet == Sheet.CUSTOMIZE
    if (sheet == Sheet.PICK_COLOUR) return@Stay ColourPicker(st, geo)
    if (sheet == Sheet.PAGES) return@Stay Pages(st, geo, p)
    val d = LocalDensity.current; val ink = LocalInk.current
    Box(Modifier.fillMaxSize().then(if (st.sheet != null) Modifier.catchTaps { st.sheet = null } else Modifier), if (low) Alignment.BottomCenter else Alignment.Center) {
        val m = LocalMotion.current
        Column(Modifier.padding(horizontal = 24.dp, vertical = if (low) 10.dp else 20.dp).padding(bottom = with(d) { if (low) (geo.screen.height - geo.dockTop).toDp() else geo.bottom.toDp() }, top = with(d) { geo.top.toDp() }).widthIn(max = if (sheet == Sheet.WIDGETS) 940.dp else if (low) 530.dp else 580.dp).fillMaxWidth()
            .graphicsLayer { val v = p(); alpha = v; if (m) translationY = (1 - v) * 90.dp.toPx() }.then(if (low) Modifier.glass(38.dp) else Modifier.shadow(24.dp, Smooth(38.dp)).background(ink.solid, Smooth(38.dp))).catchTaps().padding(18.dp)) {
            Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), Alignment.Center) {
                Words(when (sheet) { Sheet.CUSTOMIZE -> "Customize"; Sheet.WELCOME -> "Welcome to Slate"; Sheet.WIDGETS -> "Add Widget"; Sheet.WIDGET -> st.widget?.let { Home.layout.widget(it) }?.let { if (it.widgets.size > 1) "Edit Stack" else "Edit " + Widgets.name(it.widgets[0]) } ?: "Edit Widget"; else -> "Slate Settings" }, Modifier.padding(horizontal = 56.dp).semantics { heading() }, 17.sp, weight = FontWeight.SemiBold, lines = 1)
                RoundButton(Sign.CLOSE, "Close", Modifier.align(Alignment.CenterEnd)) { st.sheet = null }
            }
            when (sheet) { Sheet.CUSTOMIZE -> Customize(st); Sheet.WELCOME -> Welcome(st, activity); Sheet.WIDGETS -> WidgetGallery(st, geo, activity); Sheet.WIDGET -> WidgetEditor(st, activity); else -> SettingsList(st, activity) }
        }
    }
}

@Composable private fun Customize(st: HomeState) {
    val s = Home.settings; val dark = LocalInk.current.dark; val sample = (Home.layout.dock.firstOrNull { it in Home.apps } ?: Home.apps.keys.firstOrNull())
    Column(Modifier.scrolls(), Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            for ((l, n) in listOf(Look.DEFAULT to "Default", Look.DARK to "Dark", Look.CLEAR to "Clear", Look.TINTED to "Tinted")) {
                val on = s.look == l; val ink = LocalInk.current
                Column(Modifier.weight(1f).press(n, radius = 20.dp, role = Role.RadioButton) { Home.change { it.copy(look = l) } }.semantics { selected = on }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    // Clear glass needs something behind it to be seen.
                    if (sample != null) AppPicture(sample, 68.dp, if (l == Look.CLEAR) Modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF6E6FB5), Color(0xFFC98BA8))), Smooth(68.dp * ICON_CORNER)) else Modifier, style = Icons.Style(l, dark, if (l == Look.TINTED) android.graphics.Color.HSVToColor(floatArrayOf(s.tintHue, s.tintSaturation, 1f)) else 0))
                    Words(n, Modifier.padding(top = 8.dp).background(if (on) ink.main else Color.Transparent, CircleShape).padding(horizontal = 12.dp, vertical = 3.dp), 14.sp, if (on) (if (ink.dark) Color.Black else Color.White) else ink.main, FontWeight.Medium, 1)
                }
            }
        }
        Choice(listOf(Tone.AUTO to "Auto", Tone.LIGHT to "Light", Tone.DARK to "Dark"), s.tone, Modifier.fillMaxWidth()) { t -> Home.change { it.copy(tone = t) } }
        if (s.look == Look.TINTED) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                ColourSlider("Colour", s.tintHue / 360, (0..6).map { Color.hsv(it * 60f % 360, 0.75f, 0.95f) }) { v -> Home.change { it.copy(tintHue = v * 359.9f) } }
                ColourSlider("Strength", s.tintSaturation, listOf(Color.hsv(s.tintHue, 0f, 0.95f), Color.hsv(s.tintHue, 1f, 0.95f))) { v -> Home.change { it.copy(tintSaturation = v) } }
            }
            RoundButton(Sign.PIPETTE, "Pick a colour from the wallpaper") { st.sheet = Sheet.PICK_COLOUR }
        }
        SwitchRow("Large app icons", "Hides app names", s.largeIcons) { v -> Home.change { it.copy(largeIcons = v) } }
    }
}

/** Touch anywhere on the wallpaper to take its colour for the icons. */
@Composable private fun ColourPicker(st: HomeState, geo: Geo) {
    val pic = Wallpaper.now?.sharp ?: return; var at by remember { mutableStateOf(Offset(geo.screen.width / 2, geo.screen.height / 2)) }; var colour by remember { mutableStateOf(Color.White) }
    fun read(p: Offset) {
        at = p; val k = maxOf(geo.screen.width / pic.width, geo.screen.height / pic.height)
        val x = ((p.x - geo.screen.width / 2) / k + pic.width / 2).toInt().coerceIn(0, pic.width - 1); val y = ((p.y - geo.screen.height / 2) / k + pic.height / 2).toInt().coerceIn(0, pic.height - 1)
        colour = Color(pic.getPixel(x, y))
    }
    LaunchedEffect(Unit) { read(at) }
    Box(Modifier.fillMaxSize().pointerInput(geo) { awaitEachGesture {
        val f = awaitFirstDown(); read(f.position)
        while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == f.id } ?: break; read(c.position); c.consume(); if (!c.pressed) {
            val h = FloatArray(3); android.graphics.Color.colorToHSV(colour.toArgb(), h); Home.change { it.copy(tintHue = h[0].coerceAtMost(359.9f), tintSaturation = h[1]) }; st.sheet = Sheet.CUSTOMIZE; break
        } }
    } }) {
        Image(remember(pic) { pic.asImageBitmap() }, "Wallpaper. Touch a colour", Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Box(Modifier.fillMaxSize()) { Box(Modifier.offset { IntOffset((at.x - 48.dp.toPx()).toInt(), (at.y - 120.dp.toPx()).toInt()) }.size(96.dp).background(colour, CircleShape).border(4.dp, Color.White, CircleShape)) } }
        Words("Drag to a colour and let go", Modifier.align(Alignment.BottomCenter).padding(bottom = 60.dp).glass(22.dp).padding(horizontal = 20.dp, vertical = 11.dp), 16.sp, weight = FontWeight.Medium)
    }
}

/** The pages themselves, made small, on the wallpaper. */
@Composable private fun Pages(st: HomeState, geo: Geo, p: () -> Float) {
    val l = Home.layout; val d = LocalDensity.current; val n = l.pages(st.side); val hidden = l.hidden(st.side); val sw = with(d) { geo.screen.width.toDp() }; val sh = with(d) { geo.screen.height.toDp() }
    val w = if (geo.side == Side.LAND) minOf(340.dp, sw * 0.29f) else minOf(236.dp, sw * 0.33f); val k = w / sw; val h = sh * k; val gap = 44.dp
    val cols = n.coerceIn(1, ((sw - 60.dp + gap) / (w + gap)).toInt().coerceAtLeast(1)); val motion = LocalMotion.current
    Box(Modifier.fillMaxSize().catchTaps { st.sheet = null }.graphicsLayer { alpha = p(); if (motion) { val s = 1.08f - 0.08f * p(); scaleX = s; scaleY = s } }.semantics { paneTitle = "Edit Pages" }, Alignment.Center) {
        LazyVerticalGrid(GridCells.Fixed(cols), Modifier.width(w * cols + gap * (cols - 1)), contentPadding = PaddingValues(vertical = 90.dp), horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(26.dp)) {
            items(n, key = { it }) { i ->
                val off = i in hidden
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(w, h).clip(Smooth(20.dp)).alpha(if (off) 0.45f else 1f).clearAndSetSemantics { contentDescription = "Page ${i + 1}" }) {
                        Wallpaper.now?.let { Image(remember(it) { it.clear.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { for (id in l.onPage(st.side, i)) key(id) {
                            val at = l.positions(st.side).getValue(id); val (cw, ch) = l.span(id, st.side); val item = l.items[id]
                            val r = if (item is WidgetItem) geo.widgetRect(at, cw, ch) else geo.iconRect(at); val rw = with(d) { r.width.toDp() }; val rh = with(d) { r.height.toDp() }
                            Box(Modifier.offset(with(d) { r.left.toDp() } * k, with(d) { r.top.toDp() } * k).size(rw * k, rh * k), Alignment.Center) { when (item) {
                                is AppItem -> AppPicture(item.app, rw * k)
                                is FolderItem -> FolderPicture(item, rw * k)
                                is WidgetItem -> Box(Modifier.requiredSize(rw, rh).graphicsLayer { scaleX = k; scaleY = k }) { WidgetFace(st.front(item), rw, rh, still = true) }
                                null -> {}
                            } }
                        } }
                        Box(Modifier.align(Alignment.TopCenter).offset(y = with(d) { geo.dockTop.toDp() } * k).size(w * 0.6f, with(d) { geo.dockHeight.toDp() } * k).background(Color(0x47FFFFFF), Smooth(11.dp)))
                    }
                    Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                        if (i > 0) WallButton(Sign.BACK, "Move page ${i + 1} earlier") { Home.edit { it.movePage(st.side, i, i - 1) } } else Spacer(Modifier.size(48.dp))
                        val can = off || st.pages.size > 1 // one page always stays
                        Box(Modifier.size(48.dp).press(if (off) "Show" else "Hide", can, 24.dp, Role.Checkbox) { Home.edit { it.hidePage(st.side, i, !off) } }.semantics { contentDescription = "Show page ${i + 1}"; toggleableState = androidx.compose.ui.state.ToggleableState(!off) }, Alignment.Center) {
                            Box(Modifier.size(28.dp).then(if (off) Modifier.border(1.5.dp, Color.White, CircleShape) else Modifier.background(Color.White, CircleShape)), Alignment.Center) { if (!off) Icon(Sign.CHECK, Color(0xFF1C1C1E), 17.dp) }
                        }
                        if (i < n - 1) WallButton(Sign.NEXT, "Move page ${i + 1} later") { Home.edit { it.movePage(st.side, i, i + 1) } } else Spacer(Modifier.size(48.dp))
                    }
                }
            }
        }
        Words("Hidden pages keep their apps", Modifier.align(Alignment.TopCenter).padding(top = with(d) { geo.top.toDp() } + 18.dp), 15.sp, weight = FontWeight.Medium, onWallpaper = true)
        Box(Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = maxOf(with(d) { geo.top.toDp() } - 24.dp, 4.dp))) { Pill(Sign.CHECK, "Done") { st.sheet = null } }
    }
}

@Composable private fun WallButton(sign: Sign, label: String, onClick: () -> Unit) = Box(Modifier.size(48.dp).press(radius = 24.dp, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) { Box(Modifier.size(34.dp).background(Color(0x3DFFFFFF), CircleShape), Alignment.Center) { Icon(sign, Color.White, 17.dp) } }

@Composable private fun SettingsList(st: HomeState, activity: HomeActivity) {
    returns() // the default home may have changed meanwhile
    val s = Home.settings; val u = Updater.state; val scope = rememberCoroutineScope(); var note by remember { mutableStateOf<String?>(null) }; var rooted by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) scope.launch { note = "Setting wallpaper…"; note = withContext(Dispatchers.IO) { runCatching { Wallpaper.set(uri) }.fold({ null }, { "That picture could not be opened" }) } } }
    Column(Modifier.scrolls(), Arrangement.spacedBy(14.dp)) {
        if (!isHome(activity)) Panel { Words("Slate is not your home app yet", Modifier.padding(18.dp, 14.dp, 18.dp, 4.dp), weight = FontWeight.SemiBold); Words("Choose Slate so the Home gesture opens it.", Modifier.padding(horizontal = 18.dp), 14.sp, LocalInk.current.soft); PushButton("Choose home app", Modifier.padding(14.dp), true) { activity.startActivity(Intent(Android.ACTION_HOME_SETTINGS)) } }
        Panel {
            Words("Appearance", Modifier.padding(18.dp, 14.dp, 18.dp, 0.dp), weight = FontWeight.SemiBold)
            Words("Auto follows the tablet’s dark mode. In the dark, Slate’s wallpaper is dark too, and your own is dimmed.", Modifier.padding(horizontal = 18.dp), 14.sp, LocalInk.current.soft)
            Choice(listOf(Tone.AUTO to "Auto", Tone.LIGHT to "Light", Tone.DARK to "Dark"), s.tone, Modifier.fillMaxWidth().padding(14.dp)) { t -> Home.change { it.copy(tone = t) } }
        }
        Panel {
            Words("Wallpaper", Modifier.padding(18.dp, 14.dp, 18.dp, 0.dp), weight = FontWeight.SemiBold)
            if (note != null) Words(note!!, Modifier.padding(horizontal = 18.dp), 14.sp, LocalInk.current.soft)
            FlowRow(Modifier.padding(14.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(10.dp)) {
                PushButton("Choose picture", sign = Sign.PICTURE) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                PushButton("Use Slate’s own") { scope.launch { withContext(Dispatchers.IO) { Wallpaper.reset() } } }
                PushButton("Customize icons", sign = Sign.BRUSH) { st.sheet = Sheet.CUSTOMIZE }
            }
        }
        Panel {
            SwitchRow("Recent apps in the Dock", null, s.dockRecents, first = true) { v -> Home.change { it.copy(dockRecents = v) } }
            SwitchRow("App Library in the Dock", null, s.dockLibrary) { v -> Home.change { it.copy(dockLibrary = v) } }
            if (SystemLayer.now != null) {
                SwitchRow("Dock inside other apps", "Swipe up from just above the bottom edge", s.appDock) { v -> Home.change { it.copy(appDock = v) } }
                SwitchRow("Control Center", "Swipe down from the top right corner", s.controlCenter) { v -> Home.change { it.copy(controlCenter = v) } }
                SwitchRow("Slate’s status bar", "Time, date, Wi-Fi and battery on the home screen. Swipe down from it for notifications", s.statusBar) { v -> Home.change { it.copy(statusBar = v) } }
                SwitchRow("Slate’s lock screen", if (s.lockScreen && !Badges.allowed) "To see music and notifications there, choose Allow beside Notification counts below" else "Clock, music and notifications. Swipe up, then your PIN or fingerprint as always", s.lockScreen) { v -> Home.change { it.copy(lockScreen = v) } }
                if (s.lockScreen && Badges.allowed) SwitchRow("Show what notifications say", "Anyone who picks up the tablet can read them. Off: only the app and how many", s.lockPreviews) { v -> Home.change { it.copy(lockPreviews = v) } }
            } else Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 18.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Words("Control Center, lock screen, and the Dock inside other apps"); Words("Turn on Slate over other apps under Installed apps. If it is grey: App info, the menu at the top, Allow restricted settings", size = 13.sp, color = LocalInk.current.soft) }
                PushButton("Allow") { scope.launch { if (!s.root || !withContext(Dispatchers.IO) { Root.allowLayer() }) activity.startActivity(Intent(Android.ACTION_ACCESSIBILITY_SETTINGS)) } }
            }
            SwitchRow("Use root", rooted ?: "Control Center can then switch Wi-Fi, Bluetooth, flight mode and dark mode itself", s.root) { v ->
                if (!v) { rooted = null; Home.change { it.copy(root = false) } } else scope.launch {
                    rooted = "Asking for root…"; val ok = withContext(Dispatchers.IO) { Root.run(":") }
                    rooted = if (ok) null else "No root. Allow Slate in the KernelSU, Magisk or APatch app, then try again"; Home.change { it.copy(root = ok) }
                }
            }
            if (Badges.allowed) SwitchRow("Notification counts on icons", null, s.badges) { v -> Home.change { it.copy(badges = v) } }
            else Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 18.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Words("Notification counts on icons"); Words("If the switch is grey: App info, the menu at the top, Allow restricted settings", size = 13.sp, color = LocalInk.current.soft) }
                PushButton("Allow") { runCatching { activity.startActivity(Intent(Android.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Android.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, Badges.component.flattenToString())) }.onFailure { activity.startActivity(Intent(Android.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
            }
            SwitchRow("Add new apps to the Home Screen", "Off: they appear only in the App Library", s.newAppsHome) { v -> Home.change { it.copy(newAppsHome = v) } }
            SwitchRow("Reduce transparency", "Solid panels, easier to read", s.solidGlass) { v -> Home.change { it.copy(solidGlass = v) } }
        }
        Panel {
            Words("Slate ${Updater.installedName}", Modifier.padding(18.dp, 14.dp, 18.dp, 0.dp), weight = FontWeight.SemiBold)
            Words(u.note, Modifier.padding(horizontal = 18.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14.sp, LocalInk.current.soft)
            FlowRow(Modifier.padding(14.dp), Arrangement.spacedBy(10.dp)) {
                if (u.waiting != null) PushButton("Install ${u.waiting}", strong = true, sign = Sign.DOWN, enabled = !u.busy) { scope.launch(Dispatchers.IO) { Updater.check(install = true) } }
                PushButton("Check for updates", enabled = !u.busy) { scope.launch(Dispatchers.IO) { Updater.check(install = false) } }
            }
            SwitchRow("Install updates by itself", "While the screen is off", s.autoUpdate) { v -> Home.change { it.copy(autoUpdate = v) } }
        }
        if (isHome(activity)) PushButton("Go back to another home app", Modifier.fillMaxWidth()) { activity.startActivity(Intent(Android.ACTION_HOME_SETTINGS)) }
    }
}

/** Counts up each time the person comes back from an Android settings page, so its answer is read again. */
@Composable private fun returns(): Int {
    var n by remember { mutableIntStateOf(0) }; val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) n++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    return n
}

@Composable private fun Welcome(st: HomeState, activity: HomeActivity) {
    val back = returns(); val home = remember(back) { isHome(activity) }; val installs = remember(back) { activity.packageManager.canRequestPackageInstalls() }
    val scope = rememberCoroutineScope(); var note by remember { mutableStateOf("Or keep the one Slate comes with.") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) scope.launch { note = "Setting wallpaper…"; note = withContext(Dispatchers.IO) { runCatching { Wallpaper.set(uri) }.fold({ "Wallpaper set." }, { "That picture could not be opened." }) } } }
    Column(Modifier.scrolls(), Arrangement.spacedBy(12.dp)) {
        Step("Make Slate your home screen", "Choose Slate, then Always. You can change back in Slate Settings.", home, "Choose") { activity.startActivity(Intent(Android.ACTION_HOME_SETTINGS)) }
        Step("Let Slate update itself", "Android asks for this once.", installs, "Allow") { activity.startActivity(Intent(Android.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))) }
        Step("Pick a wallpaper", note, false, "Choose") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        Words("If Samsung’s taskbar shows under the Dock, turn it off in Settings, Display, Taskbar.", Modifier.padding(horizontal = 8.dp), 14.sp, LocalInk.current.soft)
        PushButton("Start", Modifier.fillMaxWidth(), true) { Home.change { it.copy(welcomed = true) }; st.sheet = null }
    }
}

@Composable private fun Step(title: String, note: String, done: Boolean, action: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().background(LocalInk.current.group, Smooth(26.dp)).padding(18.dp, 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Words(title, weight = FontWeight.SemiBold); Words(note, size = 14.sp, color = LocalInk.current.soft) }
    if (done) Box(Modifier.size(48.dp).semantics { contentDescription = "Done" }, Alignment.Center) { Icon(Sign.CHECK, LocalInk.current.accent) } else PushButton(action, onClick = onClick)
}

@Composable fun Panel(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().background(LocalInk.current.group, Smooth(26.dp)), content = content)
