package com.bigbahar.slate.ui

import android.app.ActivityOptions
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.bigbahar.slate.*
import com.bigbahar.slate.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable fun HomeScreen(activity: HomeActivity) {
    val scope = rememberCoroutineScope(); val haptic = LocalHapticFeedback.current; val view = LocalView.current
    val st = remember { HomeState(scope, haptic, activity) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { if (Wallpaper.now == null) Wallpaper.load() } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0B2733))) {
        val d = LocalDensity.current; val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val insets = WindowInsets.systemBars
        val geo = remember(constraints, d, rtl, Home.settings.largeIcons, insets.getTop(d), insets.getBottom(d)) {
            Geo(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()), d.density, insets.getTop(d).toFloat(), insets.getBottom(d).toFloat(), rtl, Home.settings.largeIcons)
        }
        st.geo = geo; st.side = geo.side
        val pager = rememberPagerState { st.slots.size }
        st.pager = pager
        // When the page you are on disappears, show the last page that is left, not the App Library.
        LaunchedEffect(pager) {
            var page = 0; var count = 0
            snapshotFlow { pager.currentPage to st.slots.size }.collect { (p, n) ->
                val lost = n < count && page < count - 1 && p >= n - 1 && n > 1
                page = p; count = n
                if (lost) pager.scrollToPage(n - 2)
            }
        }
        LaunchedEffect(geo.side) { st.menu = null } // not st.spots: by now the turned screen has filled it, and nothing would fill it again
        DisposableEffect(st) {
            activity.onHome = st::goHome
            activity.go = { st.closeAll(); when (it) { "home" -> scope.launch { pager.animateScrollToPage(0) }; "today" -> { scope.launch { pager.scrollToPage(0) }; st.openToday() } "library" -> st.goLibrary(); "search" -> st.openSearch(); "edit" -> st.editing = true; "widgets" -> { st.addToToday = false; st.sheet = Sheet.WIDGETS }; "settings" -> st.sheet = Sheet.SETTINGS } }
            st.launch = { s, r ->
                val o = if (r == Rect.Zero) null else ActivityOptions.makeScaleUpAnimation(view, r.left.toInt(), r.top.toInt(), r.width.toInt(), r.height.toInt()).toBundle()
                Home.open(activity, s.app!!, android.graphics.Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()), o)
            }
            onDispose { activity.onHome = {}; activity.go = {} }
        }
        LaunchedEffect(Unit) { if (!Home.settings.welcomed) st.sheet = Sheet.WELCOME }
        BackHandler { st.back() }
        val calendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) Live.readEvents() else if (!activity.shouldShowRequestPermissionRationale(android.Manifest.permission.READ_CALENDAR)) // Android no longer asks, so show its page
                runCatching { activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${activity.packageName}"))) }
        }
        val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Photos.MAX)) { l -> if (l.isNotEmpty()) scope.launch(Dispatchers.IO) { Photos.pick(l) } }
        SideEffect { st.askCalendar = { calendar.launch(android.Manifest.permission.READ_CALENDAR) }; st.askPhotos = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }

        Wallpaper.now?.let { Image(remember(it) { it.sharp.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }

        val hold = LocalViewConfiguration.current.longPressTimeoutMillis; val slop = LocalViewConfiguration.current.touchSlop
        Box(Modifier.fillMaxSize().pointerInput(st, geo) { with(st) { gestures(hold, slop) } }) {
            val back = remember { Animatable(0f) }
            val behind = st.folder != null || st.menu != null || st.sheet == Sheet.SETTINGS || st.sheet == Sheet.WELCOME || st.sheet == Sheet.PAGES
            LaunchedEffect(behind) { back.animateTo(if (behind) 1f else 0f, calm(0.35f)) }
            Box(Modifier.fillMaxSize().graphicsLayer {
                val p = maxOf(back.value, st.pull.value, st.today.value).coerceIn(0f, 1f)
                if (p > 0.01f) { renderEffect = BlurEffect(22.dp.toPx() * p, 22.dp.toPx() * p, TileMode.Decal); scaleX = 1 - 0.03f * p; scaleY = scaleX; alpha = 1 - 0.35f * p }
            }.nestedScroll(remember(st, geo) { TodayPull(st, geo) }).then(if (behind || st.todayOpen || st.searching || st.sheet != null) Modifier.clearAndSetSemantics { } else Modifier)) {
                HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = st.drag == null && !st.busy, beyondViewportPageCount = 1, key = { i -> st.slots.getOrNull(i) ?: "library" }) { i ->
                    val page = st.slots.getOrNull(i)
                    if (page == null) LibraryPage(st, geo) else PageGrid(st, geo, page)
                }
                Dots(st, geo)
                if (st.editing) EditBar(st, geo)
                Dock(st, geo)
            }
            FolderPanel(st, geo)
            TodayPanel(st, geo)
            Flying(st, geo)
        }
        EdgeTurn(st, geo)
        MenuPanel(st, geo)
        SearchPanel(st, geo, activity)
        Sheets(st, geo, activity)
    }
}

