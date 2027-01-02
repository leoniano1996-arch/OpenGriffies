package website.ctrlaltorion.opengriffies

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityScreen(
    model: AppModel,
    onOpenProfile: (Card) -> Unit,
    onOpenHarem: () -> Unit,
    onOpenPhoto: (List<String>) -> Unit,
) {
    var groupsSelected by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (groupsSelected) {
        CommunityGroupsHost(model, onOpenProfile, onOpenPhoto) { groupsSelected = false }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val generation = remember { model.sniffiesInboxGeneration }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showDrawer by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    CommunityAuthorsEffect(model)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                sending = true
                try {
                    model.sendCommunityPhoto(context, uri, draft, generation)
                    draft = ""
                    error = null
                } catch (e: Exception) {
                    error = e.message ?: "Could not post that photo."
                }
                sending = false
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            model.refreshCommunitySuspend()
            delay(15_000)
        }
    }
    LaunchedEffect(model.communityPosts.size) {
        if (model.communityPosts.isNotEmpty()) listState.animateScrollToItem(model.communityPosts.size - 1)
    }

    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            title = { Text("Community", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = { onOpenHarem() }) { SymIcon(R.drawable.sym_favorite_fill, contentDescription = "Harem", tint = CB.danger) }
                IconButton(onClick = { model.refreshCommunity() }) { SymIcon(R.drawable.sym_refresh, contentDescription = "Refresh", tint = CB.text) }
                AboutInfoButton()
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        CommunitySectionSwitch(groups = false) { groupsSelected = it }
        if (model.sniffiesEmail == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("The community chat comes from your Sniffies account.\nSign in to Sniffies first.", color = CB.muted, textAlign = TextAlign.Center)
            }
            return@Column
        }
        WarningBanner(model.communityWarnings)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                model.communityPosts.isEmpty() && model.loadingCommunity -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CB.blue) }
                }
                model.communityPosts.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No community posts yet.\nPosts from people nearby show up here.", color = CB.muted, textAlign = TextAlign.Center)
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(model.communityPosts, key = { it.id }) { post ->
                            AnimItem {
                            CommunityRow(
                                model = model,
                                post = post,
                                onOpenCard = { onOpenProfile(it) },
                            )
                            }
                        }
                    }
                }
            }
        }
        error?.let { Text(it, color = CB.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
        val canSend = model.hasPremiumSniffies
        if (!canSend) {
            Text(
                "Sending is off. Link a Sniffies Premium account to post.",
                color = CB.muted,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().background(CB.background).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = { showDrawer = true }, enabled = !sending && canSend) {
                SymIcon(
                    R.drawable.sym_image,
                    contentDescription = "Photos",
                    tint = if (canSend) CB.blue else CB.muted.copy(alpha = 0.5f),
                    modifier = Modifier.size(24.dp),
                )
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                enabled = canSend,
                placeholder = { Text(if (canSend) "Message the community" else "Sending needs Sniffies Premium") },
                modifier = Modifier.weight(1f).heightIn(max = 130.dp),
                shape = RoundedCornerShape(20.dp),
                maxLines = 5,
            )
            Button(
                onClick = {
                    val text = draft.trim()
                    if (text.isEmpty() || sending || !canSend) return@Button
                    scope.launch {
                        sending = true
                        try {
                            model.sendCommunity(text, generation)
                            draft = ""
                            error = null
                        } catch (e: Exception) {
                            error = e.message ?: "Could not post."
                        }
                        sending = false
                    }
                },
                enabled = canSend && !sending && draft.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
            ) { Text(if (sending) "…" else "Send") }
        }
    }
    if (showDrawer && model.hasPremiumSniffies) {
        PhotoDrawerDialog(
            model = model,
            hint = "Posts to the community chat with your caption.",
            onSaved = { photo ->
                model.sendDrawerPhotoToCommunity(photo, draft, generation)
                draft = ""
            },
            onNew = { bytes, _ ->
                model.sendCommunityPhotoBytes(bytes, draft, generation)
                draft = ""
            },
            onClose = { showDrawer = false },
        )
    }
}

