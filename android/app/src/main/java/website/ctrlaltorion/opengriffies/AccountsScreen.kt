@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package website.ctrlaltorion.opengriffies

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import website.ctrlaltorion.opengriffies.SettingsSwitch as Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun AccountsScreen(
    model: AppModel,
    onEditProfile: (String) -> Unit,
    onMap: () -> Unit,
    onViews: () -> Unit,
    onOpenAlbums: () -> Unit,
    onBlocked: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var testingBark by remember { mutableStateOf(false) }
    var testingAway by remember { mutableStateOf(false) }
    var providerMenu by remember { mutableStateOf(false) }
    var themeMenu by remember { mutableStateOf(false) }
    var customThemeOpen by remember { mutableStateOf(false) }
    var anonymousSetup by remember { mutableStateOf(false) }
    var anonymousBusy by remember { mutableStateOf(false) }
    var anonymousMessage by remember { mutableStateOf<String?>(null) }
    var confirmTerminate by remember { mutableStateOf(false) }

    val defaultPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch { model.addDefaultPhotos(context, uris) }
        }
    }

    if (anonymousSetup) {
        AnonymousSetupDialog(
            onCookies = { jar ->
                // Throws when Sniffies has not accepted the burner; the dialog then stays open.
                anonymousBusy = true
                anonymousMessage = null
                try {
                    model.enableAnonymousWithCookies(jar)
                    anonymousSetup = false
                } catch (e: Exception) {
                    anonymousMessage = e.message ?: "Could not summon the anonymous profile."
                    throw e
                } finally {
                    anonymousBusy = false
                }
            },
            onClose = { anonymousSetup = false },
        )
    }

    if (confirmTerminate) {
        AlertDialog(
            onDismissRequest = { confirmTerminate = false },
            title = { Text("Terminate anon profile?") },
            text = { Text("Messages in the anonymous profile will be lost.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmTerminate = false
                    scope.launch {
                        anonymousBusy = true
                        anonymousMessage = null
                        model.disableAnonymousMode()
                        anonymousBusy = false
                    }
                }) { Text("Terminate", color = CB.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmTerminate = false }) { Text("Cancel") } },
            containerColor = CB.card,
            textContentColor = CB.text,
            titleContentColor = CB.text,
        )
    }

    val requestLocation = {
        scope.launch {
            val point = LocationProvider.current(context)
            if (point == null) {
                model.notice = "Could not get your location. Check that location is on."
            } else {
                model.usePoint(point.lat, point.lng, LocationMode.live)
            }
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) {
            requestLocation()
        } else {
            model.notice = "Location permission is needed for live location."
        }
    }

    Column(Modifier.fillMaxSize().background(CB.background)) {
    TopAppBar(
        title = { Text("Accounts", fontWeight = FontWeight.Bold) },
        actions = { AboutInfoButton() },
    )
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SniffiesAccountsSection(model, onEditProfile = onEditProfile)
        SettingsSection("Grindr", summary = model.grindrEmail ?: tr("Sin sesión", "Not signed in")) {
        androidx.compose.runtime.CompositionLocalProvider(LocalCompactSettings provides true) { SignInCard(model, Source.grindr) }
        if (model.grindrEmail != null) {
            AccountColorPicker(model, "grindr", label = "Grindr profile color")
            SettingsButton(onClick = onViews, modifier = Modifier.fillMaxWidth()) { Text("Recent views (Grindr)") }
        }
        }
        if (model.grindrEmail != null) RightNowSection(model, onOpenAlbums = onOpenAlbums)

        var neutralIcon by remember(context) { mutableStateOf(LauncherIcon.isNeutral(context)) }
        var iconChangeFailed by remember { mutableStateOf(false) }
        Card(stringResource(R.string.launcher_icon_title)) {
            Text(stringResource(R.string.launcher_icon_description), color = CB.muted, fontSize = 12.sp)
            SettingsDropdown(
                label = tr("Icono", "Icon"),
                value = if (neutralIcon) tr("Neutro", "Neutral") else tr("Original", "Original"),
                options = listOf(false, true).map { neutral ->
                    SettingsOption(
                        label = if (neutral) tr("Neutro", "Neutral") else tr("Original", "Original"),
                        selected = neutralIcon == neutral,
                        onClick = {
                            if (neutralIcon != neutral) {
                                iconChangeFailed = !LauncherIcon.setNeutral(context, neutral)
                                neutralIcon = LauncherIcon.isNeutral(context)
                            }
                        },
                    )
                },
            )
            if (iconChangeFailed) {
                Text(stringResource(R.string.launcher_icon_error), color = CB.text, fontSize = 12.sp)
            }
        }

        // Anonymous profile
        Card("Anonymous profile") {
            Text(
                "The anonymous profile is a temporary Sniffies burner. It lets you message someone anonymously without losing your linked accounts. If you have someone specific and you don’t want to lose their profile, save them as a favorite and their profile will persist indefinitely.",
                color = CB.muted,
                fontSize = 12.sp,
            )
            Text(
                "The first time, a browser page opens. Tap Use Anonymously, confirm your birth year and that you are 18+, and finish the shape check. This is Sniffies’ own age and human check. Terminating the anon profile logs the burner out, and Sniffies deletes it.",
                color = CB.muted,
                fontSize = 12.sp,
            )
            AccountColorPicker(model, "anon", label = "Profile color")
            if (model.anonymousMode) {
                Text(
                    "Anonymous profile is summoned. You can pick it in the chat bar to send messages.",
                    color = model.accountColor("anon"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                SettingsButton(
                    onClick = { confirmTerminate = true },
                    enabled = !anonymousBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Terminate anon profile", color = CB.danger) }
            } else {
                Button(
                    onClick = {
                        if (anonymousBusy) return@Button
                        anonymousMessage = null
                        if (model.hasAnonymousBurner) {
                            scope.launch {
                                anonymousBusy = true
                                try {
                                    model.enableAnonymousMode()
                                } catch (e: Exception) {
                                    anonymousMessage = e.message ?: "Could not summon the anonymous profile."
                                }
                                anonymousBusy = false
                            }
                        } else {
                            anonymousSetup = true
                        }
                    },
                    enabled = !anonymousBusy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                ) { Text("Summon anon profile", fontWeight = FontWeight.Bold) }
            }
            if (anonymousBusy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(color = CB.blue, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Working…", color = CB.muted, fontSize = 12.sp)
                }
            }
            anonymousMessage?.let { Text(it, color = CB.danger, fontSize = 12.sp) }
        }

        // Blocked pairs
        Card("Blocked pairs") {
            Text(
                "Your Sniffies blocked pair list. Each blocked UID opens with profile info that is pulled with the anonymous profile or any linked account that can still see it.",
                color = CB.muted,
                fontSize = 12.sp,
            )
            SettingsButton(onClick = onBlocked, modifier = Modifier.fillMaxWidth()) { Text("Open blocked pairs") }
        }

        // Default profile photos
        Card("Default profile photos") {
            Text(
                "Photos chosen here are shown, picked at random, on profiles that have no photo. They stay on this phone. Tap a photo to remove it.",
                color = CB.muted,
                fontSize = 12.sp,
            )
            if (model.defaultPhotos.isEmpty()) {
                Text("No default photos chosen. Profiles without a photo show a silhouette.", color = CB.muted, fontSize = 12.sp)
            } else {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (path in model.defaultPhotos) {
                        Box(Modifier.size(72.dp)) {
                            AsyncImage(
                                model = File(path),
                                contentDescription = "Default photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { model.removeDefaultPhoto(path) },
                            )
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(3.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.7f))
                                    .clickable { model.removeDefaultPhoto(path) },
                                contentAlignment = Alignment.Center,
                            ) { SymIcon(R.drawable.sym_close, tint = Color.White, modifier = Modifier.size(14.dp)) }
                        }
                    }
                }
                Text("${model.defaultPhotos.size} of $MAX_DEFAULT_PHOTOS photos chosen.", color = CB.muted, fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsButton(
                    onClick = { defaultPhotoPicker.launch("image/*") },
                    enabled = model.defaultPhotos.size < MAX_DEFAULT_PHOTOS,
                ) { Text("Choose photos") }
                if (model.defaultPhotos.isNotEmpty()) {
                    SettingsButton(onClick = { model.clearDefaultPhotos() }) { Text("Clear all") }
                }
            }
        }

        // Stay active in the background
        Card("Background") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Stay active in the background", color = CB.text, modifier = Modifier.weight(1f))
                Switch(
                    checked = model.backgroundActive,
                    onCheckedChange = { on ->
                        model.updateBackgroundActive(on)
                        KeepAliveService.sync(context, model)
                    },
                )
            }
            Text(
                "Keeps the app polling, sending Bark alerts and answering with Away AI while it is not on screen. Android shows a small ongoing notification for this. It uses more battery.",
                color = CB.muted,
                fontSize = 12.sp,
            )
        }

        // Widgets and chat markers
        Card("Widgets and chat markers") {
            SettingsDropdown(
                label = "Widget theme",
                value = widgetThemeLabel(model.widgetTheme),
                options = listOf("cyan" to "Neon Cyan", "pink" to "Neon Pink", "violet" to "Neon Violet", "lime" to "Neon Lime", "orange" to "Neon Orange").map { (key, label) ->
                    SettingsOption(label, selected = model.widgetTheme == key || (key == "cyan" && model.widgetTheme !in listOf("pink", "violet", "lime", "orange") && !model.widgetTheme.startsWith("#")), onClick = { model.updateWidgetTheme(key) })
                } + SettingsOption("Custom color…", selected = model.widgetTheme.startsWith("#"), onClick = { customThemeOpen = true }),
            )
            if (customThemeOpen) {
                AnyColorDialog(
                    initial = previewColor(model.widgetTheme, 0xFF00E5FF),
                    onPick = {
                        model.updateWidgetTheme(it)
                        customThemeOpen = false
                    },
                    onClose = { customThemeOpen = false },
                )
            }
            Text(
                if (model.widgetTheme.startsWith("#")) {
                    "Black with your custom neon color (${model.widgetTheme.uppercase()})."
                } else {
                    when (model.widgetTheme) {
                        "pink" -> "Black with hot pink neon light."
                        "violet" -> "Black with violet neon light."
                        "lime" -> "Black with lime green neon light."
                        "orange" -> "Black with orange neon light."
                        else -> "Black with electric cyan neon light."
                    }
                },
                color = CB.muted,
                fontSize = 12.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Show network logos", color = CB.text, modifier = Modifier.weight(1f))
                Switch(checked = model.networkLogos, onCheckedChange = { model.updateNetworkLogos(it) })
            }
            Text(
                "A tiny Sniffies or Grindr logo marks each profile. When off, the network shows as plain small text. Online profiles show a light green glow around their name.",
                color = CB.muted,
                fontSize = 12.sp,
            )
            Text(
                "Widgets use this theme and the network logo setting. Add widgets from your home screen: Inbox, Chats, logo, and Recap.",
                color = CB.muted,
                fontSize = 12.sp,
            )
        }

        // Location
        Card("Location") {
            val point = model.livePoint
            val locationText = if (model.locationMode != LocationMode.home && point != null) {
                String.format(
                    Locale.US, "%s (%.3f, %.3f)",
                    if (model.locationMode == LocationMode.pin) "Map pin" else "Live location",
                    point.lat, point.lng,
                )
            } else if (model.sniffiesEmail == null) {
                "Not set. Turn on live location so Grindr knows where you are."
            } else {
                "Your Sniffies account location."
            }
            Text(locationText, color = CB.muted, fontSize = 13.sp)
            SettingsDropdown(
                label = if (model.updatingLocation) "Updating…" else "Location",
                value = when {
                    model.updatingLocation -> tr("Actualizando…", "Updating…")
                    model.locationMode == LocationMode.live -> "Live location"
                    model.locationMode == LocationMode.pin -> "Map pin"
                    else -> "Account location"
                },
                enabled = !model.updatingLocation,
                options = buildList {
                    add(SettingsOption("Use live location", selected = model.locationMode == LocationMode.live, onClick = {
                        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (fine || coarse) requestLocation() else permissionLauncher.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        )
                    }))
                    add(SettingsOption("Choose on map", selected = model.locationMode == LocationMode.pin, onClick = onMap))
                    if (model.locationMode != LocationMode.home) {
                        add(SettingsOption("Use account location", enabled = model.sniffiesEmail != null, onClick = {
                            scope.launch { model.useHomeLocation() }
                        }))
                    }
                },
            )
            Text("Live location and a map pin both move every linked Sniffies account and your Grindr profile there.", color = CB.muted, fontSize = 12.sp)
        }

        // Privacy mode
        Card("Privacy mode") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Blur photos", color = CB.text, modifier = Modifier.weight(1f))
                Switch(checked = model.privacyMode, onCheckedChange = { model.updatePrivacyMode(it) })
            }
            Text("Blurs every photo until you tap the eye. It hides again after 2 seconds.", color = CB.muted, fontSize = 12.sp)
        }

        // Bark alerts
        Card("Message alerts") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Send new messages to Bark", color = CB.text, modifier = Modifier.weight(1f))
                Switch(checked = model.barkEnabled, onCheckedChange = { model.updateBarkEnabled(it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Include message text in alerts", color = CB.text, modifier = Modifier.weight(1f))
                Switch(checked = model.barkShowPreview, onCheckedChange = { model.updateBarkShowPreview(it) })
            }
            Text(
                "When off, alerts keep the sender's name but the body only says \"New message\".",
                color = CB.muted,
                fontSize = 12.sp,
            )
            OutlinedTextField(
                value = model.barkKey,
                onValueChange = { model.updateBarkKey(it) },
                placeholder = { Text("Bark push key or URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = model.barkServer,
                onValueChange = { model.updateBarkServer(it) },
                placeholder = { Text("Bark server (optional, default https://api.day.app)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SettingsButton(
                onClick = {
                    testingBark = true
                    scope.launch {
                        model.testBark()
                        testingBark = false
                    }
                },
                enabled = !testingBark && model.barkKey.trim().isNotEmpty(),
            ) { Text(if (testingBark) "Sending…" else "Send test") }
            Text(
                "In the Bark app home screen, copy the push key or example URL. Do not use the Device Token from Bark settings. Leave the server empty for api.day.app. Alerts arrive when a new message comes in while OpenGriffies is open or kept active in the background.",
                color = CB.muted,
                fontSize = 12.sp,
            )
        }

        // Away messages
        Card("Away messages") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Let AI answer new chats", color = CB.text, modifier = Modifier.weight(1f))
                Switch(checked = model.awayEnabled, onCheckedChange = { model.updateAwayEnabled(it) })
            }
            Text("When on, the AI answers new incoming chats for you. It starts from the moment you turn it on.", color = CB.muted, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Individual AI toggle", color = CB.text, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Switch(checked = model.individualAIEnabled, onCheckedChange = { model.updateIndividualAIEnabled(it) })
            }
            Text("When on, each chat shows an AI switch in its top right corner. That switch answers only that chat, even when Away messages is off. It uses the same provider, key and prompt.", color = CB.muted, fontSize = 12.sp)
            SettingsDropdown(
                label = "Provider",
                value = model.awayProvider.label,
                options = AwayProvider.entries.map { provider ->
                    SettingsOption(provider.label, selected = model.awayProvider == provider, onClick = { model.updateAwayProvider(provider) })
                },
            )
            OutlinedTextField(
                value = model.awayKey,
                onValueChange = { model.updateAwayKey(it) },
                placeholder = { Text("AI API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = model.awayPrompt,
                onValueChange = { model.updateAwayPrompt(it) },
                placeholder = { Text("Custom prompt (optional)") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 6,
            )
            OutlinedTextField(
                value = model.awayModel,
                onValueChange = { model.updateAwayModel(it) },
                placeholder = { Text("Model (optional, uses provider default)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (model.awayProvider == AwayProvider.custom) {
                OutlinedTextField(
                    value = model.awayBase,
                    onValueChange = { model.updateAwayBase(it) },
                    placeholder = { Text("API base URL, e.g. https://api.example.com/v1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SettingsButton(
                onClick = {
                    testingAway = true
                    scope.launch {
                        model.testAway()
                        testingAway = false
                    }
                },
                enabled = !testingAway && model.awayKey.trim().isNotEmpty(),
            ) { Text(if (testingAway) "Testing…" else "Test AI reply") }
            Text(
                "Mistral is the default. Auto picks the provider from the key shape. Leave the prompt empty and the AI only sees the chat messages. The key is kept in this app's private storage on this phone.",
                color = CB.muted,
                fontSize = 12.sp,
            )
        }

        NeglaxEntryCard(onOpen = LocalOpenAbout.current)
        Text(
            "OpenGriffies 0.4.0 · Sign-ins and keys are kept only on this phone and sent only to Sniffies, Grindr, and the AI or Bark service you set up.",
            color = CB.muted,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    }
}

/** Up to 7 linked Sniffies accounts, each with its own color picker. */
@Composable
private fun SniffiesAccountsSection(model: AppModel, onEditProfile: (String) -> Unit) {
    SettingsSection("Sniffies accounts", summary = model.sniffiesAccounts.size.toString() + " / " + MAX_SNIFFIES_ACCOUNTS) {
        Text(
            "Link up to $MAX_SNIFFIES_ACCOUNTS Sniffies accounts. Every linked account is active together on the grid and in chats. Each account has its own chat color.",
            color = CB.muted,
            fontSize = 12.sp,
        )
        Text(
            "${model.sniffiesAccounts.size} of $MAX_SNIFFIES_ACCOUNTS Sniffies accounts linked.",
            color = CB.muted,
            fontSize = 12.sp,
        )
        for (info in model.sniffiesAccounts) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CB.background).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(info.email, color = CB.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (info.premium) {
                        Text(
                            "Premium",
                            color = CB.ink,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(CB.blue).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AccountColorPicker(model, info.key)
                    SettingsButton(onClick = { onEditProfile(info.key) }) { Text("Edit profile") }
                    SettingsButton(onClick = {
                        model.scope.launch { model.signOutSniffies(info.key) }
                    }) { Text("Sign out", color = CB.danger) }
                }
            }
        }
        if (model.sniffiesAccounts.size < MAX_SNIFFIES_ACCOUNTS) {
            SettingsSection("Add a Sniffies account", initiallyExpanded = model.sniffiesAccounts.isEmpty(), nested = true) {
                AddSniffiesAccountForm(model)
            }
        } else {
            Text("All $MAX_SNIFFIES_ACCOUNTS account slots are in use. Sign out one account to add another.", color = CB.muted, fontSize = 12.sp)
        }
    }
}

/** Swatch button that opens a small menu with the account palette. */
@Composable
private fun AccountColorPicker(model: AppModel, key: String, label: String? = null) {
    var open by remember { mutableStateOf(false) }
    var customOpen by remember { mutableStateOf(false) }
    val current = model.accountColor(key)
    val currentId = model.accountColorKey(key)
    SettingsDropdown(
        label = label.orEmpty(),
        value = AccountPalette.label(currentId),
        color = current,
        fill = label != null,
        options = AccountPalette.all.map { entry ->
            SettingsOption(entry.label, selected = entry.id == currentId, color = entry.color, onClick = { model.setAccountColor(key, entry.id) })
        } + SettingsOption("Custom color…", color = current, selected = AccountPalette.isCustom(currentId), onClick = { customOpen = true }),
    )
    if (customOpen) {
        AnyColorDialog(
            initial = current,
            onPick = {
                model.setAccountColor(key, it)
                customOpen = false
            },
            onClose = { customOpen = false },
        )
    }
}

/** Red, green and blue sliders for any custom color. Returns a #RRGGBB string. */
@Composable
private fun AnyColorDialog(initial: Color, onPick: (String) -> Unit, onClose: () -> Unit) {
    var red by remember(initial) { mutableStateOf(initial.red) }
    var green by remember(initial) { mutableStateOf(initial.green) }
    var blue by remember(initial) { mutableStateOf(initial.blue) }
    val picked = Color(red = red, green = green, blue = blue, alpha = 1f)
    val hex = String.format(
        "#%02X%02X%02X",
        (red * 255f).roundToInt().coerceIn(0, 255),
        (green * 255f).roundToInt().coerceIn(0, 255),
        (blue * 255f).roundToInt().coerceIn(0, 255),
    )
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Pick any color") },
        text = {
            Column(modifier = Modifier.then(androidx.compose.ui.Modifier).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(picked))
                    Text(hex, color = CB.text, fontWeight = FontWeight.Bold)
                }
                Text("Red", color = CB.muted, fontSize = 12.sp)
                Slider(value = red, onValueChange = { red = it })
                Text("Green", color = CB.muted, fontSize = 12.sp)
                Slider(value = green, onValueChange = { green = it })
                Text("Blue", color = CB.muted, fontSize = 12.sp)
                Slider(value = blue, onValueChange = { blue = it })
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(hex) }) { Text("Use color") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
        containerColor = CB.card,
        textContentColor = CB.text,
        titleContentColor = CB.text,
    )
}

private fun previewColor(key: String, fallback: Long): Color {
    if (key.startsWith("#")) {
        key.drop(1).toLongOrNull(16)?.let { return Color(0xFF000000 or it) }
    }
    return when (key) {
        "pink" -> Color(0xFFFF2BD6)
        "violet" -> Color(0xFFB06BFF)
        "lime" -> Color(0xFF39FF14)
        "orange" -> Color(0xFFFF7A00)
        "cyan" -> Color(0xFF00E5FF)
        else -> Color(fallback)
    }
}

@Composable
private fun AddSniffiesAccountForm(model: AppModel) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var browser by remember { mutableStateOf(false) }

    if (browser) {
        BrowserSignInDialog(
            email = email,
            onCookies = { jar ->
                browser = false
                scope.launch {
                    busy = true
                    error = null
                    try {
                        val label = email.trim().ifEmpty { "Sniffies account" }
                        model.signInSniffiesWithCookies(jar, label)
                        password = ""
                    } catch (e: Exception) {
                        error = e.message ?: "Could not finish sign-in."
                    }
                    busy = false
                }
            },
            onClose = { browser = false },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Add a Sniffies account", color = CB.text, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = CB.danger, fontSize = 12.sp) }
        Button(
            onClick = {
                scope.launch {
                    busy = true
                    error = null
                    try {
                        model.signInSniffies(email, password)
                        password = ""
                    } catch (e: Exception) {
                        error = e.message ?: "Could not add the account."
                    }
                    busy = false
                }
            },
            enabled = !busy && email.isNotBlank() && password.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
        ) { Text(if (busy) "Signing in…" else "Add Sniffies account", fontWeight = FontWeight.Bold) }
        SettingsButton(
            onClick = { browser = true },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Add in browser") }
        Text("Use the browser option if Sniffies blocks the sign-in from this phone.", color = CB.muted, fontSize = 11.sp)
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    SettingsSection(title = title, content = content)
}

private fun widgetThemeLabel(key: String): String = when {
    key.startsWith("#") -> "Custom ${key.uppercase()}"
    key == "pink" -> "Neon Pink"
    key == "violet" -> "Neon Violet"
    key == "lime" -> "Neon Lime"
    key == "orange" -> "Neon Orange"
    else -> "Neon Cyan"
}
