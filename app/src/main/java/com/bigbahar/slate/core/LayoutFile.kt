package com.bigbahar.slate.core

import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Keeps the layout on disk. A crash in the middle of a save leaves either the old or the new file, never half of one. */
class LayoutFile(private val dir: File) {
    private val main = File(dir, "layout.json")
    private val backup = File(dir, "layout.bak.json")

    /** When neither file can be read, a copy is kept, because the next save replaces them. */
    fun load(): Layout? = read(main) ?: read(backup) ?: null.also { if (main.exists()) runCatching { main.copyTo(File(dir, "layout.damaged.json"), overwrite = true) } }

    @Synchronized fun save(l: Layout) {
        l.problem()?.let { throw IllegalArgumentException(it) }
        dir.mkdirs()
        val tmp = File(dir, "layout.tmp")
        FileOutputStream(tmp).use { it.write(encode(l).toByteArray()); it.fd.sync() }
        if (read(main) != null) Files.move(main.toPath(), backup.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        Files.move(tmp.toPath(), main.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
    }

    private fun read(f: File) = runCatching { decode(f.readText()) }.getOrNull()

    companion object {
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
        fun encode(l: Layout) = json.encodeToString(Layout.serializer(), l)
        fun decode(s: String): Layout = json.decodeFromString(Layout.serializer(), s).withoutSmallFolders().also { l -> l.problem()?.let { throw IllegalArgumentException(it) } }
    }
}
