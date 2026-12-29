package com.bigbahar.slate.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*

/** Slate's own line icons, on a 24 grid. */
enum class Sign(path: String) {
    SEARCH("M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0 -14M16 16l4.5 4.5"), CLOSE("M6 6l12 12M18 6l-12 12"), PLUS("M12 5v14M5 12h14"), MINUS("M6 12h12"), CHECK("M5 12.5l4.5 4.5l9.5 -10"),
    INFO("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0 -18M12 11v5.5M12 7.5v0.2"), TRASH("M4 7h16M9 7v-2.5h6v2.5M6.5 7l1 13h9l1 -13M10 11v5M14 11v5"),
    PAGES("M4 5h7v14h-7zM14 5h6v14h-6z"), HOME("M4 11.5l8 -7l8 7M6 10v9.5h12v-9.5"), BRUSH("M20 4l-9 9M11 13c-3 -1.5 -5 0.5 -5 3c0 2 -1 3 -2.5 3.5c3.5 1.5 9 0.5 9 -4.5z"),
    GEAR("M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0 -6M12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.1 2.1M16.3 16.3l2.1 2.1M18.4 5.6l-2.1 2.1M7.7 16.3l-2.1 2.1"),
    PICTURE("M4 5h16v14h-16zM4 16l5 -5l4 4l2.5 -2.5l4.5 4.5M15.5 8.5v0.2"), DOWN("M12 4v12M7 11.5l5 5l5 -5M5 20h14"), NEXT("M9 5l7 7l-7 7"), BACK("M15 5l-7 7l7 7"),
    WEB("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0 -18M3 12h18M12 3c3 3 3.5 6 3.5 9s-0.5 6 -3.5 9M12 3c-3 3 -3.5 6 -3.5 9s0.5 6 3.5 9"), PERSON("M12 4a4 4 0 1 0 0 8a4 4 0 1 0 0 -8M4.5 20c0.5 -4 3.5 -6 7.5 -6s7 2 7.5 6"),
    SUM("M5 9h14M5 15h14"), PIPETTE("M14 5l5 5M16.5 7.5l-9 9l-3 3l0 -0.5l0.5 -2.5l9 -9M15 4c1.5 -1.5 5 2 3.5 3.5"), HIDE("M3 12c4 -7 14 -7 18 0c-4 7 -14 7 -18 0M12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0 -5M4 4l16 16"),
    SUN("M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0 -8M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M18.7 5.3l-1.4 1.4M6.7 17.3l-1.4 1.4"), MOON("M19.5 14.5a8 8 0 1 1 -10 -10a6.5 6.5 0 0 0 10 10z"),
    CLOUD("M7 18.5a4 4 0 0 1 -0.5 -8a6 6 0 0 1 11.5 1a3.5 3.5 0 0 1 -0.5 7z"), FOG("M7 14.5a4 4 0 0 1 -0.5 -8a6 6 0 0 1 11.5 1a3.5 3.5 0 0 1 -0.5 7zM6 18h12M8 21h8"), RAIN("M7 14.5a4 4 0 0 1 -0.5 -8a6 6 0 0 1 11.5 1a3.5 3.5 0 0 1 -0.5 7zM8.5 18l-1 3M12.5 18l-1 3M16.5 18l-1 3"),
    SNOW("M7 14.5a4 4 0 0 1 -0.5 -8a6 6 0 0 1 11.5 1a3.5 3.5 0 0 1 -0.5 7zM8 18.5v0.2M12 20.5v0.2M16 18.5v0.2"), STORM("M7 14.5a4 4 0 0 1 -0.5 -8a6 6 0 0 1 11.5 1a3.5 3.5 0 0 1 -0.5 7zM13 14.5l-2.5 3.5h3l-2.5 3.5"),
    PART("M8 3.5v1.2M3 8.5h1.2M4.5 5l0.9 0.9M11.5 5l-0.9 0.9M5.5 11a3.2 3.2 0 1 1 5.6 -2.9M9 19a3.4 3.4 0 0 1 -0.4 -6.8a5.2 5.2 0 0 1 10 0.8a3 3 0 0 1 -0.4 6z"),
    BOLT("M13 3l-7 11h5.5l-1 7l7 -11h-5.5z"), TABLET("M6 3h12a1.5 1.5 0 0 1 1.5 1.5v15a1.5 1.5 0 0 1 -1.5 1.5h-12a1.5 1.5 0 0 1 -1.5 -1.5v-15a1.5 1.5 0 0 1 1.5 -1.5M10.5 18h3"),
    CLOCK("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0 -18M12 7v5l3.5 2"), WIDGETS("M4 4h7v7h-7zM14 4h6v7h-6zM4 14h16v6h-16z"), UP("M5 15l7 -7l7 7"), LOWER("M5 9l7 7l7 -7"),
    WIFI("M3 9.5c5 -5 13 -5 18 0M6.2 13c3.2 -3.2 8.4 -3.2 11.6 0M9.3 16.3c1.5 -1.5 3.9 -1.5 5.4 0M12 19.3v0.2"), BLUETOOTH("M7 7.5l10 9l-5 4.5v-18l5 4.5l-10 9"), PLANE("M12 2.8c1.1 0 1.6 1.2 1.6 2.6v4l7 4.4v2l-7 -2.2v4l2.2 1.8v1.6l-3.8 -1.1l-3.8 1.1v-1.6l2.2 -1.8v-4l-7 2.2v-2l7 -4.4v-4c0 -1.4 0.5 -2.6 1.6 -2.6z"),
    SOUND("M4 9.5v5h3.5l4.5 4v-13l-4.5 4zM15.5 9c1.6 1.7 1.6 4.3 0 6M18 6.5c3 3 3 8 0 11"), MUTE("M4 9.5v5h3.5l4.5 4v-13l-4.5 4zM16 9.5l5 5M21 9.5l-5 5"), TURN("M8 11v-1.5a4 4 0 0 1 8 0v1.5M7 11h10v7h-10zM3.5 15a9 9 0 0 1 2 -9M20.5 9a9 9 0 0 1 -1.5 9.5"),
    HALF("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0 -18M12 3v18M12 7.5h3.5M12 12h5M12 16.5h3.5"), TORCH("M7.5 3h9v3.5l-2.2 3.5v11h-4.6v-11l-2.2 -3.5zM7.5 6.5h9M12 12.5v2"), SHOT("M4 8.5v-4.5h4.5M15.5 4h4.5v4.5M20 15.5v4.5h-4.5M8.5 20h-4.5v-4.5M9 9h6v6h-6z"),
    LOCK("M7.5 10.5v-2.5a4.5 4.5 0 0 1 9 0v2.5M5.5 10.5h13v10h-13zM12 14.5v2"), TIMER("M12 6a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0 -15M12 10v3.5l2 2M9.5 2.8h5M12 2.8v3"), CAMERA("M3.5 7.5h4l1.5 -2.5h6l1.5 2.5h4v12h-17zM12 10a3.4 3.4 0 1 0 0 6.8a3.4 3.4 0 1 0 0 -6.8"),
    PLAY("M7.5 4.5l11.5 7.5l-11.5 7.5z"), PAUSE("M8.5 5v14M15.5 5v14"), SKIP("M5 5.5l9 6.5l-9 6.5zM18.5 5.5v13"), LAST("M19 5.5l-9 6.5l9 6.5zM5.5 5.5v13"), POWER("M12 3v8.5M7 6.2a8 8 0 1 0 10 0"), SIZE("M7 12v5h5M17 12v-5h-5M7 17l10 -10");
    val shape = PathParser().parsePathString(path).toPath()
}

