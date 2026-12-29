package com.bigbahar.slate.ui

import androidx.compose.animation.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LookaheadScope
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

@OptIn(ExperimentalLayoutApi::class)
@Composable fun HomeScreen(activity: HomeActivity) {
    val scope = rememberCoroutineScope(); val haptic = LocalHapticFeedback.current; val view = LocalView.current
    val st = remember { HomeState(scope, haptic, activity) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { if (Wallpaper.now == null) Wallpaper.load() } }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0B2733))) {
        val d = LocalDensity.current; val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val insets = WindowInsets.systemBarsIgnoringVisibility
        val geo = remember(constraints, d, rtl, Home.settings.largeIcons, insets.getTop(d), insets.getBottom(d)) {
            Geo(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()), d.density, insets.getTop(d).toFloat(), insets.getBottom(d).toFloat(), rtl, Home.settings.largeIcons)
        }
        st.geo = geo; st.side = geo.side
        remember(st) { st.seen += Home.layout.items.keys + Home.layout.dock.map { "dock $it" } + Home.dockRecents().map { "recent $it" } }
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
            activity.onHome = st::goHome; activity.onBack = st::comeBack
            activity.go = { st.closeAll(); when (it) { "home" -> scope.launch { pager.animateScrollToPage(0) }; "today" -> { scope.launch { pager.scrollToPage(0) }; st.openToday() } "library" -> st.goLibrary(); "search" -> st.openSearch(); "edit" -> st.editing = true; "widgets" -> { st.addToToday = false; st.sheet = Sheet.WIDGETS }; "settings" -> st.sheet = Sheet.SETTINGS } }
            st.launch = { s, r ->
                val o = if (r.isEmpty) null else if (Motion.on) ActivityOptions.makeCustomAnimation(activity, com.bigbahar.slate.R.anim.app_in, com.bigbahar.slate.R.anim.stay).toBundle()
                    else ActivityOptions.makeScaleUpAnimation(view, r.left.toInt(), r.top.toInt(), r.width.toInt(), r.height.toInt()).toBundle()
                if (Home.open(activity, s.app!!, android.graphics.Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()), o) && !r.isEmpty) st.stepBack(s, r)
            }
            onDispose { activity.onHome = {}; activity.onBack = {}; activity.go = {} }
        }
        LaunchedEffect(Unit) { if (!Home.settings.welcomed) st.sheet = Sheet.WELCOME }
        BackHandler { st.back() }
        val calendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) Live.readEvents() else if (!activity.shouldShowRequestPermissionRationale(android.Manifest.permission.READ_CALENDAR)) // Android no longer asks, so show its page
                runCatching { activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${activity.packageName}"))) }
        }
        val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Photos.MAX)) { l -> if (l.isNotEmpty()) scope.launch(Dispatchers.IO) { Photos.pick(l) } }
        SideEffect { st.askCalendar = { calendar.launch(android.Manifest.permission.READ_CALENDAR) }; st.askPhotos = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }

        Wallpaper.now?.let { w ->
            Image(remember(w) { w.sharp.asImageBitmap() }, null, Modifier.fillMaxSize().graphicsLayer { val k = 1 + 0.07f * kotlin.math.abs(st.depth.value); scaleX = k; scaleY = k }, contentScale = ContentScale.Crop)
            // The picture goes out of focus as the App Library comes in.
            Image(remember(w) { w.soft.asImageBitmap() }, null, Modifier.fillMaxSize().graphicsLayer { alpha = (pager.currentPage + pager.currentPageOffsetFraction - (st.slots.lastIndex - 1)).coerceIn(0f, 1f) }, contentScale = ContentScale.Crop, colorFilter = ColorFilter.tint(Color(0x2E000000), BlendMode.SrcAtop))
        }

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
                val quick = LocalMotion.current
                AnimatedVisibility(st.editing, enter = if (quick) slideInVertically(calm(0.35f)) { -it } + fadeIn() else EnterTransition.None, exit = if (quick) slideOutVertically(calm(0.3f)) { -it } + fadeOut() else ExitTransition.None) { EditBar(st, geo) }
                Dock(st, geo)
            }
            FolderPanel(st, geo)
            TodayPanel(st, geo)
            Flying(st, geo)
        }
        val own = Home.settings.statusBar && SystemLayer.now != null && Home.settings.controlCenter
        LaunchedEffect(own) {
            val bars = androidx.core.view.WindowCompat.getInsetsController(activity.window, view); val top = androidx.core.view.WindowInsetsCompat.Type.statusBars()
            bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (own) bars.hide(top) else bars.show(top)
        }
        if (own) StatusLine(geo)
        EdgeTurn(st, geo)
        MenuPanel(st, geo)
        SearchPanel(st, geo, activity)
        Sheets(st, geo, activity)
        st.opening?.let { Growing(it) }
    }
}

