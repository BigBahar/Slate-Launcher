package com.bigbahar.slate.ui

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalContext
import com.bigbahar.slate.R
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.bigbahar.slate.*
import com.bigbahar.slate.core.Knob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable fun LockScreen(activity: LockActivity) {
    val up = remember { Animatable(0f) }; val scope = rememberCoroutineScope(); val motion = LocalMotion.current
    val reach = with(LocalDensity.current) { 260.dp.toPx() }
    // Behind an unlocked cover is the home screen or the app that was open, so the cover itself is lifted off it. With Android's lock still on there is nothing to see yet: only the words go.
    val high = LocalWindowInfo.current.containerSize.height / reach; var free by remember { mutableStateOf(false) }
    fun look() { free = !activity.getSystemService(KeyguardManager::class.java).isKeyguardLocked; activity.through(free) }
    fun leave(speed: Float = 0f, then: () -> Unit = {}) { look(); scope.launch { if (motion) up.animateTo(if (free) high else 1f, calm(0.32f), speed); activity.open(then) } }
    val cover = remember { Animatable(1f) }
    LaunchedEffect(activity.away) { if (activity.away) { if (motion && up.value < high) cover.animateTo(0f, calm(0.25f)); activity.end() } else cover.snapTo(1f) }
    fun stay(speed: Float = 0f) { scope.launch { if (motion) up.animateTo(0f, calm(0.35f), speed) else up.snapTo(0f) } }
    DisposableEffect(activity) { activity.onStay = { stay() }; onDispose { activity.onStay = {} } }
    LaunchedEffect(LockActivity.visible) { while (LockActivity.visible) { withContext(Dispatchers.Default) { Quick.refresh() }; delay(2000) } }

    val drag = rememberDraggableState { d -> scope.launch { up.snapTo((up.value - d / reach).coerceIn(0f, high)) } }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover.value; if (free) translationY = -up.value * reach }.draggable(drag, Orientation.Vertical, onDragStarted = { look() }, onDragStopped = { v -> if (up.value > 0.35f || -v / reach > 2.5f && up.value > 0.02f) leave(-v / reach) else stay(-v / reach) })) {
        Wallpaper.now?.let { w -> Image(remember(w) { w.sharp.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(Modifier.graphicsLayer { alpha = if (free) 1f else (1 - up.value).coerceIn(0f, 1f) }) { Dusk(light = 0.2f) } // the words are white on any picture
        StatusLine(32.dp, clock = false)
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { if (!free) { translationY = -up.value * reach; alpha = (1 - up.value).coerceIn(0f, 1f) } }) {
            val tall = maxHeight > maxWidth
            Column(Modifier.fillMaxSize().padding(top = if (tall) 84.dp else 58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Words(Live.date("EEEMMMd"), Modifier.padding(bottom = 8.dp), 22.sp, weight = FontWeight.SemiBold, onWallpaper = true)
                GlassTime(java.text.SimpleDateFormat(if (DateFormat.is24HourFormat(activity)) "H:mm" else "h:mm", java.util.Locale.getDefault()).format(Live.time), if (tall) 104.dp else 142.dp, if (tall) 1f else 1.25f)
                val list = rememberScrollState()
                // A list that fits leaves the swipe to the lock screen.
                Column(Modifier.weight(1f).widthIn(max = 466.dp).padding(horizontal = 20.dp).padding(top = 26.dp).verticalScroll(list, enabled = list.maxValue > 0), Arrangement.spacedBy(8.dp)) {
                    if (Quick.now.song != null) Box(Modifier.fillMaxWidth().height(142.dp).glass(28.dp)) { Music(bare = true) { leave { Quick.more(Knob.MEDIA) } } }
                    Notes { n -> leave { n.go() } }
                }
                // For a moment after the cable goes in.
                val charging = Live.battery?.charging == true; var told by remember { mutableStateOf(false) }
                LaunchedEffect(charging) { told = charging; delay(3000); told = false }
                if (told) Words("${Live.battery?.percent}% charged", Modifier.padding(top = 8.dp), 15.sp, weight = FontWeight.Medium, onWallpaper = true)
                // The bar at the bottom is a button too, for TalkBack, a keyboard or a mouse.
                Box(Modifier.size(340.dp, 48.dp).press("Unlock", radius = 24.dp) { leave() }.semantics { contentDescription = "Swipe up to open" }.padding(bottom = 8.dp), Alignment.BottomCenter) { Box(Modifier.size(315.dp, 5.dp).background(Color.White, CircleShape)) }
            }
        }
    }
}

/** Tall digits of glass: the wallpaper shows through them, much lighter than around them. */
@Composable private fun GlassTime(time: String, high: Dp, stretch: Float) {
    val d = LocalDensity.current; val view = LocalView.current; val pic = Wallpaper.now; var origin by remember { mutableStateOf(Offset.Zero) }
    val res = LocalContext.current.resources; val px = with(d) { high.toPx() }
    // The digits as one shape, which begins at 0, 0 and is exactly as high as asked for.
    val (shape, wide) = remember(time, px, stretch) {
        val p = android.text.TextPaint(1).apply { typeface = res.getFont(R.font.inter_medium); textSize = 1000f; letterSpacing = -0.03f }
        val path = android.graphics.Path(); p.getTextPath(time, 0, time.length, 0f, 0f, path)
        val zero = android.graphics.Rect(); p.getTextBounds("0", 0, 1, zero); val box = android.graphics.RectF(); path.computeBounds(box, true)
        val k = px / zero.height(); path.transform(Matrix().apply { setTranslate(-box.left, -zero.top.toFloat()); postScale(k / stretch, k) })
        path.asComposePath() to box.width() * k / stretch
    }
    val wall = remember(pic) { pic?.let { BitmapShader(it.clear, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) } }
    Canvas(Modifier.size(with(d) { wide.toDp() }, high).onGloballyPositioned { origin = it.positionInRoot() }.semantics { contentDescription = time }) {
        drawIntoCanvas { it.nativeCanvas.drawPath(shape.asAndroidPath(), android.graphics.Paint(1).apply { color = 0x20FFFFFF; setShadowLayer(18.dp.toPx(), 0f, 3.dp.toPx(), 0x4D000000) }) }
        if (wall != null && pic != null) {
            val w = view.rootView.width.toFloat(); val h = view.rootView.height.toFloat(); val k = maxOf(w / pic.clear.width, h / pic.clear.height)
            wall.setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate((w - pic.clear.width * k) / 2 - origin.x, (h - pic.clear.height * k) / 2 - origin.y) })
            drawPath(shape, ShaderBrush(wall))
        }
        drawPath(shape, Color.White.copy(alpha = if (pic == null) 1f else 0.72f))
        drawPath(shape, Color.White.copy(alpha = 0.6f), style = Stroke(1.dp.toPx()))
    }
}