@Composable fun Icon(sign: Sign, color: Color = LocalInk.current.main, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val turn = sign == Sign.NEXT || sign == Sign.BACK
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(modifier.size(size).graphicsLayer { if (turn && rtl) scaleX = -1f }.drawBehind {
        scale(this.size.width / 24, Offset.Zero) { drawPath(sign.shape, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    })
}

/** Shrinks while a finger is on it and shows a ring when it has keyboard focus. */
fun Modifier.press(label: String? = null, enabled: Boolean = true, radius: Dp = 14.dp, role: Role = Role.Button, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState(); val focus by src.collectIsFocusedAsState()
    val k by animateFloatAsState(if (down && LocalMotion.current) 0.96f else 1f, calm(0.2f), label = "press")
    graphicsLayer { scaleX = k; scaleY = k; alpha = if (!enabled) 0.45f else if (down) 0.8f else 1f }
        .then(if (focus) Modifier.border(2.dp, LocalInk.current.accent, Smooth(radius)) else Modifier)
        .clickable(src, null, enabled, label, role, onClick)
}

@Composable fun PushButton(text: String, modifier: Modifier = Modifier, strong: Boolean = false, sign: Sign? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = LocalInk.current
    Row(modifier.press(enabled = enabled, radius = 24.dp, onClick = onClick).heightIn(min = 48.dp).background(if (strong) ink.accent else ink.fill, CircleShape).padding(horizontal = 20.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        val c = if (strong) ink.onAccent else ink.main
        if (sign != null) Icon(sign, c, 20.dp)
        Words(text, color = c, weight = FontWeight.Medium, lines = 1)
    }
}

@Composable fun RoundButton(sign: Sign, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.size(48.dp).press(radius = 24.dp, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Box(Modifier.size(38.dp).background(LocalInk.current.fill, CircleShape), Alignment.Center) { Icon(sign, size = 20.dp) }
    }

@Composable fun SwitchRow(title: String, note: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    val ink = LocalInk.current; val src = remember { MutableInteractionSource() }; val focus by src.collectIsFocusedAsState()
    Row(Modifier.fillMaxWidth().toggleable(on, src, null, role = Role.Switch, onValueChange = onChange)
        .then(if (focus) Modifier.border(2.dp, ink.accent, Smooth(12.dp)) else Modifier).heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Words(title); if (note != null) Words(note, size = 13.sp, color = ink.soft) }
        val x by animateDpAsState(if (on) 23.dp else 3.dp, if (LocalMotion.current) calm(0.25f) else androidx.compose.animation.core.snap(), label = "switch")
        Box(Modifier.size(52.dp, 32.dp).background(if (on) ink.accent else ink.fill, CircleShape).then(if (on) Modifier else Modifier.border(1.dp, ink.soft.copy(alpha = 0.55f), CircleShape))) {
            Box(Modifier.offset(x, 3.dp).size(26.dp).background(if (on) ink.onAccent else ink.main, CircleShape))
        }
    }
}

/** A segmented choice. */
@Composable fun <T> Choice(options: List<Pair<T, String>>, now: T, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val ink = LocalInk.current
    Row(modifier.background(ink.fill, Smooth(16.dp)).padding(3.dp).selectableGroup()) {
        for ((v, name) in options) {
            val on = v == now; val src = remember { MutableInteractionSource() }; val focus by src.collectIsFocusedAsState()
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(Smooth(13.dp)).background(if (on) ink.accent else Color.Transparent)
                .then(if (focus) Modifier.border(2.dp, ink.main, Smooth(13.dp)) else Modifier).selectable(on, src, null, role = Role.RadioButton) { onPick(v) }.padding(horizontal = 6.dp), Alignment.Center) {
                Words(name, size = 14.sp, color = if (on) ink.onAccent else ink.main, weight = FontWeight.Medium, lines = 1)
            }
        }
    }
}

/** A slider with the colours it stands for painted in its track. [value] runs from 0 to 1. */
@Composable fun ColourSlider(label: String, value: Float, colours: List<Color>, onChange: (Float) -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl; val ink = LocalInk.current; val change by rememberUpdatedState(onChange)
    val src = remember { MutableInteractionSource() }; val focus by src.collectIsFocusedAsState()
    Box(Modifier.fillMaxWidth().height(48.dp).semantics {
        contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f); setProgress { change(it.coerceIn(0f, 1f)); true }
    }.onKeyEvent {
        val to = when (it.key) {
            Key.DirectionRight -> value + if (rtl) -0.02f else 0.02f
            Key.DirectionLeft -> value + if (rtl) 0.02f else -0.02f
            Key.MoveHome -> 0f
            Key.MoveEnd -> 1f
            else -> return@onKeyEvent false
        }
        if (it.type == KeyEventType.KeyDown) change(to.coerceIn(0f, 1f)); true
    }.focusable(interactionSource = src).then(if (focus) Modifier.border(2.dp, ink.accent, Smooth(16.dp)) else Modifier).pointerInput(rtl) {
        fun at(x: Float) { val r = 15.dp.toPx(); val f = ((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f); change(if (rtl) 1 - f else f) }
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume(); at(d.position.x)
            while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!c.pressed) break; at(c.position.x); c.consume() }
        }
    }.drawBehind {
        val r = 15.dp.toPx(); val t = 12.dp.toPx(); val f = if (rtl) 1 - value else value
        drawRoundRect(Brush.horizontalGradient(if (rtl) colours.reversed() else colours), Offset(0f, (size.height - t) / 2), Size(size.width, t), CornerRadius(t / 2))
        val c = Offset(r + f * (size.width - 2 * r), size.height / 2)
        drawCircle(Color(0x40000000), r + 1.dp.toPx(), c); drawCircle(Color.White, r, c); drawCircle(ink.accent, r - 5.dp.toPx(), c)
    })
}