/** The time and date on the left, Wi-Fi and battery on the right, in place of Android's status bar while the home screen is in front. */
@Composable private fun StatusLine(geo: Geo) {
    val d = LocalDensity.current; val b = Live.battery; val on = Quick.now.on
    LaunchedEffect(Live.time, Live.battery) { withContext(Dispatchers.Default) { Quick.refresh() } }
    Row(Modifier.fillMaxWidth().height(with(d) { maxOf(geo.top, 26.dp.toPx()).toDp() }).padding(horizontal = 22.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        @Composable fun t(s: String) = Words(s, size = 13.5.sp, weight = FontWeight.SemiBold, lines = 1, onWallpaper = true)
        t(Live.clock(Live.time)); t(Live.date("EEEdMMM")); Spacer(Modifier.weight(1f))
        @Composable fun sign(s: Sign, name: String) = Icon(s, Color.White, 17.dp, Modifier.semantics { contentDescription = name })
        if (Knob.QUIET in on) sign(Sign.MOON, "Do not disturb")
        if (Knob.AIRPLANE in on) sign(Sign.PLANE, "Flight mode")
        if (Knob.WIFI in on) sign(Sign.WIFI, "Wi-Fi is on")
        if (b != null) {
            t("${b.percent}%")
            Canvas(Modifier.size(27.dp, 13.dp).semantics { contentDescription = if (b.charging) "Charging" else "Battery" }) {
                val line = 1.2.dp.toPx(); val w = size.width - 3.dp.toPx(); val round = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()); val gap = 2.2.dp.toPx()
                drawRoundRect(Color.White.copy(alpha = 0.5f), Offset(line / 2, line / 2), Size(w - line, size.height - line), round, style = androidx.compose.ui.graphics.drawscope.Stroke(line))
                drawRoundRect(Color.White.copy(alpha = 0.5f), Offset(w + 1.dp.toPx(), size.height * 0.33f), Size(1.6.dp.toPx(), size.height * 0.34f), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
                drawRoundRect(if (b.charging) Color(0xFF5BD778) else if (b.percent <= 20) Color(0xFFFF8A7A) else Color.White, Offset(gap, gap), Size((w - gap * 2) * b.percent / 100f, size.height - gap * 2), androidx.compose.ui.geometry.CornerRadius(2.4.dp.toPx()))
            }
        }
    }
}

/** The icon that was tapped, growing into the app; and shrinking back into its place when the app is left. */
@Composable private fun Growing(o: Opening) {
    val pic = Icons.cached(o.app, rememberStyle()); val back = if (LocalInk.current.dark) Color(0xFF121416) else Color.White
    Canvas(Modifier.fillMaxSize()) {
        val v = o.at.value; fun mix(a: Float, b: Float) = a + (b - a) * v
        val r = Rect(mix(o.from.left, 0f), mix(o.from.top, 0f), mix(o.from.right, size.width), mix(o.from.bottom, size.height))
        val shape = Smooth((mix(o.from.width * 0.24f, 20.dp.toPx())).toDp())
        translate(r.left, r.top) { drawOutline(shape.createOutline(r.size, layoutDirection, this), back, alpha = (v * 25).coerceIn(0f, 1f)) }
        // From filling the card to the size Android's own opening screen shows it at.
        val s = minOf(mix(o.from.width, 120.dp.toPx()), r.width)
        if (pic != null) drawImage(pic, dstOffset = IntOffset((r.center.x - s / 2).toInt(), (r.center.y - s / 2).toInt()), dstSize = IntSize(s.toInt(), s.toInt()), filterQuality = FilterQuality.High)
    }
}

/** How far an item is from its place while the home screen steps back or comes forward. After sleep the middle arrives first. */
private fun GraphicsLayerScope.stepped(st: HomeState, geo: Geo, centre: Offset) {
    val d = st.depth.value; if (d == 0f) return
    val off = centre - Offset(geo.screen.width / 2, geo.screen.height / 2); val far = (off.getDistance() / (geo.screen.maxDimension / 2)).coerceIn(0f, 1f)
    val v = if (d > 0) d else (-d * 1.6f - 0.6f * (1 - far)).coerceIn(0f, 1f)
    val k = if (d > 0) 1 - 0.14f * v else 1 + 0.6f * v; scaleX = k; scaleY = k
    val push = if (d > 0) -0.10f else 0.5f; translationX = off.x * push * v; translationY = off.y * push * v
    if (d < 0) alpha = 1 - v
}

/** Grows in when it was not there before. */
@Composable private fun Modifier.born(st: HomeState, key: String): Modifier {
    val motion = LocalMotion.current; val k = remember { Animatable(if (st.seen.add(key) && motion) 0.3f else 1f) }
    LaunchedEffect(Unit) { k.animateTo(1f, lively(0.4f)) }
    val out by animateFloatAsState(if (st.going == key) 0f else 1f, calm(0.2f), label = "going")
    return graphicsLayer { val v = k.value * (0.2f + 0.8f * out); scaleX = v; scaleY = v; alpha = out }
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

fun Modifier.spot(st: HomeState, s: Spot): Modifier = onGloballyPositioned { st.spots[s] = it }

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
    val k by animateFloatAsState(if (st.pressed == s && LocalMotion.current) 0.88f else 1f, if (st.pressed == s) calm(0.18f) else lively(0.35f), label = "tile")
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
        if (named) Words(title, Modifier.padding(top = 5.dp).widthIn(max = size * 1.75f).graphicsLayer { if (st.lifted(s)) alpha = 0f }.clearAndSetSemantics { }, 12.5.sp, weight = FontWeight.Medium, lines = 1, align = TextAlign.Center, onWallpaper = onWallpaper)
    }
}