/** Dragging past the first page brings Today View in, and dragging back takes it out again without lifting the finger. */
private class TodayPull(val st: HomeState, val geo: Geo) : NestedScrollConnection {
    private val dir = if (geo.rtl) -1 else 1
    private var pulling = false
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (!pulling || source != NestedScrollSource.UserInput) return Offset.Zero
        st.moveToday(available.x * dir); return Offset(available.x, 0f)
    }
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (pulling || source != NestedScrollSource.UserInput || available.x * dir <= 0 || st.pager.currentPage != 0 || st.editing || st.drag != null) return Offset.Zero
        pulling = true; st.moveToday(available.x * dir); return Offset(available.x, 0f)
    }
    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!pulling) return Velocity.Zero
        pulling = false; st.settleToday(available.x * dir); return available
    }
}

/** Turns the page while an icon is held at the side of the screen. */
@Composable private fun EdgeTurn(st: HomeState, geo: Geo) {
    val way by remember(geo) { derivedStateOf {
        val x = st.drag?.takeIf { st.folder == null }?.at?.x ?: return@derivedStateOf 0
        val zone = 30 * geo.density
        val v = if (x < zone) -1 else if (x > geo.screen.width - zone) 1 else 0
        if (geo.rtl) -v else v
    } }
    LaunchedEffect(way) {
        while (way != 0) {
            delay(550)
            val to = st.pager.currentPage + way
            if (to in 0 until st.slots.lastIndex) st.pager.animateScrollToPage(to)
        }
    }
}

fun Modifier.spot(st: HomeState, s: Spot): Modifier = onGloballyPositioned { st.spots[s] = it.boundsInRoot() }

@Composable fun rememberStyle(): Icons.Style {
    val s = Home.settings; val dark = LocalInk.current.dark
    return remember(s.look, dark, s.tintHue, s.tintSaturation) {
        Icons.Style(s.look, dark, if (s.look == Look.TINTED) android.graphics.Color.HSVToColor(floatArrayOf((s.tintHue / 3).toInt() * 3f, (s.tintSaturation * 25).toInt() / 25f, 1f)) else 0)
    }
}

@Composable fun AppPicture(key: String, size: Dp, modifier: Modifier = Modifier, style: Icons.Style = rememberStyle()) {
    val app = Home.apps[key]
    val pic by produceState(Icons.cached(key, style), key, style, app) { if (app != null) value = withContext(Dispatchers.Default) { runCatching { Icons.load(app, style) }.getOrNull() } }
    val p = pic
    if (p != null) Image(p, null, modifier.size(size), filterQuality = FilterQuality.High)
    else Box(modifier.size(size).background(Color(0x33FFFFFF), Smooth(size * 0.24f)))
}

