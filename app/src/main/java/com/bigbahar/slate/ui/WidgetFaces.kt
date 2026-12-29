package com.bigbahar.slate.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bigbahar.slate.*
import com.bigbahar.slate.core.*
import com.bigbahar.slate.core.Size as Cells
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.TimeZone

val WIDGET_CORNER = 26.dp

/** A widget or stack on a page or in Today View. Touches are handled by [HomeState.gestures], except inside Android widgets. */
@Composable fun WidgetTile(st: HomeState, s: Spot, item: WidgetItem, w: Dp, h: Dp, marked: Boolean = false) {
    DisposableEffect(s) { onDispose { st.spots.remove(s) } }
    val src = remember { MutableInteractionSource() }; val focus by src.collectIsFocusedAsState()
    val pager = rememberPagerStateFor(st, item); val now = item.widgets[pager.currentPage.coerceIn(item.widgets.indices)]
    val name = remember(now.kind, now.androidId, Widgets.version) { Widgets.name(now) }; val turning = rememberCoroutineScope()
    fun turn(by: Int) { turning.launch { pager.animateScrollToPage((pager.currentPage + by).coerceIn(item.widgets.indices)) } }
    val title = name + if (item.widgets.size > 1) " widget, ${pager.currentPage + 1} of ${item.widgets.size} in a stack" else " widget"
    Box(Modifier.semantics {
        contentDescription = title; onLongClick("Options") { st.hold(s); true }
        if (item.widgets.size > 1) customActions = listOf(CustomAccessibilityAction("Next widget") { turn(1); true }, CustomAccessibilityAction("Previous widget") { turn(-1); true })
        if (!Widgets.isAndroid(now.kind)) { role = Role.Button; onClick("Open") { st.tap(s); true } }
    }.onKeyEvent {
        val up = it.type == KeyEventType.KeyUp
        when {
            it.key == Key.Menu || it.key == Key.F10 && it.isShiftPressed -> { if (up) st.hold(s); true }
            item.widgets.size > 1 && (it.key == Key.PageDown || it.key == Key.PageUp) -> { if (up) turn(if (it.key == Key.PageDown) 1 else -1); true }
            it.key == Key.Enter || it.key == Key.Spacebar || it.key == Key.DirectionCenter -> { if (up) st.tap(s); true }
            else -> false
        }
    }.focusable(interactionSource = src).size(w, h).spot(st, s).graphicsLayer { if (st.lifted(s)) alpha = 0f }
        .then(if (marked || focus) Modifier.border(4.dp, Color(0xB3000000), Smooth(WIDGET_CORNER)).border(2.5.dp, Color.White, Smooth(WIDGET_CORNER)) else Modifier)) {
        if (item.widgets.size == 1) WidgetFace(item.widgets[0], w, h)
        else {
            VerticalPager(pager, Modifier.fillMaxSize().clip(Smooth(WIDGET_CORNER)), userScrollEnabled = !st.editing, key = { item.widgets.getOrNull(it)?.id ?: it }) { i -> item.widgets.getOrNull(i)?.let { WidgetFace(it, w, h) } }
            StackDots(pager, item.widgets.size, st.editing, Modifier.align(Alignment.CenterEnd).offset(x = 13.dp))
        }
        // Above the widget, so that a finger moves it instead of pressing its buttons.
        if (st.editing) Box(Modifier.matchParentSize().pointerInput(Unit) { })
    }
}

/** The stack stays on the same widget when its page is built again. */
@Composable private fun rememberPagerStateFor(st: HomeState, item: WidgetItem): PagerState {
    val pager = androidx.compose.foundation.pager.rememberPagerState(st.stackAt[item.id]?.coerceIn(item.widgets.indices) ?: 0) { item.widgets.size }
    LaunchedEffect(pager, item.id) { snapshotFlow { pager.settledPage }.collect { st.stackAt[item.id] = it } }
    return pager
}

/** Beside the stack, and only while it turns or is being arranged. */
@Composable private fun StackDots(pager: PagerState, n: Int, always: Boolean, modifier: Modifier) {
  val seen by androidx.compose.animation.core.animateFloatAsState(if (always || pager.isScrollInProgress) 1f else 0f, androidx.compose.animation.core.tween(if (always || pager.isScrollInProgress) 150 else 700, if (always || pager.isScrollInProgress) 0 else 900), label = "dots")
  Column(modifier.graphicsLayer { alpha = seen }, Arrangement.spacedBy(5.dp)) {
    for (i in 0 until n) Box(Modifier.size(6.dp).background(Color.White.copy(alpha = if (i == pager.currentPage) 1f else 0.45f), CircleShape))
  }
}