/** A small wobble, different for each item. Off when animations are off. */
@Composable fun Modifier.jiggle(on: Boolean, seed: Int): Modifier {
    if (!LocalMotion.current) return this
    val much by animateFloatAsState(if (on) 1f else 0f, tween(260), label = "how much")
    if (!on && much == 0f) return this
    val t = rememberInfiniteTransition(label = "jiggle")
    val a by t.animateFloat(-1f, 1f, infiniteRepeatable(tween(130 + seed.mod(5) * 9, easing = FastOutSlowInEasing), RepeatMode.Reverse, StartOffset(seed.mod(7) * 30)), label = "jiggle")
    return graphicsLayer { val turn = (110 * density / size.maxDimension.coerceAtLeast(1f)).coerceAtMost(1f); rotationZ = a * 1.7f * turn * much; translationY = a * 0.6f * density * much }
}

@Composable private fun PageGrid(st: HomeState, geo: Geo, page: Int) {
    val l = st.desk; val d = LocalDensity.current; val icon = with(d) { geo.icon.toDp() }
    val into = (st.drop as? Drop.Into)?.id
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { // places are already mirrored by Geo
        Box(Modifier.fillMaxSize()) {
            for ((n, id) in l.onPage(st.side, page).sortedBy { l.positions(st.side).getValue(it).let { p -> p.y * 10 + p.x } }.withIndex()) key(id) {
                val item = l.items.getValue(id); val p = l.positions(st.side).getValue(id); val (w, h) = l.span(id, st.side)
                val r = if (item is WidgetItem) geo.widgetRect(p, w, h) else geo.rect(p, w, h); val s = Spot.OnPage(id)
                // A little later for each next one, so that they move up like a wave. A turned screen starts anew.
                val at by key(geo) { animateIntOffsetAsState(IntOffset(r.left.toInt(), r.top.toInt()), if (LocalMotion.current && !st.lifted(s)) calm(0.32f + 0.012f * n) else snap(), label = "place") }
                Box(Modifier.offset { at }.size(with(d) { r.width.toDp() }, with(d) { r.height.toDp() }).graphicsLayer { stepped(st, geo, r.center) }.born(st, id).jiggle(st.editing && !st.lifted(s), id.hashCode()), Alignment.TopCenter) {
                    val top = with(d) { geo.iconTop.toDp() }
                    val name = !Home.settings.largeIcons
                    val plate by animateFloatAsState(if (into == id && item !is WidgetItem) 1f else 0f, if (LocalMotion.current) lively(0.3f) else snap(), label = "plate")
                    if (plate > 0.01f) Box(Modifier.padding(top = top).requiredSize(icon * 1.24f).offset(y = -icon * 0.12f).graphicsLayer { val k = 0.7f + 0.3f * plate; scaleX = k; scaleY = k; alpha = plate.coerceIn(0f, 1f) }.glass(icon * 0.3f))
                    when (item) {
                        is AppItem -> AppTile(st, s, icon, name, Modifier.padding(top = top), picture = { AppPicture(item.app, icon) }, title = Home.apps[item.app]?.label ?: item.app.substringBefore('/'))
                        is FolderItem -> AppTile(st, s, icon, name, Modifier.padding(top = top), picture = { FolderPicture(item, icon) }, title = item.name, count = item.apps.sumOf { Badges.of(it) })
                        is WidgetItem -> WidgetTile(st, s, item, with(d) { r.width.toDp() }, with(d) { r.height.toDp() }, into == id)
                    }
                    val name2 = when (item) { is WidgetItem -> Widgets.name(st.front(item)) + " widget"; is FolderItem -> item.name; is AppItem -> Home.apps[item.app]?.label ?: "" }
                    Popping(st.editing && !st.lifted(s), if (item is WidgetItem) Modifier.align(AbsoluteAlignment.TopLeft).offset((-20).dp, (-20).dp) else Modifier.align(Alignment.TopCenter).offset(x = -icon / 2, y = top - 24.dp)) {
                        RemoveBadge("Remove $name2", Modifier) { st.away(id) { it.remove(id) } }
                    }
                }
            }
        }
    }
}

