package website.ctrlaltorion.opengriffies
import androidx.compose.foundation.border

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun openDirections(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        // No browser or maps app: ignore.
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesScreen(model: AppModel, onOpen: (Place) -> Unit) {
    var sort by remember { mutableStateOf(0) } // 0 popular, 1 closest
    LaunchedEffect(Unit) {
        if (model.places.isEmpty()) model.refreshPlacesSuspend()
    }
    val sorted = if (sort == 0) {
        model.places.sortedWith(compareByDescending<Place> { it.visitors }.thenBy { it.distanceMiles ?: Double.POSITIVE_INFINITY })
    } else {
        model.places.sortedWith(compareBy<Place> { it.distanceMiles ?: Double.POSITIVE_INFINITY }.thenByDescending { it.visitors })
    }
    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            title = { Text("Places", fontWeight = FontWeight.Bold) },
            actions = {
                IconButton(onClick = { model.refreshPlaces() }) { SymIcon(R.drawable.sym_refresh, contentDescription = "Refresh", tint = CB.text) }
                AboutInfoButton()
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        androidx.compose.runtime.CompositionLocalProvider(
            LocalCompactChip provides true,
        ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Most popular", sort == 0) { sort = 0 }
            Chip("Closest", sort == 1) { sort = 1 }
        }
        }
        WarningBanner(model.placeWarnings)
        when {
            model.sniffiesEmail == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Places come from your Sniffies account.\nSign in to Sniffies first.", color = CB.muted, textAlign = TextAlign.Center)
                }
            }
            model.loadingPlaces && model.places.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CB.blue) }
            }
            sorted.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No places nearby yet.\nTap refresh, or update your location.", color = CB.muted, textAlign = TextAlign.Center)
                }
            }
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 150.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(sorted, key = { it.id }) { place -> AnimItem { PlaceCard(place) { onOpen(place) } } }
                }
            }
        }
    }
}

