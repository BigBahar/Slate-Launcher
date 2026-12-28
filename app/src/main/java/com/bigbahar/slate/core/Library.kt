package com.bigbahar.slate.core

/** What the pure code needs to know about an installed app. [category] is Android's own ApplicationInfo.category number. */
data class AppMeta(val key: String, val label: String, val pkg: String, val category: Int, val installed: Long)

data class Group(val name: String, val apps: List<String>)

object Library {
    private val byAndroidCategory = mapOf(0 to "Games", 1 to "Entertainment", 2 to "Entertainment", 3 to "Creativity", 4 to "Social", 5 to "Reading", 6 to "Travel", 7 to "Productivity", 8 to "Utilities")

    // Many apps declare no category. These words in the package name settle the common ones.
    private val byWord = listOf(
        "Social" to listOf("whatsapp", "telegram", "discord", "instagram", "facebook", "messaging", "messenger", "snapchat", "twitter", "reddit", "contacts", "dialer", "signal"),
        "Entertainment" to listOf("youtube", "netflix", "spotify", "music", "video", "tiktok", "disney", "twitch", "vlc", "jellyfin"),
        "Creativity" to listOf("camera", "gallery", "photos", "canva", "draw", "sketch", "paint", "lightroom"),
        "Productivity" to listOf("docs", "sheets", "slides", "office", "notes", "calendar", "gmail", "mail", "drive", "keep", "notion", "classroom", "zoom", "teams", "anthropic", "openai"),
        "Travel" to listOf("maps", "waze", "uber", "transit", "moovit"),
        "Shopping" to listOf("amazon", "ebay", "aliexpress", "shop", "temu", "vending"),
        "Reading" to listOf("books", "kindle", "news", "reader"),
    )

    fun category(a: AppMeta): String = byAndroidCategory[a.category]
        ?: byWord.firstOrNull { (_, words) -> words.any { it in a.pkg.lowercase() } }?.first
        ?: if (a.pkg.startsWith("com.android.") || a.pkg.startsWith("com.google.") || a.pkg.startsWith("com.sec.") || a.pkg.startsWith("com.samsung.")) "Utilities" else "Other"

    fun groups(apps: List<AppMeta>, opens: Map<String, Int>): List<Group> {
        val used = compareByDescending<AppMeta> { opens[it.key] ?: 0 }.thenBy { it.label.lowercase() }
        val suggested = apps.filter { (opens[it.key] ?: 0) > 0 }.sortedWith(used).ifEmpty { apps.sortedWith(used) }.take(4)
        val recent = apps.sortedByDescending { it.installed }.take(8)
        val rest = apps.groupBy(::category).map { (n, l) -> Group(n, l.sortedWith(used).map { it.key }) }
            .sortedWith(compareBy<Group> { it.name == "Other" }.thenByDescending { it.apps.size }.thenBy { it.name })
        return listOf(Group("Suggestions", suggested.map { it.key }), Group("Recently Added", recent.map { it.key })).filter { it.apps.isNotEmpty() } + rest
    }

    /** A to Z sections. Anything that does not start with a letter goes under #. */
    fun alphabet(apps: List<AppMeta>): List<Pair<Char, List<AppMeta>>> = apps.sortedBy { it.label.lowercase() }
        .groupBy { it.label.trim().firstOrNull()?.uppercaseChar()?.takeIf(Char::isLetter) ?: '#' }.toList().sortedBy { (c, _) -> if (c == '#') '\uffff' else c }
}
