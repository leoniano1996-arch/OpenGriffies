package website.ctrlaltorion.opengriffies

import android.app.UiModeManager
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.ColorFilter
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.io.File

private val LocalIncreasedContrast = staticCompositionLocalOf { false }

/** The desktop app's palette (static/index.html :root), as the iOS app uses. */
object CB {
    val background = Color(0xFF0B0B0B)
    val card = Color(0xFF171717)
    val line: Color
        @Composable get() = if (LocalIncreasedContrast.current) Color(0xFF8B8B8B) else Color(0xFF2A2A2A)
    val text = Color(0xFFF5F5F5)
    val muted: Color
        @Composable get() = if (LocalIncreasedContrast.current) Color(0xFFE0E0E0) else Color(0xFFB8B8B8)
    val blue = Color(0xFF87D9F5)
    val ink = Color(0xFF0B1A2E)
    val danger = Color(0xFFFF6B6B)
    val online = Color(0xFF3DDE6A)
    val onlineGlow = Color(0xFF8CFFAA)
    val sniffies = Color(0xFF3EC6FF)
    val grindr = Color(0xFFFF7A00)

    fun of(source: Source): Color = if (source == Source.sniffies) sniffies else grindr
}

/** Colors a linked account can pick for its chats and logos. */
object AccountPalette {
    data class Entry(val id: String, val label: String, val color: Color)

    val all = listOf(
        Entry("blue", "Blue", Color(0xFF3EC6FF)),
        Entry("orange", "Orange", Color(0xFFFF7A00)),
        Entry("green", "Green", Color(0xFF3DDE6A)),
        Entry("purple", "Purple", Color(0xFFB06BFF)),
        Entry("pink", "Pink", Color(0xFFFF5CA8)),
        Entry("red", "Red", Color(0xFFFF5252)),
        Entry("yellow", "Yellow", Color(0xFFFFD23F)),
        Entry("teal", "Teal", Color(0xFF2BE0C8)),
    )
    private val defaults = listOf("blue", "orange", "green", "purple", "pink", "red", "yellow")

    fun of(id: String?): Entry = all.firstOrNull { it.id == id } ?: all.first()

    fun isCustom(id: String?): Boolean = id != null && id.startsWith("#")

    /** Any hex color (#RRGGBB) or a preset id. */
    fun color(id: String?): Color {
        if (isCustom(id)) {
            val hex = id!!.removePrefix("#")
            if (hex.length == 6) {
                hex.toLongOrNull(16)?.let { return Color(0xFF000000 or it) }
            }
        }
        return of(id).color
    }

    fun label(id: String?): String = if (isCustom(id)) "Custom" else of(id).label

    fun defaultId(key: String): String {
        if (key == "anon") return "teal"
        if (key == "grindr") return "orange"
        val slot = key.removePrefix("s").toIntOrNull() ?: 1
        return defaults[(slot - 1).mod(defaults.size)]
    }
}

/** Photos chosen in Settings for profiles that have no photo. Picked at random by seed. */
object DefaultPhotoState {
    var files by mutableStateOf<List<String>>(emptyList())

    fun pick(seed: String?): String? {
        if (files.isEmpty()) return null
        var hash = -2128831035
        for (b in (seed ?: "").toByteArray(Charsets.UTF_8)) {
            hash = hash xor (b.toInt() and 0xff)
            hash *= 16777619
        }
        val index = (hash and Int.MAX_VALUE) % files.size
        return files[index]
    }
}

/** Privacy mode: blur every photo until tapped. */
object PrivacyState {
    var on by mutableStateOf(false)
}

/** Tiny Sniffies and Grindr logos are on unless the user turns them off in Accounts. */
object NetworkLogosState {
    var on by mutableStateOf(true)
}

/** Light green glow around a name when that person is online. */
fun TextStyle.onlineGlow(online: Boolean): TextStyle =
    if (!online) this else copy(
        shadow = Shadow(
            color = CB.onlineGlow.copy(alpha = 0.95f),
            offset = Offset.Zero,
            blurRadius = 16f,
        ),
    )

