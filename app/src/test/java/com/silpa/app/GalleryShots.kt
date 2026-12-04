package com.silpa.app

import android.graphics.BitmapFactory
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.silpa.core.design.SilpaTheme
import com.silpa.core.design.StarterArtwork
import com.silpa.feature.gallery.Feed
import com.silpa.feature.gallery.GalleryBackend
import com.silpa.feature.gallery.GalleryComment
import com.silpa.feature.gallery.GalleryPost
import com.silpa.feature.gallery.GalleryScreen
import com.silpa.feature.gallery.License
import com.silpa.feature.gallery.MyProfile
import com.silpa.feature.gallery.PostStatus
import com.silpa.feature.gallery.PostToGalleryDialog
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File

/** In-memory backend serving the bundled art, to render and exercise the gallery UI offline. */
class FakeGallery(files: List<Pair<String, File>>) : GalleryBackend {
    var accepted = false
    val reports = mutableListOf<Triple<String, String, String>>()
    val posts = files.mapIndexed { i, (name, f) ->
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o)
        GalleryPost("p$i", "u${i % 3}", listOf("Mira", "Kenji", "Aiko")[i % 3], name.replace('_', ' ').replaceFirstChar { it.uppercase() }, "Made in Silpa.", listOf("anime", "character"),
            License.entries[i % 3], i % 2 == 0, "file://" + f.path, "file://" + f.path, o.outWidth, o.outHeight, 40 - i * 3, i % 4, PostStatus.Approved, "")
    }
    override suspend fun feed(feed: Feed, offset: Int, blocked: Set<String>) = if (offset > 0) emptyList() else posts.filter { it.userId !in blocked }
    override suspend fun myPosts() = posts.take(2).mapIndexed { i, p -> p.copy(status = if (i == 0) PostStatus.Pending else PostStatus.Approved) }
    override suspend fun comments(postId: String) = listOf(GalleryComment("c1", "u1", "Kenji", "The linework is so clean!", ""), GalleryComment("c2", "u2", "Aiko", "Love the colours", ""))
    override suspend fun me() = MyProfile("me", "Mira", accepted)
    override suspend fun acceptTerms() { accepted = true }
    override suspend fun setDisplayName(name: String) = Unit
    override suspend fun likedIds(ids: List<String>) = setOf("p1")
    override suspend fun like(postId: String, on: Boolean) = Unit
    override suspend fun comment(postId: String, body: String) = Unit
    override suspend fun report(type: String, id: String, reason: String) { reports += Triple(type, id, reason) }
    override suspend fun block(userId: String) = Unit
    override suspend fun unblock(userId: String) = Unit
    override suspend fun blocked() = emptySet<String>()
    override suspend fun publish(image: ByteArray, thumb: ByteArray, width: Int, height: Int, title: String, description: String, tags: List<String>, license: License, allowBank: Boolean,
                                 timelapse: ByteArray?, mature: Boolean, autoFlags: Set<String>) { published += mature to autoFlags }
    val published = mutableListOf<Pair<Boolean, Set<String>>>()
    override suspend fun deletePost(post: GalleryPost) = Unit
    override suspend fun deleteAccount() = Unit
    override val signedIn = true
}

@Config(qualifiers = "w360dp-h640dp-xxhdpi")
abstract class GalleryShot : ShotBase() {
    fun fake(): FakeGallery {
        val dir = File(compose.activity.cacheDir, "fakeart").apply { mkdirs() }
        val files = StarterArtwork.take(8).map { a ->
            val f = File(dir, a.key + ".png")
            if (!f.exists()) {
                val d = androidx.core.content.ContextCompat.getDrawable(compose.activity, a.res)!!
                val b = android.graphics.Bitmap.createBitmap(d.intrinsicWidth.coerceAtMost(600), (d.intrinsicHeight * 600 / d.intrinsicWidth.coerceAtLeast(1)).coerceAtMost(900).coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(b).also { c -> c.drawColor(android.graphics.Color.WHITE); d.setBounds(0, 0, b.width, b.height); d.draw(c) }
                f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
            a.key to f
        }
        return FakeGallery(files)
    }
    fun settle() { compose.waitForIdle(); Thread.sleep(1500); compose.waitForIdle() }
}

class G1Feed : GalleryShot() { @Test fun shot() { val f = fake(); compose.setContent { SilpaTheme { GalleryScreen(f) } }; settle(); captureScreenRoboImage("build/audit/20_gallery.png") } }

class G2Detail : GalleryShot() { @Test fun shot() {
    val f = fake()
    compose.setContent { SilpaTheme { GalleryScreen(f) } }; settle()
    compose.onNodeWithText("Yukata girl").performClick(); settle()
    captureScreenRoboImage("build/audit/21_gallery_detail.png")
} }

class G3Rules : GalleryShot() { @Test fun shot() {
    val f = fake()
    compose.setContent { SilpaTheme { GalleryScreen(f) } }; settle()
    compose.onNodeWithText("Yukata girl").performClick(); settle()
    compose.onNode(androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasText("Say something kind…")).performTextInput("Nice!")
    compose.onNodeWithText("Send").performClick(); settle()
    captureScreenRoboImage("build/audit/22_gallery_rules.png")
    assert(!f.accepted)
} }

class G4Mine : GalleryShot() { @Test fun shot() {
    val f = fake()
    compose.setContent { SilpaTheme { GalleryScreen(f) } }; settle()
    compose.onNodeWithContentDescription("My gallery").performClick(); settle()
    captureScreenRoboImage("build/audit/23_my_gallery.png")
} }

// Robolectric never reaches idle for any AlertDialog containing a text field (verified with a minimal dialog),
// so the posting dialog can't be captured here. It's a standard Material dialog; check it on a device.
class G5Post : GalleryShot() { @org.junit.Ignore("Robolectric: dialogs with text fields never go idle") @Test fun shot() {
    val art = BitmapFactory.decodeResource(compose.activity.resources, android.R.drawable.ic_menu_gallery) ?: android.graphics.Bitmap.createBitmap(400, 500, android.graphics.Bitmap.Config.ARGB_8888)
    val f = fake()
    compose.setContent { SilpaTheme { PostToGalleryDialog(f, art, "Witch study", {}) {} } }; settle()
    captureScreenRoboImage("build/audit/24_post_dialog.png")
} }