@Composable fun Field(value: String, hint: String, modifier: Modifier = Modifier, sign: Sign? = Sign.SEARCH, size: TextUnit = 17.sp, action: ImeAction = ImeAction.Search, onDone: () -> Unit = {}, onChange: (String) -> Unit) {
    val ink = LocalInk.current; val src = remember { MutableInteractionSource() }; val focus by src.collectIsFocusedAsState()
    BasicTextField(value, onChange, modifier.semantics { contentDescription = hint }, interactionSource = src, singleLine = true, textStyle = TextStyle(ink.main, size, fontFamily = Inter), cursorBrush = SolidColor(ink.accent),
        keyboardOptions = KeyboardOptions(imeAction = action), keyboardActions = KeyboardActions { onDone() }) { inner ->
        Row(Modifier.heightIn(min = 52.dp).background(ink.fill, Smooth(26.dp)).then(if (focus) Modifier.border(2.dp, ink.accent.copy(alpha = 0.7f), Smooth(26.dp)) else Modifier).padding(start = 18.dp, end = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (sign != null) Icon(sign, ink.soft, 20.dp)
            Box(Modifier.weight(1f)) { if (value.isEmpty()) Words(hint, size = size, color = ink.soft, lines = 1); inner() }
            if (value.isNotEmpty()) Box(Modifier.size(48.dp).press("Clear", radius = 24.dp) { onChange("") }.semantics { contentDescription = "Clear" }, Alignment.Center) { Icon(Sign.CLOSE, ink.soft, 18.dp) } else Spacer(Modifier.size(12.dp))
        }
    }
}

/** Stops taps from falling through a panel. */
fun Modifier.catchTaps(onTap: () -> Unit = {}) = pointerInput(Unit) { detectTapGestures { onTap() } }
