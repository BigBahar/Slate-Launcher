package com.bigbahar.slate.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import com.bigbahar.slate.Home
import com.bigbahar.slate.Widgets
import com.bigbahar.slate.core.*
import com.bigbahar.slate.core.Layout as Desk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Something a finger can land on. */
sealed interface Spot {
    val app: String?
    data class OnPage(val id: String) : Spot { override val app get() = (Home.layout.items[id] as? AppItem)?.app }
    data class InDock(override val app: String) : Spot
    data class Recent(override val app: String) : Spot
    data class InFolder(val folder: String, override val app: String) : Spot
    data class InLibrary(override val app: String, val group: String) : Spot
    data class InToday(val id: String) : Spot { override val app: String? = null }
    data object LibraryButton : Spot { override val app: String? = null }
    /** Nowhere to be seen: it goes into a folder or a stack. */
    data object Inside : Spot { override val app: String? = null }
}

sealed interface Drop {
    data class Cell(val pos: Pos) : Drop
    data class Into(val id: String) : Drop
    data class Dock(val index: Int) : Drop
    data class Slot(val index: Int) : Drop
}

class Drag(val from: Spot, val item: Item?, val start: Rect, val grab: Offset, at: Offset) {
    var at by mutableStateOf(at)
    val topLeft get() = at - grab
    val centre get() = topLeft + Offset(start.width / 2, start.height / 2)
}

enum class Sheet { WELCOME, CUSTOMIZE, PAGES, SETTINGS, PICK_COLOUR, WIDGETS, WIDGET }

/** An app growing out of its icon: 0 is the icon, 1 the whole screen. */
class Opening(val spot: Spot, val app: String, val from: Rect) { val at = Animatable(0f) }

/** Where things are on screen now. Asked at the moment of a touch, because an animation can have moved them since they were laid out. */
class Spots {
    private val at = HashMap<Spot, LayoutCoordinates>()
    operator fun set(s: Spot, c: LayoutCoordinates) { at[s] = c }
    operator fun get(s: Spot): Rect? = at[s]?.takeIf { it.isAttached }?.boundsInRoot()
    fun remove(s: Spot) { at.remove(s) }
    /** Places that are not touched through here, only grown out of. */
    private val marks = HashMap<String, LayoutCoordinates>()
    fun mark(name: String, c: LayoutCoordinates) { marks[name] = c }
    fun forget(name: String) { marks.remove(name) }
    fun find(name: String): Rect? = marks[name]?.takeIf { it.isAttached }?.boundsInRoot()
    fun find(p: Offset, f: (Spot) -> Boolean) = at.keys.firstOrNull { f(it) && get(it)?.contains(p) == true }
}

/** Where everything goes, in pixels from the top left of the screen. */
class Geo(val screen: Size, val density: Float, val top: Float, val bottom: Float, val rtl: Boolean, val large: Boolean) {
    val side = if (screen.width >= screen.height) Side.LAND else Side.PORT
    private fun dp(v: Float) = v * density
    val dockHeight = dp(104f)
    val dockTop = screen.height - (if (bottom > dp(36f)) bottom + dp(6f) else maxOf(bottom, dp(8f))) - dockHeight
    /** The row of dots is 26 high; its middle is 24 above the Dock. */
    val dotsTop = dockTop - dp(37f)
    private val marginX = if (side == Side.LAND) screen.width * 0.094f else screen.width * 0.055f
    val grid = Rect(marginX, maxOf(top, dp(26f)) + dp(6f), screen.width - marginX, dotsTop + dp(2f))
    val cell = Size(grid.width / side.cols, grid.height / side.rows)
    val icon = if (large) minOf(cell.width * 0.66f, cell.height * 0.80f, dp(84f)) else minOf(cell.width * 0.60f, (cell.height - dp(24f)) * 0.72f, dp(68f))
    /** The side of a small widget, which is a square in the middle of its cell. */
    private val square = minOf(cell.width - dp(28f), cell.height - dp(20f))

