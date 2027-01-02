package website.ctrlaltorion.opengriffies

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.asImageBitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The purple color Grindr uses for the Hosting and Right Now emblems. */
val GrindrHostingPurple = Color(0xFFB18CFF)

/** True when Grindr says this profile has an active Right Now or Hosting emblem. */
fun rightNowLabel(status: String?): String? = when (status?.uppercase()) {
    "HOSTING" -> "Hosting"
    "NOT_HOSTING" -> "Right Now"
    else -> null
}

/** The Right Now and Albums controls in the Grindr part of the Accounts tab. */
@Composable
fun RightNowSection(model: AppModel, onOpenAlbums: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(model.grindrEmail) {
        if (model.grindrEmail != null) model.refreshRightNow()
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CB.card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Right Now", color = CB.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        val post = model.rightNowPost?.takeIf { it.active }
        if (post != null) {
            Text(
                if (post.hosting) "Your post is up with the Hosting emblem." else "Your post is up as Right Now.",
                color = GrindrHostingPurple,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
            )
            if (post.text.isNotEmpty()) Text(post.text, color = CB.text, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hosting emblem (purple house)", color = CB.text, modifier = Modifier.weight(1f), fontSize = 13.sp)
                Switch(
                    checked = post.hosting,
                    enabled = !model.rightNowBusy,
                    onCheckedChange = { on ->
                        scope.launch {
                            runCatching { model.setRightNowHosting(on) }
                                .onFailure { model.notice = it.message ?: "Could not change the post." }
                        }
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { editing = true },
                    enabled = !model.rightNowBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                ) { Text("Edit post", fontWeight = FontWeight.Bold) }
                OutlinedButton(
                    onClick = {
                        if (!model.rightNowBusy) scope.launch {
                            runCatching { model.endRightNow() }
                                .onFailure { model.notice = it.message ?: "Could not end the post." }
                        }
                    },
                    enabled = !model.rightNowBusy,
                ) { Text("End post", color = CB.danger) }
            }
        } else {
            Text(
                "Post to Grindr Right Now. Turn on Hosting to show the purple house emblem.",
                color = CB.muted,
                fontSize = 12.sp,
            )
            Button(
                onClick = { editing = true },
                enabled = !model.rightNowBusy,
                colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Post Right Now", fontWeight = FontWeight.Bold) }
        }
        model.rightNowRemaining?.let { Text("Right Now posts left on this account: $it", color = CB.muted, fontSize = 12.sp) }
        OutlinedButton(onClick = onOpenAlbums, modifier = Modifier.fillMaxWidth()) { Text("Albums shared with you") }
    }
    if (editing) RightNowDialog(model) { editing = false }
}

@Composable
private fun RightNowDialog(model: AppModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = model.rightNowPost?.takeIf { it.active }
    var text by remember { mutableStateOf(current?.text ?: "") }
    var hosting by remember { mutableStateOf(current?.hosting ?: false) }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val data = runCatching { ImagePrep.jpeg(context, uri) }.getOrNull()
            if (data == null) {
                error = "That photo couldn't be read."
            } else {
                photo = data
                error = null
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(if (current != null) "Edit Right Now post" else "Post Right Now") },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 140) text = it },
                    label = { Text("What are you up to? (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("${text.length}/140", color = CB.muted, fontSize = 11.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Hosting (purple house emblem)", color = CB.text, modifier = Modifier.weight(1f), fontSize = 13.sp)
                    Switch(checked = hosting, onCheckedChange = { hosting = it }, enabled = !busy)
                }
                Text(
                    "When off, the post shows the usual Right Now lightning emblem.",
                    color = CB.muted,
                    fontSize = 11.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picker.launch("image/*") }, enabled = !busy) {
                        Text(if (photo == null) "Add photo" else "Change photo")
                    }
                    if (photo != null) TextButton(onClick = { photo = null }, enabled = !busy) { Text("Remove") }
                }
                photo?.let { selected ->
                    val thumbnail = remember(selected) { runCatching { ImagePrep.preview(selected, maxEdge = 512) }.getOrNull() }
                    if (thumbnail != null) {
                        Image(
                            bitmap = thumbnail.asImageBitmap(),
                            contentDescription = "Selected photo",
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().height(120.dp),
                        )
                    }
                }
                if (current != null) {
                    Text("Saving replaces the photo on your post.", color = CB.muted, fontSize = 11.sp)
                }
                error?.let { Text(it, color = CB.danger, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        try {
                            model.saveRightNow(text, hosting, photo)
                            onClose()
                        } catch (e: Exception) {
                            error = e.message ?: "Could not post."
                        }
                        busy = false
                    }
                },
                enabled = !busy,
            ) { Text(if (busy) "Posting…" else if (current != null) "Save" else "Post") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } },
        containerColor = CB.card,
        textContentColor = CB.text,
        titleContentColor = CB.text,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumsScreen(model: AppModel, onBack: () -> Unit, onOpen: (SharedAlbum) -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    val account = model.grindrEmail
    var showMine by remember(account) { mutableStateOf(false) }
    if (showMine && account != null) MyGrindrAlbumsDialog(model, account) { showMine = false }
    val query = search.trim()
    val matching = model.sharedAlbums.filter {
        query.isEmpty() || it.name.contains(query, ignoreCase = true) || it.ownerName.contains(query, ignoreCase = true)
    }
    LaunchedEffect(Unit) {
        error = null
        runCatching { model.loadAlbums() }.onFailure { error = it.message ?: "Could not load albums." }
    }
    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = { Text("Albums shared with you", fontWeight = FontWeight.Bold) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        if (account != null) {
            OutlinedButton(onClick = { showMine = true }, modifier = Modifier.padding(horizontal = 14.dp)) {
                Text("My albums")
            }
        }
        error?.let { Text(it, color = CB.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 14.dp)) }
        if (model.loadingAlbums && model.sharedAlbums.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CB.blue) }
            return@Column
        }
        if (model.sharedAlbums.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (error == null) "No albums shared with you yet." else "Could not load albums.",
                    color = CB.muted,
                    textAlign = TextAlign.Center,
                )
            }
            return@Column
        }
        OutlinedTextField(
            value = search, onValueChange = { search = it },
            label = { Text("Album or sender") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        )
        if (matching.isEmpty()) Text("No matching albums.", color = CB.muted, modifier = Modifier.padding(14.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 140.dp),
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(14.dp),
        ) {
            items(matching, key = { it.albumId }) { album ->
                AnimItem {
                Column(
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(CB.card)
                        .clickable { onOpen(album) },
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).background(CB.background)) {
                        RemoteImage(
                            listOfNotNull(album.cover),
                            modifier = Modifier.fillMaxSize(),
                            fill = true,
                            seed = "album:${album.albumId}",
                        )
                        if (album.unseen) {
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(6.dp).size(10.dp)
                                    .clip(RoundedCornerShape(50)).background(CB.blue),
                            )
                        }
                    }
                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            album.name.ifEmpty { "Album" },
                            color = CB.text,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val owner = album.ownerName.ifEmpty { "Shared album" }
                        Text(owner, color = CB.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val counts = listOfNotNull(
                            album.imageCount.takeIf { it > 0 }?.let { "$it photo" + if (it == 1) "" else "s" },
                            album.videoCount.takeIf { it > 0 }?.let { "$it video" + if (it == 1) "" else "s" },
                        )
                        if (counts.isNotEmpty()) Text(counts.joinToString(" · "), color = CB.muted, fontSize = 11.sp)
                    }
                }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumScreen(
    model: AppModel,
    item: SharedAlbum,
    onBack: () -> Unit,
    onOpenPhoto: (List<String>) -> Unit,
) {
    var album by remember { mutableStateOf<AlbumDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(item.albumId) {
        album = null
        error = null
        try {
            album = model.openAlbum(item)
        } catch (e: Exception) {
            error = e.message ?: "Could not open this album."
        }
    }
    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = {
                Column {
                    Text(
                        album?.name?.takeIf { it.isNotEmpty() } ?: item.name.ifEmpty { "Album" },
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.ownerName.isNotEmpty()) Text(item.ownerName, color = CB.muted, fontSize = 12.sp)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        val detail = album
        if (detail == null) {
            Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                if (error != null) Text(error!!, color = CB.danger, textAlign = TextAlign.Center)
                else CircularProgressIndicator(color = CB.blue)
            }
            return@Column
        }
        if (detail.locked) {
            Text(
                "Locked or expired for this account. These are blurred previews only.",
                color = CB.muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 110.dp),
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(2.dp),
        ) {
            items(detail.content, key = { it.contentId }) { slide ->
                AnimItem {
                Box(
                    Modifier.aspectRatio(1f).clip(RoundedCornerShape(2.dp)).background(CB.card)
                        .clickable(enabled = !detail.locked && !slide.isVideo) { onOpenPhoto(listOf(slide.url)) },
                ) {
                    RemoteImage(
                        listOf(slide.thumbUrl),
                        modifier = Modifier.fillMaxSize(),
                        fill = true,
                        seed = "album:${detail.albumId}:${slide.contentId}",
                    )
                    if (slide.isVideo) {
                        SymIcon(R.drawable.sym_play_arrow, tint = Color.White, modifier = Modifier
                                .align(Alignment.Center)
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.55f))
                                .size(40.dp).padding(8.dp))
                    }
                }
                }
            }
        }
    }
}

