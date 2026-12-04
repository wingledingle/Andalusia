package com.silpa.feature.gallery

import com.silpa.core.design.edgeFade
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.silpa.core.design.SilpaButton
import com.silpa.core.design.SilpaSkeuo
import com.silpa.core.design.Spacing
import com.silpa.ml.Bank
import com.silpa.monetization.BannerAd
import compose.icons.TablerIcons
import compose.icons.tablericons.DotsVertical
import compose.icons.tablericons.Heart
import compose.icons.tablericons.MessageCircle
import compose.icons.tablericons.User
import compose.icons.tablericons.X
import compose.icons.tablericons.Search
import compose.icons.tablericons.Star
import compose.icons.tablericons.Bookmark
import compose.icons.tablericons.PlayerPlay
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import kotlinx.coroutines.launch

@Composable
fun netImage(url: String, maxSide: Int): ImageBitmap? =
    produceState<ImageBitmap?>(null, url, maxSide) { value = NetImages.load(url, maxSide)?.asImageBitmap() }.value

val reportReasons = listOf("Sexual or explicit content", "Violence or gore", "Harassment or bullying", "Hate speech", "Spam or scams", "Stolen artwork", "Something else")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(backend: GalleryBackend, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var feed by rememberSaveable { mutableStateOf(Feed.New) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val posts = remember { mutableStateListOf<GalleryPost>() }
    val liked = remember { mutableStateListOf<String>() }
    var blocked by remember { mutableStateOf(emptySet<String>()) }
    var loading by remember { mutableStateOf(false) }
    var end by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<GalleryPost?>(null) }
    var showMine by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val grid = rememberLazyStaggeredGridState()

    suspend fun loadMore(reset: Boolean) {
        if (loading) return
        loading = true; error = null
        runCatching {
            if (reset) { blocked = runCatching { backend.blocked() }.getOrDefault(blocked); end = false }
            val offset = if (reset) 0 else posts.size
            val page = tag?.let { backend.tagged(it, offset, blocked) } ?: backend.feed(feed, offset, blocked)
            if (reset) posts.clear()
            posts += page.filter { p -> posts.none { it.id == p.id } }
            if (page.size < 30) end = true
            if (backend.signedIn) liked.addAll(backend.likedIds(page.map { it.id }) - liked.toSet())
        }.onFailure { error = it.message ?: "Couldn't reach the gallery" }
        loading = false
    }

    LaunchedEffect(feed, reload, tag) { loadMore(reset = true) }
    val nearEnd by remember { derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= posts.size - 6 } }
    LaunchedEffect(nearEnd, posts.size) { if (nearEnd && !end && posts.isNotEmpty()) loadMore(reset = false) }

    Box(modifier.fillMaxSize().background(com.silpa.core.design.screenBackground())) {
        PullToRefreshBox(isRefreshing = loading && posts.isEmpty(), onRefresh = { reload++ }, modifier = Modifier.fillMaxSize()) {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Adaptive(150.dp), state = grid,
                contentPadding = PaddingValues(start = Spacing.l, end = Spacing.l, bottom = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalItemSpacing = Spacing.s, modifier = Modifier.fillMaxSize(),
            ) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    Column(Modifier.statusBarsPadding().padding(top = Spacing.m)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Gallery", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                Text("Art shared by the Silpa community", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton({ showMine = true }) { Icon(TablerIcons.User, "My gallery") }
                        }
                        OutlinedTextField(query, { query = it.take(30) }, Modifier.fillMaxWidth().padding(top = Spacing.s), singleLine = true,
                            placeholder = { Text("Search tags, e.g. anime") }, leadingIcon = { Icon(TablerIcons.Search, null) },
                            trailingIcon = { if (query.isNotEmpty() || tag != null) IconButton({ query = ""; tag = null }) { Icon(TablerIcons.X, "Clear search") } },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { tag = query.trim().removePrefix("#").lowercase().ifBlank { null } }))
                        val feedScroll = rememberScrollState()
                        Row(Modifier.padding(vertical = Spacing.s).edgeFade(feedScroll).horizontalScroll(feedScroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            tag?.let { t -> FilterChip(true, { tag = null; query = "" }, { Text("#$t  ✕") }) }
                            Feed.entries.forEach { f -> FilterChip(tag == null && feed == f, { tag = null; feed = f }, { Text(f.label) }) }
                        }
                    }
                }
                error?.let { e -> item(span = StaggeredGridItemSpan.FullLine) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(e, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton({ reload++ }) { Text("Try again") }
                    }
                } }
                if (!loading && error == null && posts.isEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
                    Text(when {
                        tag != null -> "No artwork tagged #$tag yet."
                        feed == Feed.Following -> "Follow artists (open an artwork, then Follow) to see their new work here."
                        feed == Feed.Featured -> "Nothing featured yet. Moderators pick standout work for this feed."
                        else -> "Nothing here yet. Post your artwork from the Studio: Actions → Share → Post to Gallery."
                    },
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
                }
                items(posts, key = { it.id }) { p -> PostTile(p, p.id in liked) { open = p } }
                if (loading && posts.isNotEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) { com.silpa.core.design.SilpaSnackbarHost(snack); BannerAd() }
    }

    open?.let { p ->
        PostDetail(backend, p, p.id in liked,
            onLike = { on -> if (on) liked += p.id else liked -= p.id },
            onBlocked = { uid -> blocked = blocked + uid; posts.removeAll { it.userId == uid }; open = null; scope.launch { snack.showSnackbar("Blocked. You won't see their art or comments.") } },
            onReported = { scope.launch { snack.showSnackbar("Thanks — a moderator will review it.") } },
            onTag = { t -> open = null; query = t; tag = t },
            onDismiss = { open = null })
    }
    if (showMine) MyGallery(backend, onDismiss = { showMine = false; reload++ })
}

