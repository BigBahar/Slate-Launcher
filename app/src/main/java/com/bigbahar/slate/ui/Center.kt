package com.bigbahar.slate.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import com.bigbahar.slate.*
import com.bigbahar.slate.core.*
import com.bigbahar.slate.core.Tile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Where the finger has Control Center: 0 is away, 1 is open. Null once it let go; then [open] says where it goes, at [speed] per second. */
class Pull(open: Boolean) { var finger by mutableStateOf<Float?>(null); var open by mutableStateOf(open); var speed = 0f
    fun letGo(v: Float) { speed = v; open = if (v > 0.8f) true else if (v < -0.8f) false else (finger ?: 1f) > 0.45f; finger = null }
}

private val CELL = 76.dp; private val GAP = 14.dp
private val signs = mapOf(Knob.WIFI to Sign.WIFI, Knob.BLUETOOTH to Sign.BLUETOOTH, Knob.AIRPLANE to Sign.PLANE, Knob.BRIGHTNESS to Sign.SUN, Knob.VOLUME to Sign.SOUND, Knob.ROTATION to Sign.TURN, Knob.QUIET to Sign.MOON, Knob.DARK to Sign.HALF,
    Knob.TORCH to Sign.TORCH, Knob.SCREENSHOT to Sign.SHOT, Knob.LOCK to Sign.LOCK, Knob.TIMER to Sign.TIMER, Knob.CAMERA to Sign.CAMERA, Knob.SETTINGS to Sign.GEAR, Knob.MEDIA to Sign.PLAY)

/** [soft] says that Android blurs what is behind the window; without that the backdrop is darker. [blur] sets how much. */
@Composable fun ControlCenter(pull: Pull, soft: Boolean, blur: (Float) -> Unit, close: () -> Unit) = CompositionLocalProvider(LocalInk provides remember { Ink(true) }) {
    val at = remember { Animatable(0f) }; val motion = LocalMotion.current; val focus = remember { FocusRequester() }
    LaunchedEffect(pull.finger, pull.open) {
        val f = pull.finger
        if (f != null) at.snapTo(if (f <= 1) f else 1 + (f - 1) * 0.08f)
        else { val to = if (pull.open) 1f else 0f; if (motion) at.animateTo(to, calm(0.32f), pull.speed) else at.snapTo(to); if (!pull.open) close() }
    }
    LaunchedEffect(Unit) { snapshotFlow { (at.value.coerceIn(0f, 1f) * 8).roundToInt() / 8f }.collect { blur(it) } }
    LaunchedEffect(Unit) { focus.requestFocus() }
    DisposableEffect(Unit) { Quick.watch(true); onDispose { Quick.watch(false) } }
    LaunchedEffect(Unit) { while (true) { withContext(Dispatchers.Default) { Quick.refresh() }; delay(800) } }

    var editing by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope()
    val leave = { pull.speed = 0f; pull.finger = null; pull.open = false }
    LaunchedEffect(note) { if (note != null) { delay(3500); note = null } }
    fun act(f: () -> Quick.Outcome) { scope.launch(Dispatchers.IO) { val r = runCatching(f); withContext(Dispatchers.Main) { r.onSuccess { if (it.page != null) { leave(); if (it.page.isNotEmpty()) android.widget.Toast.makeText(Home.app, it.page, android.widget.Toast.LENGTH_LONG).show() } }.onFailure { note = it.message } } } }
    val more: (Knob) -> Unit = { k -> scope.launch(Dispatchers.IO) { val page = Quick.more(k); withContext(Dispatchers.Main) { if (page) leave() else note = if (k == Knob.MEDIA) "Nothing is playing" else "${k.title} has no settings page" } } }

    BoxWithConstraints(Modifier.fillMaxSize().drawBackdrop(if (Home.settings.solidGlass) 0.94f else if (soft) 0.42f else 0.8f) { at.value }
        .focusRequester(focus).focusable().onPreviewKeyEvent { if (it.key == Key.Back || it.key == Key.Escape) { if (it.type == KeyEventType.KeyUp) { if (editing) editing = false else leave() }; true } else false }
        .pointerInput(Unit) { detectTapGestures { if (editing) editing = false else leave() } }
        .pointerInput(Unit) { // pushing it back up
            var v = VelocityTracker(); val reach = 260.dp.toPx(); var y = 0f
            detectVerticalDragGestures({ v = VelocityTracker(); y = 0f }, { pull.letGo(v.calculateVelocity().y / reach) }, { pull.letGo(0f) }) { c, d -> v.addPosition(c.uptimeMillis, c.position); y += d; pull.finger = (1 + y / reach).coerceAtLeast(0f) }
        }.semantics { paneTitle = "Control Center" }, Alignment.TopEnd) {
        val room = maxHeight
        // It opens from the corner on the right whatever the language, and its places do not turn round either.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Box(Modifier.fillMaxSize(), Alignment.TopEnd) {
            val scroll = rememberScrollState(); val tiles = Home.settings.controls.filter { Quick.available(it.knob) }
            val tall = (CELL + GAP) * Controls.rows(tiles) + (if (editing) 260.dp else 150.dp) > room
            Column(Modifier.graphicsLayer { val p = at.value; alpha = p.coerceIn(0f, 1f); translationY = (p - 1) * 60.dp.toPx(); val s = 0.88f + 0.12f * p; scaleX = s; scaleY = s; transformOrigin = TransformOrigin(1f, 0f) }
                .verticalScroll(scroll, enabled = tall).padding(top = 34.dp, end = 24.dp, bottom = 40.dp, start = 24.dp).width(CELL * 4 + GAP * 3), Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    if (editing) PushButton("Done", strong = true) { editing = false } else RoundButton(Sign.PLUS, "Edit controls") { editing = true }
                    RoundButton(Sign.POWER, "Power menu") { SystemLayer.now?.let { it.close(); it.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) } }
                }
                if (note != null) Words(note!!, Modifier.fillMaxWidth().background(LocalInk.current.solid, Smooth(16.dp)).padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite }, 14.sp)
                if (tiles.isEmpty()) Words("No controls. Press + to add some.", Modifier.padding(vertical = 20.dp), color = LocalInk.current.soft)
                Grid(tiles, editing, { k -> act { Quick.press(k) } }, more, { k, v -> if (pull.open && !Quick.level(k, v)) { leave(); Home.app.startActivity(Quick.writePage()) } }) { editing = true }
                if (editing) Missing(tiles)
            }
        } }
    }
}