@Composable
fun OpenGriffiesTheme(content: @Composable () -> Unit) {
    val increased = if (Build.VERSION.SDK_INT >= 34) systemIncreasedContrast() else false
    CompositionLocalProvider(LocalIncreasedContrast provides increased) {
        OpenGriffiesMaterialTheme(content)
    }
}

@androidx.annotation.RequiresApi(34)
@Composable
private fun systemIncreasedContrast(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(UiModeManager::class.java) }
        ?: return false
    var increased by remember(manager) { mutableStateOf(manager.contrast > 0f) }
    DisposableEffect(manager, context) {
        val listener = UiModeManager.ContrastChangeListener { increased = it > 0f }
        manager.addContrastChangeListener(context.mainExecutor, listener)
        increased = manager.contrast > 0f
        onDispose { manager.removeContrastChangeListener(listener) }
    }
    return increased
}

@Composable
private fun OpenGriffiesMaterialTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = CB.blue,
            onPrimary = CB.ink,
            background = CB.background,
            onBackground = CB.text,
            surface = CB.background,
            onSurface = CB.text,
            surfaceVariant = CB.card,
            onSurfaceVariant = CB.muted,
            outline = CB.line,
            error = CB.danger,
            primaryContainer = Color(0xFF1D3540),
            onPrimaryContainer = CB.blue,
            secondary = CB.blue,
            onSecondary = CB.ink,
            secondaryContainer = Color(0xFF263033),
            onSecondaryContainer = CB.text,
            tertiary = CB.blue,
            outlineVariant = CB.line,
            surfaceContainerLowest = CB.background,
            surfaceContainerLow = Color(0xFF121212),
            surfaceContainer = CB.card,
            surfaceContainerHigh = Color(0xFF202124),
            surfaceContainerHighest = Color(0xFF2A2B2E),
            surfaceTint = Color.Transparent,
        ),
        typography = androidx.compose.material3.Typography(
            displayLarge = androidx.compose.ui.text.TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            displayMedium = androidx.compose.ui.text.TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            displaySmall = androidx.compose.ui.text.TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            headlineLarge = androidx.compose.ui.text.TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            headlineMedium = androidx.compose.ui.text.TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            headlineSmall = androidx.compose.ui.text.TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            titleLarge = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            titleMedium = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            titleSmall = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
            bodyLarge = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
            bodyMedium = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
            bodySmall = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
            labelLarge = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
            labelMedium = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
            labelSmall = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
        ),
        shapes = androidx.compose.material3.Shapes(
            extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
            small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            large = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        ),
        content = content,
    )
}

/** The Sniffies or Grindr mark: a tiny site logo, or plain small text when logos are off. */
@Composable
fun SourceTag(source: Source, tint: Color? = null) {
    if (NetworkLogosState.on) {
        Box(
            Modifier
                .size(19.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(
                    if (source == Source.sniffies) R.drawable.ic_network_sniffies else R.drawable.ic_network_grindr,
                ),
                contentDescription = source.label,
                contentScale = ContentScale.Fit,
                colorFilter = tint?.let { ColorFilter.tint(it) },
                modifier = Modifier.size(13.dp),
            )
        }
    } else {
        Text(
            source.label,
            style = TextStyle(
                color = CB.text,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset.Zero, 4f),
            ),
        )
    }
}

/** Small picture icon, like the iOS photo drawer button (no emoji). */
val PhotoGlyph: ImageVector by lazy {
    ImageVector.Builder(
        name = "Photo",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(21f, 19f)
            verticalLineTo(5f)
            curveTo(21f, 3.9f, 20.1f, 3f, 19f, 3f)
            horizontalLineTo(5f)
            curveTo(3.9f, 3f, 3f, 3.9f, 3f, 5f)
            verticalLineTo(19f)
            curveTo(3f, 20.1f, 3.9f, 21f, 5f, 21f)
            horizontalLineTo(19f)
            curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f)
            close()
            moveTo(8.5f, 13.5f)
            lineTo(11f, 16.51f)
            lineTo(14.5f, 12f)
            lineTo(19f, 18f)
            horizontalLineTo(5f)
            lineTo(8.5f, 13.5f)
            close()
        }
    }.build()
}