/** A tappable app picture with its name. All touches are handled by [HomeState.gestures]; this adds TalkBack and keyboard use. */
@Composable fun AppTile(st: HomeState, s: Spot, size: Dp, named: Boolean, modifier: Modifier = Modifier, onWallpaper: Boolean = true, picture: @Composable () -> Unit = { AppPicture(s.app!!, size) }, title: String = Home.apps[s.app]?.label ?: "", count: Int = s.app?.let { Badges.of(it) } ?: 0) {
    DisposableEffect(s) { onDispose { st.spots.remove(s) } }
    val src = remember { MutableInteractionSource() }; val focus by src.collectIsFocusedAsState()
    val k by animateFloatAsState(if (st.pressed == s && LocalMotion.current) 0.9f else 1f, calm(0.2f), label = "tile")
    Column(modifier.semantics(true) {
        role = Role.Button; contentDescription = title; if (count > 0) stateDescription = if (count == 1) "1 notification" else "$count notifications"
        onClick("Open") { st.tap(s); true }; onLongClick("Options") { st.hold(s); true }
    }.onKeyEvent {
        // The Menu key or Shift+F10 opens the hold menu, as it does on a computer.
        if (it.key == Key.Menu || (it.key == Key.F10 && it.isShiftPressed)) { if (it.type == KeyEventType.KeyUp) st.hold(s); return@onKeyEvent true }
        if (it.type == KeyEventType.KeyUp && (it.key == Key.Enter || it.key == Key.Spacebar || it.key == Key.DirectionCenter)) { st.tap(s); true } else false }
        .focusable(interactionSource = src), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.spot(st, s).graphicsLayer { scaleX = k; scaleY = k; if (st.lifted(s)) alpha = 0f; if (st.pressed == s) { colorFilter = ColorFilter.tint(Color(0x33000000), BlendMode.SrcAtop) } }
            .then(if (focus) Modifier.border(4.dp, Color(0xB3000000), Smooth(size * 0.28f)).border(2.5.dp, Color.White, Smooth(size * 0.28f)) else Modifier)) { picture(); if (count > 0) Count(count, Modifier.align(Alignment.TopEnd).offset(8.dp, (-8).dp).clearAndSetSemantics { }) }
        if (named) Words(title, Modifier.padding(top = 5.dp).widthIn(max = size * 1.75f).clearAndSetSemantics { }, 12.5.sp, weight = FontWeight.Medium, lines = 1, align = TextAlign.Center, onWallpaper = onWallpaper)
    }
}

/** A small wobble, different for each item. Off when animations are off. */
@Composable fun Modifier.jiggle(on: Boolean, seed: Int): Modifier {
    if (!on || !LocalMotion.current) return this
    val t = rememberInfiniteTransition(label = "jiggle")
    val a by t.animateFloat(-1f, 1f, infiniteRepeatable(tween(130 + seed.mod(5) * 9, easing = FastOutSlowInEasing), RepeatMode.Reverse, StartOffset(seed.mod(7) * 30)), label = "jiggle")
    return graphicsLayer { rotationZ = a * 1.1f; translationY = a * 0.5f * density }
}

@Composable private fun PageGrid(st: HomeState, geo: Geo, page: Int) {
    val l = st.desk; val d = LocalDensity.current; val icon = with(d) { geo.icon.toDp() }
    val into = (st.drop as? Drop.Into)?.id
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { // places are already mirrored by Geo
        Box(Modifier.fillMaxSize()) {
            for (id in l.onPage(st.side, page).sortedBy { l.positions(st.side).getValue(it).let { p -> p.y * 10 + p.x } }) key(id) {
                val item = l.items.getValue(id); val p = l.positions(st.side).getValue(id); val (w, h) = l.span(id, st.side)
                val r = if (item is WidgetItem) geo.widgetRect(p, w, h) else geo.rect(p, w, h); val s = Spot.OnPage(id)
                val at by animateIntOffsetAsState(IntOffset(r.left.toInt(), r.top.toInt()), if (st.editing && LocalMotion.current) calm(0.4f) else snap(), label = "place")
                Box(Modifier.offset { at }.size(with(d) { r.width.toDp() }, with(d) { r.height.toDp() }).jiggle(st.editing && !st.lifted(s), id.hashCode()), Alignment.TopCenter) {
                    val top = with(d) { geo.iconTop.toDp() }
                    val name = !Home.settings.largeIcons
                    if (into == id && item !is WidgetItem) Box(Modifier.padding(top = top).requiredSize(icon * 1.22f).offset(y = -icon * 0.11f).glass(icon * 0.3f))
                    when (item) {
                        is AppItem -> AppTile(st, s, icon, name, Modifier.padding(top = top), picture = { AppPicture(item.app, icon) }, title = Home.apps[item.app]?.label ?: item.app.substringBefore('/'))
                        is FolderItem -> AppTile(st, s, icon, name, Modifier.padding(top = top), picture = { FolderPicture(item, icon) }, title = item.name, count = item.apps.sumOf { Badges.of(it) })
                        is WidgetItem -> WidgetTile(st, s, item, with(d) { r.width.toDp() }, with(d) { r.height.toDp() }, into == id)
                    }
                    if (st.editing && !st.lifted(s) && item is WidgetItem) RemoveBadge("Remove ${Widgets.name(st.front(item))} widget", Modifier.align(AbsoluteAlignment.TopLeft).offset((-20).dp, (-20).dp)) { Home.edit { it.remove(id) } }
                    if (st.editing && !st.lifted(s) && item !is WidgetItem) RemoveBadge("Remove ${if (item is FolderItem) item.name else Home.apps[(item as AppItem).app]?.label ?: ""}",
                        Modifier.align(Alignment.TopCenter).offset(x = -icon / 2, y = top - 24.dp)) { Home.edit { it.remove(id) } }
                }
            }
        }
    }
}