    fun rect(p: Pos, w: Int, h: Int): Rect {
        val x = if (rtl) side.cols - p.x - w else p.x
        return Rect(Offset(grid.left + x * cell.width, grid.top + p.y * cell.height), Size(w * cell.width, h * cell.height))
    }
    fun widgetRect(p: Pos, w: Int, h: Int): Rect = rect(p, w, h).let { val x = (cell.width - square) / 2; val y = (cell.height - square) / 2; Rect(it.left + x, it.top + y, it.right - x, it.bottom - y) }
    /** The picture part of a one-cell item. */
    fun iconRect(p: Pos): Rect = rect(p, 1, 1).let { Rect(Offset(it.center.x - icon / 2, it.top + iconTop), Size(icon, icon)) }
    /** The icon, not the icon with its name, is in the middle of the cell, on one line with the widgets beside it. */
    val iconTop = if (large) (cell.height - icon) / 2 else minOf((cell.height - icon) / 2, cell.height - icon - dp(24f))

    fun cellAt(centre: Offset, w: Int, h: Int, page: Int): Pos {
        val x = ((centre.x - grid.left) / cell.width - (w - 1) / 2f).toInt().coerceIn(0, side.cols - w)
        val y = ((centre.y - grid.top) / cell.height - (h - 1) / 2f).toInt().coerceIn(0, side.rows - h)
        return Pos(page, if (rtl) side.cols - x - w else x, y)
    }
}

@Stable
class HomeState(private val scope: CoroutineScope, private val haptic: HapticFeedback, val context: android.content.Context) {
    lateinit var geo: Geo
    lateinit var pager: PagerState
    var side by mutableStateOf(Side.LAND)

    var editing by mutableStateOf(false)
    var folder by mutableStateOf<String?>(null)
    /** The group of the App Library that is open. */
    var group by mutableStateOf<String?>(null)
    var editMenu by mutableStateOf(false)
    var renaming by mutableStateOf(false)
    var menu by mutableStateOf<Pair<Spot, Rect>?>(null)
    var sheet by mutableStateOf<Sheet?>(null)
    var pressed by mutableStateOf<Spot?>(null)
    var drag by mutableStateOf<Drag?>(null)
    var drop by mutableStateOf<Drop?>(null)
    var preview by mutableStateOf<Desk?>(null)
    /** The icon flying to its place after a drop, and the item it will be. */
    var landing by mutableStateOf<Pair<Spot, Drag>?>(null)
    val landingAt = Animatable(Offset.Zero, Offset.VectorConverter)
    var searching by mutableStateOf(false)
    val pull = Animatable(0f)
    var folderRect = Rect.Zero
    /** 0 when Today View is away, 1 when it is on screen. */
    val today = Animatable(0f)
    var todayOpen by mutableStateOf(false)
    var addToToday = false
    /** The widget whose settings are open. */
    var widget by mutableStateOf<String?>(null)
    val stackAt = HashMap<String, Int>()
    var askCalendar: () -> Unit = {}
    var askPhotos: () -> Unit = {}
    var launch: (Spot, Rect) -> Unit = { _, _ -> }
    /** Takes the keyboard away. */
    var unfocus: () -> Unit = {}
    private var dwell: Job? = null

    val spots = Spots()
    /** 0 at rest, 1 when the home screen has stepped back behind an app, -1 when its icons are still to fly in after the tablet slept. */
    val depth = Animatable(0f)
    var opening by mutableStateOf<Opening?>(null)
    private var depthJob: Job? = null
    /** Items and Dock apps that were on screen before. Any other one grows in. */
    val seen = HashSet<String>()
    /** What is shrinking away: an item, or an app of the Dock. */
    var going by mutableStateOf<String?>(null)

    /** The icon grows until it covers the screen, and only then [start] opens the app under it: no animation of Android's can be seen beside it. */
    fun stepBack(s: Spot, from: Rect, start: () -> Boolean) {
        if (!Motion.on || from.isEmpty) { start(); return }
        if (opening != null) return
        val o = Opening(s, s.app!!, from); opening = o; depthJob?.cancel()
        depthJob = scope.launch {
            launch { depth.animateTo(1f, calm(0.40f)) }
            launch { o.at.animateTo(1f, calm(0.30f)) }
            androidx.compose.runtime.snapshotFlow { o.at.value > 0.93f }.first { it }
            if (!start()) return@launch comeBack(false)
            // It may not have opened, or opened beside Slate in split screen. A slow app keeps Slate paused, not resumed.
            kotlinx.coroutines.delay(2500); if ((context as com.bigbahar.slate.HomeActivity).lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) comeBack(false)
        }
    }

