package com.silpa.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ProjectInfo(val id: String, val name: String, val width: Int, val height: Int, val modified: Long, val layers: Int, val thumb: File, val animation: Boolean,
                       val book: String? = null, val bookName: String = "", val page: Int = 0)

/**
 * Projects live as folders: project.json + one PNG per non-empty tile. Saves are incremental:
 * only tiles touched since the last save are rewritten, so autosave after every stroke is cheap.
 */
class ProjectStore(private val root: File) {
    init { root.mkdirs() }

    fun dir(id: String) = File(root, id)
    fun thumb(id: String) = File(dir(id), "thumb.webp")
    fun timelapseDir(id: String) = File(dir(id), "timelapse").apply { mkdirs() }

    fun list(): List<ProjectInfo> = (root.listFiles() ?: emptyArray()).mapNotNull { d ->
        runCatching {
            val j = JSONObject(File(d, "project.json").readText())
            ProjectInfo(d.name, j.getString("name"), j.getInt("width"), j.getInt("height"),
                File(d, "project.json").lastModified(), j.getJSONArray("layers").length(), File(d, "thumb.webp"),
                j.optJSONObject("animation")?.optBoolean("enabled") ?: false,
                j.optString("book").ifBlank { null }, j.optString("bookName"), j.optInt("page"))
        }.getOrNull()
    }.sortedByDescending { it.modified }

    fun create(name: String, w: Int, h: Int, paper: Int = Color.WHITE, transparent: Boolean = false, book: String? = null, bookName: String = "", page: Int = 0): String {
        val id = UUID.randomUUID().toString()
        val doc = Document(w, h).apply {
            this.name = name; paperColor = paper; paperVisible = !transparent; layers += newLayer("Layer 1")
            this.book = book; this.bookName = bookName; this.page = page
        }
        dir(id).mkdirs()
        File(dir(id), "project.json").writeText(meta(doc).toString())
        return id
    }

    // ---------------- Comic books ----------------

    /** New book of [pages] blank pages; returns the first page's id. */
    fun createBook(name: String, w: Int, h: Int, pages: Int, paper: Int = Color.WHITE): String {
        val book = UUID.randomUUID().toString()
        return (0 until pages.coerceAtLeast(1)).map { create("Page ${it + 1}", w, h, paper, book = book, bookName = name, page = it) }.first()
    }

    fun bookPages(book: String): List<ProjectInfo> = list().filter { it.book == book }.sortedBy { it.page }

    private fun editMeta(id: String, f: (JSONObject) -> Unit) {
        val file = File(dir(id), "project.json"); val j = JSONObject(file.readText()); f(j)
        val tmp = File(dir(id), "project.json.tmp"); tmp.writeText(j.toString()); tmp.renameTo(file)
    }

    private fun renumber(book: String, order: List<String>) = order.forEachIndexed { i, id -> editMeta(id) { it.put("page", i) } }

    /** Adds a blank page after [afterId] (same size and paper); returns its id. */
    fun addPage(afterId: String): String {
        val j = JSONObject(File(dir(afterId), "project.json").readText())
        val book = j.getString("book"); val pages = bookPages(book).map { it.id }.toMutableList()
        val id = create("Page", j.getInt("width"), j.getInt("height"), j.optInt("paper", Color.WHITE), !j.optBoolean("paperVisible", true), book, j.optString("bookName"), 0)
        pages.add(pages.indexOf(afterId) + 1, id)
        renumber(book, pages)
        pages.forEachIndexed { i, pid -> if (pid == id) editMeta(pid) { it.put("name", "Page ${i + 1}") } }
        return id
    }

    fun movePage(id: String, delta: Int) {
        val book = JSONObject(File(dir(id), "project.json").readText()).optString("book").ifBlank { return }
        val pages = bookPages(book).map { it.id }.toMutableList()
        val i = pages.indexOf(id); val j = (i + delta).coerceIn(0, pages.lastIndex)
        if (i < 0 || i == j) return
        pages.removeAt(i); pages.add(j, id); renumber(book, pages)
    }

    /** Deletes one page; returns the id of a neighbouring page (or null if the book is now empty). */
    fun removePage(id: String): String? {
        val book = JSONObject(File(dir(id), "project.json").readText()).optString("book").ifBlank { null }
        val pages = book?.let { b -> bookPages(b).map { it.id } } ?: emptyList()
        val i = pages.indexOf(id)
        if (!moveToTrash(id)) delete(id)
        val rest = pages - id
        if (book != null) renumber(book, rest)
        return rest.getOrNull((i - 1).coerceAtLeast(0))
    }