private fun Modifier.drawBackdrop(most: Float, at: () -> Float) = drawBehind { drawRect(Color(0xFF05090B), alpha = (most * at()).coerceIn(0f, 1f)) }

@Composable private fun Grid(tiles: List<Tile>, editing: Boolean, press: (Knob) -> Unit, more: (Knob) -> Unit, level: (Knob, Float) -> Unit, edit: () -> Unit) {
    val d = LocalDensity.current; val step = with(d) { (CELL + GAP).toPx() }; val haptic = LocalHapticFeedback.current; val motion = LocalMotion.current
    var held by remember { mutableStateOf<Knob?>(null) }; var by by remember { mutableStateOf(Offset.Zero) }
    val now by rememberUpdatedState(tiles); val places = Controls.pack(tiles)
    fun change(f: (List<Tile>) -> List<Tile>) = Home.change { it.copy(controls = f(it.controls)) }
    Box(Modifier.fillMaxWidth().height((CELL + GAP) * Controls.rows(tiles))) {
        for (t in tiles) key(t.knob) {
            val k = t.knob; val (x, y) = places.getValue(k); val own = held == k
            val place = IntOffset((x * step).roundToInt(), (y * step).roundToInt())
            val slide by animateIntOffsetAsState(place, if (motion) calm(0.3f) else snap(), label = "control")
            Box(Modifier.zIndex(if (own) 1f else 0f).offset { if (own) IntOffset(by.x.roundToInt(), by.y.roundToInt()) else slide }.size(CELL * t.w + GAP * (t.w - 1), CELL * t.h + GAP * (t.h - 1)).jiggle(editing && !own, k.ordinal)) {
                Face(t, editing, { press(k) }, { if (editing) Unit else more(k) }, { level(k, it) })
                if (editing) {
                    // Over the control, so that nothing is switched while they are arranged.
                    val at = tiles.indexOf(t)
                    Box(Modifier.fillMaxSize().semantics {
                        contentDescription = k.title; stateDescription = "${t.w} by ${t.h}"
                        customActions = listOf(CustomAccessibilityAction("Move earlier") { change { Controls.move(it, k, at - 1) }; true }, CustomAccessibilityAction("Move later") { change { Controls.move(it, k, at + 1) }; true })
                    }.onKeyEvent { e ->
                        val to = when (e.key) { Key.DirectionLeft, Key.DirectionUp -> at - 1; Key.DirectionRight, Key.DirectionDown -> at + 1; else -> return@onKeyEvent false }
                        if (e.isShiftPressed) { if (e.type == KeyEventType.KeyDown) change { Controls.move(it, k, to) }; true } else false
                    }.focusable().pointerInput(k) {
                        var over: Knob? = null
                        detectDragGestures({ held = k; over = null; by = Controls.pack(now).getValue(k).let { Offset(it.first * step, it.second * step) }; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }, { held = null }, { held = null }) { c, m ->
                            c.consume(); by += m; val p = Controls.pack(now); val me = now.first { it.knob == k }; val mid = by + Offset(me.w * step / 2, me.h * step / 2)
                            val under = now.firstOrNull { o -> o.knob != k && p.getValue(o.knob).let { (ox, oy) -> mid.x >= ox * step && mid.x < (ox + o.w) * step && mid.y >= oy * step && mid.y < (oy + o.h) * step } }?.knob
                            // Only on entering another control, or two of them would swap back and forth under a still finger.
                            if (under != over) { over = under; if (under != null) { change { l -> Controls.move(l, k, l.indexOfFirst { it.knob == under }) }; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
                        }
                    })
                    RemoveBadge("Remove ${k.title}", Modifier.offset((-20).dp, (-20).dp)) { change { Controls.remove(it, k) } }
                    Box(Modifier.align(Alignment.BottomEnd).offset(14.dp, 14.dp).size(48.dp).press(radius = 24.dp) { change { Controls.resize(it, k) } }.semantics { contentDescription = "Resize ${k.title}" }, Alignment.Center) {
                        Box(Modifier.size(25.dp).background(Color(0xFFE9EFF1), CircleShape), Alignment.Center) { Icon(Sign.SIZE, Color(0xFF0C1A20), 16.dp) }
                    }
                }
            }
        }
    }
}

private val plate = Color(0x38FFFFFF)

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun Face(t: Tile, still: Boolean, press: () -> Unit, more: () -> Unit, level: (Float) -> Unit) {
    val k = t.knob; val on = k in Quick.now.on; val ink = LocalInk.current; val shape = Smooth(if (t.h == 1) 38.dp else 28.dp)
    if (k.slider) return Slider(t, Quick.now.level[k] ?: 0f, more, level)
    if (k == Knob.MEDIA) return Music(more)
    val haptic = LocalHapticFeedback.current; val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState(); val focus by src.collectIsFocusedAsState()
    val two = k in setOf(Knob.WIFI, Knob.BLUETOOTH, Knob.AIRPLANE, Knob.ROTATION, Knob.QUIET, Knob.DARK, Knob.TORCH)
    val small = animateFloatAsState(if (down && !still) 0.93f else 1f, if (down) calm(0.12f) else lively(0.3f))
    val back = if (on) ink.accent else plate; val fore = if (on) ink.onAccent else ink.main
    Row(Modifier.fillMaxSize().graphicsLayer { scaleX = small.value; scaleY = small.value }.background(back, shape).then(if (focus) Modifier.border(2.5.dp, Color.White, shape) else Modifier).clip(shape)
        .then(if (still) Modifier.clearAndSetSemantics { } else Modifier.combinedClickable(src, null, role = if (two) Role.Switch else Role.Button, onLongClickLabel = "More", onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); more() }) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); press() }
            .semantics { contentDescription = k.title; if (two) toggleableState = androidx.compose.ui.state.ToggleableState(on) })
        .padding(horizontal = if (t.w > 1) 20.dp else 0.dp), if (t.w > 1) Arrangement.spacedBy(12.dp) else Arrangement.Center, Alignment.CenterVertically) {
        Icon(signs.getValue(k), fore, 28.dp)
        if (t.w > 1) Column { Words(k.title, size = 14.sp, color = fore, weight = FontWeight.SemiBold, lines = 2); if (two) Words(if (on) "On" else "Off", size = 12.sp, color = if (on) fore else ink.soft) }
    }
}

