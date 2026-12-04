package com.silpa.feature.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

enum class PostStatus { Pending, Approved, Rejected, Hidden }
enum class Feed(val label: String) { New("New"), Featured("Featured"), Top("Top this month"), Following("Following") }
enum class License(val key: String, val label: String) {
    AllRights("all-rights-reserved", "All rights reserved"), CcBy("cc-by", "CC BY (credit me)"), Cc0("cc0", "CC0 (public domain)");
    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } ?: AllRights }
}

data class GalleryPost(
    val id: String, val userId: String, val artist: String, val title: String, val description: String,
    val tags: List<String>, val license: License, val allowBank: Boolean, val imageUrl: String, val thumbUrl: String,
    val width: Int, val height: Int, val likes: Int, val comments: Int, val status: PostStatus, val createdAt: String,
    val featured: Boolean = false, val timelapseUrl: String? = null, val mature: Boolean = false,
)

data class GalleryComment(val id: String, val userId: String, val artist: String, val body: String, val createdAt: String)
data class MyProfile(val id: String, val displayName: String, val acceptedTerms: Boolean)
/** Whether mature posts are shown; [birthDate] (yyyy-MM-dd) is null until the viewer gives it. */
data class MatureSettings(val show: Boolean, val birthDate: String?)
data class GalleryCollection(val id: String, val name: String, val isPublic: Boolean, val count: Int)

class GalleryException(message: String) : Exception(message)

/** Everything the gallery UI needs from a server. Lets screens be tested with a fake. */
interface GalleryBackend {
    suspend fun feed(feed: Feed, offset: Int, blocked: Set<String>): List<GalleryPost>
    suspend fun myPosts(): List<GalleryPost>
    suspend fun comments(postId: String): List<GalleryComment>
    suspend fun me(): MyProfile
    suspend fun acceptTerms()
    suspend fun setDisplayName(name: String)
    suspend fun likedIds(ids: List<String>): Set<String>
    suspend fun like(postId: String, on: Boolean)
    suspend fun comment(postId: String, body: String)
    suspend fun report(type: String, id: String, reason: String)
    suspend fun block(userId: String)
    suspend fun unblock(userId: String)
    suspend fun blocked(): Set<String>
    suspend fun publish(image: ByteArray, thumb: ByteArray, width: Int, height: Int, title: String, description: String, tags: List<String>, license: License, allowBank: Boolean,
                        timelapse: ByteArray? = null, mature: Boolean = false, autoFlags: Set<String> = emptySet())
    suspend fun deletePost(post: GalleryPost)
    suspend fun deleteAccount()
    val signedIn: Boolean

    // Social extras (defaults keep simple/offline backends working).
    /** Approved posts carrying [tag]. */
    suspend fun tagged(tag: String, offset: Int, blocked: Set<String>): List<GalleryPost> = emptyList()
    /** Ids of artists I follow. */
    suspend fun following(): Set<String> = emptySet()
    suspend fun follow(userId: String, on: Boolean) {}
    suspend fun collections(): List<GalleryCollection> = emptyList()
    suspend fun createCollection(name: String, isPublic: Boolean): GalleryCollection = throw GalleryException("Collections aren't available")
    suspend fun addToCollection(collectionId: String, postId: String) {}
    suspend fun removeFromCollection(collectionId: String, postId: String) {}
    suspend fun collectionPosts(collectionId: String): List<GalleryPost> = emptyList()
    suspend fun deleteCollection(collectionId: String) {}

    // Mature content (hidden unless a signed-in adult turns it on; the server enforces the age check).
    suspend fun matureSettings(): MatureSettings = MatureSettings(false, null)
    suspend fun setMatureContent(show: Boolean, birthDate: String?) { throw GalleryException("Not available") }
}

/** Holds the configured backend; null when the app was built without Supabase keys. */
object Gallery {
    var backend: GalleryBackend? = null
        private set
    val configured get() = backend != null

    fun configure(context: Context, url: String, anonKey: String) {
        if (url.isBlank() || anonKey.isBlank()) return
        backend = SupabaseBackend(context.applicationContext, url.trimEnd('/'), anonKey)
    }

    fun use(b: GalleryBackend?) { backend = b }
}

/**
 * Supabase over plain HTTPS (PostgREST, Auth, Storage) with no extra libraries.
 * Users get an anonymous account the first time they like, comment or post.
 */