@Composable fun RemoveBadge(label: String, modifier: Modifier, onClick: () -> Unit) =
    Box(modifier.size(48.dp).press(radius = 24.dp, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Box(Modifier.size(25.dp).background(Color(0xFFE9EFF1), CircleShape).border(0.5.dp, Color(0x33000000), CircleShape), Alignment.Center) { Icon(Sign.MINUS, Color(0xFF0C1A20), 17.dp) }
    }

@Composable fun FolderPicture(f: FolderItem, size: Dp) {
    val gap = size * 0.055f; val small = (size - gap * 6) / 3
    Box(Modifier.size(size).glass(size * 0.24f).padding(gap * 2)) {
        for ((i, a) in f.apps.take(9).withIndex()) key(a) { AppPicture(a, small, Modifier.offset((small + gap) * (i % 3), (small + gap) * (i / 3))) }
    }
}

@Composable private fun Dots(st: HomeState, geo: Geo) {
    val d = LocalDensity.current; val n = st.slots.size
    Row(Modifier.fillMaxWidth().offset(y = with(d) { geo.dotsTop.toDp() }).height(26.dp).clearAndSetSemantics { stateDescription = "Page ${st.pager.currentPage + 1} of $n" }, Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        for (i in 0 until n) {
            val on = i == st.pager.currentPage
            if (i == n - 1) Box(Modifier.size(9.dp).graphicsLayer { alpha = if (on) 1f else 0.5f }) {
                Canvas(Modifier.fillMaxSize()) { val s = size.width * 0.4f; for (x in 0..1) for (y in 0..1) drawRoundRect(Color.White, Offset(x * size.width * 0.6f, y * size.width * 0.6f), Size(s, s), androidx.compose.ui.geometry.CornerRadius(s / 4)) }
            } else Box(Modifier.size(7.dp).background(Color.White.copy(alpha = if (on) 1f else 0.45f), CircleShape))
        }
    }
}

@Composable private fun Dock(st: HomeState, geo: Geo) {
    val d = LocalDensity.current; val s = Home.settings; val l = st.desk
    val dock = l.dock.filter { it in Home.apps }; val recents = Home.dockRecents()
    val count = dock.size + recents.size + if (s.dockLibrary) 1 else 0
    if (count == 0 && st.drag == null) return
    // Many apps make the icons smaller rather than the bar wider than the screen.
    val pad = 13.dp; val gap = 14.dp
    val icon = minOf(66.dp, (with(d) { geo.screen.width.toDp() } - 48.dp - pad * 2 - 30.dp) / count.coerceAtLeast(1) - gap)
    // Customize and the colour picker sit where the Dock is, so the Dock makes room.
    val shown by animateFloatAsState(if (st.sheet == Sheet.CUSTOMIZE || st.sheet == Sheet.PICK_COLOUR) 0f else 1f, calm(0.3f), label = "dock")
    Box(Modifier.fillMaxWidth().graphicsLayer { alpha = shown }.offset(y = with(d) { geo.dockTop.toDp() }).height(with(d) { geo.dockHeight.toDp() }), Alignment.Center) {
        Row(Modifier.glass(32.dp).padding(pad), Arrangement.spacedBy(gap), Alignment.CenterVertically) {
            if (count == 0) Spacer(Modifier.size(icon))
            for (a in dock) key(a) {
                Box(Modifier.jiggle(st.editing && !st.lifted(Spot.InDock(a)), a.hashCode())) {
                    AppTile(st, Spot.InDock(a), icon, false)
                    if (st.editing && !st.lifted(Spot.InDock(a))) RemoveBadge("Remove ${Home.apps[a]?.label} from the Dock", Modifier.offset((-24).dp, (-24).dp)) { Home.edit { it.undock(a) } }
                }
            }
            if (dock.isNotEmpty() && (recents.isNotEmpty() || s.dockLibrary)) Box(Modifier.size(1.dp, icon * 0.8f).background(LocalInk.current.line))
            for (a in recents) key("recent", a) { AppTile(st, Spot.Recent(a), icon, false) }
            if (s.dockLibrary) AppTile(st, Spot.LibraryButton, icon, false, picture = { LibraryPicture(icon) }, title = "App Library")
        }
    }
}

@Composable private fun LibraryPicture(size: Dp) {
    val apps = remember(Home.apps, Home.usage) { Home.apps.values.sortedByDescending { Home.usage.opens[it.key] ?: 0 }.take(4).map { it.key } }
    val gap = size * 0.09f; val small = (size - gap * 3) / 2
    Box(Modifier.size(size).glass(size * 0.24f, LocalInk.current.fill).padding(gap)) { for ((i, a) in apps.withIndex()) AppPicture(a, small, Modifier.offset((small + gap) * (i % 2), (small + gap) * (i / 2))) }
}

@Composable private fun EditBar(st: HomeState, geo: Geo) {
    val d = LocalDensity.current; var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = with(d) { geo.top.toDp() } + 2.dp, start = 24.dp, end = 24.dp), Arrangement.SpaceBetween, Alignment.Top) {
        Column(horizontalAlignment = Alignment.Start) {
            GlassButton("Edit") { open = !open }
            if (open) Column(Modifier.padding(top = 8.dp).width(250.dp).glass(24.dp).padding(6.dp)) {
                MenuRow("Add Widget", Sign.WIDGETS) { open = false; st.addToToday = false; st.sheet = Sheet.WIDGETS }
                MenuRow("Customize", Sign.BRUSH) { open = false; st.sheet = Sheet.CUSTOMIZE }
                MenuRow("Edit Pages", Sign.PAGES) { open = false; st.sheet = Sheet.PAGES }
                MenuRow("Slate Settings", Sign.GEAR) { open = false; st.sheet = Sheet.SETTINGS }
            }
        }
        GlassButton("Done") { st.editing = false }
    }
}