@Composable
private fun PlaceCard(place: Place, onClick: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(0.5.dp, CB.line, RoundedCornerShape(12.dp))
            .background(CB.card)
            .clickable(role = androidx.compose.ui.semantics.Role.Button) { onClick() },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).background(CB.card)) {
            if (place.photo.isNotEmpty()) {
                AsyncImage(
                    model = place.photo.firstOrNull(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(place.name.take(1).uppercase(), color = CB.muted, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
            val url = Directions.url(place.name, place.address, place.latitude, place.longitude)
            Box(
                Modifier.align(Alignment.TopStart).padding(4.dp)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .clickable(role = androidx.compose.ui.semantics.Role.Button) { openDirections(context, url) },
                contentAlignment = Alignment.Center,
            ) {
                IconLabel(R.drawable.sym_navigation, "Directions", color = CB.text, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(horizontal = 8.dp, vertical = 6.dp))
            }
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(place.name, color = CB.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp)
            val parts = ArrayList<String>()
            if (place.visitors > 0) parts.add(minOf(place.visitors, 99).toString() + " here")
            if (place.type.isNotEmpty()) parts.add(place.type)
            Units.miles(place.distanceMiles)?.let { parts.add(it) }
            if (place.campus) parts.add("Campus")
            if (place.darkroom) parts.add("Darkroom")
            Text(parts.joinToString(" · "), color = CB.muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceDetailScreen(
    model: AppModel,
    place: Place,
    onBack: () -> Unit,
    onOpenProfile: (Card) -> Unit,
    onOpenPhoto: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf<PlaceDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var aiMode by remember { mutableStateOf(false) }
    var aiTurns by remember { mutableStateOf<List<AwayTurn>>(emptyList()) }
    var aiLoading by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        try {
            detail = model.place(place.id)
            error = null
        } catch (e: Exception) {
            if (!loaded) error = e.message ?: "Could not load this place."
        }
        loaded = true
    }
    LaunchedEffect(place.id) {
        while (true) {
            load()
            delay(10_000)
        }
    }

    suspend fun askAI(question: String, history: List<AwayTurn>) {
        val d = detail ?: return
        aiLoading = true
        aiError = null
        try {
            val reply = model.askAboutPlace(d, place, question, history)
            aiTurns = history + AwayTurn("assistant", reply)
        } catch (e: Exception) {
            aiError = e.message ?: "The AI request failed."
        }
        aiLoading = false
    }

    val photos: List<List<String>> = if (!detail?.photos.isNullOrEmpty()) detail!!.photos else if (place.photo.isEmpty()) emptyList() else listOf(place.photo)
    val directionsURL = Directions.url(
        place.name,
        detail?.address ?: place.address,
        detail?.latitude ?: place.latitude,
        detail?.longitude ?: place.longitude,
    )

    val placeScroll = rememberScrollState()
    val keyboardOpen = keyboardHeight() > 0
    val placeMessageCount = detail?.messages?.size ?: 0
    val aiTurnCount = aiTurns.size
    var previousChat by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(keyboardOpen, placeMessageCount, aiTurnCount, detail != null) {
        val now = placeMessageCount to aiTurnCount
        val changed = previousChat != null && previousChat != now
        previousChat = now
        if (detail != null && (keyboardOpen || (changed && placeScroll.maxValue < Int.MAX_VALUE))) {
            androidx.compose.runtime.withFrameNanos { }
            if (keyboardOpen || placeScroll.value > 0) placeScroll.scrollTo(placeScroll.maxValue)
        }
    }

    Column(Modifier.fillMaxSize().background(CB.background).composerInsets()) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = { Text(place.name, fontWeight = FontWeight.Bold, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(placeScroll).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (photos.isNotEmpty()) {
                val pager = rememberPagerState(pageCount = { photos.size })
                HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(12.dp))) { page ->
                    RemoteImage(
                        photos[page],
                        modifier = Modifier.fillMaxSize().background(CB.card),
                        privacy = false,
                        onTap = { if (photos[page].isNotEmpty()) onOpenPhoto(photos[page]) },
                    )
                }
            }
            Text(place.name, color = CB.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            val bits = ArrayList<String>()
            val type = detail?.type ?: place.type
            if (type.isNotEmpty()) bits.add(type)
            Units.miles(place.distanceMiles)?.let { bits.add(it) }
            val visitors = detail?.visitors ?: place.visitors
            if (visitors > 0) bits.add("$visitors here")
            Text(bits.joinToString(" · "), color = CB.muted)
            detail?.address?.takeIf { it.isNotEmpty() }?.let { IconLabel(R.drawable.sym_location_on, "$it", color = CB.muted) }
            Button(
                onClick = { openDirections(context, directionsURL) },
                colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Get directions", fontWeight = FontWeight.Bold) }

            detail?.let { d ->
                val lines = listOf(d.description, d.summary).filter { it.isNotEmpty() }
                if (lines.isNotEmpty() || d.campus || d.darkroom || d.visits > 0) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CB.card).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (line in lines) Text(line, color = CB.text, fontSize = 14.sp)
                        val meta = ArrayList<String>()
                        if (d.campus) meta.add("Campus")
                        if (d.darkroom) meta.add("Darkroom")
                        if (d.visits > 0) meta.add("${d.visits} recorded visits")
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), color = CB.muted, fontSize = 12.sp)
                    }
                }
                if (d.people.isNotEmpty()) {
                    Text("Here now", color = CB.text, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(d.people, key = { it.id }) { person ->
                            AnimItem {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Box(Modifier.size(46.dp).clip(CircleShape)) {
                                    RemoteImage(person.photo, modifier = Modifier.size(46.dp).clip(CircleShape), eyeSize = 18)
                                }
                                person.age?.let { Text(it.toString(), color = CB.muted, fontSize = 11.sp) }
                            }
                            }
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CB.card).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (aiMode) "Ask AI" else "Place chat", color = CB.text, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Chip(if (aiMode) "AI on" else "Ask AI", aiMode) {
                            aiMode = !aiMode
                            if (aiMode && aiTurns.isEmpty() && !aiLoading) {
                                val prompt = "Summarize this venue for me: what kind of place it is, who goes there, and anything useful to know."
                                scope.launch { askAI(prompt, emptyList()) }
                            }
                        }
                    }
                    if (aiMode) {
                        if (aiTurns.isEmpty() && aiLoading) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(color = CB.blue, modifier = Modifier.size(18.dp))
                                Text("Summarizing this place…", color = CB.muted, fontSize = 13.sp)
                            }
                        } else if (aiTurns.isEmpty() && !model.hasAIKey) {
                            Text("Add your AI API key in Accounts to ask about this place.", color = CB.muted, fontSize = 13.sp)
                        }
                        for (turn in aiTurns) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (turn.role == "user") Arrangement.End else Arrangement.Start) {
                                Text(
                                    turn.content,
                                    color = if (turn.role == "user") CB.ink else CB.text,
                                    fontSize = 13.sp,
                                    modifier = Modifier
                                        .widthIn(max = 280.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (turn.role == "user") CB.blue else CB.background)
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                )
                            }
                        }
                        if (aiLoading && aiTurns.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CircularProgressIndicator(color = CB.blue, modifier = Modifier.size(16.dp))
                                Text("Thinking…", color = CB.muted, fontSize = 12.sp)
                            }
                        }
                        aiError?.let { Text(it, color = CB.danger, fontSize = 13.sp) }
                    } else if (d.messages.isEmpty()) {
                        Text("No place chat yet.", color = CB.muted, fontSize = 13.sp)
                    } else {
                        for (post in d.messages) PlacePostRow(post)
                    }
                }
            }
            if (detail == null && error == null) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CB.blue) }
            }
            error?.let { Text(it, color = CB.danger, fontSize = 13.sp) }
        }
        if (detail != null) {
            Column(
                Modifier.fillMaxWidth().background(CB.background).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
            if (detail != null) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text(if (aiMode) "Ask about this place" else "Message this place") },
                        modifier = Modifier.weight(1f).heightIn(max = 130.dp),
                        shape = RoundedCornerShape(20.dp),
                        maxLines = 5,
                    )
                    Button(
                        onClick = {
                            val text = draft.trim()
                            if (text.isEmpty() || sending) return@Button
                            if (aiMode) {
                                draft = ""
                                val history = aiTurns + AwayTurn("user", text)
                                aiTurns = history
                                scope.launch { askAI(text, history.dropLast(1)) }
                                    .also { /* askAI appends the reply */ }
                            } else {
                                scope.launch {
                                    sending = true
                                    try {
                                        detail = model.sendPlaceMessage(place.id, text)
                                        draft = ""
                                        error = null
                                    } catch (e: Exception) {
                                        error = e.message ?: "Could not send."
                                    }
                                    sending = false
                                }
                            }
                        },
                        enabled = !sending && draft.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                    ) { Text(if (sending) "…" else "Send") }
                }
                if (aiMode && !model.hasAIKey) {
                    Text("Add your AI API key in Accounts to ask about places.", color = CB.muted, fontSize = 12.sp)
                }
            }
            }
        }
    }
}

@Composable
private fun PlacePostRow(post: CommunityPost) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (post.mine) Arrangement.End else Arrangement.Start) {
        Column(horizontalAlignment = if (post.mine) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (post.body.isNotEmpty()) {
                Text(
                    post.body,
                    color = if (post.mine) CB.ink else CB.text,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .widthIn(max = 280.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (post.mine) CB.blue else CB.background)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            post.at?.let {
                Text(SimpleDateFormat("h:mm a", Locale.US).format(Date(it)), color = CB.muted, fontSize = 11.sp)
            }
        }
    }
}