class SupabaseBackend(context: Context, private val url: String, private val anonKey: String) : GalleryBackend {
    private val prefs = context.getSharedPreferences("gallery_session", 0)
    private var access: String? = prefs.getString("access", null)
    private var refresh: String? = prefs.getString("refresh", null)
    private var expires: Long = prefs.getLong("expires", 0)
    private var uid: String? = prefs.getString("uid", null)

    override val signedIn get() = uid != null
    val myId get() = uid

    private fun save() = prefs.edit().putString("access", access).putString("refresh", refresh).putLong("expires", expires).putString("uid", uid).apply()

    private class Resp(val code: Int, val body: String)

    private fun http(method: String, path: String, body: ByteArray? = null, contentType: String = "application/json", auth: Boolean = true, prefer: String? = null): Resp {
        val c = URL(url + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("apikey", anonKey)
        c.setRequestProperty("Authorization", "Bearer " + (if (auth) access ?: anonKey else anonKey))
        prefer?.let { c.setRequestProperty("Prefer", it) }
        if (body != null) {
            c.doOutput = true; c.setRequestProperty("Content-Type", contentType)
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        c.disconnect()
        return Resp(code, text)
    }

    private fun check(r: Resp): String {
        if (r.code in 200..299) return r.body
        val msg = runCatching { JSONObject(r.body).let { j -> j.optString("message").ifBlank { j.optString("msg") }.ifBlank { j.optString("error_description") } } }.getOrNull()
        throw GalleryException(friendly(msg?.ifBlank { null } ?: "Server error ${r.code}"))
    }

    private fun friendly(m: String) = when {
        "row-level security" in m -> "You need to accept the community rules first"
        "Daily posting limit" in m -> "You've reached today's posting limit (10). Try again tomorrow."
        "Slow down" in m -> "You're commenting too fast. Take a short break."
        "Anonymous sign-ins are disabled" in m -> "The gallery server isn't fully set up yet (anonymous sign-ins are off)."
        else -> m
    }

    private fun json(o: JSONObject) = o.toString().toByteArray()

    private fun takeSession(j: JSONObject) {
        access = j.getString("access_token"); refresh = j.optString("refresh_token")
        expires = j.optLong("expires_at", System.currentTimeMillis() / 1000 + j.optLong("expires_in", 3600))
        uid = j.optJSONObject("user")?.optString("id") ?: uid
        save()
    }

    /** Anonymous account, refreshed as needed. */
    private fun session(): String {
        val now = System.currentTimeMillis() / 1000
        if (access != null && expires - 60 > now) return uid!!
        val rt = refresh
        if (rt != null) {
            val r = http("POST", "/auth/v1/token?grant_type=refresh_token", json(JSONObject().put("refresh_token", rt)), auth = false)
            if (r.code in 200..299) { takeSession(JSONObject(r.body)); return uid!! }
        }
        takeSession(JSONObject(check(http("POST", "/auth/v1/signup", json(JSONObject().put("data", JSONObject())), auth = false))))
        return uid ?: throw GalleryException("Couldn't create a gallery account")
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun publicUrl(path: String) = "$url/storage/v1/object/public/artworks/$path"
    private val select = "select=id,user_id,title,description,tags,license,allow_bank,image_path,thumb_path,width,height,like_count,comment_count,status,created_at,featured,timelapse_path,mature,profiles(display_name)"

    fun parsePosts(body: String): List<GalleryPost> = JSONArray(body).let { a -> (0 until a.length()).map { i -> parsePost(a.getJSONObject(i)) } }

    private fun parsePost(o: JSONObject) = GalleryPost(
        o.getString("id"), o.getString("user_id"), o.optJSONObject("profiles")?.optString("display_name") ?: "Artist",
        o.getString("title"), o.optString("description"),
        o.optJSONArray("tags")?.let { t -> (0 until t.length()).map { t.getString(it) } }.orEmpty(),
        License.of(o.optString("license")), o.optBoolean("allow_bank"), publicUrl(o.getString("image_path")), publicUrl(o.getString("thumb_path")),
        o.optInt("width", 1), o.optInt("height", 1), o.optInt("like_count"), o.optInt("comment_count"),
        runCatching { PostStatus.valueOf(o.optString("status").replaceFirstChar { it.uppercase() }) }.getOrDefault(PostStatus.Pending), o.optString("created_at"),
        o.optBoolean("featured"), o.optString("timelapse_path").takeIf { it.isNotBlank() && it != "null" }?.let(::publicUrl),
        o.optBoolean("mature"),
    )

    override suspend fun feed(feed: Feed, offset: Int, blocked: Set<String>) = withContext(Dispatchers.IO) {
        val notBlocked = if (blocked.isNotEmpty()) "&user_id=not.in.(${blocked.joinToString(",")})" else ""
        if (feed == Feed.Following) {
            if (uid == null) return@withContext emptyList()
            session()
            return@withContext parsePosts(check(http("GET", "/rest/v1/rpc/following_feed?lim=30&off=$offset&$select$notBlocked")))
        }
        val q = StringBuilder("/rest/v1/posts?$select&status=eq.approved&limit=30&offset=$offset$notBlocked")
        when (feed) {
            Feed.Following -> Unit
            Feed.Featured -> q.append("&featured=eq.true&order=created_at.desc")
            Feed.New -> q.append("&order=created_at.desc")
            Feed.Top -> {
                val since = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(System.currentTimeMillis() - 30L * 86_400_000))
                q.append("&created_at=gte.${enc(since)}&order=like_count.desc,created_at.desc")
            }
        }
        parsePosts(check(http("GET", q.toString())))
    }

    override suspend fun tagged(tag: String, offset: Int, blocked: Set<String>) = withContext(Dispatchers.IO) {
        val t = tag.trim().removePrefix("#").lowercase().take(30).filter { it.isLetterOrDigit() || it == '-' || it == '_' || it == ' ' }
        if (t.isBlank()) return@withContext emptyList()
        val notBlocked = if (blocked.isNotEmpty()) "&user_id=not.in.(${blocked.joinToString(",")})" else ""
        parsePosts(check(http("GET", "/rest/v1/posts?$select&status=eq.approved&tags=cs.${enc("{\"$t\"}")}&order=created_at.desc&limit=30&offset=$offset$notBlocked")))
    }

    override suspend fun following() = withContext(Dispatchers.IO) {
        val me = uid ?: return@withContext emptySet()
        session()
        val a = JSONArray(check(http("GET", "/rest/v1/follows?select=followee&follower=eq.$me")))
        (0 until a.length()).map { a.getJSONObject(it).getString("followee") }.toSet()
    }

    override suspend fun follow(userId: String, on: Boolean) { withContext(Dispatchers.IO) {
        val me = session()
        if (on) check(http("POST", "/rest/v1/follows", json(JSONObject().put("followee", userId)), prefer = "return=minimal,resolution=ignore-duplicates"))
        else check(http("DELETE", "/rest/v1/follows?follower=eq.$me&followee=eq.$userId"))
    } }

    override suspend fun collections() = withContext(Dispatchers.IO) {
        val me = uid ?: return@withContext emptyList()
        session()
        val a = JSONArray(check(http("GET", "/rest/v1/collections?select=id,name,is_public,collection_items(count)&user_id=eq.$me&order=created_at.desc")))
        (0 until a.length()).map { i -> val o = a.getJSONObject(i)
            GalleryCollection(o.getString("id"), o.getString("name"), o.optBoolean("is_public"), o.optJSONArray("collection_items")?.optJSONObject(0)?.optInt("count") ?: 0) }
    }

    override suspend fun createCollection(name: String, isPublic: Boolean) = withContext(Dispatchers.IO) {
        session()
        val a = JSONArray(check(http("POST", "/rest/v1/collections?select=id,name,is_public", json(JSONObject().put("name", name.trim().take(60)).put("is_public", isPublic)), prefer = "return=representation")))
        val o = a.getJSONObject(0); GalleryCollection(o.getString("id"), o.getString("name"), o.optBoolean("is_public"), 0)
    }

    override suspend fun addToCollection(collectionId: String, postId: String) { withContext(Dispatchers.IO) {
        session(); check(http("POST", "/rest/v1/collection_items", json(JSONObject().put("collection_id", collectionId).put("post_id", postId)), prefer = "return=minimal,resolution=ignore-duplicates"))
    } }

    override suspend fun removeFromCollection(collectionId: String, postId: String) { withContext(Dispatchers.IO) {
        session(); check(http("DELETE", "/rest/v1/collection_items?collection_id=eq.$collectionId&post_id=eq.$postId"))
    } }

    override suspend fun collectionPosts(collectionId: String) = withContext(Dispatchers.IO) {
        session()
        val a = JSONArray(check(http("GET", "/rest/v1/collection_items?select=posts($select)&collection_id=eq.$collectionId&order=added_at.desc")))
        (0 until a.length()).mapNotNull { a.getJSONObject(it).optJSONObject("posts")?.let(::parsePost) }
    }

    override suspend fun deleteCollection(collectionId: String) { withContext(Dispatchers.IO) { session(); check(http("DELETE", "/rest/v1/collections?id=eq.$collectionId")) } }

    override suspend fun myPosts() = withContext(Dispatchers.IO) {
        val me = session(); parsePosts(check(http("GET", "/rest/v1/posts?$select&user_id=eq.$me&order=created_at.desc")))
    }

    override suspend fun comments(postId: String) = withContext(Dispatchers.IO) {
        val a = JSONArray(check(http("GET", "/rest/v1/comments?select=id,user_id,body,created_at,profiles(display_name)&post_id=eq.$postId&hidden=eq.false&order=created_at.asc&limit=200")))
        (0 until a.length()).map { i -> val o = a.getJSONObject(i)
            GalleryComment(o.getString("id"), o.getString("user_id"), o.optJSONObject("profiles")?.optString("display_name") ?: "Artist", o.getString("body"), o.optString("created_at")) }
    }

    override suspend fun me() = withContext(Dispatchers.IO) {
        val id = session()
        val a = JSONArray(check(http("GET", "/rest/v1/profiles?select=id,display_name,accepted_terms_at&id=eq.$id")))
        val o = a.optJSONObject(0) ?: throw GalleryException("Profile not found")
        MyProfile(id, o.optString("display_name"), !o.isNull("accepted_terms_at"))
    }

    override suspend fun acceptTerms() { withContext(Dispatchers.IO) { session(); check(http("POST", "/rest/v1/rpc/accept_terms", "{}".toByteArray())) } }
    override suspend fun setDisplayName(name: String) { withContext(Dispatchers.IO) { session(); check(http("POST", "/rest/v1/rpc/set_display_name", json(JSONObject().put("name", name)))) } }

    override suspend fun likedIds(ids: List<String>) = withContext(Dispatchers.IO) {
        val me = uid ?: return@withContext emptySet()
        if (ids.isEmpty()) return@withContext emptySet()
        session()
        val a = JSONArray(check(http("GET", "/rest/v1/likes?select=post_id&user_id=eq.$me&post_id=in.(${ids.joinToString(",")})")))
        (0 until a.length()).map { a.getJSONObject(it).getString("post_id") }.toSet()
    }

    override suspend fun like(postId: String, on: Boolean) { withContext(Dispatchers.IO) {
        val me = session()
        if (on) check(http("POST", "/rest/v1/likes", json(JSONObject().put("post_id", postId)), prefer = "return=minimal,resolution=ignore-duplicates"))
        else check(http("DELETE", "/rest/v1/likes?post_id=eq.$postId&user_id=eq.$me"))
    } }

    override suspend fun comment(postId: String, body: String) { withContext(Dispatchers.IO) { session(); check(http("POST", "/rest/v1/comments", json(JSONObject().put("post_id", postId).put("body", body.take(500))), prefer = "return=minimal")) } }

    override suspend fun report(type: String, id: String, reason: String) { withContext(Dispatchers.IO) {
        session()
        val r = http("POST", "/rest/v1/reports", json(JSONObject().put("target_type", type).put("target_id", id).put("reason", reason)), prefer = "return=minimal")
        if (r.code != 409) check(r) // already reported counts as done
    } }

    override suspend fun block(userId: String) { withContext(Dispatchers.IO) { session(); val r = http("POST", "/rest/v1/blocks", json(JSONObject().put("blocked", userId)), prefer = "return=minimal"); if (r.code != 409) check(r) } }
    override suspend fun unblock(userId: String) { withContext(Dispatchers.IO) { val me = session(); check(http("DELETE", "/rest/v1/blocks?blocker=eq.$me&blocked=eq.$userId")) } }
    override suspend fun blocked() = withContext(Dispatchers.IO) {
        if (uid == null) return@withContext emptySet()
        session()
        val a = JSONArray(check(http("GET", "/rest/v1/blocks?select=blocked")))
        (0 until a.length()).map { a.getJSONObject(it).getString("blocked") }.toSet()
    }

    override suspend fun matureSettings() = withContext(Dispatchers.IO) {
        val me = uid ?: return@withContext MatureSettings(false, null)
        session()
        val o = JSONArray(check(http("GET", "/rest/v1/viewer_settings?select=birth_date,show_mature&user_id=eq.$me"))).optJSONObject(0)
        MatureSettings(o?.optBoolean("show_mature") ?: false, o?.optString("birth_date")?.takeIf { it.isNotBlank() && it != "null" })
    }

    override suspend fun setMatureContent(show: Boolean, birthDate: String?) { withContext(Dispatchers.IO) {
        session()
        check(http("POST", "/rest/v1/rpc/set_mature_content", json(JSONObject().put("show", show).apply { if (birthDate != null) put("birth", birthDate) })))
    } }

    override suspend fun publish(image: ByteArray, thumb: ByteArray, width: Int, height: Int, title: String, description: String, tags: List<String>, license: License, allowBank: Boolean,
                                 timelapse: ByteArray?, mature: Boolean, autoFlags: Set<String>) { withContext(Dispatchers.IO) {
        val me = session(); val key = UUID.randomUUID().toString()
        val img = "$me/$key.jpg"; val th = "$me/$key-thumb.jpg"; val tl = "$me/$key-timelapse.mp4"
        check(http("POST", "/storage/v1/object/artworks/$img", image, "image/jpeg"))
        check(http("POST", "/storage/v1/object/artworks/$th", thumb, "image/jpeg"))
        if (timelapse != null) check(http("POST", "/storage/v1/object/artworks/$tl", timelapse, "video/mp4"))
        check(http("POST", "/rest/v1/posts", json(JSONObject().put("title", title.take(80)).put("description", description.take(1000))
            .put("tags", JSONArray(tags.take(10))).put("license", license.key).put("allow_bank", allowBank)
            .put("image_path", img).put("thumb_path", th).put("width", width).put("height", height)
            .put("mature", mature).put("auto_flags", JSONArray(autoFlags.filter { it.startsWith("device:") }.take(5)))
            .apply { if (timelapse != null) put("timelapse_path", tl) }), prefer = "return=minimal"))
    } }

    override suspend fun deletePost(post: GalleryPost) { withContext(Dispatchers.IO) {
        session()
        check(http("DELETE", "/rest/v1/posts?id=eq.${post.id}"))
        val paths = listOfNotNull(post.imageUrl, post.thumbUrl, post.timelapseUrl).map { it.substringAfter("/public/artworks/") }
        http("DELETE", "/storage/v1/object/artworks", json(JSONObject().put("prefixes", JSONArray(paths))))
    } }

    override suspend fun deleteAccount() { withContext(Dispatchers.IO) {
        session(); check(http("POST", "/rest/v1/rpc/delete_my_account", "{}".toByteArray()))
        access = null; refresh = null; uid = null; expires = 0; save()
    } }
}

/** Small network image cache (no extra libraries). */
object NetImages {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    suspend fun load(url: String, maxSide: Int): Bitmap? {
        val key = "$url@$maxSide"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = URL(url).openConnection().run { connectTimeout = 15000; readTimeout = 30000; getInputStream().use { it.readBytes() } }
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > maxSide * 2) s *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
            }.getOrNull()?.also { cache.put(key, it) }
        }
    }
}

fun Bitmap.jpeg(maxSide: Int, quality: Int = 90): Triple<ByteArray, Int, Int> {
    val s = minOf(1f, maxSide.toFloat() / maxOf(width, height))
    val b = if (s < 1f) Bitmap.createScaledBitmap(this, (width * s).toInt().coerceAtLeast(1), (height * s).toInt().coerceAtLeast(1), true) else this
    val flat = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { android.graphics.Canvas(it).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(b, 0f, 0f, null) } }
    val out = ByteArrayOutputStream(); flat.compress(Bitmap.CompressFormat.JPEG, quality, out)
    return Triple(out.toByteArray(), flat.width, flat.height)
}