/** Manage one account's own albums, or share one directly with the open chat. */
@Composable
fun MyGrindrAlbumsDialog(model: AppModel, account: String, target: ChatTarget? = null, onClose: () -> Unit) {
    var albums by remember(account, target) { mutableStateOf<List<OwnedAlbum>?>(null) }
    var selected by remember(account, target) { mutableStateOf<OwnedAlbum?>(null) }
    var photos by remember(account, target) { mutableStateOf<List<DrawerPhoto>?>(null) }
    var selectedPhoto by remember(account, target) { mutableStateOf<DrawerPhoto?>(null) }
    var expiry by remember(account, target) { mutableStateOf(AlbumShareExpiry.ONE_DAY) }
    var creating by remember(account, target) { mutableStateOf(false) }
    var albumName by remember(account, target) { mutableStateOf("") }
    var busy by remember(account, target) { mutableStateOf(true) }
    var error by remember(account, target) { mutableStateOf<String?>(null) }
    var notice by remember(account, target) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val currentAlbum = selected
    val photo = selectedPhoto
    val title = when {
        target != null -> "Share album with ${target.title}"
        creating -> "New album"
        currentAlbum != null -> "Add photo to ${currentAlbum.title}"
        else -> "My albums"
    }

    suspend fun loadAlbums() { albums = model.ownGrindrAlbums(account) }

    fun runAction(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        notice = null
        scope.launch {
            try { operation() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Could not complete this album action." }
            finally { busy = false }
        }
    }

    LaunchedEffect(account, target) {
        try { loadAlbums() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "Could not load your albums." }
        finally { busy = false }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (busy) item { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
                error?.let { message -> item { Text(message, color = CB.danger) } }
                notice?.let { message -> item { Text(message) } }
                when {
                    creating -> item {
                        OutlinedTextField(value = albumName, onValueChange = { albumName = it.take(255) },
                            label = { Text("Album name") }, singleLine = true, enabled = !busy)
                    }
                    target == null && currentAlbum != null -> {
                        item { Text("Choose one of your saved Grindr chat photos.") }
                        if (photos == null && !busy) item {
                            TextButton(onClick = { runAction { photos = model.ownGrindrAlbumPhotos(account) } }) { Text("Reload photos") }
                        }
                        if (photos?.isEmpty() == true) item { Text("No photos in your Grindr drawer.") }
                        itemsIndexed(photos.orEmpty(), key = { _, item -> item.id }) { index, item ->
                            AnimItem {
                            Row(
                                Modifier.fillMaxWidth().clickable(enabled = !busy) { selectedPhoto = item }.padding(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = item == photo, onClick = null, enabled = !busy, modifier = Modifier.padding(8.dp))
                                RemoteImage(item.urls, modifier = Modifier.size(68.dp).clip(RoundedCornerShape(8.dp)))
                                Text("Saved photo ${index + 1}", modifier = Modifier.padding(start = 8.dp))
                            }
                            }
                        }
                    }
                    else -> {
                        if (target == null) item {
                            TextButton(onClick = { notice = null; error = null; creating = true }, enabled = !busy) { Text("New album") }
                        }
                        if (albums == null && !busy) item {
                            TextButton(onClick = { runAction { loadAlbums() } }) { Text("Reload albums") }
                        }
                        if (albums?.isEmpty() == true) item { Text("You don’t have any albums yet.") }
                        items(albums.orEmpty(), key = { it.id }) { album ->
                            AnimItem {
                            val enabled = !busy && (target == null || album.shareable)
                            Row(Modifier.fillMaxWidth().clickable(enabled = enabled) {
                                selected = album
                                error = null
                                notice = null
                                if (target == null) runAction { photos = model.ownGrindrAlbumPhotos(account) }
                            }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (target != null) RadioButton(selected = album == selected, onClick = null, enabled = enabled,
                                    modifier = Modifier.padding(end = 8.dp))
                                Column {
                                    Text(album.title)
                                    Text(if (target != null && !album.shareable) "Not available to share" else "${album.count} items", color = CB.muted)
                                }
                            }
                            }
                        }
                        if (target != null && currentAlbum != null) {
                            item { Text("Access expires after", fontWeight = FontWeight.SemiBold) }
                            items(AlbumShareExpiry.entries) { option ->
                                Row(Modifier.fillMaxWidth().clickable(enabled = !busy) { expiry = option }.padding(5.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = expiry == option, onClick = null, enabled = !busy,
                                        modifier = Modifier.padding(end = 8.dp))
                                    Text(option.label)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                target != null && currentAlbum != null -> TextButton(enabled = !busy && currentAlbum.shareable, onClick = {
                    runAction {
                        model.shareGrindrAlbum(currentAlbum, target, expiry, account)
                        selected = null
                        notice = "Shared ${currentAlbum.title} with ${target.title}."
                    }
                }) { Text("Share album") }
                creating -> TextButton(enabled = !busy && albumName.isNotBlank(), onClick = {
                    runAction {
                        model.createGrindrAlbum(albumName.trim(), account)
                        creating = false; albumName = ""; notice = "Album created."
                        albums = null; loadAlbums()
                    }
                }) { Text("Create") }
                currentAlbum != null && photo != null -> TextButton(enabled = !busy, onClick = {
                    runAction {
                        model.addGrindrAlbumPhoto(photo, currentAlbum, account)
                        selected = null; selectedPhoto = null; photos = null; notice = "Photo added."
                        albums = null; loadAlbums()
                    }
                }) { Text("Add photo") }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = {
                if (target == null && (creating || currentAlbum != null)) {
                    creating = false; selected = null; selectedPhoto = null; photos = null; error = null
                } else onClose()
            }) { Text(if (target == null && (creating || currentAlbum != null)) "Back" else "Close") }
        },
    )
}
