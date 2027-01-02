package website.ctrlaltorion.opengriffies

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import java.io.File
import java.net.URI

/** Community image: full-size URL first, then the remaining fallback URLs. */
@Composable
internal fun CommunityImage(
    urls: List<String>,
    description: String,
    modifier: Modifier = Modifier,
    crop: Boolean = false,
    seed: String? = null,
    background: Color = CB.card,
    hidden: Boolean = false,
    onTap: (() -> Unit)? = null,
) {
    val defaultPhoto = if (urls.isEmpty()) DefaultPhotoState.pick(seed) else null
    val candidates: List<Any> = remember(urls, defaultPhoto) {
        if (urls.isEmpty()) listOfNotNull(defaultPhoto?.let { File(it) })
        else urls.filter { it.isNotBlank() }.distinct().map { url ->
            if (url.startsWith("file:")) runCatching { File(URI(url)) as Any }.getOrDefault(url) else url
        }
    }
    var index by remember(candidates) { mutableIntStateOf(0) }
    var loaded by remember(candidates) { mutableStateOf(false) }
    val current = candidates.getOrNull(index)

    Box(
        modifier
            .background(background)
            .then(
                if (onTap != null) Modifier.clickable(role = Role.Button, onClickLabel = description, onClick = onTap)
                else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            SymIcon(
                R.drawable.sym_person,
                contentDescription = if (current == null) description else null,
                tint = CB.muted.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxSize(0.45f),
            )
        }
        if (current != null) {
            CommunityAsyncImage(current, index, description, crop, hidden,
                onSuccess = { loaded = true },
                onError = { next -> if (index == next) { loaded = false; index = next + 1 } })
        }
        if (hidden) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.25f)))
            Box(
                Modifier.size(24.dp).clip(CircleShape).background(CB.blue),
                contentAlignment = Alignment.Center,
            ) {
                SymIcon(R.drawable.sym_visibility, contentDescription = "Show photo", tint = CB.ink, modifier = Modifier.size(16.dp))
            }
        }
        if (current == null && candidates.isNotEmpty() && !crop) {
            Text(
                "Photo unavailable",
                color = CB.muted,
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
            )
        }
    }
}

@Composable
private fun CommunityAsyncImage(
    data: Any,
    index: Int,
    description: String,
    crop: Boolean,
    hidden: Boolean,
    onSuccess: () -> Unit,
    onError: (Int) -> Unit,
) {
    val context = LocalContext.current
    val request = remember(context, data) {
        val builder = ImageRequest.Builder(context).data(data)
        val host = (data as? String)?.let { runCatching { URI(it).host }.getOrNull() }
        if (host != null && (host == "sniffiesassets.com" || host.endsWith(".sniffiesassets.com"))) {
            builder.setHeader("Referer", "https://sniffies.com/")
        }
        builder.build()
    }
    androidx.compose.runtime.key(data, index) {
        AsyncImage(
            model = request,
            contentDescription = description,
            contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
            alignment = if (crop) Alignment.TopCenter else Alignment.Center,
            filterQuality = FilterQuality.High,
            modifier = Modifier.fillMaxSize().then(if (hidden) Modifier.blur(24.dp) else Modifier),
            onSuccess = { onSuccess() },
            onError = { onError(index) },
        )
    }
}

/** Privacy mode: the first tap reveals the photo briefly; tapping a visible photo opens it. */
@Composable
internal fun CommunityPhoto(
    urls: List<String>,
    description: String,
    modifier: Modifier = Modifier,
    crop: Boolean = false,
    seed: String? = null,
    onEmptyTap: (() -> Unit)? = null,
) {
    var revealed by remember(urls, PrivacyState.on) { mutableStateOf(false) }
    var viewing by remember(urls) { mutableStateOf(false) }
    val hidden = PrivacyState.on && !revealed
    LaunchedEffect(revealed) {
        if (revealed) {
            delay(2000)
            revealed = false
        }
    }
    val fallback = if (urls.isEmpty()) DefaultPhotoState.pick(seed) else null
    val hasImage = urls.isNotEmpty() || fallback != null
    CommunityImage(
        urls = urls,
        description = description,
        modifier = modifier,
        crop = crop,
        seed = seed,
        hidden = hidden && hasImage,
        onTap = when {
            !hasImage -> onEmptyTap
            hidden -> ({ revealed = true })
            else -> ({ viewing = true })
        },
    )
    if (viewing) {
        val viewUrls = urls.ifEmpty { listOfNotNull(fallback?.let { File(it).toURI().toString() }) }
        CommunityFullscreenPhoto(viewUrls, description) { viewing = false }
    }
}

@Composable
internal fun CommunityFullscreenPhoto(urls: List<String>, description: String, onClose: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(urls) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            offset = if (scale <= 1f) Offset.Zero else offset + pan
                        }
                    }
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                CommunityImage(
                    urls = urls,
                    description = description,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                    crop = false,
                    background = Color.Black,
                )
            }
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                SymIcon(R.drawable.sym_close, contentDescription = "Close photo", tint = Color.White)
            }
        }
    }
}