    fun renameBook(book: String, name: String) = bookPages(book).forEach { p -> editMeta(p.id) { it.put("bookName", name) } }
    fun deleteBook(book: String) = bookPages(book).forEach { delete(it.id) }

    /** Full-resolution render of a stored page (for book export). */
    fun renderPage(id: String): Bitmap { val d = load(id); return Compositor(d, Selection(d.width, d.height)).renderFull() }

    private fun meta(doc: Document) = JSONObject().apply {
        put("version", 1); put("name", doc.name); put("width", doc.width); put("height", doc.height)
        put("paper", doc.paperColor); put("paperVisible", doc.paperVisible); put("active", doc.activeIndex)
        put("animation", JSONObject().apply {
            put("enabled", doc.animation.enabled); put("fps", doc.animation.fps); put("onion", doc.animation.onionSkins)
            put("onionOpacity", doc.animation.onionOpacity.toDouble()); put("loop", doc.animation.loop); put("frame", doc.currentFrame)
        })
        doc.book?.let { put("book", it); put("bookName", doc.bookName); put("page", doc.page) }
        put("layers", JSONArray().apply {
            doc.layers.forEach { l ->
                put(JSONObject().apply {
                    put("id", l.id); put("name", l.name); put("visible", l.visible); put("opacity", l.opacity.toDouble())
                    put("blend", l.blend.name); put("alphaLock", l.alphaLock); put("clipping", l.clipping)
                    put("locked", l.locked); put("reference", l.reference)
                    put("kind", l.kind.name); l.groupId?.let { put("groupId", it) }; put("collapsed", l.collapsed); put("mask", l.mask != null); put("vector", l.vector != null)
                    l.adjust?.let { a -> put("adjust", JSONObject().put("kind", a.kind.name).put("values", JSONArray(a.values.map { it.toDouble() })).put("c1", a.c1).put("c2", a.c2)) }
                    l.text?.let { t -> put("text", JSONObject().put("text", t.text).put("size", t.size.toDouble()).put("family", t.family).put("bold", t.bold).put("italic", t.italic)
                        .put("align", t.align).put("outline", t.outline).put("color", t.color).put("x", t.x.toDouble()).put("y", t.y.toDouble())) }
                })
            }
        })
    }

    fun load(id: String): Document {
        val d = dir(id)
        val j = JSONObject(File(d, "project.json").readText())
        val doc = Document(j.getInt("width"), j.getInt("height"))
        doc.book = j.optString("book").ifBlank { null }; doc.bookName = j.optString("bookName"); doc.page = j.optInt("page")
        doc.name = j.getString("name"); doc.paperColor = j.optInt("paper", Color.WHITE); doc.paperVisible = j.optBoolean("paperVisible", true)
        j.optJSONObject("animation")?.let { a ->
            doc.animation = AnimationSettings(a.optBoolean("enabled"), a.optInt("fps", 12), a.optInt("onion", 1), a.optDouble("onionOpacity", 0.35).toFloat(), a.optBoolean("loop", true))
            doc.currentFrame = a.optInt("frame", 0)
        }
        val arr = j.getJSONArray("layers")
        val opts = BitmapFactory.Options().apply { inMutable = true; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val l = Layer(o.getString("id"), o.getString("name"), doc.width, doc.height)
            l.visible = o.optBoolean("visible", true); l.opacity = o.optDouble("opacity", 1.0).toFloat()
            l.blend = runCatching { SilpaBlend.valueOf(o.optString("blend", "Normal")) }.getOrDefault(SilpaBlend.Normal)
            l.alphaLock = o.optBoolean("alphaLock"); l.clipping = o.optBoolean("clipping"); l.locked = o.optBoolean("locked"); l.reference = o.optBoolean("reference")
            l.kind = runCatching { LayerKind.valueOf(o.optString("kind", "Raster")) }.getOrDefault(LayerKind.Raster)
            l.groupId = o.optString("groupId").ifBlank { null }; l.collapsed = o.optBoolean("collapsed")
            o.optJSONObject("adjust")?.let { a -> runCatching { l.adjust = AdjustSpec(FilterKind.valueOf(a.getString("kind")), a.getJSONArray("values").let { v -> (0 until v.length()).map { v.getDouble(it).toFloat() } }, a.optInt("c1"), a.optInt("c2")) } }
            o.optJSONObject("text")?.let { t -> l.text = TextSpec(t.getString("text"), t.getDouble("size").toFloat(), t.optString("family", "sans-serif"), t.optBoolean("bold"), t.optBoolean("italic"),
                t.optInt("align", 1), t.optBoolean("outline"), t.optInt("color"), t.optDouble("x").toFloat(), t.optDouble("y").toFloat()) }
            fun loadTiles(into: Layer) = File(d, "layers/${into.id}").listFiles()?.forEach { f ->
                val parts = f.nameWithoutExtension.split('_')
                if (parts.size == 2) BitmapFactory.decodeFile(f.path, opts)?.let { into.tiles[tileKey(parts[0].toInt(), parts[1].toInt())] = it }
            }
            loadTiles(l)
            if (o.optBoolean("vector")) l.vector = runCatching {
                @Suppress("UNCHECKED_CAST")
                java.io.ObjectInputStream(File(d, "vector/${l.id}.bin").inputStream().buffered()).use { it.readObject() as List<VStroke> }
            }.getOrElse { emptyList() }
            if (o.optBoolean("mask")) l.mask = doc.newMask(l).also { loadTiles(it) }
            doc.layers += doc.attach(l)
        }
        if (doc.layers.isEmpty()) doc.layers += doc.newLayer("Layer 1")
        doc.activeIndex = j.optInt("active", doc.layers.lastIndex).coerceIn(0, doc.layers.lastIndex)
        return doc
    }