@Composable fun WidgetFace(ref: WidgetRef, w: Dp, h: Dp, still: Boolean = false) = CompositionLocalProvider(
    // Pages are laid out from the left in every language; what is inside a widget follows the language.
    androidx.compose.ui.platform.LocalLayoutDirection provides if (androidx.compose.ui.platform.LocalConfiguration.current.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) LayoutDirection.Rtl else LayoutDirection.Ltr) {
    val box = Modifier.size(w, h)
    when (Own.of(ref.kind)) {
        Own.CLOCK -> ClockFace(box, w, h)
        Own.CALENDAR -> CalendarFace(box, w, h)
        Own.BATTERY -> BatteryFace(box, w, h)
        Own.WEATHER -> WeatherFace(box, w, h)
        Own.PHOTOS -> PhotosFace(box, ref, w)
        null -> AndroidFace(box, ref, w, h, still)
    }
}

/** The plate behind Slate's own widgets: plain white or near black, and glass only when the icons are clear or tinted too. */
@Composable private fun Modifier.plate(colour: Color = LocalInk.current.widget) = if (glassy) glass(WIDGET_CORNER) else background(colour, Smooth(WIDGET_CORNER))
private val glassy get() = Home.settings.look == Look.CLEAR || Home.settings.look == Look.TINTED
/** Everything in a widget grows with it. 1 is a small widget on an 11-inch tablet. */
private fun scaleOf(w: Dp, h: Dp) = (minOf(w.value, h.value, 160f) / 126).coerceIn(0.9f, 1.3f)
/** The red that calendars use, and the paler one that can be read on black. */
private val red @Composable get() = if (LocalInk.current.dark) Color(0xFFFF6961) else Color(0xFFD70015)
/** Whether two parts go side by side. A small widget is a little wider than high too, but holds only one part. */
private fun wide(w: Dp, h: Dp) = w > h * if (tall(h)) 1.15f else 1.7f
private fun tall(h: Dp) = h > 200.dp

// --- clock ---

@Composable private fun ClockFace(box: Modifier, w: Dp, h: Dp) {
    val k = scaleOf(w, h); val big = w > 560.dp; val pad = if (w < 200.dp) 6.dp else 14.dp
    // The clock is black in the light too, with a white dial, so that it is a clock at first sight.
    CompositionLocalProvider(LocalInk provides if (glassy) LocalInk.current else remember { Ink(true) }) { Box(box.plate().padding(pad), Alignment.Center) {
        val face = minOf(w, h) - pad * 2
        when {
            wide(w, h) && !tall(h) -> Row(Modifier.fillMaxSize(), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { Dial(face); ClockWords(k) }
            wide(w, h) -> Row(Modifier.fillMaxSize(), Arrangement.spacedBy(if (big) 40.dp else 20.dp), Alignment.CenterVertically) { Dial(minOf(face, w * 0.55f)); ClockWords(if (big) 1.6f else 1.1f) }
            else -> Dial(face)
        }
    } }
}

@Composable private fun ClockWords(k: Float) = Column {
    Words(Live.date("EEEE"), size = (13 * k).sp, color = Color(0xFFFF9F0A), weight = FontWeight.SemiBold, lines = 1)
    Words(Live.clock(Live.time), size = (36 * k).sp, lines = 1)
    Words(Live.date("MMMMd"), size = (14 * k).sp, color = LocalInk.current.soft, lines = 1)
    Live.alarm?.takeIf { it - Live.time < 86_400_000 }?.let { a ->
        Row(Modifier.padding(top = (8 * k).dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(Sign.CLOCK, LocalInk.current.soft, (15 * k).dp); Words("Alarm ${Live.clock(a)}", size = (13 * k).sp, color = LocalInk.current.soft, lines = 1) }
    }
}

@Composable private fun Dial(size: Dp) {
    val ink = LocalInk.current; val text = rememberTextMeasurer(); val density = androidx.compose.ui.platform.LocalDensity.current; val owner = LocalLifecycleOwner.current; val motion = LocalMotion.current
    var at by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // With animations off there is no second hand, so the minute tick is enough.
    LaunchedEffect(Live.time) { at = System.currentTimeMillis() }
    if (motion) LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { at = System.currentTimeMillis(); delay(1000 - at % 1000) } } }
    val face = Color.White; val black = Color(0xFF111114); val second = Color(0xFFFF9500)
    val numbers = remember(size, ink.dark) { (1..12).map { n -> text.measure("$n", TextStyle(black, with(density) { (size * 0.095f).toSp() }, FontWeight.Medium, fontFamily = Inter)) } }
    Canvas(Modifier.size(size)) {
        val c = center; val r = this.size.minDimension / 2; val t = Calendar.getInstance().apply { timeInMillis = at }
        drawCircle(face, r, c); drawCircle(ink.line, r - 0.5.dp.toPx(), c, style = Stroke(1.dp.toPx()))
        for (i in 0 until 60) rotate(i * 6f, c) { drawLine(black.copy(alpha = if (i % 5 == 0) 0.9f else 0.35f), Offset(c.x, c.y - r * 0.95f), Offset(c.x, c.y - r * 0.90f), r * 0.014f, StrokeCap.Round) }
        for ((i, m) in numbers.withIndex()) { val a = Math.toRadians((i + 1) * 30.0); drawText(m, topLeft = Offset(c.x + (Math.sin(a) * r * 0.75).toFloat() - m.size.width / 2, c.y - (Math.cos(a) * r * 0.75).toFloat() - m.size.height / 2)) }
        val s = t.get(Calendar.SECOND); val m = t.get(Calendar.MINUTE) + s / 60f; val hr = t.get(Calendar.HOUR) + m / 60f
        fun hand(turn: Float, long: Float, thick: Float, colour: Color, tail: Float = 0f) = rotate(turn, c) { drawLine(colour, Offset(c.x, c.y + r * tail), Offset(c.x, c.y - r * long), r * thick, StrokeCap.Round) }
        hand(hr * 30, 0.48f, 0.065f, black); hand(m * 6, 0.72f, 0.05f, black)
        if (motion) hand(s * 6f, 0.80f, 0.016f, second, 0.16f)
        drawCircle(if (motion) second else black, r * 0.045f, c)
    }
}