@Composable private fun Popping(on: Boolean, modifier: Modifier, content: @Composable () -> Unit) =
    if (LocalMotion.current) AnimatedVisibility(on, modifier, enter = scaleIn(lively(0.35f)), exit = scaleOut(calm(0.2f))) { content() } else if (on) Box(modifier) { content() } else Unit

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
            fun near() = 1 - kotlin.math.abs(st.pager.currentPage + st.pager.currentPageOffsetFraction - i).coerceAtMost(1f)
            if (i == n - 1) Box(Modifier.size(9.dp).graphicsLayer { alpha = 0.5f + 0.5f * near() }) {
                Canvas(Modifier.fillMaxSize()) { val s = size.width * 0.4f; for (x in 0..1) for (y in 0..1) drawRoundRect(Color.White, Offset(x * size.width * 0.6f, y * size.width * 0.6f), Size(s, s), androidx.compose.ui.geometry.CornerRadius(s / 4)) }
            } else Box(Modifier.size(7.dp).graphicsLayer { alpha = 0.45f + 0.55f * near() }.background(Color.White, CircleShape))
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable private fun Dock(st: HomeState, geo: Geo) {
    val d = LocalDensity.current; val s = Home.settings; val l = st.desk
    val dock = l.dock.filter { it in Home.apps }; val recents = Home.dockRecents()
    val count = dock.size + recents.size + if (s.dockLibrary) 1 else 0
    if (count == 0 && st.drag == null) return
    // Many apps make the icons smaller rather than the bar wider than the screen.
    val pad = 10.dp; val gap = 13.dp
    val icon = minOf(with(d) { geo.icon.toDp() }, 76.dp, (with(d) { geo.screen.width.toDp() } - 48.dp - pad * 2 - 30.dp) / count.coerceAtLeast(1) - gap)
    // Customize and the colour picker sit where the Dock is, so the Dock makes room.
    val shown by animateFloatAsState(if (st.sheet == Sheet.CUSTOMIZE || st.sheet == Sheet.PICK_COLOUR) 0f else 1f, calm(0.3f), label = "dock")
    Box(Modifier.fillMaxWidth().graphicsLayer { val v = st.depth.value; alpha = shown; transformOrigin = TransformOrigin(0.5f, 1f); if (v > 0) { scaleX = 1 - 0.07f * v; scaleY = scaleX } else translationY = -v * 170.dp.toPx() }.offset(y = with(d) { geo.dockTop.toDp() }).height(with(d) { geo.dockHeight.toDp() }), Alignment.Center) {
        LookaheadScope { Box {
          val motion = LocalMotion.current
          fun Modifier.slides() = if (motion) animateBounds(this@LookaheadScope, boundsTransform = { _, _ -> calm(0.36f) }) else this
          Box(Modifier.matchParentSize().slides().glass(31.dp))
          Row(Modifier.padding(pad), Arrangement.spacedBy(gap), Alignment.CenterVertically) {
            if (count == 0) Spacer(Modifier.size(icon))
            for (a in dock) key(a) {
                Box(Modifier.slides().born(st, "dock $a").jiggle(st.editing && !st.lifted(Spot.InDock(a)), a.hashCode())) {
                    AppTile(st, Spot.InDock(a), icon, false)
                    Popping(st.editing && !st.lifted(Spot.InDock(a)), Modifier.offset((-24).dp, (-24).dp)) { RemoveBadge("Remove ${Home.apps[a]?.label} from the Dock", Modifier) { st.away("dock $a") { it.undock(a) } } }
                }
            }
            if (dock.isNotEmpty() && (recents.isNotEmpty() || s.dockLibrary)) Box(Modifier.slides().size(1.dp, icon * 0.8f).background(LocalInk.current.line))
            for (a in recents) key("recent", a) { AppTile(st, Spot.Recent(a), icon, false, Modifier.slides().born(st, "recent $a")) }
            if (s.dockLibrary) AppTile(st, Spot.LibraryButton, icon, false, Modifier.slides(), picture = { LibraryPicture(icon) }, title = "App Library")
          }
        } }
    }
}

