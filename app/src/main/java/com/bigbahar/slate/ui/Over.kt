package com.bigbahar.slate.ui

import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bigbahar.slate.Home
import com.bigbahar.slate.HomeActivity
import kotlinx.coroutines.launch

/** The Dock on top of another app. A tap beside it, or Back, puts it away. */
@Composable fun DockOverApps(close: () -> Unit) {
    val up = remember { Animatable(0f) }; val scope = rememberCoroutineScope(); val focus = remember { FocusRequester() }; val motion = LocalMotion.current
    val leave: () -> Unit = { scope.launch { if (motion) up.animateTo(0f, calm(0.25f)); close() } }
    LaunchedEffect(Unit) { if (motion) up.animateTo(1f, calm(0.3f)) else up.snapTo(1f) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val dock = Home.layout.dock.filter { it in Home.apps }; val recents = Home.dockRecents(); val library = Home.settings.dockLibrary
    BoxWithConstraints(Modifier.fillMaxSize().focusRequester(focus).focusable().catchTaps(leave).onPreviewKeyEvent { if (it.key == Key.Back || it.key == Key.Escape) { if (it.type == KeyEventType.KeyUp) leave(); true } else false }, Alignment.BottomCenter) {
        val icon = minOf(72.dp, (maxWidth - 104.dp) / (dock.size + recents.size + if (library) 1 else 0).coerceAtLeast(1) - 14.dp)
        Row(Modifier.padding(bottom = 26.dp).graphicsLayer { translationY = (1 - up.value) * (size.height + 26.dp.toPx()); alpha = if (motion) 1f else up.value }
            .glass(31.dp).catchTaps().padding(10.dp).semantics { paneTitle = "Dock" }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            @Composable fun app(key: String) = Box(Modifier.press("Open", radius = icon * 0.28f) { Home.open(Home.app, key); close() }.semantics { contentDescription = Home.apps[key]?.label ?: "" }) { AppPicture(key, icon) }
            for (a in dock) key(a) { app(a) }
            if (dock.isNotEmpty() && (recents.isNotEmpty() || library)) Box(Modifier.size(1.dp, icon * 0.8f).background(LocalInk.current.line))
            for (a in recents) key("recent", a) { app(a) }
            if (library) Box(Modifier.press("Open", radius = icon * 0.28f) {
                Home.app.startActivity(Intent(Home.app, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); HomeActivity.now?.go("library"); close()
            }.semantics { contentDescription = "App Library" }) { LibraryPicture(icon) }
            if (dock.isEmpty() && recents.isEmpty() && !library) Words("The Dock is empty")
        }
    }
}