// --- calendar ---

@Composable private fun CalendarFace(box: Modifier, w: Dp, h: Dp) {
    val ink = LocalInk.current; val k = scaleOf(w, h).coerceAtMost(1.1f); val events = Live.events; val inner = h - if (w < 200.dp) 28.dp else 32.dp
    LaunchedEffect(Unit) { if (Live.events == null) Live.readEvents() }
    @Composable fun Day() = Column {
        Words(Live.date("EEEE").uppercase(), size = 12.sp, color = red, weight = FontWeight.SemiBold, lines = 1)
        Words(Live.date("d"), size = (34 * k).sp, lines = 1)
    }
    @Composable fun Coming(room: Dp, modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy((7 * k).dp)) {
        when {
            events == null -> Words("Tap to show your events", size = (13 * k).sp, color = ink.soft)
            events.isEmpty() -> Words(if (w < 200.dp) "No events" else "No events this week", size = (13 * k).sp, color = ink.soft)
            else -> for (e in events.take((room.value / (43 * k)).toInt().coerceAtLeast(1))) EventRow(e, k)
        }
    }
    Box(box.plate().padding(if (w < 200.dp) 14.dp else 16.dp)) {
        when {
            wide(w, h) && tall(h) -> Row(Modifier.fillMaxSize(), Arrangement.spacedBy(30.dp)) { Month(Modifier.weight(1f), inner); if (events.isNullOrEmpty()) Column(Modifier.weight(0.8f).fillMaxHeight(), Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) { Day(); Coming(45.dp) } else Coming(inner, Modifier.weight(1f)) }
            tall(h) -> Column(Modifier.fillMaxSize()) { Day(); Coming(inner - (70 * k).dp, Modifier.padding(top = 8.dp)) }
            wide(w, h) -> Row(Modifier.fillMaxSize(), Arrangement.spacedBy(14.dp)) { Box(Modifier.weight(0.38f)) { Day() }; Coming(inner, Modifier.weight(0.62f)) }
            else -> Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) { Day(); Coming(45.dp) }
        }
    }
}