@Composable fun GlassButton(text: String, onClick: () -> Unit) = Box(Modifier.press(radius = 24.dp, onClick = onClick).heightIn(min = 48.dp).padding(vertical = 5.dp)) {
    Box(Modifier.height(38.dp).glass(19.dp).padding(horizontal = 20.dp), Alignment.Center) { Words(text, weight = FontWeight.SemiBold) }
}

@Composable fun MenuRow(text: String, sign: Sign?, danger: Boolean = false, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val c = if (danger) LocalInk.current.danger else LocalInk.current.main
    Row(Modifier.fillMaxWidth().press(radius = 18.dp, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (leading != null) leading() else if (sign != null) Icon(sign, c, 21.dp)
        Words(text, Modifier.weight(1f), color = c, weight = FontWeight.Medium, lines = 1)
    }
}

/** The icon under the finger, and the one flying home after a drop. */
@Composable private fun Flying(st: HomeState, geo: Geo) {
    val d = st.drag ?: st.landing?.second ?: return
    val held = st.drag != null; val size = with(LocalDensity.current) { d.start.width.toDp() }
    val k by animateFloatAsState(if (!held) 1f else if (d.item is WidgetItem) 1.04f else 1.12f, calm(0.25f), label = "lift")
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.fillMaxSize()) { Box(Modifier.offset { (if (held) d.topLeft else st.landingAt.value).let { IntOffset(it.x.toInt(), it.y.toInt()) } }.graphicsLayer { scaleX = k; scaleY = k; alpha = if (held) 0.92f else 1f }) {
            val i = d.item
            if (i is WidgetItem) WidgetFace(st.front(i), size, with(LocalDensity.current) { d.start.height.toDp() }, still = true)
            else if (i is FolderItem) FolderPicture(i, size) else d.from.app?.let { AppPicture(it, size) }
        } }
    }
}
