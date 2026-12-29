package com.bigbahar.slate.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where an item sits, in grid cells. */
@Serializable
data class Pos(val page: Int, val x: Int, val y: Int)

enum class Side(val cols: Int, val rows: Int) { LAND(6, 4), PORT(4, 6) }

enum class Size(val w: Int, val h: Int) { S(1, 1), M(2, 1), L(2, 2), XL(4, 2) }

@Serializable
data class WidgetRef(val id: String, val kind: String, val androidId: Int = 0)

@Serializable
sealed interface Item { val id: String }

@Serializable @SerialName("app")
data class AppItem(override val id: String, val app: String) : Item

@Serializable @SerialName("folder")
data class FolderItem(override val id: String, val name: String, val apps: List<String>) : Item

/** One widget, or a Smart Stack when it holds several. */
@Serializable @SerialName("widget")
data class WidgetItem(override val id: String, val size: Size, val widgets: List<WidgetRef>) : Item

/**
 * The home screen. Items are shared by both orientations; each orientation keeps its own positions, because 6x4 and 4x6 cannot
 * hold the same arrangement. Every function returns a new, valid layout: no overlap, nothing lost, nothing outside the grid.
 */
@Serializable
data class Layout(
    val items: Map<String, Item> = emptyMap(),
    val land: Map<String, Pos> = emptyMap(),
    val port: Map<String, Pos> = emptyMap(),
    val dock: List<String> = emptyList(),
    val nextId: Int = 1,
    val landHidden: Set<Int> = emptySet(),
    val portHidden: Set<Int> = emptySet(),
    /** The widgets in Today View, from top to bottom. */
    val today: List<WidgetItem> = emptyList(),
    /** Says which cells the positions count. Files of Slate 0.3 and older do not have it; see [fromOldGrid]. */
    val grid: String = "6x4",
) {
    fun hidden(side: Side) = if (side == Side.LAND) landHidden else portHidden
    fun visiblePages(side: Side) = (0 until pages(side)) - hidden(side)
    private fun withHidden(side: Side, h: Set<Int>) = if (side == Side.LAND) copy(landHidden = h) else copy(portHidden = h)

    fun positions(side: Side) = if (side == Side.LAND) land else port
    private fun with(side: Side, p: Map<String, Pos>) = if (side == Side.LAND) copy(land = p) else copy(port = p)
    fun pages(side: Side) = (positions(side).values.maxOfOrNull { it.page } ?: 0) + 1

    fun span(id: String, side: Side): Pair<Int, Int> = when (val i = items.getValue(id)) {
        is WidgetItem -> minOf(i.size.w, side.cols) to i.size.h
        else -> 1 to 1
    }

    fun onPage(side: Side, page: Int) = positions(side).filterValues { it.page == page }.keys

    fun itemAt(side: Side, page: Int, x: Int, y: Int): String? = positions(side).entries.firstOrNull { (id, p) ->
        val (w, h) = span(id, side)
        p.page == page && x in p.x until p.x + w && y in p.y until p.y + h
    }?.key

    fun hasApp(app: String) = app in dock || items.values.any { it is AppItem && it.app == app || it is FolderItem && app in it.apps }

    // --- adding and removing ---

    /** An app is in one place at a time, so adding it takes it from wherever it was. */
    fun addApp(app: String, side: Side = Side.LAND, at: Pos? = null) = removeApp(app).add({ AppItem(it, app) }, side, at)

    fun addWidget(size: Size, kind: String, androidId: Int = 0, side: Side = Side.LAND, at: Pos? = null, from: Int? = null) =
        add({ WidgetItem(it, size, listOf(WidgetRef("$it.1", kind, androidId))) }, side, at, from)

    /** [at] is an exact place, and others make room. [from] only says on which page to start looking for a free one. */
    private fun add(make: (String) -> Item, side: Side, at: Pos?, from: Int? = null): Layout {
        val id = "i$nextId"
        var l = copy(items = items + (id to make(id)), nextId = nextId + 1)
        for (s in Side.entries) if (s != side || at == null) l = l.settle(s, listOf(id), if (s == side && from in visiblePages(s)) from!! else visiblePages(s).first())
        return if (at != null) l.move(id, side, at) else l
    }

    fun remove(id: String): Layout {
        if (id !in items) return copy(today = today.filter { it.id != id })
        return Side.entries.fold(this) { l, s -> l.leave(id, s) }.copy(items = items - id).tidy()
    }

    /** The app leaves the Dock, every page and every folder, except for the item [keep]. */
    fun removeApp(app: String, keep: String? = null): Layout {
        var l = copy(dock = dock - app)
        for (i in items.values) l = when {
            i.id == keep -> l
            i is AppItem && i.app == app -> l.remove(i.id)
            i is FolderItem && app in i.apps -> l.setFolder(i.id, i.apps - app)
            else -> l
        }
        return l
    }

    // --- moving ---

    /** Puts an item at a cell. Whatever is in the way moves to the nearest free place, on a later page when this one is full. */
    fun move(id: String, side: Side, to: Pos): Layout {
        require(id in items) { "No item $id" }
        val (w, h) = span(id, side)
        val p = Pos(to.page.coerceIn(0, pages(side)), to.x.coerceIn(0, side.cols - w), to.y.coerceIn(0, side.rows - h))
        val left = if (id !in positions(side)) this else if (w * h > 1 && positions(side).getValue(id).page == p.page) with(side, positions(side) - id) else leave(id, side)
        val pos = left.positions(side)
        if (w * h == 1) left.push(id, side, p)?.let { return it.tidy() }
        val inWay = pos.filter { (o, q) -> o != id && q.page == p.page && overlap(p, w, h, q, span(o, side)) }.keys
        val order = inWay.sortedWith(compareBy({ -span(it, side).let { s -> s.first * s.second } }, { pos.getValue(it).y }, { pos.getValue(it).x }))
        return left.with(side, pos - inWay + (id to p)).settle(side, order, p.page, pos).tidy()
    }

    /** The cells of a page that no widget covers, in reading order. Apps flow through these. */
    private fun flow(side: Side, page: Int): List<Pos> {
        val wide = positions(side).filter { (id, p) -> p.page == page && span(id, side) != 1 to 1 }
        return (0 until side.rows).flatMap { y -> (0 until side.cols).map { x -> Pos(page, x, y) } }.filter { c -> wide.none { (o, q) -> overlap(c, 1, 1, q, span(o, side)) } }
    }

    /** Takes an item off its page. The apps after it move up to close the gap, as far as the next empty cell, which someone left there on purpose. */
    private fun leave(id: String, side: Side): Layout {
        val p = positions(side)[id] ?: return this; val (w, h) = span(id, side); val l = with(side, positions(side) - id)
        val cells = l.flow(side, p.page); val pos = l.positions(side).toMutableMap(); val at = pos.entries.filter { it.value.page == p.page }.associate { it.value to it.key }.toMutableMap()
        for (gap in cells.indices.reversed().filter { overlap(cells[it], 1, 1, p, w to h) }) {
            var i = gap
            while (i + 1 < cells.size) { val next = at.remove(cells[i + 1]) ?: break; pos[next] = cells[i]; at[cells[i]] = next; i++ }
        }
        return l.with(side, pos)
    }

    /** Puts a one-cell item at [to]; the apps from there on move along to the next empty cell. Null when a widget is there. */
    private fun push(id: String, side: Side, to: Pos): Layout? {
        val cells = flow(side, to.page); val from = cells.indexOf(to); if (from < 0) return null
        val pos = positions(side).toMutableMap(); val at = pos.entries.associate { it.value to it.key }
        val after = (from until cells.size).firstOrNull { cells[it] !in at }; val before = (0 until from).lastOrNull { cells[it] !in at }
        var over: String? = null
        if (after != null) for (i in from until after) pos[at.getValue(cells[i])] = cells[i + 1]
        else if (before != null) for (i in before + 1..from) pos[at.getValue(cells[i])] = cells[i - 1]
        else { for (i in from until cells.lastIndex) pos[at.getValue(cells[i])] = cells[i + 1]; over = at.getValue(cells.last()) }
        pos[id] = to
        return if (over == null) with(side, pos) else with(side, pos - over).settle(side, listOf(over), to.page)
    }

    /** Moves every app up so that no empty cell is left between them. */
    fun closeGaps(side: Side): Layout {
        val pos = positions(side).toMutableMap()
        for (page in 0 until pages(side)) { val cells = flow(side, page); cells.mapNotNull { c -> pos.entries.firstOrNull { it.value == c && span(it.key, side) == 1 to 1 }?.key }.forEachIndexed { i, id -> pos[id] = cells[i] } }
        return with(side, pos)
    }

    /** Gives each of [ids] a free place, starting from [page], nearest to where it was in [before]. */
    private fun settle(side: Side, ids: List<String>, page: Int, before: Map<String, Pos> = emptyMap()): Layout {
        val pos = positions(side).toMutableMap()
        for (id in ids) {
            val (w, h) = span(id, side)
            var pg = page
            while (true) {
                if (pg != page && pg in hidden(side)) { pg++; continue }
                val here = pos.filterValues { it.page == pg }
                val old = before[id]?.takeIf { it.page == pg }
                val free = (0..side.rows - h).flatMap { y -> (0..side.cols - w).map { x -> Pos(pg, x, y) } }
                    .filter { c -> here.none { (o, q) -> overlap(c, w, h, q, span(o, side)) } }
                val best = if (old == null) free.firstOrNull() else free.minByOrNull { (it.x - old.x) * (it.x - old.x) + (it.y - old.y) * (it.y - old.y) }
                if (best != null) { pos[id] = best; break }
                pg++
            }
        }
        return with(side, pos)
    }

    private fun overlap(a: Pos, w: Int, h: Int, b: Pos, s: Pair<Int, Int>) =
        a.x < b.x + s.first && b.x < a.x + w && a.y < b.y + s.second && b.y < a.y + h

    /** Closes gaps left by empty pages. */
    private fun tidy(): Layout {
        fun squeeze(m: Map<String, Pos>): Map<String, Pos> {
            val used = m.values.map { it.page }.distinct().sorted()
            return m.mapValues { (_, p) -> p.copy(page = used.indexOf(p.page)) }
        }
        fun pagesLeft(m: Map<String, Pos>, h: Set<Int>): Set<Int> {
            val used = m.values.map { it.page }.distinct().sorted()
            return h.map { used.indexOf(it) }.filter { it >= 0 }.toSet().takeIf { it.size < used.size } ?: emptySet()
        }
        return copy(land = squeeze(land), port = squeeze(port), landHidden = pagesLeft(land, landHidden), portHidden = pagesLeft(port, portHidden))
    }

    /** Puts page [from] at [to]; the pages between them shift. */
    fun movePage(side: Side, from: Int, to: Int): Layout {
        val n = pages(side)
        if (from !in 0 until n || to !in 0 until n) return this
        val order = (0 until n).toMutableList().apply { add(to, removeAt(from)) }
        return with(side, positions(side).mapValues { (_, p) -> p.copy(page = order.indexOf(p.page)) }).withHidden(side, hidden(side).map { order.indexOf(it) }.toSet())
    }

    /** Hides a page, or shows it again. The last visible page stays. */
    fun hidePage(side: Side, page: Int, hide: Boolean): Layout {
        val h = if (hide) hidden(side) + page else hidden(side) - page
        return if (page !in 0 until pages(side) || (0 until pages(side)).all { it in h }) this else withHidden(side, h)
    }

    // --- Dock ---

    /** Puts an app in the Dock. It leaves the place where it was. */
    fun toDock(app: String, index: Int = dock.size): Layout {
        val rest = dock - app
        if (rest.size >= DOCK_MAX) return this
        return removeApp(app).copy(dock = rest.toMutableList().apply { add(index.coerceIn(0, size), app) })
    }

    fun undock(app: String) = copy(dock = dock - app)

    // --- folders ---

    /** Drops an app on an app or a folder. The folder takes the target's place, and the app leaves the place where it was. */
    fun intoFolder(app: String, target: String, name: String = "Folder"): Layout {
        val made = when (val t = items[target]) {
            is AppItem -> if (t.app == app) return this else FolderItem(target, name, listOf(t.app, app))
            is FolderItem -> if (app in t.apps) t else t.copy(apps = t.apps + app)
            else -> return this
        }
        return copy(items = items + (target to made)).removeApp(app, target)
    }

    fun rename(folder: String, name: String): Layout {
        val f = items[folder] as? FolderItem ?: return this
        return copy(items = items + (folder to f.copy(name = name.trim().ifEmpty { f.name })))
    }

    fun setFolder(folder: String, apps: List<String>): Layout {
        if (items[folder] !is FolderItem) return this
        val a = apps.distinct()
        // A folder with one app is that app again, in the same place.
        return if (a.isEmpty()) remove(folder) else if (a.size == 1) copy(items = items + (folder to AppItem(folder, a[0]))) else copy(items = items + (folder to (items[folder] as FolderItem).copy(apps = a)))
    }

    /** Folders with one app, which older versions left behind, become that app. */
    fun withoutSmallFolders() = items.values.filterIsInstance<FolderItem>().fold(this) { l, f -> if (f.apps.size > 1) l else l.setFolder(f.id, f.apps) }

    /** Drags an app out of a folder to a cell. */
    fun outOfFolder(folder: String, app: String, side: Side, to: Pos): Layout {
        val f = items[folder] as? FolderItem ?: return this
        if (app !in f.apps) return this
        return addApp(app, side, to)
    }

    // --- widgets and Smart Stacks ---

    fun resize(id: String, size: Size, side: Side): Layout {
        val i = widget(id) ?: return this
        if (id !in items) return if (size == Size.XL) this else put(i.copy(size = size))
        var l = put(i.copy(size = size))
        for (s in Side.entries) l = l.move(id, s, l.positions(s).getValue(id))
        return l
    }

    /** Drops a widget on another of the same size: they become one stack. */
    fun stack(from: String, onto: String): Layout {
        val a = items[from] as? WidgetItem ?: return this
        val b = items[onto] as? WidgetItem ?: return this
        if (from == onto || a.size != b.size || a.widgets.size + b.widgets.size > STACK_MAX) return this
        return copy(items = items + (onto to b.copy(widgets = b.widgets + a.widgets))).remove(from)
    }

    fun unstack(id: String, widget: String): Layout {
        val i = widget(id) ?: return this
        val rest = i.widgets.filter { it.id != widget }
        return if (rest.isEmpty()) remove(id) else put(i.copy(widgets = rest))
    }

    /** Moves a widget inside its stack. */
    fun stackOrder(id: String, widget: String, index: Int): Layout {
        val i = widget(id) ?: return this; val w = i.widgets.firstOrNull { it.id == widget } ?: return this
        return put(i.copy(widgets = (i.widgets - w).toMutableList().apply { add(index.coerceIn(0, size), w) }))
    }

    /** The widget or stack with this id, on a page or in Today View. */
    fun widget(id: String): WidgetItem? = items[id] as? WidgetItem ?: today.firstOrNull { it.id == id }
    val widgets get() = items.values.filterIsInstance<WidgetItem>() + today
    private fun put(w: WidgetItem) = if (w.id in items) copy(items = items + (w.id to w)) else copy(today = today.map { if (it.id == w.id) w else it })

    /** Today View is two cells wide, so the widest size does not fit there. */
    fun addToday(size: Size, kind: String, androidId: Int = 0): Layout {
        val id = "i$nextId"
        return copy(today = today + WidgetItem(id, if (size == Size.XL) Size.L else size, listOf(WidgetRef("$id.1", kind, androidId))), nextId = nextId + 1)
    }

    fun moveToday(id: String, index: Int): Layout {
        val w = today.firstOrNull { it.id == id } ?: return this
        return copy(today = (today - w).toMutableList().apply { add(index.coerceIn(0, size), w) })
    }

    /** Gives a widget another Android widget id, after it had to be connected again. */
    fun rebind(widget: String, androidId: Int): Layout =
        widgets.filter { i -> i.widgets.any { it.id == widget } }.fold(this) { l, i -> l.put(i.copy(widgets = i.widgets.map { if (it.id == widget) it.copy(androidId = androidId) else it })) }

    /**
     * Slate 0.3 and older had 6x5 and 5x6 cells, and widgets covered twice as many of them. Each old page starts a new one, in the
     * same order; what no longer fits goes to a page right after it.
     */
    fun fromOldGrid(): Layout = Side.entries.fold(copy(land = emptyMap(), port = emptyMap(), landHidden = emptySet(), portHidden = emptySet(), grid = "6x4")) { start, s ->
        var l = start; var first = 0; val hide = HashSet<Int>()
        for (page in 0 until pages(s)) {
            val old = positions(s).filterValues { it.page == page }; if (old.isEmpty()) continue
            val ids = old.keys.sortedWith(compareBy({ old.getValue(it).y }, { old.getValue(it).x }))
            // Gaps someone left between apps stay. Around widgets, which are smaller now, everything moves up instead.
            val stay = if (s == Side.LAND && ids.none { items[it] is WidgetItem }) old.filterValues { it.y < s.rows && it.x < s.cols } else emptyMap()
            l = l.with(s, l.positions(s) + stay.mapValues { it.value.copy(page = first) }).settle(s, ids - stay.keys, first)
            val next = l.pages(s); if (page in hidden(s)) hide += first until next
            first = next
        }
        l.withHidden(s, hide)
    }

    /** What is wrong with this layout, or null. Checked on everything read from a file or the command line. */
    fun problem(): String? {
        for (s in Side.entries) {
            val pos = positions(s)
            if (hidden(s).any { it !in 0 until pages(s) } || visiblePages(s).isEmpty()) return "$s: hidden pages are wrong"
            if (pos.keys != items.keys) return "$s: positions and items differ: ${(pos.keys - items.keys) + (items.keys - pos.keys)}"
            val taken = HashMap<Triple<Int, Int, Int>, String>()
            for ((id, p) in pos) {
                val (w, h) = span(id, s)
                if (p.page < 0 || p.x < 0 || p.y < 0 || p.x + w > s.cols || p.y + h > s.rows) return "$s: $id is outside the grid"
                for (x in p.x until p.x + w) for (y in p.y until p.y + h)
                    taken.put(Triple(p.page, x, y), id)?.let { return "$s: $id overlaps $it" }
            }
        }
        if (dock.size > DOCK_MAX || dock.distinct().size != dock.size) return "Dock has repeated or too many apps"
        val placed = dock + items.values.flatMap { when (it) { is AppItem -> listOf(it.app); is FolderItem -> it.apps; else -> emptyList() } }
        placed.groupBy { it }.values.firstOrNull { it.size > 1 }?.let { return "${it[0]} is in more than one place" }
        if (items.any { (k, i) -> k != i.id }) return "An item has the wrong id"
        if (items.values.any { it is FolderItem && it.apps.isEmpty() } || widgets.any { it.widgets.isEmpty() }) return "Empty folder or stack"
        if (widgets.any { it.widgets.size > STACK_MAX }) return "A stack holds at most $STACK_MAX widgets"
        if (today.any { it.size == Size.XL }) return "Size XL does not fit in Today View"
        val ids = items.keys + today.map { it.id }
        if (ids.size != items.size + today.size) return "Two items have the same id"
        val refs = widgets.flatMap { it.widgets }
        if (refs.distinctBy { it.id }.size != refs.size) return "Two widgets have the same id"
        refs.filter { it.androidId != 0 }.groupBy { it.androidId }.values.firstOrNull { it.size > 1 }?.let { return "Android widget ${it[0].androidId} is in more than one place" }
        if (ids.any { (it.removePrefix("i").toIntOrNull() ?: 0) >= nextId }) return "nextId is already used"
        return null
    }

    companion object {
        const val DOCK_MAX = 12
        const val STACK_MAX = 10
    }
}
