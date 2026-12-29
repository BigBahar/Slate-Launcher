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
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.*

/** Slate's own line icons, on a 24 grid. */
enum class Sign(path: String, val solid: Boolean = false) {
    SEARCH("M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0 -14M16 16l4.5 4.5"), CLOSE("M6 6l12 12M18 6l-12 12"), PLUS("M12 5v14M5 12h14"), MINUS("M6 12h12"), CHECK("M5 12.5l4.5 4.5l9.5 -10"),
    INFO("M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0 -18M12 11v5.5M12 7.5v0.2"), TRASH("M4 7h16M9 7v-2.5h6v2.5M6.5 7l1 13h9l1 -13M10 11v5M14 11v5"),
    PAGES("M4 5h7v14h-7zM14 5h6v14h-6z"), HOME("M4 11.5l8 -7l8 7M6 10v9.5h12v-9.5"), BRUSH("M20 4l-9 9M11 13c-3 -1.5 -5 0.5 -5 3c0 2 -1 3 -2.5 3.5c3.5 1.5 9 0.5 9 -4.5z"),
    GEAR("M10.6 2.5h2.8l0.5 2.6l1.9 0.8l2.2 -1.5l2 2l-1.5 2.2l0.8 1.9l2.6 0.5v2.8l-2.6 0.5l-0.8 1.9l1.5 2.2l-2 2l-2.2 -1.5l-1.9 0.8l-0.5 2.6h-2.8l-0.5 -2.6l-1.9 -0.8l-2.2 1.5l-2 -2l1.5 -2.2l-0.8 -1.9l-2.6 -0.5v-2.8l2.6 -0.5l0.8 -1.9l-1.5 -2.2l2 -2l2.2 1.5l1.9 -0.8zM12 8.4a3.6 3.6 0 1 0 0 7.2a3.6 3.6 0 1 0 0 -7.2z", true),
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
    PLAY("M7.5 4.5l11.5 7.5l-11.5 7.5z"), PAUSE("M8.5 5v14M15.5 5v14"), SKIP("M5 5.5l9 6.5l-9 6.5zM18.5 5.5v13"), LAST("M19 5.5l-9 6.5l9 6.5zM5.5 5.5v13"), POWER("M12 3v8.5M7 6.2a8 8 0 1 0 10 0"), SIZE("M7 12v5h5M17 12v-5h-5M7 17l10 -10"),
    // Filled, for Control Center and the edit bar.
    F_SUN("M12 7.2a4.8 4.8 0 1 0 0 9.6a4.8 4.8 0 1 0 0 -9.6zM11 1.8h2v3h-2zM11 19.2h2v3h-2zM1.8 11h3v2h-3zM19.2 11h3v2h-3zM4.1 5.5l1.4 -1.4l2.1 2.1l-1.4 1.4zM16.4 17.8l1.4 -1.4l2.1 2.1l-1.4 1.4zM18.5 4.1l1.4 1.4l-2.1 2.1l-1.4 -1.4zM6.2 16.4l1.4 1.4l-2.1 2.1l-1.4 -1.4z", true),
    F_PLANE("M12 2.2c1.2 0 1.8 1.4 1.8 2.9v4l7.7 4.8v2.2l-7.7 -2.4v4.3l2.4 1.9v1.7l-4.2 -1.2l-4.2 1.2v-1.7l2.4 -1.9v-4.3l-7.7 2.4v-2.2l7.7 -4.8v-4c0 -1.5 0.6 -2.9 1.8 -2.9z", true),
    F_MOON("M20.5 14.8a8.8 8.8 0 1 1 -11.3 -11.3a7.2 7.2 0 0 0 11.3 11.3z", true),
    F_SOUND("M3 9.3a0.8 0.8 0 0 1 0.8 -0.8h3.4l4.6 -4.2a0.7 0.7 0 0 1 1.2 0.5v14.4a0.7 0.7 0 0 1 -1.2 0.5l-4.6 -4.2h-3.4a0.8 0.8 0 0 1 -0.8 -0.8zM15.4 8.2l1.1 -1.2a7 7 0 0 1 0 10l-1.1 -1.2a5.4 5.4 0 0 0 0 -7.6zM18.2 5.5l1.1 -1.2a10.9 10.9 0 0 1 0 15.4l-1.1 -1.2a9.2 9.2 0 0 0 0 -13z", true),
    F_MUTE("M3 9.3a0.8 0.8 0 0 1 0.8 -0.8h3.4l4.6 -4.2a0.7 0.7 0 0 1 1.2 0.5v14.4a0.7 0.7 0 0 1 -1.2 0.5l-4.6 -4.2h-3.4a0.8 0.8 0 0 1 -0.8 -0.8zM15.3 9.9l1.2 -1.2l2.1 2.1l2.1 -2.1l1.2 1.2l-2.1 2.1l2.1 2.1l-1.2 1.2l-2.1 -2.1l-2.1 2.1l-1.2 -1.2l2.1 -2.1z", true),
    F_WIFI("M1.8 9.2a14.6 14.6 0 0 1 20.4 0l-1.9 1.9a11.9 11.9 0 0 0 -16.6 0zM5.3 12.7a9.6 9.6 0 0 1 13.4 0l-1.9 1.9a6.9 6.9 0 0 0 -9.6 0zM8.8 16.2a4.6 4.6 0 0 1 6.4 0l-3.2 3.3z", true),
    F_TORCH("M7 2.5h10v2.6h-10zM7 6.4h10c0 2.2 -2.3 3 -2.3 5v9.1a1 1 0 0 1 -1 1h-3.4a1 1 0 0 1 -1 -1v-9.1c0 -2 -2.3 -2.8 -2.3 -5zM12 11.6a1.1 1.1 0 0 0 -1.1 1.1v2a1.1 1.1 0 0 0 2.2 0v-2a1.1 1.1 0 0 0 -1.1 -1.1z", true),
    F_TURN("M7.6 11.2v-1.4a4.4 4.4 0 0 1 8.8 0v1.4h0.4a0.9 0.9 0 0 1 0.9 0.9v5.6a0.9 0.9 0 0 1 -0.9 0.9h-9.6a0.9 0.9 0 0 1 -0.9 -0.9v-5.6a0.9 0.9 0 0 1 0.9 -0.9zM9.5 11.2h5v-1.4a2.5 2.5 0 0 0 -5 0zM2.9 16.3a10.2 10.2 0 0 1 3.5 -12.4l1.1 1.6a8.3 8.3 0 0 0 -2.8 10zM21.1 7.7a10.2 10.2 0 0 1 -3.5 12.4l-1.1 -1.6a8.3 8.3 0 0 0 2.8 -10z", true),
    F_HALF("M12 2.8a9.2 9.2 0 1 0 0 18.4a9.2 9.2 0 1 0 0 -18.4zM12 4.8a7.2 7.2 0 0 0 0 14.4z", true),
    F_SHOT("M2.8 8.5v-3.7a2 2 0 0 1 2 -2h3.7v2h-3.7v3.7zM15.5 2.8h3.7a2 2 0 0 1 2 2v3.7h-2v-3.7h-3.7zM19.2 15.5h2v3.7a2 2 0 0 1 -2 2h-3.7v-2h3.7zM8.5 21.2h-3.7a2 2 0 0 1 -2 -2v-3.7h2v3.7h3.7zM12 7.6a4.4 4.4 0 1 0 0 8.8a4.4 4.4 0 1 0 0 -8.8z", true),
    F_LOCK("M7 10v-2.2a5 5 0 0 1 10 0v2.2h0.8a1.2 1.2 0 0 1 1.2 1.2v8.6a1.2 1.2 0 0 1 -1.2 1.2h-11.6a1.2 1.2 0 0 1 -1.2 -1.2v-8.6a1.2 1.2 0 0 1 1.2 -1.2zM9 10h6v-2.2a3 3 0 0 0 -6 0z", true),
    F_TIMER("M9 1.8h6v2h-2v1.5a8.3 8.3 0 1 1 -2 0v-1.5h-2zM11.1 8.6v5.6h1.8v-5.6z", true),
    F_CAMERA("M8.3 5l1 -1.6a1 1 0 0 1 0.9 -0.5h3.6a1 1 0 0 1 0.9 0.5l1 1.6h4a1.6 1.6 0 0 1 1.6 1.6v11.8a1.6 1.6 0 0 1 -1.6 1.6h-15.4a1.6 1.6 0 0 1 -1.6 -1.6v-11.8a1.6 1.6 0 0 1 1.6 -1.6zM12 7.8a4.6 4.6 0 1 0 0 9.2a4.6 4.6 0 1 0 0 -9.2zM12 9.6a2.8 2.8 0 1 1 0 5.6a2.8 2.8 0 1 1 0 -5.6z", true),
    F_PLAY("M7 4.2a0.8 0.8 0 0 1 1.2 -0.7l12 7.8a0.8 0.8 0 0 1 0 1.4l-12 7.8a0.8 0.8 0 0 1 -1.2 -0.7z", true), F_PAUSE("M7 4h3.4v16h-3.4zM13.6 4h3.4v16h-3.4z", true),
    F_SKIP("M3 6.2a0.7 0.7 0 0 1 1.1 -0.6l7.9 5.4v-4.8a0.7 0.7 0 0 1 1.1 -0.6l8.3 5.8a0.7 0.7 0 0 1 0 1.2l-8.3 5.8a0.7 0.7 0 0 1 -1.1 -0.6v-4.8l-7.9 5.4a0.7 0.7 0 0 1 -1.1 -0.6z", true), F_LAST("M21 6.2a0.7 0.7 0 0 0 -1.1 -0.6l-7.9 5.4v-4.8a0.7 0.7 0 0 0 -1.1 -0.6l-8.3 5.8a0.7 0.7 0 0 0 0 1.2l8.3 5.8a0.7 0.7 0 0 0 1.1 -0.6v-4.8l7.9 5.4a0.7 0.7 0 0 0 1.1 -0.6z", true),
    F_BRUSH("M20.6 3.4a1.5 1.5 0 0 0 -2.2 0l-7.6 7.9l2.6 2.6l7.6 -8a1.7 1.7 0 0 0 -0.4 -2.5zM9.6 12.6l2.5 2.5c0.5 3.4 -3.4 6 -8.6 5.2c1.9 -1 1.8 -2.4 2.1 -4.3c0.3 -1.9 2 -3.4 4 -3.4z", true);
    val shape = PathParser().parsePathString(path).toPath().apply { if (solid) fillType = PathFillType.EvenOdd }
}