    /** Where the icon of [key] is on the page that shows, for the window of a closing app to fly to. */
    fun placeOf(key: String): android.graphics.RectF? = find(key)?.let { android.graphics.RectF(it.left, it.top, it.right, it.bottom) }
    private fun find(key: String): Rect? {
        fun seen(s: Spot) = spots[s]?.takeIf { it.center.x in 0f..geo.screen.width && it.center.y in 0f..geo.screen.height }
        opening?.takeIf { it.app == key }?.let { o -> seen(o.spot)?.let { return it } }
        folder?.let { f -> if ((Home.layout.items[f] as? FolderItem)?.apps?.contains(key) == true) return seen(Spot.InFolder(f, key)) }
        val on = Home.layout.items.values.firstOrNull { it is AppItem && it.app == key || it is FolderItem && key in it.apps }?.id
        return (if (folder == null && !onLibrary) on?.let { seen(Spot.OnPage(it)) } else null) ?: seen(Spot.InDock(key)) ?: seen(Spot.Recent(key))
    }
    /** Android moves the app's window to its icon itself, so Slate's own card stays away. */
    fun received() { opening = null }

    fun comeBack(slept: Boolean) {
        depthJob?.cancel()
        depthJob = scope.launch {
            val o = opening
            if (!Motion.on) { opening = null; depth.snapTo(0f); return@launch }
            if (slept) { opening = null; depth.snapTo(-1f) }
            launch { depth.animateTo(0f, calm(if (slept) 0.75f else 0.36f)) }
            if (!slept && o != null) { o.at.animateTo(0f, calm(0.36f)); if (opening === o) opening = null }
        }
    }

    /** Shrinks [key] away, then does [then]. */
    fun away(key: String, then: (Desk) -> Desk) {
        if (!Motion.on) return Home.edit(then)
        going = key
        scope.launch { kotlinx.coroutines.delay(170); Home.edit(then); going = null }
    }
    val desk get() = preview ?: Home.layout
    val pages get() = Home.layout.visiblePages(side)
    /** A blank page is offered at the end while something is being dragged. */
    val slots get() = pages.map { it as Int? } + (if (drag != null && drag?.from !is Spot.Recent) listOf(Home.layout.pages(side)) else emptyList()) + null
    val pageNow get() = slots.getOrNull(pager.currentPage)
    /** How far the App Library has come in: 0 is the last page, 1 the library. */
    val library get() = (pager.currentPage + pager.currentPageOffsetFraction - (slots.lastIndex - 1)).coerceIn(0f, 1f)
    /** Its search is in use. */
    var finding by mutableStateOf(false)
    val onLibrary get() = pager.currentPage >= slots.lastIndex
    val busy get() = menu != null || sheet != null || searching || editMenu || opening != null

    /** The item that must not be drawn on the page because it is under the finger or flying home. */
    fun lifted(s: Spot) = drag?.let { it.from == s || s is Spot.OnPage && s.id == liftedId(it) || s is Spot.InDock && s.app == it.from.app } == true || landing?.first == s || opening?.spot == s
    private fun liftedId(d: Drag) = (d.from as? Spot.OnPage)?.id ?: "i${Home.layout.nextId}"

    fun hit(p: Offset): Spot? {
        fun find(f: (Spot) -> Boolean) = spots.find(p, f)
        if (todayOpen) return find { it is Spot.InToday }
        folder?.let { id -> return find { it is Spot.InFolder && it.folder == id } }
        if (group != null) return find { it is Spot.InLibrary && it.group == "open $group" }
        return find { it is Spot.InDock || it is Spot.Recent || it is Spot.LibraryButton } ?: if (onLibrary) find { it is Spot.InLibrary && (group == null || it.group == "open $group") } else find { it is Spot.OnPage }
    }

    fun closeAll(): Boolean {
        val any = menu != null || sheet != null || searching || folder != null || group != null || editing || todayOpen
        unfocus(); editMenu = false; group = null; finding = false
        closeToday(); menu = null; sheet = null; folder = null; renaming = false; editing = false; closeSearch()
        return any
    }