@Composable private fun EventRow(e: Live.Event, k: Float) = Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(9.dp)) {
    Box(Modifier.width(4.dp).fillMaxHeight().background(if (e.colour == 0) LocalInk.current.accent else Color(e.colour).copy(alpha = 1f), CircleShape))
    Column {
        Words(e.title, size = (14.5f * k).sp, weight = FontWeight.Medium, lines = 1)
        val day = if (Live.sameDay(e.begin, Live.time) || e.begin < Live.time) "" else if (Live.sameDay(e.begin, Live.time + 86_400_000)) "Tomorrow " else Live.date("EEE", e.begin) + " "
        Words((day + if (e.allDay) "all day" else "${Live.clock(e.begin)} – ${Live.clock(e.end)}").replaceFirstChar { it.uppercase() }, size = (12.5f * k).sp, color = LocalInk.current.soft, lines = 1)
    }
}

@Composable private fun Month(modifier: Modifier, h: Dp) {
    val ink = LocalInk.current; val today = Calendar.getInstance().apply { timeInMillis = Live.time }
    val first = (today.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }; val lead = (first.get(Calendar.DAY_OF_WEEK) - first.firstDayOfWeek + 7) % 7; val days = today.getActualMaximum(Calendar.DAY_OF_MONTH)
    val rows = (lead + days + 6) / 7; val row = (h - 26.dp) / (rows + 1)
    Column(modifier) {
        Words(Live.date("LLLL").uppercase(), Modifier.height(26.dp).padding(start = 8.dp), 12.sp, red, FontWeight.SemiBold, 1)
        for (y in -1 until rows) Row(Modifier.fillMaxWidth().height(row)) { for (x in 0..6) Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
            val n = y * 7 + x - lead + 1; val on = y >= 0 && n == today.get(Calendar.DAY_OF_MONTH)
            if (y < 0) { val d = (first.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, x - lead) }; Words(Live.date("EEEEE", d.timeInMillis), size = 12.sp, color = ink.soft, weight = FontWeight.SemiBold) }
            else if (n in 1..days) { if (on) Box(Modifier.size(minOf(row, 34.dp) - 2.dp).background(Color(0xFFD70015), CircleShape)); Words("$n", size = 14.sp, color = if (on) Color.White else ink.main, weight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
        } }
    }
}

// --- battery ---

@Composable private fun BatteryFace(box: Modifier, w: Dp, h: Dp) {
    val b = Live.battery; val ink = LocalInk.current; val k = scaleOf(w, h); val low = b != null && b.percent <= 15 && !b.charging
    val state = when { b == null -> "Reading…"; b.full || b.charging && b.percent == 100 -> "Full"; b.charging -> "Charging"; low -> "Low"; else -> "On battery" }
    @Composable fun Ring(size: Dp) = Box(Modifier.size(size), Alignment.Center) {
        val on = if (low) Color(0xFFFF3B30) else ink.on
        Canvas(Modifier.fillMaxSize()) {
            val t = this.size.width * 0.095f; val a = Size(this.size.width - t, this.size.height - t); val o = Offset(t / 2, t / 2)
            drawArc(ink.fill, 0f, 360f, false, o, a, style = Stroke(t)); if (b != null) drawArc(on, -90f, 3.6f * b.percent, false, o, a, style = Stroke(t, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(if (b?.charging == true) Sign.BOLT else Sign.TABLET, if (low) ink.danger else ink.main, size * 0.19f)
            Words(b?.let { "${it.percent}%" } ?: "–", size = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 0.185f).toSp() }, weight = FontWeight.SemiBold, lines = 1)
        }
    }
    val left = b?.leftMs?.takeIf { it > 0 }?.let { ms -> val m = ms / 60_000; if (m >= 60) "Full in ${m / 60} h ${m % 60} min" else "Full in $m min" }
    @Composable fun Facts(big: Float, all: Boolean, align: Alignment.Horizontal = Alignment.Start) = Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = align) {
        Words(state, size = (18 * big).sp, color = if (low) ink.danger else ink.main, weight = FontWeight.SemiBold, lines = 1)
        if (left != null) Words(left, size = (13 * big).sp, color = ink.soft, lines = 1)
        if (all && b != null) Words("${Forecast.degrees(b.celsius.toDouble(), Home.settings.fahrenheit)} battery temperature", size = (13 * big).sp, color = ink.soft, lines = 1)
    }
    Box(box.plate().padding(if (w < 200.dp) 14.dp else 16.dp), Alignment.Center) {
        val size = minOf(w, h) - if (w < 200.dp) 28.dp else 32.dp
        when {
            tall(h) && !wide(w, h) -> Column(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Ring(size - 84.dp); Facts(1f, true, Alignment.CenterHorizontally) }
            wide(w, h) -> Row(Modifier.fillMaxSize(), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) { Ring(minOf(size, w * 0.5f)); Facts(if (w > 560.dp) 1.4f else k, true) }
            else -> Ring(size)
        }
    }
}

