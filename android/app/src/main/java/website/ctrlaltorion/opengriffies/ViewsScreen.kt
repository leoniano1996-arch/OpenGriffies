package website.ctrlaltorion.opengriffies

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Grindr "Viewed me". Full profiles open when tapped. Free accounts get locked
 * previews; a locked preview matches to a loaded profile by the same photo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewsScreen(model: AppModel, onBack: () -> Unit, onOpenProfile: (Card) -> Unit) {
    LaunchedEffect(Unit) { model.refreshGrindrViews() }

    val views = model.grindrViews
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val showScrollToTop = model.grindrEmail != null && views != null && views.unlocked.size + views.locked.size > 12
    val scrollToTop: () -> Unit = { scope.launch { gridState.scrollToItem(0) } }
    Column(
        Modifier.fillMaxSize().background(CB.background)
            .scrollToTopShortcut(enabled = showScrollToTop, onScroll = scrollToTop),
    ) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = { Text("Recent views", fontWeight = FontWeight.Bold) },
            actions = {
                if (showScrollToTop) {
                    IconButton(onClick = scrollToTop) {
                        Icon(painterResource(R.drawable.ic_scroll_newest), contentDescription = stringResource(R.string.recent_views_scroll_top), tint = CB.text)
                    }
                }
                IconButton(onClick = { model.refreshViews() }) { SymIcon(R.drawable.sym_refresh, contentDescription = "Refresh", tint = CB.text) }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        if (model.grindrEmail == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Sign in to Grindr to see recent views.", color = CB.muted, textAlign = TextAlign.Center)
            }
            return@Column
        }
        model.viewsWarning?.let { warning ->
            Text(warning, color = CB.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
        }
        if (views == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (model.loadingViews) CircularProgressIndicator(color = CB.blue)
                else Text("No views yet.", color = CB.muted)
            }
            return@Column
        }
        // Use one lazy grid so rows and locked tiles share one bounded scroll surface.
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 96.dp),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "${views.total} ${if (views.total == 1) "person viewed" else "people viewed"} your Grindr profile in the last 7 days.",
                    color = CB.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CB.card).padding(14.dp),
                )
            }
            if (views.unlocked.isEmpty() && views.locked.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("No views yet.", color = CB.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 20.dp))
                }
            }
            if (views.unlocked.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("Viewed you", color = CB.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                items(views.unlocked, key = { "v:${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { viewer ->
                    AnimItem {
                    ViewerRow(viewer) {
                        onOpenProfile(
                            Card(
                                id = viewer.id,
                                source = Source.grindr,
                                name = viewer.name,
                                age = viewer.age,
                                distanceMiles = viewer.distanceMiles,
                                online = viewer.online,
                                photo = viewer.photo,
                            ),
                        )
                    }
                    }
                }
            }
            if (views.locked.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("More viewers", color = CB.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Text(views.locked.size.toString(), color = CB.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                items(views.locked, key = { "l:${it.id}" }) { viewer ->
                    AnimItem {
                    Box(
                        Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(CB.card),
                    ) {
                        RemoteImage(viewer.photo, modifier = Modifier.fillMaxSize(), eyeSize = 20, privacy = true)
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            SymIcon(R.drawable.sym_lock, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerRow(viewer: ViewCard, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CB.card)
            .clickable { onOpen() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(56.dp)) {
            RemoteImage(viewer.photo, modifier = Modifier.size(56.dp).clip(CircleShape), eyeSize = 20)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val title = listOfNotNull(viewer.name.takeIf { it.isNotEmpty() }, viewer.age?.toString()).joinToString(", ").ifEmpty { "Grindr user" }
            Text(
                title,
                style = LocalTextStyle.current.copy(fontWeight = FontWeight.SemiBold, color = CB.text).onlineGlow(viewer.online),
                maxLines = 1,
            )
            val times = viewer.viewedCount
            Text(
                if (times > 1) "Viewed you ${if (times >= 3) "3+" else times.toString()} times" else "Viewed you",
                color = CB.muted,
                fontSize = 12.sp,
            )
            Units.miles(viewer.distanceMiles)?.let { Text(it, color = CB.muted, fontSize = 12.sp) }
        }
        SourceTag(Source.grindr)
        SymIcon(R.drawable.sym_chevron_right, tint = CB.muted, modifier = Modifier.size(20.dp))
    }
}