    /** Back closes one thing at a time. */
    fun back() {
        when {
            editMenu -> editMenu = false
            menu != null -> menu = null
            sheet == Sheet.PICK_COLOUR -> sheet = Sheet.CUSTOMIZE
            sheet != null -> sheet = null
            searching -> closeSearch()
            todayOpen -> closeToday()
            folder != null -> { folder = null; renaming = false }
            group != null -> group = null
            finding -> finding = false
            editing -> editing = false
            pager.currentPage != 0 -> scope.launch { pager.animateScrollToPage(0) }
        }
    }

    private var homing: Job? = null
    /** [from] another app Slate shows the page it was left on, as an iPad does; a second Home goes to the first page. */
    fun goHome(from: Boolean = false) {
        if (from) { unfocus(); menu = null; editMenu = false; editing = false; sheet = null; closeSearch(); return }
        if (opening != null) return comeBack(false)
        if (!closeAll()) homing = scope.launch { pager.animateScrollToPage(0) }
    }
    fun goLibrary() { folder = null; scope.launch { pager.animateScrollToPage(slots.lastIndex) } }
    // --- Today View and widgets ---

    private var todayJob: Job? = null
    /** Where the finger has Today View. Several moves can arrive before the next frame, so it is kept apart from [today]. */
    private var todayAt: Float? = null
    fun openToday() { todayOpen = true; menu = null; editing = false; todayTo(1f, 0f) }
    fun closeToday() { if (todayOpen || today.value > 0f) { todayOpen = false; todayTo(0f, 0f) } }
    private fun todayTo(to: Float, speed: Float) { todayJob?.cancel(); todayJob = scope.launch { today.animateTo(to, calm(0.35f), speed) } }
    private val reach get() = minOf(400 * geo.density, geo.screen.width)
    /** Follows the finger. [dx] is positive towards the open side. */
    fun moveToday(dx: Float) { todayJob?.cancel(); val to = ((todayAt ?: today.value) + dx / reach).coerceIn(0f, 1f); todayAt = to; todayJob = scope.launch { today.snapTo(to) } }
    fun settleToday(speed: Float) {
        // Where it would come to rest. A quarter of the way is enough: a stutter can hide the end of a quick swipe, and its speed.
        val rest = (todayAt ?: today.value) + speed * 0.25f / reach
        val open = rest > if (todayOpen) 0.75f else 0.25f
        todayAt = null
        todayOpen = open; todayTo(if (open) 1f else 0f, speed / reach)
    }

    fun widgetOf(s: Spot?): WidgetItem? = when (s) { is Spot.OnPage -> Home.layout.widget(s.id); is Spot.InToday -> Home.layout.widget(s.id); else -> null }
    /** The widget of a stack that is on top now. */
    fun front(w: WidgetItem) = w.widgets[(stackAt[w.id] ?: 0).coerceIn(w.widgets.indices)]
    fun editWidget(id: String) { widget = id; sheet = Sheet.WIDGET }

    fun placeWidget(kind: String, androidId: Int, size: com.bigbahar.slate.core.Size, inToday: Boolean) {
        val from = pageNow ?: pages.last(); val id = "i${Home.layout.nextId}"
        Home.edit { if (inToday) it.addToday(size, kind, androidId) else it.addWidget(size, kind, androidId, side, from = from) }
        sheet = null; com.bigbahar.slate.Live.tick()
        if (inToday) openToday() else { closeToday(); editing = true; val page = Home.layout.positions(side)[id]?.page; scope.launch { withFrameNanos {}; pager.animateScrollToPage(slots.indexOf(page).coerceAtLeast(0)) } }
    }

