package com.silpa.engine

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Silpa brush packs (.silpabrushes): a ZIP holding `brushes.json` plus any image tips under `tips/`.
 * Settings are written field by field as plain JSON (never Java serialization), so packs are safe to
 * open from anywhere and unknown or missing fields fall back to defaults.
 */
object BrushPack {
    const val EXT = "silpabrushes"
    private const val VERSION = 1

    private val fields = BrushSettings::class.java.declaredFields.filter {
        !java.lang.reflect.Modifier.isStatic(it.modifiers) && it.name !in setOf("id", "name", "set", "custom", "tipImagePath")
    }.onEach { it.isAccessible = true }

    fun write(brushes: List<BrushSettings>, out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            val arr = JSONArray()
            brushes.forEachIndexed { i, b ->
                val o = JSONObject().put("name", b.name)
                for (f in fields) {
                    when (val v = f.get(b)) {
                        null -> Unit
                        is Enum<*> -> o.put(f.name, v.name)
                        is Float -> o.put(f.name, v.toDouble())
                        is Number, is Boolean, is String -> o.put(f.name, v)
                    }
                }
                val tip = b.tipImagePath?.let(::File)?.takeIf { it.isFile }
                if (tip != null) {
                    val entry = "tips/$i.png"
                    zip.putNextEntry(ZipEntry(entry)); tip.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
                    o.put("tipImage", entry)
                }
                arr.put(o)
            }
            zip.putNextEntry(ZipEntry("brushes.json"))
            zip.write(JSONObject().put("format", "silpa-brushes").put("version", VERSION).put("brushes", arr).toString(2).toByteArray())
            zip.closeEntry()
        }
    }

    /** Reads a pack, copying image tips into [tipDir]. Returns brushes ready for "My Brushes". */
    fun read(input: InputStream, tipDir: File): List<BrushSettings> {
        tipDir.mkdirs()
        val tips = HashMap<String, File>()
        var json: String? = null
        val stamp = System.currentTimeMillis()
        ZipInputStream(input).use { zip ->
            var total = 0L
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                val bytes = zip.readBytes(); total += bytes.size
                require(total < 200_000_000) { "Brush pack is too large" }
                when {
                    e.name == "brushes.json" -> json = String(bytes)
                    e.name.startsWith("tips/") && e.name.endsWith(".png") && !e.name.contains("..") -> {
                        val f = File(tipDir, "pack_${stamp}_${tips.size}.png"); f.writeBytes(bytes); tips[e.name] = f
                    }
                }
            }
        }
        val root = JSONObject(json ?: throw IllegalArgumentException("Not a Silpa brush pack"))
        val arr = root.getJSONArray("brushes")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val b = BrushSettings(id = "Custom/pack/$stamp/$i", name = o.optString("name", "Brush ${i + 1}").take(60), set = "My Brushes", custom = true)
            for (f in fields) {
                if (!o.has(f.name) || o.isNull(f.name)) continue
                runCatching {
                    val t = f.type
                    val v: Any? = when {
                        t == java.lang.Float.TYPE || t == java.lang.Float::class.java -> o.getDouble(f.name).toFloat().takeIf { it.isFinite() }
                        t == Integer.TYPE || t == Integer::class.java -> o.getInt(f.name)
                        t == java.lang.Boolean.TYPE || t == java.lang.Boolean::class.java -> o.getBoolean(f.name)
                        t == String::class.java -> o.getString(f.name)
                        t.isEnum -> t.enumConstants!!.firstOrNull { (it as Enum<*>).name == o.getString(f.name) }
                        else -> null
                    }
                    if (v != null) f.set(b, v)
                }
            }
            val tip = o.optString("tipImage").takeIf { it.isNotEmpty() }?.let { tips[it] }
            val withTip = if (tip != null) b.copy(tipImagePath = tip.path) else if (b.tip == TipShape.Image) b.copy(tip = TipShape.Round) else b
            withTip.copy(count = withTip.count.coerceIn(1, 16), size = withTip.size.coerceIn(1f, 2000f), spacing = withTip.spacing.coerceIn(0.01f, 5f))
        }
    }
}