/** With a PIN on the tablet, only the app and the number of notifications show, unless the person chose otherwise. */
@Composable private fun Notes(open: (Note) -> Unit) {
    val all = Badges.notes
    val guarded = remember(all) { Home.app.getSystemService(KeyguardManager::class.java).isDeviceSecure }
    val (closed, plain) = all.partition { it.private || guarded && !Home.settings.lockPreviews }
    for (n in plain.take(20)) key(n.key) { Line(n, n.title.ifEmpty { n.name }, n.text, open) }
    for ((app, l) in closed.groupBy { it.app }) key(app) { Line(l[0], l[0].name, if (l.size == 1) "Notification" else "${l.size} notifications", open) }
}

@Composable private fun Line(n: Note, title: String, text: String, open: (Note) -> Unit) {
    Row(Modifier.fillMaxWidth().glass(24.dp).press("Open", radius = 24.dp) { open(n) }.heightIn(min = 65.dp).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        n.icon?.let { AppPicture(it, 40.dp) }
        Column(Modifier.weight(1f)) { Words(title, size = 15.sp, weight = FontWeight.SemiBold, lines = 1); if (text.isNotEmpty()) Words(text, size = 14.sp, color = LocalInk.current.soft, lines = 2) }
        Words(if (Live.sameDay(n.time, Live.time)) Live.clock(n.time) else Live.date("MMMd", n.time), Modifier.align(Alignment.Top), 13.sp, LocalInk.current.soft, lines = 1)
    }
}

internal fun Note.go() {
    val o = ActivityOptions.makeBasic().apply { if (Build.VERSION.SDK_INT >= 34) pendingIntentBackgroundActivityStartMode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED }
    val sent = runCatching { checkNotNull(open).send(Home.app, 0, null, null, null, null, o.toBundle()) }.isSuccess
    if (!sent) icon?.let { Home.open(Home.app, it) }
}