    /** Snapshot taken on the UI thread; [write] then runs on a background thread. */
    class SaveJob(val id: String, val meta: String, val tiles: List<Triple<String, Long, Bitmap?>>, val layerIds: Set<String>, val thumb: Bitmap?,
                  val vectors: Map<String, List<VStroke>> = emptyMap())

    fun prepareSave(doc: Document, id: String, dirty: Map<String, Set<Long>>, fullLayers: Set<String>, thumb: Bitmap?): SaveJob {
        val list = ArrayList<Triple<String, Long, Bitmap?>>()
        val all = doc.layers.flatMap { listOfNotNull(it, it.mask) }
        for (l in all) {
            val keys = if (l.id in fullLayers || !File(dir(id), "layers/${l.id}").exists()) l.tiles.keys.toSet() + (dirty[l.id] ?: emptySet()) else dirty[l.id] ?: continue
            for (k in keys) list += Triple(l.id, k, l.tiles[k]?.copy(Bitmap.Config.ARGB_8888, false))
        }
        return SaveJob(id, meta(doc).toString(), list, all.map { it.id }.toSet(), thumb, doc.layers.mapNotNull { l -> l.vector?.let { l.id to it } }.toMap())
    }

    fun write(job: SaveJob) {
        val d = dir(job.id); d.mkdirs()
        for ((lid, k, b) in job.tiles) {
            val ld = File(d, "layers/$lid").apply { mkdirs() }
            val f = File(ld, "${keyX(k)}_${keyY(k)}.png")
            if (b == null) f.delete() else { FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; b.recycle() }
        }
        File(d, "layers").listFiles()?.forEach { if (it.name !in job.layerIds) it.deleteRecursively() }
        val vd = File(d, "vector")
        if (job.vectors.isNotEmpty()) vd.mkdirs()
        for ((lid, strokes) in job.vectors) {
            val tmpV = File(vd, "$lid.bin.tmp")
            java.io.ObjectOutputStream(FileOutputStream(tmpV).buffered()).use { it.writeObject(ArrayList(strokes)) }
            tmpV.renameTo(File(vd, "$lid.bin"))
        }
        vd.listFiles()?.forEach { if (it.nameWithoutExtension !in job.vectors.keys) it.delete() }
        val tmp = File(d, "project.json.tmp"); tmp.writeText(job.meta); tmp.renameTo(File(d, "project.json"))
        job.thumb?.let { t -> FileOutputStream(thumb(job.id)).use { t.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) } }
    }

    /** Writes a whole in-memory document (PSD import, photo canvas) as a new project. */
    fun saveNew(doc: Document, thumb: Bitmap?): String {
        val id = UUID.randomUUID().toString()
        dir(id).mkdirs()
        write(prepareSave(doc, id, emptyMap(), doc.layers.map { it.id }.toSet(), thumb))
        return id
    }

    fun delete(id: String) = dir(id).deleteRecursively()

    // ---------------- Trash ----------------
    // Deleted projects move to a sibling folder and stay restorable for [TRASH_DAYS] days.

    private val trashRoot = File(root.parentFile, root.name + "_trash")
    private fun trashDir(id: String) = File(trashRoot, id)

    /** Moves a project to the trash. Returns false if it could not be moved. */
    fun moveToTrash(id: String): Boolean {
        val src = dir(id); if (!src.isDirectory) return false
        trashRoot.mkdirs()
        val dst = trashDir(id); if (dst.exists()) dst.deleteRecursively()
        val ok = src.renameTo(dst) || (src.copyRecursively(dst, overwrite = true) && src.deleteRecursively())
        if (ok) File(dst, ".trashed").writeText(System.currentTimeMillis().toString())
        return ok
    }

    fun trashBook(book: String) = bookPages(book).forEach { moveToTrash(it.id) }

    /** Trashed projects, newest first; [ProjectInfo.modified] is the time it was deleted. Purges expired ones. */
    fun trash(): List<ProjectInfo> {
        val cutoff = System.currentTimeMillis() - TRASH_DAYS * 86_400_000L
        return (trashRoot.listFiles() ?: emptyArray()).mapNotNull { d ->
            val at = runCatching { File(d, ".trashed").readText().trim().toLong() }.getOrElse { d.lastModified() }
            if (at < cutoff) { d.deleteRecursively(); return@mapNotNull null }
            runCatching {
                val j = JSONObject(File(d, "project.json").readText())
                ProjectInfo(d.name, j.getString("name"), j.getInt("width"), j.getInt("height"), at, j.getJSONArray("layers").length(), File(d, "thumb.webp"),
                    j.optJSONObject("animation")?.optBoolean("enabled") ?: false, j.optString("book").ifBlank { null }, j.optString("bookName"), j.optInt("page"))
            }.getOrNull()
        }.sortedByDescending { it.modified }
    }

    /** Puts a trashed project back. A book page goes to the end of its book if the book still exists. */
    fun restore(id: String): Boolean {
        val src = trashDir(id); if (!src.isDirectory) return false
        val dst = dir(id)
        val ok = src.renameTo(dst) || (src.copyRecursively(dst, overwrite = true) && src.deleteRecursively())
        if (!ok) return false
        File(dst, ".trashed").delete()
        val book = runCatching { JSONObject(File(dst, "project.json").readText()).optString("book").ifBlank { null } }.getOrNull()
        if (book != null) {
            val others = bookPages(book).filter { it.id != id }
            editMeta(id) { it.put("page", (others.maxOfOrNull { p -> p.page } ?: -1) + 1) }
            renumber(book, bookPages(book).map { it.id })
        }
        return true
    }

    fun deleteForever(id: String) = trashDir(id).deleteRecursively()
    fun emptyTrash() = trashRoot.deleteRecursively()

    companion object { const val TRASH_DAYS = 30 }

    fun rename(id: String, name: String) {
        val f = File(dir(id), "project.json"); val j = JSONObject(f.readText()); j.put("name", name); f.writeText(j.toString())
    }

    fun duplicate(id: String): String {
        val nid = UUID.randomUUID().toString()
        dir(id).copyRecursively(dir(nid))
        val f = File(dir(nid), "project.json"); val j = JSONObject(f.readText()); j.put("name", (if (j.has("book")) j.optString("bookName") + " · " else "") + j.getString("name") + " copy")
        j.remove("book"); j.remove("bookName"); j.remove("page"); f.writeText(j.toString())
        return nid
    }

    /** .silpa = zipped project folder, for sharing/backups. */
    fun exportPackage(id: String, out: java.io.OutputStream) {
        val d = dir(id)
        ZipOutputStream(out).use { z ->
            d.walkTopDown().filter { it.isFile && !it.path.contains("/timelapse/") }.forEach { f ->
                z.putNextEntry(ZipEntry(f.relativeTo(d).path)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
        }
    }

    fun importPackage(input: java.io.InputStream): String {
        val nid = UUID.randomUUID().toString(); val d = dir(nid); d.mkdirs()
        ZipInputStream(input).use { z ->
            var e = z.nextEntry
            while (e != null) {
                val f = File(d, e.name).canonicalFile
                require(f.path.startsWith(d.canonicalPath)) { "Bad package entry" }
                if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) } }
                e = z.nextEntry
            }
        }
        require(File(d, "project.json").exists()) { "Not a Silpa project" }
        editMeta(nid) { it.remove("book"); it.remove("bookName"); it.remove("page") }
        return nid
    }
}