    private fun tapWidget(item: WidgetItem) {
        val w = front(item); val c = context as com.bigbahar.slate.HomeActivity
        fun go(i: android.content.Intent) { runCatching { c.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        fun main(category: String) = go(android.content.Intent.makeMainSelectorActivity(android.content.Intent.ACTION_MAIN, category))
        when (com.bigbahar.slate.Own.of(w.kind)) {
            com.bigbahar.slate.Own.CLOCK -> go(android.content.Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
            com.bigbahar.slate.Own.CALENDAR -> if (com.bigbahar.slate.Live.calendarAllowed) main(android.content.Intent.CATEGORY_APP_CALENDAR) else askCalendar()
            com.bigbahar.slate.Own.BATTERY -> go(android.content.Intent(android.content.Intent.ACTION_POWER_USAGE_SUMMARY))
            com.bigbahar.slate.Own.WEATHER -> editWidget(item.id)
            com.bigbahar.slate.Own.PHOTOS -> if (com.bigbahar.slate.Photos.files.isEmpty()) askPhotos() else main(android.content.Intent.CATEGORY_APP_GALLERY)
            null -> if (Widgets.info(w.androidId) == null) Widgets.provider(w.kind)?.let { p -> Widgets.connect(c, p) { n -> Home.edit { it.rebind(w.id, n) } } }
        }
    }

    fun openSearch() { searching = true; scope.launch { pull.animateTo(1f, calm(0.3f)) } }
    fun closeSearch() { searching = false; scope.launch { pull.animateTo(0f, calm(0.25f)) } }

    fun tap(s: Spot?) {
        when {
            s is Spot.LibraryButton -> goLibrary()
            s is Spot.OnPage && Home.layout.items[s.id] is FolderItem -> folder = s.id
            widgetOf(s) != null -> widgetOf(s)!!.let { if (editing) editWidget(it.id) else tapWidget(it) }
            s == null && todayOpen -> closeToday()
            s?.app != null && !editing -> launch(s, spots[s] ?: Rect.Zero)
            s == null && folder != null -> { folder = null; renaming = false }
            s == null && group != null -> group = null
            s == null && editing -> editing = false
        }
    }

    fun hold(s: Spot?) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (s == null) { if (!todayOpen && folder == null && group == null && !onLibrary) editing = true }
        else if (!editing && s != Spot.LibraryButton) menu = s to (spots[s] ?: Rect.Zero)
    }

    // --- dragging ---

    fun lift(s: Spot, finger: Offset) {
        val r = spots[s] ?: return
        if (s is Spot.InToday) return // its order is changed from the menu
        menu = null
        if (s is Spot.Recent || s is Spot.LibraryButton) return
        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        val item = (s as? Spot.OnPage)?.let { Home.layout.items[it.id] }
        val from = if (s is Spot.InLibrary) pages.size - 1 else null
        drag = Drag(s, item, r, finger - r.topLeft, finger); landing = null; group = null
        editing = true
        if (from != null) scope.launch { pager.animateScrollToPage(from.coerceAtLeast(0)) }
    }

    fun carry(finger: Offset) {
        val d = drag ?: return
        d.at = finger
        if (d.from is Spot.InFolder && folder != null && !folderRect.inflate(24 * geo.density).contains(d.centre)) { folder = null; renaming = false }
        val next = target(d)
        if (next == drop) return
        drop = next; dwell?.cancel()
        if (next is Drop.Into) { preview = null; haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); return }
        if (next is Drop.Dock) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        // Others make room only when the finger rests, so the page does not churn on the way past.
        dwell = scope.launch { kotlinx.coroutines.delay(180); preview = next?.let { result(d, it) } }
    }

    private fun target(d: Drag): Drop? {
        val c = d.centre; val app = d.from.app
        if (folder != null) {
            val f = d.from as? Spot.InFolder ?: return null
            val list = (Home.layout.items[f.folder] as? FolderItem)?.apps ?: return null
            val near = list.filter { it != f.app }.minByOrNull { a -> spots[Spot.InFolder(f.folder, a)]?.let { (it.center - c).getDistanceSquared() } ?: Float.MAX_VALUE } ?: return null
            return Drop.Slot(list.indexOf(near))
        }
        // shortcut: the Dock holds apps only, so a folder or widget let go over it returns to its place; an iPad takes folders too.
        if (app == null && c.y > geo.dockTop - 10 * geo.density) return null
        if (app != null && c.y > geo.dockTop - 10 * geo.density) {
            val before = Home.layout.dock.filter { it != app }.count { a -> spots[Spot.InDock(a)]?.let { if (geo.rtl) it.center.x > c.x else it.center.x < c.x } == true }
            return Drop.Dock(before)
        }
        val page = pageNow ?: return null
        val (w, h) = (d.item as? WidgetItem)?.let { minOf(it.size.w, geo.side.cols) to it.size.h } ?: (1 to 1)
        val cell = geo.cellAt(c, w, h, page)
        if (app != null) {
            val under = Home.layout.itemAt(side, page, cell.x, cell.y)
            if (under != null && under != (d.from as? Spot.OnPage)?.id && Home.layout.items[under] !is WidgetItem && (geo.iconRect(cell).center - c).getDistance() < geo.icon * 0.36f) return Drop.Into(under)
        }
        // The middle of a widget of the same size: they become a stack.
        val on = (d.item as? WidgetItem)?.let { m -> Home.layout.onPage(side, page).firstOrNull { o -> o != m.id && (Home.layout.items[o] as? WidgetItem)?.let { it.size == m.size && it.widgets.size + m.widgets.size <= Desk.STACK_MAX } == true &&
            geo.widgetRect(Home.layout.positions(side).getValue(o), w, h).let { r -> (r.center - c).getDistance() < minOf(r.width, r.height) * 0.28f } } }
        if (on != null) return Drop.Into(on)
        return Drop.Cell(cell)
    }

    /** The layout after letting go. The preview and the real drop both come from here, so they cannot differ. */
    private fun result(d: Drag, t: Drop): Desk {
        val l = Home.layout; val app = d.from.app
        // The app may have been uninstalled while it was under the finger.
        when (val f = d.from) {
            is Spot.OnPage -> if (f.id !in l.items) return l
            is Spot.InFolder -> if ((l.items[f.folder] as? FolderItem)?.apps?.contains(f.app) != true) return l
            else -> if (app != null && app !in Home.apps) return l
        }
        return when (t) {
            is Drop.Slot -> (d.from as Spot.InFolder).let { f -> l.setFolder(f.folder, ((l.items[f.folder] as FolderItem).apps - f.app).toMutableList().apply { add(t.index.coerceIn(0, size), f.app) }) }
            is Drop.Dock -> l.toDock(app ?: return l, t.index)
            is Drop.Into -> if (d.item is WidgetItem) l.stack(d.item.id, t.id) else if (app == null) l else l.intoFolder(app, t.id, folderName(app, t.id))
            is Drop.Cell -> when (val f = d.from) {
                is Spot.OnPage -> l.move(f.id, side, t.pos)
                is Spot.InFolder -> l.outOfFolder(f.folder, f.app, side, t.pos)
                is Spot.InDock -> l.addApp(f.app, side, t.pos)
                // Already on a page: move that one instead of making a second.
                is Spot.InLibrary -> l.items.values.firstOrNull { it is AppItem && it.app == f.app }?.let { l.move(it.id, side, t.pos) } ?: l.addApp(f.app, side, t.pos)
                else -> l
            }
        }
    }

    private fun folderName(a: String, onto: String): String {
        val b = (Home.layout.items[onto] as? AppItem)?.app
        val names = listOfNotNull(a, b).mapNotNull { Home.apps[it]?.let { x -> Library.category(x.meta) } }.distinct()
        return names.singleOrNull()?.takeIf { it != "Other" } ?: "Folder"
    }

    fun release(keep: Boolean) {
        val d = drag ?: return
        dwell?.cancel()
        val t = if (keep) target(d) else null
        val id = liftedId(d); val app = d.from.app
        if (t != null) Home.edit { result(d, t) }
        val l = Home.layout
        val spot = when (t) {
            is Drop.Dock -> Spot.InDock(app!!)
            is Drop.Cell -> Spot.OnPage(if (d.from is Spot.InLibrary) l.items.values.firstOrNull { it is AppItem && it.app == app }?.id ?: id else id)
            is Drop.Into -> Spot.Inside
            else -> d.from
        }
        val end = when (t) {
            is Drop.Cell -> l.positions(side)[(spot as Spot.OnPage).id]?.let { p -> if (d.item is WidgetItem) l.span(spot.id, side).let { geo.widgetRect(p, it.first, it.second) } else geo.iconRect(p) }
            is Drop.Into -> l.positions(side)[t.id]?.let { p -> if (d.item is WidgetItem) l.span(t.id, side).let { geo.widgetRect(p, it.first, it.second) } else geo.iconRect(p) }
                ?.let { Rect(it.center - Offset(d.start.width / 2, d.start.height / 2), d.start.size) }
            is Drop.Dock, is Drop.Slot -> null
            else -> d.start
        }
        val was = d.topLeft
        drag = null; drop = null; preview = null
        landing = spot to d
        scope.launch {
            landingAt.snapTo(was)
            if (end == null) repeat(2) { withFrameNanos {} }
            val to = (end ?: spots[spot])?.topLeft
            if (to != null) landingAt.animateTo(to, lively(0.3f))
            if (landing?.second === d) landing = null
        }
    }

    suspend fun PointerInputScope.gestures(hold: Long, slop: Float) = awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // Home was pressed a moment ago: a swipe right after it starts from the first page, not from wherever the pages are by now.
        if (homing?.isActive == true) { homing?.cancel(); scope.launch { pager.scrollToPage(0) } }
        // A button, or a page that is still moving, already took this touch.
        // An Android widget takes the first touch too, but holding it and pulling down past it still belong to the home screen.
        val spot = if (busy) return@awaitEachGesture else hit(down.position)
        val android = widgetOf(spot)?.let(::front)?.takeIf { Widgets.isAndroid(it.kind) }
        if (down.isConsumed && android == null) return@awaitEachGesture
        val noPull = todayOpen || (widgetOf(spot)?.widgets?.size ?: 0) > 1 || android != null && Widgets.scrolls(android.androidId)
        val now = editing && !todayOpen && spot != null && spot !is Spot.LibraryButton && spot !is Spot.Recent
        pressed = spot
        val what = withTimeoutOrNull(if (now) Long.MAX_VALUE / 4 else hold) {
            while (true) {
                val e = awaitPointerEvent(if (now) PointerEventPass.Initial else PointerEventPass.Main)
                val c = e.changes.firstOrNull { it.id == down.id }
                if (c == null || e.changes.count { it.pressed } > 1) return@withTimeoutOrNull Act.NOTHING
                if (!c.pressed) return@withTimeoutOrNull if (c.isConsumed) Act.NOTHING else Act.TAP
                val m = c.position - down.position
                if (now) { if (m.getDistance() > slop) { c.consume(); return@withTimeoutOrNull Act.DRAG } }
                else if (c.isConsumed && (android == null || m.getDistance() > slop && noPull)) return@withTimeoutOrNull Act.NOTHING
                else if (m.getDistance() > slop) return@withTimeoutOrNull if (m.y > 0 && m.y > 1.5f * abs(m.x) && folder == null && !editing && !onLibrary && !noPull) Act.PULL else if (abs(m.x) > abs(m.y)) continue else Act.NOTHING
            }
            @Suppress("UNREACHABLE_CODE") Act.NOTHING
        }
        pressed = null
        when (what) {
            Act.TAP -> tap(spot)
            Act.DRAG -> { lift(spot!!, down.position); follow(down.id) }
            Act.PULL -> pullSearch(down, slop)
            null -> {
                hold(spot)
                // The menu stays while the finger is still; moving on picks the icon up.
                while (true) {
                    val c = held().firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    if (spot != null && spot !is Spot.LibraryButton && (c.position - down.position).getDistance() > slop * 1.5f) { lift(spot, down.position); if (drag != null) follow(down.id); break }
                }
            }
            else -> {}
        }
    }

