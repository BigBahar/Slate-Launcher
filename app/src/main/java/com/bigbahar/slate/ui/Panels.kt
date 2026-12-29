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
import androidx.compose.ui.draw.drawWithContent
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
    LaunchedEffect(value) { if (value != null) { last = value; p.animateTo(1f, if (springy && Motion.on) spring(0.78f, 260f) else calm(0.32f)) } else { p.animateTo(0f, calm(0.22f)); last = null } }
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

@Composable fun FolderPanel(st: HomeState, geo: Geo) = Stay(st.folder, true) { id, p ->
    val f = Home.layout.items[id] as? FolderItem
    LaunchedEffect(f == null) { if (f == null && st.folder == id) st.folder = null }
    if (f == null) return@Stay
    val icon = with(LocalDensity.current) { geo.icon.toDp() }.coerceIn(56.dp, 78.dp); val from = remember(id) { st.spots[Spot.OnPage(id)] ?: Rect(Offset(geo.screen.width / 2, geo.screen.height / 2), 1f) }
    val cols = 4; val rows = 3; val cw = icon * 1.75f; val ch = icon + 44.dp
    Column(Modifier.fillMaxSize().grow(p, from, { Rect(Offset.Zero, geo.screen) }, LocalMotion.current), Arrangement.Center, Alignment.CenterHorizontally) {
        if (st.renaming) {
            var name by remember { mutableStateOf(f.name) }; val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Field(name, "Folder name", Modifier.width(cw * 3).focusRequester(focus), null, 22.sp, ImeAction.Done, { Home.edit { it.rename(id, name) }; st.renaming = false }) { name = it.take(40) }
        } else Words(f.name, Modifier.press("Rename folder") { st.renaming = true }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp), 30.sp, weight = FontWeight.SemiBold, lines = 1, onWallpaper = true)
        Spacer(Modifier.height(14.dp))
        val apps = f.apps.filter { it in Home.apps }; val pages = apps.chunked(cols * rows); val pager = rememberPagerState { pages.size }
        Column(Modifier.onGloballyPositioned { st.folderRect = it.boundsInRoot() }.glass(44.dp).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalPager(pager, Modifier.size(cw * cols, ch * minOf(rows, (pages.maxOfOrNull { (it.size + cols - 1) / cols } ?: 1).coerceAtLeast(2))), verticalAlignment = Alignment.Top, userScrollEnabled = st.drag == null) { n ->
                Column { for (row in pages[n].chunked(cols)) Row { for (a in row) key(a) {
                    Box(Modifier.size(cw, ch).jiggle(st.editing && !st.lifted(Spot.InFolder(id, a)), a.hashCode()), Alignment.TopCenter) { AppTile(st, Spot.InFolder(id, a), icon, true, Modifier.padding(top = 10.dp), onWallpaper = false) }
                } } }
            }
            if (pages.size > 1) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) { for (i in pages.indices) Box(Modifier.size(7.dp).background(LocalInk.current.main.copy(alpha = if (i == pager.currentPage) 0.9f else 0.35f), CircleShape)) }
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
    Box(Modifier.fillMaxSize().then(if (st.menu != null) Modifier.catchTaps { st.menu = null } else Modifier), AbsoluteAlignment.TopLeft) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.offset { IntOffset(r.left.toInt(), r.top.toInt()) }.graphicsLayer { alpha = p().coerceIn(0f, 1f); val k = 1 + 0.12f * p(); scaleX = k; scaleY = k }) {
                val size = with(d) { r.width.toDp() }
                if (widget != null) WidgetFace(st.front(widget), size, with(d) { r.height.toDp() }, still = true) else if (folder != null) FolderPicture(folder, size) else s.app?.let { AppPicture(it, size) }
            }
        }
        val gap = 14 * geo.density; val rtl = LocalLayoutDirection.current
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.offset {
                val w = 290.dp.toPx(); val h = height
                // Beside a widget that leaves no room above or below it.
                val beside = widget != null && r.bottom + gap + h >= geo.screen.height - geo.bottom - gap && r.top - gap - h < geo.top + gap
                val x = (if (beside) (if (r.right + gap + w < geo.screen.width - gap) r.right + gap else r.left - gap - w) else if (r.center.x < geo.screen.width / 2) r.left else r.right - w).coerceIn(gap, geo.screen.width - w - gap)
                val y = if (beside) r.center.y - h / 2 else if (r.bottom + gap + h < geo.screen.height - geo.bottom - gap) r.bottom + gap else (r.top - gap - h).coerceAtLeast(geo.top + gap)
                IntOffset(x.toInt(), y.toInt())
            }) {
                CompositionLocalProvider(LocalLayoutDirection provides rtl) {
                    Column(Modifier.width(290.dp).onGloballyPositioned { height = it.size.height.toFloat() }.graphicsLayer {
                        val v = p(); alpha = (v * 1.6f).coerceIn(0f, 1f); val k = 0.25f + 0.75f * v; scaleX = k; scaleY = k; transformOrigin = TransformOrigin(if (r.center.x < geo.screen.width / 2) 0.1f else 0.9f, if (r.center.y < geo.screen.height / 2) 0f else 1f)
                    }.glass(26.dp).catchTaps().padding(6.dp)) {
                        for ((sc, pic) in shortcuts) MenuRow(Find.name(sc), null, leading = { if (pic != null) Image(pic, null, Modifier.size(24.dp).clip(CircleShape)) else Spacer(Modifier.size(24.dp)) }) { done { Find.start(sc); app?.let { Home.opened(it.key) } } }
                        if (shortcuts.isNotEmpty()) Rule()
                        if (folder != null) MenuRow("Rename", Sign.BRUSH) { done { st.folder = folder.id; st.renaming = true } }
                        if (widget != null) MenuRow(if (widget.widgets.size > 1) "Edit Stack" else "Edit Widget", Sign.GEAR) { done { st.editWidget(widget.id) } }
                        if (s !is Spot.InToday) MenuRow("Edit Home Screen", Sign.HOME) { done { st.editing = true } }
                        if (app != null) MenuRow("App Info", Sign.INFO) { done { Find.info(app) } }
                        when (s) {
                            is Spot.OnPage -> MenuRow(if (folder != null) "Remove Folder" else if (widget != null) (if (widget.widgets.size > 1) "Remove Stack" else "Remove Widget") else "Remove from Home Screen", Sign.MINUS) { done { st.away(s.id) { it.remove(s.id) } } }
                            is Spot.InToday -> {
                                val i = Home.layout.today.indexOfFirst { it.id == s.id }
                                if (i > 0) MenuRow("Move Up", Sign.UP) { done { Home.edit { it.moveToday(s.id, i - 1) } } }
                                if (i in 0 until Home.layout.today.lastIndex) MenuRow("Move Down", Sign.LOWER) { done { Home.edit { it.moveToday(s.id, i + 1) } } }
                                MenuRow(if ((widget?.widgets?.size ?: 0) > 1) "Remove Stack" else "Remove Widget", Sign.MINUS) { done { Home.edit { it.remove(s.id) } } }
                            }
                            is Spot.InDock -> MenuRow("Remove from Dock", Sign.MINUS) { done { st.away("dock ${s.app}") { it.undock(s.app) } } }
                            is Spot.InFolder -> MenuRow("Remove from Folder", Sign.MINUS) { done { Home.edit { it.addApp(s.app) } } }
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

@Composable fun Rule() = Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).height(1.dp).background(LocalInk.current.line))

private fun picture(s: ShortcutInfo): ImageBitmap? = runCatching { Home.app.getSystemService(LauncherApps::class.java).getShortcutIconDrawable(s, 320)?.toBitmap(72, 72)?.asImageBitmap() }.getOrNull()

// --- App Library ---

@Composable fun LibraryPage(st: HomeState, geo: Geo) {
    val d = LocalDensity.current; var query by remember { mutableStateOf("") }; var open by remember { mutableStateOf<String?>(null) }; var list by remember { mutableStateOf(false) }
    val metas = remember(Home.apps) { Home.metas() }; val groups = remember(metas, Home.usage) { Library.groups(metas, Home.usage.opens) }
    LaunchedEffect(st.onLibrary) { if (!st.onLibrary) { query = ""; open = null; list = false } }
    val width = if (geo.side == Side.LAND) 940.dp else 660.dp
    Column(Modifier.fillMaxSize().padding(top = with(d) { geo.top.toDp() } + 18.dp, bottom = with(d) { (geo.screen.height - geo.dotsTop).toDp() }), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = width).padding(horizontal = 24.dp).glass(28.dp).padding(4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Field(query, "App Library", Modifier.weight(1f), onDone = { Search.apps(query, metas, Home.usage.opens).firstOrNull()?.let { Home.open(st.context, it.key) } }) { query = it }
            PushButton(if (list) "Groups" else "A to Z") { list = !list; query = "" }
        }
        Spacer(Modifier.height(20.dp))
        when {
            query.isNotBlank() -> { val hits = Search.apps(query, metas, Home.usage.opens); if (hits.isEmpty()) Words("No app matches “$query”", Modifier.padding(top = 40.dp), 17.sp, onWallpaper = true) else AppGrid(st, hits.map { it.key }, "search", width) }
            list -> Alphabet(st, metas, width)
            else -> { val at = rememberLazyGridState(); LazyVerticalGrid(GridCells.Adaptive(200.dp), Modifier.widthIn(max = width).fillMaxHeight().fades(at), at, contentPadding = PaddingValues(24.dp, 4.dp, 24.dp, 24.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(groups, key = { it.name }) { g -> GroupTile(st, g) { open = g.name } }
            } }
        }
    }
    val shown = groups.firstOrNull { it.name == open }
    Stay(shown) { g, p ->
        Box(Modifier.fillMaxSize().then(if (shown != null) Modifier.catchTaps { open = null } else Modifier).graphicsLayer { alpha = p(); val k = 0.94f + 0.06f * p(); scaleX = k; scaleY = k }, Alignment.Center) {
            Column(Modifier.widthIn(max = 640.dp).heightIn(max = with(d) { (geo.dotsTop - geo.top).toDp() } - 40.dp).padding(bottom = 90.dp).glass(40.dp, LocalInk.current.glass.copy(alpha = 0.86f)).padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Words(g.name, Modifier.padding(start = 10.dp), 22.sp, weight = FontWeight.SemiBold); RoundButton(Sign.CLOSE, "Close ${g.name}") { open = null } }
                AppGrid(st, g.apps, "open " + g.name, 640.dp, onWallpaper = false)
            }
        }
    }
}

@Composable private fun AppGrid(st: HomeState, apps: List<String>, group: String, width: Dp, onWallpaper: Boolean = true, at: androidx.compose.foundation.lazy.grid.LazyGridState = rememberLazyGridState()) =
    LazyVerticalGrid(GridCells.Adaptive(108.dp), Modifier.widthIn(max = width).fades(at), at, contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items(apps, key = { it }) { a -> AppTile(st, Spot.InLibrary(a, group), 66.dp, true, onWallpaper = onWallpaper) }
    }

/** Three big icons open their app; the fourth corner opens the whole group. */
@Composable private fun GroupTile(st: HomeState, g: Group, onOpen: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).glass(36.dp).padding(16.dp)) {
        val gap = 14.dp; val size = (maxWidth - gap) / 2; val whole = g.apps.size <= 4
        for ((i, a) in g.apps.take(if (whole) 4 else 3).withIndex()) key(a) { AppTile(st, Spot.InLibrary(a, g.name), size, false, Modifier.offset((size + gap) * (i % 2), (size + gap) * (i / 2))) }
        if (!whole) Box(Modifier.offset(size + gap, size + gap).size(size).press(radius = 18.dp, onClick = onOpen).semantics { contentDescription = "Show all ${g.name}" }) {
            val s = (size - 6.dp) / 2; for ((i, a) in g.apps.drop(3).take(4).withIndex()) AppPicture(a, s, Modifier.offset((s + 6.dp) * (i % 2), (s + 6.dp) * (i / 2)))
        }
    }
    Words(g.name, Modifier.padding(top = 7.dp), 13.5.sp, weight = FontWeight.Medium, lines = 1, onWallpaper = true)
}