@Composable
private fun CommunityRow(
    model: AppModel,
    post: CommunityPost,
    onOpenCard: (Card) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hared = model.isHared(post.author, Source.sniffies)
    val myColor = model.accountColor(model.communityAccountKey)
    var menu by remember { mutableStateOf(false) }
    val author = CommunityAuthors.card(model, post)
    val label = communityAuthorLabel(author)
    val openProfile = { onOpenCard(CommunityAuthors.card(model, post)) }
    val time = post.at?.let { SimpleDateFormat("h:mm a", Locale.US).format(Date(it)) }

    if (post.mine) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(
                Modifier.fillMaxWidth(0.85f),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("You", color = CB.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (!post.deleted && post.image.isNotEmpty()) {
                    CommunityPhoto(
                        post.image,
                        description = "View your Community photo",
                        modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(14.dp)),
                    )
                }
                if (post.body.isNotEmpty()) {
                    Text(
                        post.body,
                        color = CB.ink,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                            .background(myColor)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                } else if (post.deleted) {
                    Text("You removed a post", color = CB.muted, fontSize = 12.sp)
                }
                time?.let { Text(it, color = CB.muted, fontSize = 11.sp) }
            }
        }
        return
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CB.card)
            .border(1.dp, CB.line, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(56.dp)) {
                CommunityPhoto(
                    author.photo,
                    description = "View profile photo of $label",
                    modifier = Modifier.size(56.dp).clip(CircleShape),
                    crop = true,
                    seed = post.author,
                    onEmptyTap = openProfile,
                )
                if (author.online) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(CB.card)
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(CB.online),
                    )
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClickLabel = "Open profile", role = Role.Button) { openProfile() }
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    label,
                    color = CB.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val details = listOfNotNull(
                    author.age?.let { "$it years" },
                    Units.miles(author.distanceMiles),
                ).joinToString(" · ")
                if (details.isNotEmpty()) {
                    Text(details, color = CB.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (author.online) {
                    Text("Online", color = CB.online, fontSize = 12.sp, maxLines = 1)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { scope.launch { model.toggleHarem(CommunityAuthors.card(model, post), null) } },
                    modifier = Modifier.size(40.dp),
                ) {
                    SymIcon(
                        if (hared) R.drawable.sym_favorite_fill else R.drawable.sym_favorite,
                        contentDescription = if (hared) "Remove from Harem" else "Add to Harem",
                        tint = if (hared) CB.danger else CB.muted,
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                        SymIcon(R.drawable.sym_more_vert, contentDescription = "More options", tint = CB.muted)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Open profile") },
                            onClick = {
                                menu = false
                                openProfile()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (hared) "Remove from Harem" else "Add to Harem") },
                            onClick = {
                                menu = false
                                scope.launch { model.toggleHarem(CommunityAuthors.card(model, post), null) }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Copy profile link") },
                            onClick = {
                                menu = false
                                val link = ProfileLink.string(post.author)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("profile", link))
                                model.notice = "Copied $link"
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Paste profile link") },
                            onClick = {
                                menu = false
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                                val id = text?.let { ProfileLink.userId(it) }
                                if (id == null) {
                                    model.notice = "No Sniffies profile link on the clipboard."
                                } else {
                                    onOpenCard(model.cardForSniffiesId(id))
                                }
                            },
                        )
                    }
                }
            }
        }
        if (author.blurb.isNotBlank()) {
            Text(
                author.blurb,
                color = CB.muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (post.body.isNotEmpty()) {
            Text(post.body, color = CB.text, fontSize = 15.sp, lineHeight = 21.sp)
        } else if (post.deleted) {
            Text("Removed", color = CB.muted, fontSize = 12.sp)
        }
        if (!post.deleted && post.image.isNotEmpty()) {
            CommunityPhoto(
                post.image,
                description = "View Community photo from $label",
                modifier = Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(12.dp)),
            )
        }
        time?.let { Text(it, color = CB.muted, fontSize = 11.sp) }
    }
}