/** A tall slider: it follows the finger from where it is, so touching it does not make it jump. */
@Composable private fun Slider(t: Tile, value: Float, more: () -> Unit, change: (Float) -> Unit) {
    val k = t.knob; val v by rememberUpdatedState(value); val set by rememberUpdatedState(change); val hold by rememberUpdatedState(more); val shape = Smooth(28.dp); val src = remember { MutableInteractionSource() }; val focus by src.collectIsFocusedAsState()
    var hand by remember { mutableStateOf<Float?>(null) }; val shown = hand ?: value
    Box(Modifier.fillMaxSize().semantics { contentDescription = k.title; stateDescription = "${(shown * 100).roundToInt()}%"; progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f); setProgress { set(it.coerceIn(0f, 1f)); true }; onLongClick("More") { hold(); true } }
        .onKeyEvent { val by = when (it.key) { Key.DirectionUp, Key.DirectionRight -> 0.05f; Key.DirectionDown, Key.DirectionLeft -> -0.05f; else -> return@onKeyEvent false }; if (it.type == KeyEventType.KeyDown) set((v + by).coerceIn(0f, 1f)); true }
        .focusable(interactionSource = src).pointerInput(k) {
            awaitEachGesture {
                val d = awaitFirstDown(); d.consume(); val from = v; var moved = false
                fun follow(at: Offset) { val to = (from + (d.position.y - at.y) / size.height).coerceIn(0f, 1f); if (to != hand) { hand = to; set(to) } }
                val still = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; c.consume(); if ((c.position - d.position).getDistance() > viewConfiguration.touchSlop / 2) { moved = c.pressed; follow(c.position); break }; if (!c.pressed) break }
                }
                if (still == null) { hold(); return@awaitEachGesture }
                try { while (moved) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; c.consume(); follow(c.position); if (!c.pressed) break } } finally { hand = null }
            }
        }.clip(shape).background(plate).then(if (focus) Modifier.border(2.5.dp, Color.White, shape) else Modifier), Alignment.BottomCenter) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(shown.coerceIn(0f, 1f)).background(Color(0xF2F4F7F8)))
        val low = shown < 0.24f
        Icon(if (k == Knob.VOLUME && shown == 0f) Sign.MUTE else signs.getValue(k), if (low) Color.White else Color(0xFF0C1A20), 28.dp, Modifier.padding(bottom = 18.dp))
    }
}