@Composable internal fun LibraryPicture(size: Dp) {
    val apps = remember(Home.apps, Home.usage) { Home.apps.values.sortedByDescending { Home.usage.opens[it.key] ?: 0 }.take(4).map { it.key } }
    val gap = size * 0.09f; val small = (size - gap * 3) / 2
    Box(Modifier.size(size).glass(size * 0.24f, LocalInk.current.fill).padding(gap)) { for ((i, a) in apps.withIndex()) AppPicture(a, small, Modifier.offset((small + gap) * (i % 2), (small + gap) * (i / 2))) }
}

@Composable private fun EditBar(st: HomeState, geo: Geo) {
    val d = LocalDensity.current; var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = with(d) { geo.top.toDp() } + 2.dp, start = 24.dp, end = 24.dp), Arrangement.SpaceBetween, Alignment.Top) {
        Column(horizontalAlignment = Alignment.Start) {
            GlassButton("Edit") { open = !open }
            Popped(open) { Column(Modifier.padding(top = 8.dp).width(250.dp).glass(24.dp).padding(6.dp)) {
                MenuRow("Add Widget", Sign.WIDGETS) { open = false; st.addToToday = false; st.sheet = Sheet.WIDGETS }
                MenuRow("Customize", Sign.BRUSH) { open = false; st.sheet = Sheet.CUSTOMIZE }
                MenuRow("Edit Pages", Sign.PAGES) { open = false; st.sheet = Sheet.PAGES }
                MenuRow("Close Gaps", Sign.UP) { open = false; Home.edit { it.closeGaps(st.side) } }
                MenuRow("Slate Settings", Sign.GEAR) { open = false; st.sheet = Sheet.SETTINGS }
            } }
        }
        GlassButton("Done") { st.editing = false }
    }
}

@Composable private fun Popped(on: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(on, enter = if (LocalMotion.current) scaleIn(lively(0.32f), 0.3f, TransformOrigin(0.1f, 0f)) + fadeIn() else EnterTransition.None,
    exit = if (LocalMotion.current) scaleOut(calm(0.22f), 0.4f, TransformOrigin(0.1f, 0f)) + fadeOut() else ExitTransition.None) { content() }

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
    val sink = st.landing?.first == Spot.Inside; val motion = LocalMotion.current; val lift = remember(d) { Animatable(1f) }
    LaunchedEffect(d, held, sink) { val to = if (sink) 0.28f else if (!held) 1f else if (d.item is WidgetItem) 1.04f else 1.15f; if (motion) lift.animateTo(to, if (held) lively(0.28f) else calm(0.28f)) else lift.snapTo(to) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.fillMaxSize()) { Box(Modifier.offset { (if (held) d.topLeft else st.landingAt.value).let { IntOffset(it.x.toInt(), it.y.toInt()) } }.graphicsLayer { val k = lift.value; scaleX = k; scaleY = k; alpha = if (held) 0.94f else 1f }) {
            val i = d.item
            if (i is WidgetItem) WidgetFace(st.front(i), size, with(LocalDensity.current) { d.start.height.toDp() }, still = true)
            else if (i is FolderItem) FolderPicture(i, size) else d.from.app?.let { AppPicture(it, size) }
        } }
    }
}