@Composable
private fun PostTile(p: GalleryPost, liked: Boolean, onClick: () -> Unit) {
    val img = netImage(p.thumbUrl, 400)
    Column(Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClickLabel = "Open ${p.title}", onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio((p.width.toFloat() / p.height).coerceIn(0.5f, 2f)).background(Color.White)) {
            img?.let { Image(it, p.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(p.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (p.mature) Text("18+", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(end = 4.dp).clip(RoundedCornerShape(6.dp)).background(com.silpa.core.design.SilpaColors.Mature).padding(horizontal = 4.dp, vertical = 1.dp))
            if (p.featured) Icon(TablerIcons.Star, "Featured", Modifier.size(14.dp).padding(end = 2.dp), tint = com.silpa.core.design.SilpaColors.Featured)
            Icon(TablerIcons.Heart, null, Modifier.size(14.dp), tint = if (liked) com.silpa.core.design.SilpaColors.Liked else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(" ${p.likes}", style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Community rules; must be accepted (and age confirmed) before posting or commenting. */
@Composable
fun RulesDialog(onAccept: () -> Unit, onDismiss: () -> Unit) {
    var age by remember { mutableStateOf(false) }
    var agree by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Community rules") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            listOf(
                "Share your own artwork only. No traced, stolen or AI-generated art presented as yours.",
                "No sexual or explicit content, no gore, and nothing involving minors in a sexual way.",
                "No harassment, bullying, hate speech or threats.",
                "No spam, scams or advertising.",
                "Every post is reviewed before it appears. Content reported by several people is hidden automatically.",
                "Breaking these rules can get your posts removed and your account deleted.",
            ).forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 6.dp)) }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(age, { age = it }); Text("I'm 13 or older") }
            Text("Mature posts are separately limited to adults (18+) who turn them on in My gallery.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(agree, { agree = it }); Text("I agree to these rules") }
        }
    }, confirmButton = { TextButton(onAccept, enabled = age && agree) { Text("Continue") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
fun ReportDialog(what: String, onReport: (String) -> Unit, onDismiss: () -> Unit) {
    var reason by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Report $what") }, text = {
        Column { reportReasons.forEach { r ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button) { reason = r }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.RadioButton(reason == r, { reason = r }); Text(r)
            }
        } }
    }, confirmButton = { TextButton({ reason?.let(onReport) }, enabled = reason != null) { Text("Report") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

/** Runs [action] after making sure the user has accepted the rules (asks if not). */
class RulesGate(private val backend: GalleryBackend) {
    var asking by mutableStateOf<(() -> Unit)?>(null)
    suspend fun run(action: () -> Unit) {
        val me = backend.me()
        if (me.acceptedTerms) action() else asking = action
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PostDetail(backend: GalleryBackend, post: GalleryPost, liked: Boolean, onLike: (Boolean) -> Unit, onBlocked: (String) -> Unit, onReported: () -> Unit,
                       onTag: (String) -> Unit = {}, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val img = netImage(post.imageUrl, 1600)
    val comments = remember { mutableStateListOf<GalleryComment>() }
    var isLiked by remember { mutableStateOf(liked) }
    var likes by remember { mutableIntStateOf(post.likes) }
    var draft by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf<Pair<String, String>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val gate = remember { RulesGate(backend) }
    var following by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(post.id) {
        runCatching { comments.addAll(backend.comments(post.id)) }
        if (backend.signedIn) runCatching { following = post.userId in backend.following() }
    }

    fun act(f: suspend () -> Unit) = scope.launch { runCatching { f() }.onFailure { message = it.message } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onDismiss) { Icon(TablerIcons.X, "Close") }
                    Column(Modifier.weight(1f)) {
                        Text(post.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("by ${post.artist}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box {
                        IconButton({ menu = true }) { Icon(TablerIcons.DotsVertical, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            if (post.allowBank && post.license != License.AllRights) DropdownMenuItem({ Text("Save to Image Bank") }, {
                                menu = false
                                scope.launch { NetImages.load(post.imageUrl, 2048)?.let { b -> Bank.get(ctx).import(b, "Gallery: ${post.title} by ${post.artist} (${post.license.label})"); message = "Saved to your Image Bank" } }
                            })
                            DropdownMenuItem({ Text("Report artwork") }, { menu = false; reporting = "post" to post.id })
                            DropdownMenuItem({ Text("Report ${post.artist}") }, { menu = false; reporting = "user" to post.userId })
                            DropdownMenuItem({ Text("Block ${post.artist}") }, { menu = false; act { backend.block(post.userId); onBlocked(post.userId) } })
                        }
                    }
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                    item {
                        Box(Modifier.fillMaxWidth().aspectRatio((post.width.toFloat() / post.height).coerceIn(0.4f, 2.5f)).background(Color.White), contentAlignment = Alignment.Center) {
                            img?.let { Image(it, post.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: CircularProgressIndicator(Modifier.size(28.dp))
                        }
                    }
                    item {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton({ val on = !isLiked; isLiked = on; likes += if (on) 1 else -1; onLike(on); act { backend.like(post.id, on) } }) {
                                    Icon(TablerIcons.Heart, null, tint = if (isLiked) com.silpa.core.design.SilpaColors.Liked else MaterialTheme.colorScheme.onSurface)
                                    Text("  $likes ${if (likes == 1) "like" else "likes"}")
                                }
                                Icon(TablerIcons.MessageCircle, null, Modifier.size(18.dp)); Text("  ${comments.size}")
                                Spacer(Modifier.weight(1f))
                                TextButton({ saving = true }) { Icon(TablerIcons.Bookmark, null, Modifier.size(18.dp)); Text(" Save") }
                                if (post.userId != (backend as? SupabaseBackend)?.myId) {
                                    if (following) OutlinedButton({ following = false; act { backend.follow(post.userId, false) } }) { Text("Following") }
                                    else Button({ following = true; act { backend.follow(post.userId, true) } }) { Text("Follow") }
                                }
                            }
                            post.timelapseUrl?.let { url ->
                                TextButton({
                                    runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(url), "video/mp4")) }
                                        .onFailure { message = "No video player found to show the timelapse" }
                                }) { Icon(TablerIcons.PlayerPlay, null, Modifier.size(18.dp)); Text(" Watch how it was drawn") }
                            }
                            if (post.description.isNotBlank()) Text(post.description, style = MaterialTheme.typography.bodyMedium)
                            if (post.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { post.tags.forEach { t -> Text("#$t", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Show more #$t") { onTag(t) }.padding(4.dp)) } }
                            Text(post.license.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                            Text("Comments", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp))
                        }
                    }
                    items(comments, key = { it.id }) { c ->
                        var cm by remember { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(c.artist, style = MaterialTheme.typography.labelLarge)
                                Text(c.body, style = MaterialTheme.typography.bodyMedium)
                            }
                            Box {
                                IconButton({ cm = true }, Modifier.size(48.dp)) { Icon(TablerIcons.DotsVertical, "Comment options", Modifier.size(18.dp)) }
                                DropdownMenu(cm, { cm = false }) {
                                    DropdownMenuItem({ Text("Report comment") }, { cm = false; reporting = "comment" to c.id })
                                    DropdownMenuItem({ Text("Block ${c.artist}") }, { cm = false; act { backend.block(c.userId); comments.removeAll { it.userId == c.userId } } })
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(draft, { draft = it.take(500) }, Modifier.weight(1f), placeholder = { Text("Say something kind…") }, maxLines = 3)
                    TextButton({
                        val text = draft.trim()
                        act { gate.run { act { backend.comment(post.id, text); draft = ""; comments.clear(); comments.addAll(backend.comments(post.id)) } } }
                    }, enabled = draft.isNotBlank()) { Text("Send") }
                }
            }
        }
        reporting?.let { (type, id) ->
            ReportDialog(when (type) { "post" -> "artwork"; "comment" -> "comment"; else -> "artist" }, { reason -> reporting = null; act { backend.report(type, id, reason); onReported() } }) { reporting = null }
        }
        gate.asking?.let { pending -> RulesDialog({ gate.asking = null; act { backend.acceptTerms(); pending() } }) { gate.asking = null } }
        message?.let { m -> AlertDialog({ message = null }, confirmButton = { TextButton({ message = null }) { Text("OK") } }, text = { Text(m) }) }
        if (saving) CollectionPicker(backend, post, onDone = { m -> saving = false; message = m }) { saving = false }
    }
}

/** Save an artwork into one of your collections (or a new one). */
@Composable
private fun CollectionPicker(backend: GalleryBackend, post: GalleryPost, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<GalleryCollection>?>(null) }
    var newName by remember { mutableStateOf("") }
    var public by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { runCatching { list = backend.collections() }.onFailure { error = it.message; list = emptyList() } }
    fun act(f: suspend () -> Unit) = scope.launch { runCatching { f() }.onFailure { error = it.message } }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Save to collection") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when (val l = list) {
                null -> CircularProgressIndicator(Modifier.size(24.dp))
                else -> {
                    if (l.isEmpty()) Text("No collections yet. Make one below.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    l.forEach { c ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = "Save to ${c.name}") { act { backend.addToCollection(c.id, post.id); onDone("Saved to “${c.name}”") } }.padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(TablerIcons.Bookmark, null, Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
                            Text(c.name, Modifier.weight(1f)); Text("${c.count}${if (c.isPublic) " · public" else ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            OutlinedTextField(newName, { newName = it.take(60) }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text("New collection") })
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Anyone can see it", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Switch(public, { public = it }) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton({ act { val c = backend.createCollection(newName, public); backend.addToCollection(c.id, post.id); onDone("Saved to “${c.name}”") } }, enabled = newName.isNotBlank()) { Text("Create & save") }
    }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
private fun MyGallery(backend: GalleryBackend, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var me by remember { mutableStateOf<MyProfile?>(null) }
    val mine = remember { mutableStateListOf<GalleryPost>() }
    var blocked by remember { mutableStateOf(emptySet<String>()) }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deletePost by remember { mutableStateOf<GalleryPost?>(null) }
    val collections = remember { mutableStateListOf<GalleryCollection>() }
    var openCollection by remember { mutableStateOf<String?>(null) }
    val collectionPosts = remember { mutableStateListOf<GalleryPost>() }
    var matureSettings by remember { mutableStateOf<MatureSettings?>(null) }
    var askBirth by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { me = backend.me(); name = me!!.displayName; mine.addAll(backend.myPosts()); blocked = backend.blocked(); collections.addAll(backend.collections()) }.onFailure { error = it.message }
        matureSettings = runCatching { backend.matureSettings() }.getOrNull()
    }
    LaunchedEffect(openCollection) { collectionPosts.clear(); openCollection?.let { id -> runCatching { collectionPosts.addAll(backend.collectionPosts(id)) } } }
    fun act(f: suspend () -> Unit) = scope.launch { runCatching { f() }.onFailure { error = it.message } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("My gallery", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    IconButton(onDismiss) { Icon(TablerIcons.X, "Close") }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(name, { name = it.take(40) }, label = { Text("Display name") }, singleLine = true, modifier = Modifier.weight(1f))
                    if (name.isNotBlank() && name != me?.displayName) TextButton({ act { backend.setDisplayName(name) } }) { Text("Save") }
                }
                Text("Your posts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                if (mine.isEmpty()) Text("You haven't posted yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                mine.forEach { p ->
                    val thumb = netImage(p.thumbUrl, 200)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Color.White)) { thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(p.title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                            Text(when (p.status) { PostStatus.Pending -> "Waiting for review"; PostStatus.Approved -> "Live · ${p.likes} likes"; PostStatus.Rejected -> "Not approved"; PostStatus.Hidden -> "Hidden after reports" },
                                style = MaterialTheme.typography.bodySmall, color = if (p.status == PostStatus.Approved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton({ deletePost = p }) { Text("Delete") }
                    }
                }
                Text("Collections", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                if (collections.isEmpty()) Text("Save artworks you love from any post with Save.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                collections.forEach { c ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button) { openCollection = if (openCollection == c.id) null else c.id }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(TablerIcons.Bookmark, null, Modifier.size(18.dp)); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = MaterialTheme.typography.labelLarge)
                            Text("${c.count} artworks · ${if (c.isPublic) "public" else "private"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton({ act { backend.deleteCollection(c.id); collections.remove(c); if (openCollection == c.id) openCollection = null } }) { Text("Delete") }
                    }
                    if (openCollection == c.id) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        collectionPosts.forEach { p ->
                            val t = netImage(p.thumbUrl, 200)
                            Box(Modifier.size(72.dp).clip(RoundedCornerShape(8.dp)).background(Color.White)) {
                                t?.let { Image(it, p.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                                IconButton({ act { backend.removeFromCollection(c.id, p.id); collectionPosts.remove(p) } }, Modifier.align(Alignment.TopEnd).size(28.dp)) {
                                    Icon(TablerIcons.X, "Remove ${p.title}", Modifier.size(14.dp).background(com.silpa.core.design.SilpaColors.Scrim, CircleShape), tint = Color.White)
                                }
                            }
                        }
                    }
                }
                Text("Content", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Show mature content", style = MaterialTheme.typography.bodyMedium)
                        Text("Off by default. Only for people aged 18 or older; your date of birth stays private and can't be changed later.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val ms = matureSettings
                    Switch(ms?.show == true, { on ->
                        if (ms == null) return@Switch
                        if (on && ms.birthDate == null) askBirth = true
                        else act { backend.setMatureContent(on, null); matureSettings = backend.matureSettings() }
                    }, enabled = ms != null)
                }
                if (blocked.isNotEmpty()) {
                    Text("Blocked artists", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
                    blocked.forEach { b -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Artist ${b.take(4)}", modifier = Modifier.weight(1f)); TextButton({ act { backend.unblock(b); blocked = blocked - b } }) { Text("Unblock") }
                    } }
                }
                Spacer(Modifier.height(24.dp))
                TextButton({ confirmDelete = true }) { Text("Delete my gallery account", color = MaterialTheme.colorScheme.error) }
                Text("Removes your profile, posts, comments and likes from the server. Artwork on your device is not affected.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (askBirth) BirthDateDialog(onDismiss = { askBirth = false }) { iso -> askBirth = false; act { backend.setMatureContent(true, iso); matureSettings = backend.matureSettings() } }
        deletePost?.let { p -> AlertDialog({ deletePost = null }, title = { Text("Delete “${p.title}”?") },
            confirmButton = { TextButton({ deletePost = null; act { backend.deletePost(p); mine.remove(p) } }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deletePost = null }) { Text("Cancel") } }) }
        if (confirmDelete) AlertDialog({ confirmDelete = false }, title = { Text("Delete your gallery account?") },
            text = { Text("Everything you've shared will be removed. This can't be undone.") },
            confirmButton = { TextButton({ confirmDelete = false; act { backend.deleteAccount(); onDismiss() } }) { Text("Delete account", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } })
    }
}

/** Posting flow used by the Studio. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostToGalleryDialog(backend: GalleryBackend, artwork: Bitmap, defaultTitle: String, onDone: (String) -> Unit,
                        timelapse: (suspend () -> ByteArray?)? = null, onDismiss: () -> Unit) {
    var withTimelapse by remember { mutableStateOf(timelapse != null) }
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(defaultTitle.take(80)) }
    var desc by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var license by remember { mutableStateOf(License.AllRights) }
    var allowBank by remember { mutableStateOf(false) }
    var mature by remember { mutableStateOf(false) }
    var flags by remember { mutableStateOf(emptySet<String>()) }
    val ctx = LocalContext.current
    // Automatic screening runs on the device before anything is uploaded.
    LaunchedEffect(artwork) {
        flags = com.silpa.ml.Bank.get(ctx).screen(artwork)
        if ("device:mature" in flags) mature = true
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val gate = remember { RulesGate(backend) }
    val preview = remember(artwork) { artwork.asImageBitmap() }
    fun publish() {
        busy = true; error = null
        scope.launch {
            runCatching {
                gate.run {
                    scope.launch {
                        runCatching {
                            val (img, w, h) = artwork.jpeg(2048)
                            val (th, _, _) = artwork.jpeg(512, 85)
                            val tl = if (withTimelapse) runCatching { timelapse?.invoke() }.getOrNull() else null
                            backend.publish(img, th, w, h, title.trim(), desc.trim(), tags.split(',', ' ', '#').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct(), license, allowBank, tl, mature, flags)
                        }.onSuccess { onDone("Posted! It'll appear in the gallery once it's reviewed.") }.onFailure { error = it.message; busy = false }
                    }
                }
            }.onFailure { error = it.message; busy = false }
        }
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Post to Silpa Gallery") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().heightIn(max = 220.dp).aspectRatio((artwork.width.toFloat() / artwork.height).coerceIn(0.5f, 2f)).clip(RoundedCornerShape(12.dp)).background(Color.White)) {
                Image(preview, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
            OutlinedTextField(title, { title = it.take(80) }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(desc, { desc = it.take(1000) }, label = { Text("Description (optional)") }, maxLines = 4, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tags, { tags = it }, label = { Text("Tags, e.g. anime, portrait") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("License", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { License.entries.forEach { l -> FilterChip(license == l, { license = l; if (l == License.AllRights) allowBank = false }, { Text(l.label) }) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Let others save it to their Image Bank", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(allowBank, { allowBank = it }, enabled = license != License.AllRights)
            }
            if (timelapse != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Include a timelapse of how you drew it", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(withTimelapse, { withTimelapse = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mature content", style = MaterialTheme.typography.bodyMedium)
                    Text("Nudity, sexual themes or gore. Only shown to adults who turn it on.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(mature, { mature = it })
            }
            if ("device:mature" in flags) Text("Silpa's on-device check thinks this may be mature, so it's marked mature. A moderator will confirm.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            Text("Posts are checked automatically and reviewed by a person before they appear.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        if (busy) CircularProgressIndicator(Modifier.size(24.dp))
        else SilpaButton("Post", { publish() }, palette = SilpaSkeuo.Cobalt, enabled = title.isNotBlank())
    }, dismissButton = { TextButton(onDismiss, enabled = !busy) { Text("Cancel") } })
    gate.asking?.let { pending -> RulesDialog({ gate.asking = null; scope.launch { runCatching { backend.acceptTerms(); pending() }.onFailure { error = it.message; busy = false } } }) { gate.asking = null; busy = false } }
}


/** Age check: asks for a date of birth (sent once; the server refuses anyone under 18). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthDateDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val state = androidx.compose.material3.rememberDatePickerState(
        initialDisplayMode = androidx.compose.material3.DisplayMode.Input,
        selectableDates = object : androidx.compose.material3.SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= System.currentTimeMillis()
        },
    )
    androidx.compose.material3.DatePickerDialog(onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({
                val ms = state.selectedDateMillis ?: return@TextButton
                onConfirm(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms)))
            }, enabled = state.selectedDateMillis != null) { Text("Confirm") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    ) {
        androidx.compose.material3.DatePicker(state, title = { Text("Your date of birth", Modifier.padding(start = 24.dp, top = 16.dp)) },
            headline = { Text("Mature content is only for adults (18+)", Modifier.padding(start = 24.dp, end = 12.dp), style = MaterialTheme.typography.titleMedium) })
    }
}