@Composable private fun Music(more: () -> Unit) {
    val s = Quick.now.song; val ink = LocalInk.current; val shape = Smooth(28.dp); val scope = rememberCoroutineScope()
    fun key(k: Int) { scope.launch(Dispatchers.Default) { Quick.play(k); delay(250); Quick.refresh() } }
    Column(Modifier.fillMaxSize().clip(shape).background(plate).padding(12.dp), Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth().press(if (s != null) "Open the player" else null, enabled = s != null || !Badges.allowed, radius = 12.dp) { if (s != null) more() else { SystemLayer.now?.close(); Home.app.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            .heightIn(min = 48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (s?.art != null) Image(remember(s.art) { s.art.asImageBitmap() }, null, Modifier.size(48.dp).clip(Smooth(11.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f)) {
                Words(s?.title?.ifEmpty { "Playing" } ?: "Not playing", size = 14.sp, weight = FontWeight.SemiBold, lines = 1)
                val under = if (s != null) s.artist else if (!Badges.allowed) "Allow notification access to see the song" else ""
                if (under.isNotEmpty()) Words(under, size = 12.sp, color = ink.soft, lines = 2)
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            @Composable fun b(sign: Sign, label: String, code: Int) = Box(Modifier.size(48.dp).press(radius = 24.dp) { key(code) }.semantics { contentDescription = label }, Alignment.Center) { Icon(sign, size = 26.dp) }
            b(Sign.LAST, "Previous", android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            if (s?.playing == true) b(Sign.PAUSE, "Pause", android.view.KeyEvent.KEYCODE_MEDIA_PAUSE) else b(Sign.PLAY, "Play", android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
            b(Sign.SKIP, "Next", android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Missing(tiles: List<Tile>) {
    val left = Knob.entries.filter { k -> Quick.available(k) && tiles.none { it.knob == k } }
    if (left.isNotEmpty()) { Words("Add a control", weight = FontWeight.SemiBold); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (k in left) PushButton(k.title, sign = signs.getValue(k)) { Home.change { it.copy(controls = Controls.add(it.controls, k)) } } } }
    if (Home.settings.controls != Controls.first) PushButton("Put back the usual controls") { Home.change { it.copy(controls = Controls.first) } }
}
