package website.ctrlaltorion.opengriffies
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union

import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.windowInsetsPadding

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/** Consistent text sizes used across the app. */
object AppType {
    const val title = 18
    const val body = 14
    const val secondary = 12
    const val caption = 11
}

@Composable
internal fun tr(es: String, en: String): String =
    if (LocalConfiguration.current.locales[0]?.language == "en") en else es

internal object TabReselect {
    var nearby by mutableIntStateOf(0)
    var chats by mutableIntStateOf(0)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RefreshableListArea(
    modifier: Modifier,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    showTop: Boolean,
    topDescription: String,
    onTop: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
            content = content,
        )
        if (showTop) {
            SmallFloatingActionButton(
                onClick = onTop,
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).size(44.dp),
                containerColor = CB.blue,
                contentColor = CB.ink,
            ) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = topDescription, modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
internal fun DetailScreenInsets(content: @Composable () -> Unit) {
    val insets = androidx.compose.foundation.layout.WindowInsets.safeDrawing.only(
        androidx.compose.foundation.layout.WindowInsetsSides.Horizontal +
            androidx.compose.foundation.layout.WindowInsetsSides.Bottom,
    )
    Box(
        Modifier.fillMaxSize()
            .then(androidx.compose.ui.Modifier)
    ) {
        KeyboardAwareBox(insets, content)
    }
}

@Composable
private fun KeyboardAwareBox(insets: androidx.compose.foundation.layout.WindowInsets, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize()
            .background(CB.background)
            .windowInsetsPadding(insets),
    ) { content() }
}

/** Adds only the keyboard/navigation space that a parent has not already consumed. */
@Composable
internal fun Modifier.composerInsets(): Modifier {
    val insets = androidx.compose.foundation.layout.WindowInsets.navigationBars.union(
        androidx.compose.foundation.layout.WindowInsets.ime,
    )
    return this.windowInsetsPadding(insets)
}

@Composable
internal fun keyboardHeight(): Int =
    androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)

@Composable
internal fun BottomNavLabel(label: String) {
    androidx.compose.material3.Text(
        text = label,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.sp,
        maxLines = 1,
        softWrap = false,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

@Composable
internal fun CommunityOverflowMenu(onRefresh: () -> Unit) {
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val about = LocalOpenAbout.current
    Box {
        androidx.compose.material3.IconButton(onClick = { open = true }) {
            SymIcon(R.drawable.sym_more_vert, contentDescription = tr("Más opciones", "More options"), tint = CB.text)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            androidx.compose.material3.DropdownMenuItem(
                text = { androidx.compose.material3.Text(tr("Actualizar", "Refresh")) },
                leadingIcon = { SymIcon(R.drawable.sym_refresh, contentDescription = null, tint = CB.text) },
                onClick = { open = false; onRefresh() },
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { androidx.compose.material3.Text(tr("Acerca de", "About")) },
                leadingIcon = { SymIcon(R.drawable.sym_info, contentDescription = null, tint = CB.text) },
                onClick = { open = false; about() },
            )
        }
    }
}