// --- weather ---

val Sky.sign get() = when (this) { Sky.CLEAR -> Sign.SUN; Sky.PART -> Sign.PART; Sky.CLOUD -> Sign.CLOUD; Sky.FOG -> Sign.FOG; Sky.RAIN -> Sign.RAIN; Sky.SNOW -> Sign.SNOW; Sky.STORM -> Sign.STORM }
private fun sign(s: Sky, day: Boolean) = if (s == Sky.CLEAR && !day) Sign.MOON else s.sign

@Composable private fun WeatherFace(box: Modifier, w: Dp, h: Dp) {
    val f = Weather.now?.takeIf { it.place == Home.settings.city }; val city = Home.settings.city; val f1 = Home.settings.fahrenheit; val k = if (tall(h)) 1.05f else scaleOf(w, h).coerceAtMost(1.15f)
    val glass = glassy; val ink = LocalInk.current
    val sky = when {
        f == null || !f.day -> listOf(Color(0xFF101B3A), Color(0xFF2A3A66))
        f.sky == Sky.CLEAR || f.sky == Sky.PART -> listOf(Color(0xFF1E62B0), Color(0xFF3B86C4))
        f.sky == Sky.CLOUD || f.sky == Sky.FOG || f.sky == Sky.SNOW -> listOf(Color(0xFF3B4A57), Color(0xFF4C5D6B))
        else -> listOf(Color(0xFF26343F), Color(0xFF43586A))
    }
    val main = if (glass) ink.main else Color.White; val soft = if (glass) ink.soft else Color(0xFFDDE8F0); val sun = if (glass) ink.main else Color(0xFFFFD66B)
    val zone = remember(f?.offset) { java.util.SimpleTimeZone((f?.offset ?: 0) * 1000, "there") }
    @Composable fun Pic(s: Sky, day: Boolean, size: Dp) = Icon(sign(s, day), if (s == Sky.CLEAR || s == Sky.PART) sun else main, size)
    @Composable fun Now(f: Forecast) = Column {
        Words(f.place.name, size = (15 * k).sp, color = main, weight = FontWeight.SemiBold, lines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((8 * k).dp)) { Words(Forecast.degrees(f.temp, f1), size = (36 * k).sp, color = main, lines = 1); Pic(f.sky, f.day, (26 * k).dp) }
        Words(f.sky.words, size = (13 * k).sp, color = main, weight = FontWeight.Medium, lines = 1)
        f.days.firstOrNull()?.let { Words("H:${Forecast.degrees(it.high, f1)} L:${Forecast.degrees(it.low, f1)}", Modifier.semantics { contentDescription = "High ${Forecast.degrees(it.high, f1)}, low ${Forecast.degrees(it.low, f1)}" }, (13 * k).sp, soft, lines = 1) }
        // An old forecast says how old it is, instead of passing for a new one.
        if (w > 200.dp && Live.time - f.at > 2 * 3600_000L) Words("From ${Live.clock(f.at)}", size = (12.5f * k).sp, color = soft, lines = 1)
    }
    @Composable fun Hours(f: Forecast, n: Int) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { for (x in f.hours.take(n)) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Words(Live.date("j", x.time, zone), size = (13 * k).sp, color = soft, lines = 1); Pic(x.sky, x.day, (19 * k).dp); Words(Forecast.degrees(x.temp, f1), size = (13 * k).sp, color = main, weight = FontWeight.Medium, lines = 1) } }
    @Composable fun Days(f: Forecast, n: Int) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy((9 * k).dp)) {
        val lo = f.days.minOf { it.low }; val hi = f.days.maxOf { it.high }.coerceAtLeast(lo + 1)
        for ((i, d) in f.days.take(n).withIndex()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Words(if (i == 0) "Today" else Live.date("EEE", d.time, zone), Modifier.width((54 * k).dp), (15 * k).sp, main, FontWeight.Medium, 1); Pic(d.sky, true, (22 * k).dp)
            Words(Forecast.degrees(d.low, f1), Modifier.width((36 * k).dp), (15 * k).sp, soft, lines = 1)
            Canvas(Modifier.weight(1f).height(5.dp)) { val a = ((d.low - lo) / (hi - lo)).toFloat() * size.width; val b = ((d.high - lo) / (hi - lo)).toFloat() * size.width; val r = CornerRadius(size.height / 2)
                drawRoundRect(main.copy(alpha = 0.2f), cornerRadius = r); drawRoundRect(sun, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - b else a, 0f), Size((b - a).coerceAtLeast(size.height), size.height), r) }
            Words(Forecast.degrees(d.high, f1), Modifier.width((36 * k).dp), (15 * k).sp, main, FontWeight.Medium, 1)
        }
    }
    Box(box.then(if (glass) Modifier.glass(WIDGET_CORNER) else Modifier.background(Brush.verticalGradient(sky), Smooth(WIDGET_CORNER))).padding(if (w < 200.dp) 14.dp else 16.dp)) {
        when {
            f == null -> Column(Modifier.fillMaxSize(), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(Sign.PART, sun, (32 * k).dp); Words(city?.name ?: "Weather", size = (15 * k).sp, color = main, weight = FontWeight.SemiBold, lines = 1)
                Words(if (city == null) "Tap to choose a city" else Weather.note ?: "Looking…", size = (13 * k).sp, color = soft, align = androidx.compose.ui.text.style.TextAlign.Center)
            }
            wide(w, h) && tall(h) -> Row(Modifier.fillMaxSize(), Arrangement.spacedBy(30.dp)) { Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.SpaceBetween) { Now(f); Hours(f, 5) }; Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { Days(f, 7) } }
            tall(h) -> Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) { Now(f); if (h > 330.dp) Hours(f, 5); Days(f, ((h - 150.dp) / 30.dp).toInt().coerceIn(3, 7)) }
            wide(w, h) -> Row(Modifier.fillMaxSize(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Box(Modifier.weight(0.42f)) { Now(f) }; Box(Modifier.weight(0.58f)) { Hours(f, 4) } }
            else -> Now(f)
        }
    }
}