@Composable private fun Alphabet(st: HomeState, metas: List<AppMeta>, width: Dp) {
    val parts = remember(metas) { Library.alphabet(metas) }
    LazyColumn(Modifier.widthIn(max = 560.dp).padding(horizontal = 24.dp).glass(32.dp).padding(horizontal = 16.dp), contentPadding = PaddingValues(vertical = 14.dp)) {
        for ((c, apps) in parts) {
            item(key = "$c") { Words("$c", Modifier.padding(start = 6.dp, top = 12.dp, bottom = 4.dp).semantics { heading() }, 14.sp, LocalInk.current.soft, FontWeight.SemiBold) }
            items(apps, key = { it.key }) { a ->
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).press("Open", radius = 14.dp) { Home.open(st.context, a.key) }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { AppPicture(a.key, 44.dp); Words(a.label, size = 16.sp, lines = 1) }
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
        Column(Modifier.padding(top = with(d) { geo.top.toDp() } + 44.dp, start = 24.dp, end = 24.dp, bottom = 16.dp).widthIn(max = 660.dp).fillMaxWidth().graphicsLayer { val v = st.pull.value; alpha = v.coerceIn(0f, 1f); translationY = (v - 1) * 60.dp.toPx() }
            .glass(34.dp).catchTaps().padding(10.dp)) {
            Field(q, "Search", Modifier.fillMaxWidth().focusRequester(focus), size = 19.sp, action = ImeAction.Go, onDone = { if (sum == null) apps.firstOrNull()?.takeIf { q.isNotBlank() }?.let(::open) ?: if (q.isNotBlank()) web() else Unit }) { q = it }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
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
    Box(Modifier.fillMaxSize().then(if (st.sheet != null) Modifier.catchTaps { st.sheet = null } else Modifier), if (low) Alignment.BottomCenter else Alignment.Center) {
        val m = LocalMotion.current
        Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp).padding(bottom = with(LocalDensity.current) { geo.bottom.toDp() }, top = with(LocalDensity.current) { geo.top.toDp() }).widthIn(max = if (sheet == Sheet.PAGES || sheet == Sheet.WIDGETS) 940.dp else 580.dp).fillMaxWidth()
            .graphicsLayer { val v = p(); alpha = v; if (m) translationY = (1 - v) * 90.dp.toPx() }.glass(38.dp, LocalInk.current.glass.copy(alpha = if (low) 0.62f else 0.84f)).catchTaps().padding(18.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Words(when (sheet) { Sheet.CUSTOMIZE -> "Customize"; Sheet.PAGES -> "Edit Pages"; Sheet.WELCOME -> "Welcome to Slate"; Sheet.WIDGETS -> "Add Widget"; Sheet.WIDGET -> st.widget?.let { Home.layout.widget(it) }?.let { if (it.widgets.size > 1) "Edit Stack" else "Edit " + Widgets.name(it.widgets[0]) } ?: "Edit Widget"; else -> "Slate Settings" }, Modifier.padding(start = 8.dp).semantics { heading() }, 22.sp, weight = FontWeight.SemiBold)
                RoundButton(Sign.CLOSE, "Close") { st.sheet = null }
            }
            when (sheet) { Sheet.CUSTOMIZE -> Customize(st); Sheet.PAGES -> Pages(st, geo); Sheet.WELCOME -> Welcome(st, activity); Sheet.WIDGETS -> WidgetGallery(st, geo, activity); Sheet.WIDGET -> WidgetEditor(st, activity); else -> SettingsList(st, activity) }
        }
    }
}

@Composable private fun Customize(st: HomeState) {
    val s = Home.settings; val dark = LocalInk.current.dark; val sample = (Home.layout.dock.firstOrNull { it in Home.apps } ?: Home.apps.keys.firstOrNull())
    Column(Modifier.scrolls(), Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            for ((l, n) in listOf(Look.DEFAULT to "Default", Look.DARK to "Dark", Look.CLEAR to "Clear", Look.TINTED to "Tinted")) {
                val on = s.look == l; val ink = LocalInk.current
                Column(Modifier.weight(1f).press(n, radius = 20.dp, role = Role.RadioButton) { Home.change { it.copy(look = l) } }.semantics { selected = on }.background(if (on) ink.fill else Color.Transparent, Smooth(20.dp)).then(if (on) Modifier.border(2.dp, ink.accent, Smooth(20.dp)) else Modifier).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (sample != null) AppPicture(sample, 58.dp, style = Icons.Style(l, dark, if (l == Look.TINTED) android.graphics.Color.HSVToColor(floatArrayOf(s.tintHue, s.tintSaturation, 1f)) else 0))
                    Words(n, Modifier.padding(top = 7.dp), 14.sp, weight = FontWeight.Medium)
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

@Composable private fun Pages(st: HomeState, geo: Geo) {
    val l = Home.layout; val n = l.pages(st.side); val hidden = l.hidden(st.side); val w = if (geo.side == Side.LAND) 230.dp else 160.dp; val h = w * (geo.screen.height / geo.screen.width)
    Words("Hidden pages keep their apps, and every app stays in the App Library." + if (st.pages.size == 1) " One page always stays visible." else "", Modifier.padding(start = 8.dp, bottom = 14.dp), 14.sp, LocalInk.current.soft)
    LazyVerticalGrid(GridCells.Adaptive(w), Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items(n, key = { it }) { i ->
            val off = i in hidden; val ink = LocalInk.current
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(w, h).background(ink.fill, Smooth(20.dp)).padding(12.dp).alpha(if (off) 0.35f else 1f)) {
                    val cw = (w - 24.dp) / st.side.cols; val ch = (h - 24.dp) / st.side.rows
                    for (id in l.onPage(st.side, i)) { val p = l.positions(st.side).getValue(id); val (sw, sh) = l.span(id, st.side); Box(Modifier.offset(cw * p.x, ch * p.y).size(cw * sw, ch * sh), Alignment.Center) { when (val it = l.items[id]) { is AppItem -> AppPicture(it.app, ch * 0.72f); is FolderItem -> Box(Modifier.size(ch * 0.72f).background(ink.soft.copy(alpha = 0.5f), Smooth(ch * 0.18f))); is WidgetItem -> Box(Modifier.fillMaxSize().padding(3.dp).background(ink.soft.copy(alpha = 0.3f), Smooth(8.dp)), Alignment.Center) { Icon(Sign.WIDGETS, ink.main, 20.dp) }; else -> {} } } }
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (i > 0) RoundButton(Sign.BACK, "Move page ${i + 1} earlier") { Home.edit { it.movePage(st.side, i, i - 1) } } else Spacer(Modifier.size(48.dp))
                    PushButton(if (off) "Show" else "Hide", Modifier.semantics { contentDescription = "${if (off) "Show" else "Hide"} page ${i + 1}" }, enabled = off || st.pages.size > 1) { Home.edit { it.hidePage(st.side, i, !off) } }
                    if (i < n - 1) RoundButton(Sign.NEXT, "Move page ${i + 1} later") { Home.edit { it.movePage(st.side, i, i + 1) } } else Spacer(Modifier.size(48.dp))
                }
            }
        }
    }
}

@Composable private fun SettingsList(st: HomeState, activity: HomeActivity) {
    returns() // the default home may have changed meanwhile
    val s = Home.settings; val u = Updater.state; val scope = rememberCoroutineScope(); var note by remember { mutableStateOf<String?>(null) }; var rooted by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) scope.launch { note = "Setting wallpaper…"; note = withContext(Dispatchers.IO) { runCatching { Wallpaper.set(uri) }.fold({ null }, { "That picture could not be opened" }) } } }
    Column(Modifier.scrolls(), Arrangement.spacedBy(14.dp)) {
        if (!isHome(activity)) Panel { Words("Slate is not your home app yet", Modifier.padding(18.dp, 14.dp, 18.dp, 4.dp), weight = FontWeight.SemiBold); Words("Choose Slate so the Home gesture opens it.", Modifier.padding(horizontal = 18.dp), 14.sp, LocalInk.current.soft); PushButton("Choose home app", Modifier.padding(14.dp), true) { activity.startActivity(Intent(Android.ACTION_HOME_SETTINGS)) } }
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
            SwitchRow("Recent apps in the Dock", null, s.dockRecents) { v -> Home.change { it.copy(dockRecents = v) } }
            SwitchRow("App Library in the Dock", null, s.dockLibrary) { v -> Home.change { it.copy(dockLibrary = v) } }
            if (SystemLayer.now != null) {
                SwitchRow("Dock inside other apps", "Swipe up from just above the bottom edge", s.appDock) { v -> Home.change { it.copy(appDock = v) } }
                SwitchRow("Control Center", "Swipe down from the top right corner", s.controlCenter) { v -> Home.change { it.copy(controlCenter = v) } }
                if (s.controlCenter) SwitchRow("Slate’s status bar", "Time, date, Wi-Fi and battery on the home screen. Swipe down from it for notifications", s.statusBar) { v -> Home.change { it.copy(statusBar = v) } }
            } else Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 18.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Words("Control Center, and the Dock inside other apps"); Words("Turn on Slate over other apps under Installed apps. If it is grey: App info, the menu at the top, Allow restricted settings", size = 13.sp, color = LocalInk.current.soft) }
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

@Composable private fun Step(title: String, note: String, done: Boolean, action: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().background(LocalInk.current.fill, Smooth(24.dp)).padding(18.dp, 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Words(title, weight = FontWeight.SemiBold); Words(note, size = 14.sp, color = LocalInk.current.soft) }
    if (done) Box(Modifier.size(48.dp).semantics { contentDescription = "Done" }, Alignment.Center) { Icon(Sign.CHECK, LocalInk.current.accent) } else PushButton(action, onClick = onClick)
}

@Composable fun Panel(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().background(LocalInk.current.fill, Smooth(24.dp)), content = content)
