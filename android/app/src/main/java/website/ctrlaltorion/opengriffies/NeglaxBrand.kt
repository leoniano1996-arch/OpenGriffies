package website.ctrlaltorion.opengriffies

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/** Opens the "Acerca de" screen. Provided by Root so any top bar can show the info button. */
val LocalOpenAbout = staticCompositionLocalOf<() -> Unit> { {} }

/** Edition details. The X avatar is loaded from X at runtime and never bundled. */
object Neglax {
    const val X_HANDLE = "NEGLAXXX"
    const val X_URL = "https://x.com/NEGLAXXX"
    const val X_DISPLAY_NAME = "Neglax"
    const val X_AVATAR_URL = "https://pbs.twimg.com/profile_images/2138750122725126145/wJc98asU_400x400.jpg"
    const val IG_HANDLE = "neglaxx"
    const val IG_URL = "https://www.instagram.com/neglaxx"
    const val ORIGINAL_URL = "https://github.com/mitchellorion/OpenGriffies"
    const val SOURCE_URL = "https://github.com/leoniano1996-arch/OpenGriffies/tree/neglax"
    const val GPL_URL = "https://www.gnu.org/licenses/gpl-3.0.html"
}

/** Small ⓘ button for top bars. */
@Composable
fun AboutInfoButton(modifier: Modifier = Modifier) {
    val open = LocalOpenAbout.current
    IconButton(onClick = open, modifier = modifier) {
        SymIcon(R.drawable.sym_info, contentDescription = stringResource(R.string.neglax_open_about), tint = CB.muted)
    }
}

private fun openExternal(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
    }
}

@Composable
private fun appVersion(): String {
    val context = LocalContext.current
    return remember(context) {
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: ""
        } catch (_: Exception) {
            ""
        }
    }
}

/** Standard "Acerca de" page: app, owner, contact, project and license. */
@Composable
fun NeglaxAboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appName = stringResource(R.string.app_name)
    Column(Modifier.fillMaxSize().background(CB.background)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.neglax_back), tint = CB.text)
            }
            Text(
                stringResource(R.string.neglax_about_title),
                color = CB.text,
                fontSize = 22.sp,
                modifier = Modifier.padding(start = 4.dp).semantics { heading() },
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // App header
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AsyncImage(
                    model = R.mipmap.ic_launcher,
                    contentDescription = null,
                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(20.dp)),
                )
                Text(appName, color = CB.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.neglax_version, appVersion()),
                    color = CB.muted,
                    fontSize = 14.sp,
                )
            }

            AboutSection(stringResource(R.string.neglax_owner_label)) {
                AboutRow(
                    title = "NEGLAX",
                    subtitle = stringResource(R.string.neglax_owner_role),
                    leading = { LetterAvatar("N") },
                )
            }

            AboutSection(stringResource(R.string.neglax_contact)) {
                AboutRow(
                    title = "X · @" + Neglax.X_HANDLE,
                    subtitle = Neglax.X_DISPLAY_NAME + " · x.com/" + Neglax.X_HANDLE,
                    leading = {
                        AsyncImage(
                            model = Neglax.X_AVATAR_URL,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            placeholder = painterResource(R.drawable.ic_about_x),
                            error = painterResource(R.drawable.ic_about_x),
                            modifier = Modifier.size(40.dp).clip(CircleShape).background(CB.line),
                        )
                    },
                    external = true,
                    onClick = { openExternal(context, Neglax.X_URL) },
                )
                HorizontalDivider(Modifier.padding(start = 72.dp), color = CB.line)
                AboutRow(
                    title = "Instagram · @" + Neglax.IG_HANDLE,
                    subtitle = "instagram.com/" + Neglax.IG_HANDLE,
                    leading = { IconAvatar(R.drawable.ic_about_instagram) },
                    external = true,
                    onClick = { openExternal(context, Neglax.IG_URL) },
                )
            }

            AboutSection(stringResource(R.string.neglax_project_license)) {
                AboutRow(
                    title = stringResource(R.string.neglax_original_link),
                    subtitle = stringResource(R.string.neglax_original_subtitle),
                    leading = { IconAvatar(R.drawable.ic_about_code) },
                    external = true,
                    onClick = { openExternal(context, Neglax.ORIGINAL_URL) },
                )
                HorizontalDivider(Modifier.padding(start = 72.dp), color = CB.line)
                AboutRow(
                    title = stringResource(R.string.neglax_source_link),
                    subtitle = stringResource(R.string.neglax_source_subtitle),
                    leading = { IconAvatar(R.drawable.ic_about_code) },
                    external = true,
                    onClick = { openExternal(context, Neglax.SOURCE_URL) },
                )
                HorizontalDivider(Modifier.padding(start = 72.dp), color = CB.line)
                AboutRow(
                    title = stringResource(R.string.neglax_gpl_link),
                    subtitle = stringResource(R.string.neglax_gpl_subtitle),
                    leading = { IconAvatar(R.drawable.ic_about_license) },
                    external = true,
                    onClick = { openExternal(context, Neglax.GPL_URL) },
                )
            }

            Text(
                stringResource(R.string.neglax_credits_body),
                color = CB.muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AboutSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            color = CB.blue,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 16.dp).semantics { heading() },
        )
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CB.card),
        ) { content() }
    }
}

@Composable
private fun AboutRow(
    title: String,
    subtitle: String?,
    leading: @Composable () -> Unit,
    external: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = CB.text, fontSize = 16.sp)
            if (subtitle != null) Text(subtitle, color = CB.muted, fontSize = 13.sp)
        }
        if (external) {
            Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = CB.muted)
        }
    }
}

@Composable
private fun IconAvatar(icon: Int) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(CB.blue.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = CB.blue, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun LetterAvatar(letter: String) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(CB.blue.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, color = CB.blue, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Plain settings-style entry for the Accounts screen. */
@Composable
fun NeglaxEntryCard(onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CB.card)
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Info, contentDescription = null, tint = CB.muted, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(stringResource(R.string.neglax_about_title), color = CB.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = CB.muted)
    }
}