    private enum class Act { TAP, DRAG, PULL, NOTHING }

    /** The next touch event, kept from everything below. The pages must not be switched off meanwhile: they would miss the swipe that comes after. */
    private suspend fun AwaitPointerEventScope.held() = awaitPointerEvent(PointerEventPass.Initial).changes.onEach { it.consume() }

    private suspend fun AwaitPointerEventScope.follow(id: PointerId) {
        var ok = false
        try {
            while (true) {
                val c = held().firstOrNull { it.id == id } ?: break
                carry(c.position)
                if (!c.pressed) { ok = true; break }
            }
        } finally { release(ok) }
    }

    private suspend fun AwaitPointerEventScope.pullSearch(down: PointerInputChange, slop: Float) {
        val speed = VelocityTracker(); val reach = 150 * geo.density; var done = false
        try {
            while (true) {
                val c = held().firstOrNull { it.id == down.id } ?: break
                speed.addPosition(c.uptimeMillis, c.position)
                val f = ((c.position.y - down.position.y - slop) / reach).coerceIn(0f, 1.15f)
                scope.launch { pull.snapTo(f) }
                if (!c.pressed) { val v = speed.calculateVelocity().y; done = v > 300 * geo.density / 2 || v > -200 && f > 0.45f; break }
            }
        } finally { if (done) openSearch() else closeSearch() }
    }
}