/** Eye icon for Privacy mode reveal (no emoji). */
val EyeGlyph: ImageVector by lazy {
    ImageVector.Builder(
        name = "Eye",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            moveTo(12f, 5f)
            curveTo(7f, 5f, 3f, 8f, 1f, 12f)
            curveTo(3f, 16f, 7f, 19f, 12f, 19f)
            curveTo(17f, 19f, 21f, 16f, 23f, 12f)
            curveTo(21f, 8f, 17f, 5f, 12f, 5f)
            close()
            moveTo(12f, 7.6f)
            curveTo(14.43f, 7.6f, 16.4f, 9.57f, 16.4f, 12f)
            curveTo(16.4f, 14.43f, 14.43f, 16.4f, 12f, 16.4f)
            curveTo(9.57f, 16.4f, 7.6f, 14.43f, 7.6f, 12f)
            curveTo(7.6f, 9.57f, 9.57f, 7.6f, 12f, 7.6f)
            close()
            moveTo(12f, 9.6f)
            curveTo(13.33f, 9.6f, 14.4f, 10.67f, 14.4f, 12f)
            curveTo(14.4f, 13.33f, 13.33f, 14.4f, 12f, 14.4f)
            curveTo(10.67f, 14.4f, 9.6f, 13.33f, 9.6f, 12f)
            curveTo(9.6f, 10.67f, 10.67f, 9.6f, 12f, 9.6f)
            close()
        }
    }.build()
}

/**
 * An image with a placeholder. When Privacy mode is on, photos stay blurred
 * behind an eye button until tapped, then hide themselves again.
 */
@Composable
fun RemoteImage(
    urls: List<String>,
    modifier: Modifier = Modifier,
    fill: Boolean = true,
    privacy: Boolean = true,
    eyeSize: Int = 26,
    onTap: (() -> Unit)? = null,
    /** Stable id used to pick one of the user's default photos for a photoless profile. */
    seed: String? = null,
) {
    var revealed by remember { mutableStateOf(false) }
    val locked = privacy && PrivacyState.on && !revealed
    LaunchedEffect(revealed, PrivacyState.on) {
        if (!PrivacyState.on) revealed = false
        if (revealed) {
            delay(2000)
            revealed = false
        }
    }
    Box(
        modifier.then(if (onTap != null) Modifier.clickable { onTap() } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val url = urls.firstOrNull()
        val defaultPhoto = if (urls.isEmpty()) DefaultPhotoState.pick(seed) else null
        if (url != null || defaultPhoto != null) {
            AsyncImage(
                model = url ?: File(defaultPhoto!!),
                contentDescription = null,
                contentScale = if (fill) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize().then(if (locked) Modifier.blur(24.dp) else Modifier),
            )
        } else {
            Box(Modifier.fillMaxSize().background(CB.card), contentAlignment = Alignment.Center) {
                SymIcon(
                    R.drawable.sym_person,
                    contentDescription = null,
                    tint = CB.muted.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxSize(0.55f),
                )
            }
        }
        if (locked) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.4f)))
            Box(
                Modifier
                    .size(eyeSize.dp)
                    .clip(CircleShape)
                    .background(CB.blue)
                    .clickable { revealed = true },
                contentAlignment = Alignment.Center,
            ) {
                SymIcon(
                    R.drawable.sym_visibility,
                    contentDescription = "Show photo",
                    tint = CB.ink,
                    modifier = Modifier.size((eyeSize * 0.62f).dp),
                )
            }
        }
    }
}
