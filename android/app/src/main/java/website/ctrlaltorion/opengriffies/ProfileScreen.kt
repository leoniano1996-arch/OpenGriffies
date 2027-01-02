package website.ctrlaltorion.opengriffies

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    model: AppModel,
    card: Card,
    onBack: () -> Unit,
    onChat: (ChatTarget) -> Unit,
    onOpenProfile: (Card) -> Unit,
    onOpenPhoto: (List<String>) -> Unit,
    onOpenSpot: (ProfileSpot) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<Profile?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var blocking by remember { mutableStateOf(false) }
    var haremBusy by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    val hared = model.isHared(card)

    LaunchedEffect(card.id, card.source) {
        profile = null
        error = null
        try {
            profile = model.profile(card)
        } catch (e: Exception) {
            error = e.message ?: "Could not load this profile."
        }
    }

    val photos: List<List<String>> = if (!profile?.photos.isNullOrEmpty()) profile!!.photos else if (card.photo.isEmpty()) listOf(emptyList()) else listOf(card.photo)
    val displayName = run {
        val name = if (profile?.name?.isNotEmpty() == true) profile!!.name else card.name
        name.ifEmpty { card.source.label }
    }
    val heading = run {
        val age = (profile?.age ?: card.age)?.toString()
        listOfNotNull(displayName.takeIf { it != card.source.label || card.name.isNotEmpty() }, age).joinToString(", ").ifEmpty { card.source.label }
    }
    val presence = model.presenceFor(card.source, card.id)
    val online = if (presence.online != null) presence.isOnline() else profile?.online ?: card.online
    val spot = run {
        val miles = if (presence.distanceState == DistanceState.visible) presence.distanceMiles
            else if (presence.distanceState == DistanceState.hidden) null
            else profile?.distanceMiles ?: card.distanceMiles
        val hood = profile?.neighborhood ?: ""
        val lat = profile?.latitude
        val lng = profile?.longitude
        if (miles != null || hood.isNotEmpty() || (lat != null && lng != null)) {
            ProfileSpot(displayName, hood, miles, lat, lng)
        } else null
    }

    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = {
                Column {
                    Text(
                        heading,
                        style = LocalTextStyle.current.copy(fontWeight = FontWeight.Bold, color = CB.text).onlineGlow(online),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    PresenceInfo(presence, compact = true)
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        scope.launch {
                            haremBusy = true
                            model.toggleHarem(card, profile)
                            haremBusy = false
                        }
                    },
                    enabled = !haremBusy,
                ) {
                    SymIcon(
                        if (hared) R.drawable.sym_favorite_fill else R.drawable.sym_favorite,
                        contentDescription = if (hared) "Remove from Harem" else "Add to Harem",
                        tint = if (hared) CB.danger else CB.blue,
                    )
                }
                if (card.source == Source.sniffies) {
                    IconButton(onClick = {
                        val link = ProfileLink.string(card.id)
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("profile", link))
                        model.notice = "Copied $link"
                    }) { SymIcon(R.drawable.sym_link, contentDescription = tr("Copiar enlace", "Copy profile link"), tint = CB.text) }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            val pager = rememberPagerState(pageCount = { photos.size })
            Box(Modifier.fillMaxWidth()) {
                HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().aspectRatio(1f)) { page ->
                    RemoteImage(
                        photos[page],
                        modifier = Modifier.fillMaxSize().background(CB.card),
                        fill = true,
                        seed = card.id,
                        onTap = { if (photos[page].isNotEmpty()) onOpenPhoto(photos[page]) },
                    )
                }
                if (photos.size > 1) {
                    Text(
                        "${pager.currentPage + 1} / ${photos.size}",
                        color = CB.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.65f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        heading,
                        style = LocalTextStyle.current.copy(
                            color = CB.text,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        ).onlineGlow(online),
                        modifier = Modifier.weight(1f),
                    )
                    SourceTag(card.source)
                }
                PresenceInfo(presence, detailed = true)
                rightNowLabel(profile?.rightNow ?: card.rightNow)?.let { label ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(GrindrHostingPurple.copy(alpha = 0.16f)).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(label, color = GrindrHostingPurple, fontWeight = FontWeight.Bold)
                    }
                }
                spot?.let { s ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(CB.card)
                            .clickable(role = androidx.compose.ui.semantics.Role.Button) { onOpenSpot(s) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SymIcon(R.drawable.sym_location_on, tint = CB.text)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
                            Text(
                                PresenceText.distance(presence, System.currentTimeMillis(), locale)
                                    ?: Units.miles(s.distanceMiles)?.let { "$it away" } ?: "Distance not shared",
                                color = CB.text,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (s.neighborhood.isNotEmpty()) {
                                Text(s.neighborhood, color = CB.muted, fontSize = 13.sp)
                            }
                            Text("Tap to see on map and get directions", color = CB.muted, fontSize = 12.sp)
                        }
                        SymIcon(R.drawable.sym_chevron_right, tint = CB.muted, modifier = Modifier.size(20.dp))
                    }
                }
                val blurb = profile?.blurb ?: card.blurb
                if (blurb.isNotEmpty()) Text(blurb, color = CB.text)
                GrindrTapButton(model, card)
                error?.let { Text(it, color = CB.danger, fontSize = 13.sp) }
                val stats = profile?.stats ?: emptyList()
                if (stats.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (row in stats) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(row.label, color = CB.muted, modifier = Modifier.weight(0.8f))
                                Text(row.value, color = CB.text, textAlign = TextAlign.End, modifier = Modifier.weight(1.2f))
                            }
                        }
                    }
                } else if (profile == null && error == null) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CB.blue) }
                }
                if (card.source == Source.sniffies) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val link = ProfileLink.string(card.id)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("profile", link))
                            model.notice = "Copied $link"
                        }) { Text("Copy link") }
                        OutlinedButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                            val id = text?.let { ProfileLink.userId(it) }
                            if (id == null) error = "No Sniffies profile link on the clipboard." else {
                                error = null
                                onOpenProfile(model.cardForSniffiesId(id))
                            }
                        }) { Text("Paste link") }
                    }
                }
                OutlinedButton(
                    onClick = { confirmBlock = true },
                    enabled = !blocking,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (blocking) "Blocking…" else "Block", color = CB.danger) }
            }
        }
        Row(
            Modifier.fillMaxWidth().background(CB.background).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { onChat(model.chatTargetFor(card, profile)) },
                colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text("Message", fontWeight = FontWeight.Bold) }
        }
    }
    if (confirmBlock) {
        AlertDialog(
            onDismissRequest = { confirmBlock = false },
            title = { Text("Block this profile on ${card.source.label}?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmBlock = false
                    scope.launch {
                        blocking = true
                        try {
                            model.block(card)
                            onBack()
                        } catch (e: Exception) {
                            error = e.message ?: "Could not block."
                        }
                        blocking = false
                    }
                }) { Text("Block", color = CB.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmBlock = false }) { Text("Cancel") } },
            containerColor = CB.card,
            textContentColor = CB.text,
            titleContentColor = CB.text,
        )
    }
}
