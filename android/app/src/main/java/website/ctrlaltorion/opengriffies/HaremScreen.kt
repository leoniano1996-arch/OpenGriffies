package website.ctrlaltorion.opengriffies
import androidx.compose.foundation.shape.CircleShape

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HaremScreen(model: AppModel, onBack: () -> Unit, onOpen: (HaremProfile) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val haremIds = model.harem.map { it.id }
    androidx.compose.runtime.LaunchedEffect(haremIds) {
        model.refreshHaremPresence()
    }
    val sorted = ProfileSorting.sortHarem(
        model.harem.filter { ProfileSorting.matchesHarem(it, query) },
        model.haremSort,
    ) { model.lastChatAt(it.source, it.userId) }.let { items ->
        when (model.haremSort) {
            ProfileSort.Distance -> items.sortedBy { item ->
                val p = model.presenceFor(item.source, item.userId)
                if (p.distanceState == DistanceState.visible) p.distanceMiles ?: Double.POSITIVE_INFINITY else Double.POSITIVE_INFINITY
            }
            ProfileSort.Online -> items.sortedByDescending { model.presenceFor(it.source, it.userId).isOnline() }
            else -> items
        }
    }
    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = { Text("Harem", fontWeight = FontWeight.Bold) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        if (model.harem.isNotEmpty()) {
            SearchSortRow(
                query = query,
                onQuery = { query = it },
                placeholder = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f) tr("Buscar", "Search") else "Search saved profiles",
                sort = model.haremSort,
                options = listOf(ProfileSort.Saved, ProfileSort.Distance, ProfileSort.Online, ProfileSort.Name, ProfileSort.RecentChat),
                onSort = { model.updateHaremSort(it) },
            )
        }
        if (sorted.isEmpty() && model.harem.isNotEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No saved profile matches this search.", color = CB.muted, textAlign = TextAlign.Center)
            }
        } else if (sorted.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Your Harem is empty.\nTap the heart on a profile or community post to save it here.",
                    color = CB.muted,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f) 2 else 3),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(sorted, key = { it.id }) { item ->
                    AnimItem {
                    HaremCell(model, item) { onOpen(item) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HaremCell(model: AppModel, item: HaremProfile, onClick: () -> Unit) {
    val presence = model.presenceFor(item.source, item.userId)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CB.card)
            .clickable(role = androidx.compose.ui.semantics.Role.Button) { onClick() },
    ) {
      Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
        val file = item.photos.firstOrNull()?.let { File(model.haremPhotoPath(it)) }
        if (file != null && file.exists()) {
            AsyncImage(
                model = file,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            SymIcon(R.drawable.sym_person, tint = CB.muted, modifier = Modifier.align(Alignment.Center).size(36.dp))
        }
        Box(Modifier.align(Alignment.TopStart).padding(5.dp)) { SourceTag(item.source) }
        Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp).clip(CircleShape)
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.72f)),
            contentAlignment = Alignment.Center,
        ) {
            SymIcon(R.drawable.sym_favorite_fill, tint = CB.danger, modifier = Modifier.size(16.dp))
        }
      }
        val parts = ArrayList<String>()
        if (item.name.isNotEmpty()) parts.add(item.name)
        item.age?.let { parts.add(it.toString()) }
        val caption = parts.joinToString(" · ").ifEmpty { item.source.label }
        Column(
            Modifier.fillMaxWidth().background(CB.card).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                caption,
                style = LocalTextStyle.current.copy(
                    color = CB.text,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            PresenceInfo(presence, grid = true)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HaremProfileScreen(
    model: AppModel,
    item: HaremProfile,
    onBack: () -> Unit,
    onRemoved: () -> Unit,
    onOpenProfile: (Card) -> Unit,
) {
    val context = LocalContext.current
    var confirmRemove by remember { mutableStateOf(false) }
    val presence = model.presenceFor(item.source, item.userId)
    androidx.compose.runtime.LaunchedEffect(item.id) {
        model.refreshPresence(item.source, item.userId, model.cardForHarem(item).accountKey)
    }
    val heading = listOfNotNull(item.name.takeIf { it.isNotEmpty() }, item.age?.toString()).joinToString(", ").ifEmpty { item.source.label }
    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = {
                Column {
                    Text(
                        heading,
                        style = LocalTextStyle.current.copy(fontWeight = FontWeight.Bold, color = CB.text).onlineGlow(presence.isOnline()),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    PresenceInfo(presence, compact = true)
                }
            },
            actions = { Box(Modifier.padding(end = 12.dp)) { SourceTag(item.source) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val photos = item.photos.mapNotNull { name -> File(model.haremPhotoPath(name)).takeIf { it.exists() } }
            if (photos.isEmpty()) {
                Box(Modifier.fillMaxWidth().aspectRatio(4f / 5f).background(CB.card), contentAlignment = Alignment.Center) {
                    SymIcon(R.drawable.sym_person, tint = CB.muted, modifier = Modifier.size(64.dp))
                }
            } else {
                val pager = rememberPagerState(pageCount = { photos.size })
                HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().aspectRatio(4f / 5f)) { page ->
                    AsyncImage(model = photos[page], contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Text(
                heading,
                style = LocalTextStyle.current.copy(color = CB.text, fontSize = 22.sp, fontWeight = FontWeight.Bold).onlineGlow(presence.isOnline()),
            )
            PresenceInfo(presence, detailed = true)
            if (item.blurb.isNotEmpty()) Text(item.blurb, color = CB.text)
            val saved = SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(item.savedAt))
            IconLabel(R.drawable.sym_favorite, "Saved $saved", color = CB.muted, fontSize = 12.sp)
            for (row in item.stats.filterNot { it.label == "Distance" }) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(row.label, color = CB.muted, modifier = Modifier.weight(0.8f))
                    Text(row.value, color = CB.text, textAlign = TextAlign.End, modifier = Modifier.weight(1.2f))
                }
            }
            val reference = ProfileLinks.display(item.source, item.userId)
            Text(
                reference,
                color = CB.blue,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClickLabel = "Open profile") { onOpenProfile(model.cardForHarem(item)) }
                    .padding(vertical = 12.dp, horizontal = 4.dp),
            )
            Button(
                onClick = { onOpenProfile(model.cardForHarem(item)) },
                colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open profile", fontWeight = FontWeight.Bold) }
            if (item.source == Source.sniffies) {
                OutlinedButton(
                    onClick = {
                        val link = ProfileLink.string(item.userId)
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("profile", link))
                        model.notice = "Copied $link"
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Copy profile link") }
            }
            Button(
                onClick = { confirmRemove = true },
                colors = ButtonDefaults.buttonColors(containerColor = CB.danger, contentColor = CB.ink),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Remove from Harem") }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove from Harem?") },
            text = { Text("This deletes the saved copy of ${heading}.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    model.removeHared(item)
                    onRemoved()
                }) { Text("Remove", color = CB.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
            containerColor = CB.card,
            textContentColor = CB.text,
            titleContentColor = CB.text,
        )
    }
}