@Composable fun Icon(sign: Sign, color: Color = LocalInk.current.main, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    val turn = sign == Sign.NEXT || sign == Sign.BACK
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(modifier.size(size).graphicsLayer { if (turn && rtl) scaleX = -1f }.drawBehind {
        scale(this.size.width / 24, Offset.Zero) { if (sign.solid) drawPath(sign.shape, color) else drawPath(sign.shape, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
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
    Row(modifier.press(enabled = enabled, radius = 24.dp, onClick = onClick).heightIn(min = 48.dp).background(if (strong) ink.strong else ink.fill, CircleShape).padding(horizontal = 20.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        val c = if (strong) Color.White else ink.main
        if (sign != null) Icon(sign, c, 20.dp)
        Words(text, color = c, weight = FontWeight.Medium, lines = 1)
    }
}

@Composable fun RoundButton(sign: Sign, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.size(48.dp).press(radius = 24.dp, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Box(Modifier.size(32.dp).background(LocalInk.current.fill, CircleShape), Alignment.Center) { Icon(sign, size = 18.dp) }
    }

@Composable fun SwitchRow(title: String, note: String?, on: Boolean, first: Boolean = false, onChange: (Boolean) -> Unit) {
    val ink = LocalInk.current; val src = remember { MutableInteractionSource() }; val focus by src.collectIsFocusedAsState()
    Row(Modifier.fillMaxWidth().drawBehind { if (!first) drawRect(ink.line, Offset(18.dp.toPx(), 0f), Size(this.size.width - 18.dp.toPx(), 0.75.dp.toPx())) }.toggleable(on, src, null, role = Role.Switch, onValueChange = onChange)
        .then(if (focus) Modifier.border(2.dp, ink.accent, Smooth(12.dp)) else Modifier).heightIn(min = 52.dp).padding(horizontal = 18.dp, vertical = 9.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Words(title); if (note != null) Words(note, size = 13.sp, color = ink.soft) }
        val x by animateDpAsState(if (on) 24.dp else 2.dp, if (LocalMotion.current) calm(0.25f) else androidx.compose.animation.core.snap(), label = "switch")
        val back by androidx.compose.animation.animateColorAsState(if (on) ink.on else ink.track, calm(0.25f), label = "switch colour")
        Box(Modifier.size(64.dp, 28.dp).background(back, CircleShape)) {
            Box(Modifier.offset(x, 2.dp).size(38.dp, 24.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape))
        }
    }
}

/** A segmented choice. */
@Composable fun <T> Choice(options: List<Pair<T, String>>, now: T, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val ink = LocalInk.current
    Row(modifier.background(ink.fill, CircleShape).padding(2.dp).selectableGroup()) {
        for ((v, name) in options) {
            val on = v == now; val src = remember { MutableInteractionSource() }; val focus by src.collectIsFocusedAsState()
            Box(Modifier.weight(1f).heightIn(min = 48.dp).then(if (on) Modifier.padding(vertical = 5.dp).shadow(1.5.dp, CircleShape).background(if (ink.dark) Color(0xFF636366) else Color.White, CircleShape).padding(vertical = 0.dp) else Modifier).clip(CircleShape)
                .then(if (focus) Modifier.border(2.dp, ink.main, CircleShape) else Modifier).selectable(on, src, null, role = Role.RadioButton) { onPick(v) }.padding(horizontal = 6.dp), Alignment.Center) {
                Words(name, size = 14.sp, weight = if (on) FontWeight.SemiBold else FontWeight.Medium, lines = 1)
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
        drawCircle(Color(0x33000000), r + 1.dp.toPx(), c + Offset(0f, 1.dp.toPx())); drawCircle(Color.White, r, c)
    })
}

/** [plain]: only the words, on whatever is behind. [middle]: the hint stands in the middle until something is typed. [all]: its words are selected when it gets the keyboard. */
@Composable fun Field(value: String, hint: String, modifier: Modifier = Modifier, sign: Sign? = Sign.SEARCH, size: TextUnit = 17.sp, action: ImeAction = ImeAction.Search, plain: Boolean = false, middle: Boolean = false, all: Boolean = false, onFocus: (Boolean) -> Unit = {}, onDone: () -> Unit = {}, onChange: (String) -> Unit) {
    val ink = LocalInk.current; val src = remember { MutableInteractionSource() }; val focus by src.collectIsFocusedAsState(); val keys = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    var text by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (text.text != value) text = TextFieldValue(value, TextRange(value.length))
    LaunchedEffect(focus) { onFocus(focus); if (focus && all) text = text.copy(selection = TextRange(0, text.text.length)) }
    BasicTextField(text, { text = it; if (it.text != value) onChange(it.text) }, modifier.semantics { contentDescription = hint }, interactionSource = src, singleLine = true, textStyle = TextStyle(ink.main, size, fontFamily = Inter), cursorBrush = SolidColor(ink.accent),
        keyboardOptions = KeyboardOptions(imeAction = action), keyboardActions = KeyboardActions { onDone() }) { inner ->
        val centred = middle && !focus && value.isEmpty()
        Row(Modifier.heightIn(min = 48.dp).then(if (plain) Modifier else Modifier.background(ink.fill, CircleShape)).then(if (focus && keys) Modifier.border(2.dp, ink.accent, CircleShape) else Modifier).padding(start = 16.dp, end = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (centred) Spacer(Modifier.weight(1f))
            if (sign != null) Icon(sign, ink.soft, 19.dp)
            Box(if (centred) Modifier.width(IntrinsicSize.Max) else Modifier.weight(1f)) { if (value.isEmpty()) Words(hint, size = size, color = ink.soft, lines = 1); inner() }
            if (value.isNotEmpty()) Box(Modifier.size(48.dp).press("Clear", radius = 24.dp) { onChange("") }.semantics { contentDescription = "Clear" }, Alignment.Center) { Box(Modifier.size(20.dp).background(ink.soft.copy(alpha = 0.55f), CircleShape), Alignment.Center) { Icon(Sign.CLOSE, if (ink.dark) Color.Black else Color.White, 13.dp) } } else if (centred) Spacer(Modifier.weight(1f)) else Spacer(Modifier.size(12.dp))
        }
    }
}

/** Stops taps from falling through a panel. */
fun Modifier.catchTaps(onTap: () -> Unit = {}) = pointerInput(Unit) { detectTapGestures { onTap() } }