// --- photos ---

@Composable private fun PhotosFace(box: Modifier, ref: WidgetRef, w: Dp) {
    val files = Photos.files
    if (files.isEmpty()) return Column(box.plate().padding(if (w < 200.dp) 14.dp else 16.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(Sign.PICTURE, LocalInk.current.accent, 32.dp); Words("Tap to choose photos", weight = FontWeight.Medium, align = androidx.compose.ui.text.style.TextAlign.Center)
    }
    // Two Photos widgets start at different pictures.
    val file = files[((Live.time / (15 * 60_000) + ref.id.hashCode().mod(97)) % files.size).toInt()]
    val pic by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull() } ?: value }
    Crossfade(pic, box.clip(Smooth(WIDGET_CORNER)).background(LocalInk.current.fill), if (LocalMotion.current) androidx.compose.animation.core.tween(600) else androidx.compose.animation.core.snap(), "photo") { p -> if (p != null) Image(p, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

// --- widgets of other apps ---

@Composable private fun AndroidFace(box: Modifier, ref: WidgetRef, w: Dp, h: Dp, still: Boolean) {
    val info = remember(ref.androidId, Widgets.version) { Widgets.info(ref.androidId) }
    if (info == null) return Column(box.plate().padding(if (w < 200.dp) 14.dp else 16.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(Sign.WIDGETS, LocalInk.current.accent, 34.dp); Words(remember(ref.kind) { Widgets.name(ref) }, weight = FontWeight.SemiBold, lines = 1); Words("Tap to connect it again", size = 14.sp, color = LocalInk.current.soft)
    }
    if (still) {
        val p = remember(ref.androidId) { Widgets.picture(ref.androidId)?.asImageBitmap() }
        return if (p != null) Image(p, null, box.clip(Smooth(WIDGET_CORNER)), contentScale = ContentScale.Fit) else Box(box.plate())
    }
    key(ref.androidId) { AndroidView({ Widgets.view(it, ref.androidId) }, box.clip(Smooth(WIDGET_CORNER)), update = { Widgets.resized(it, w.value, h.value) }) }
}

/** The little coloured number on an icon. */
@Composable fun Count(n: Int, modifier: Modifier) = Box(modifier.defaultMinSize(24.dp, 24.dp).background(Color(0xFFD42B1E), CircleShape).padding(horizontal = 6.dp), Alignment.Center) { Words(if (n > 99) "99+" else "$n", size = 13.sp, color = Color.White, weight = FontWeight.SemiBold, lines = 1) }
