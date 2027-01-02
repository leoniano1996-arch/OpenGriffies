package website.ctrlaltorion.opengriffies
import androidx.compose.foundation.layout.safeDrawingPadding

import android.net.Uri
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(model: AppModel, accountKey: String? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = model.sniffiesClientForEdit(accountKey)

    var original by remember { mutableStateOf<SniffiesMyProfile?>(null) }
    var aboutMe by remember { mutableStateOf("") }
    var values by remember { mutableStateOf<Map<String, FieldValue>>(emptyMap()) }
    var visible by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var photos by remember { mutableStateOf<List<OwnPhoto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var photoBusy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<SniffiesField?>(null) }
    var deleting by remember { mutableStateOf<OwnPhoto?>(null) }
    var refreshKey by remember { mutableStateOf(0) }

    suspend fun load() {
        loading = true
        try {
            val profile = client.myProfile()
            original = profile
            aboutMe = profile.aboutMe
            values = profile.values
            visible = profile.visible
            photos = profile.photos
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Could not load your profile."
        }
        loading = false
    }
    LaunchedEffect(refreshKey) { load() }

    suspend fun photoAction(work: suspend () -> Unit) {
        photoBusy = true
        try {
            work()
            val fresh = client.myProfile()
            photos = fresh.photos
            original = original?.copy(photos = fresh.photos)
            error = null
        } catch (e: Exception) {
            error = e.message ?: "Could not change the photo."
        }
        photoBusy = false
    }

    var pickedPhotos by remember(accountKey, model.sniffiesInboxGeneration) { mutableStateOf<List<Uri>>(emptyList()) }
    var pickerGeneration by remember(accountKey) { mutableStateOf<Long?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (pickerGeneration == model.sniffiesInboxGeneration && uris.isNotEmpty()) {
            if (uris.size > 6) {
                error = "Choose at most six photos at a time."
            } else {
                error = null
                pickedPhotos = uris.distinct()
            }
        }
        pickerGeneration = null
    }

    fun addPickedPhotos() {
        if (photoBusy || pickedPhotos.isEmpty()) return
        val generation = model.sniffiesInboxGeneration
        val items = pickedPhotos
        val effectiveAccount = accountKey ?: model.primarySniffiesKey
        if (model.sendableSniffiesAccounts().none { it.key == effectiveAccount }) return
        val selectedClient = model.sniffiesClientForKey(effectiveAccount) ?: return
        pickedPhotos = emptyList()
        photoBusy = true
        error = null
        scope.launch {
            var added = 0
            var failure: String? = null
            try {
                for (uri in items) {
                    try {
                        val (jpeg, thumbnail) = withContext(Dispatchers.IO) {
                            ImagePrep.jpeg(context, uri, maxSide = 2048, quality = 85) to ImagePrep.thumbnail(context, uri)
                        }
                        ensureActive()
                        if (generation != model.sniffiesInboxGeneration) return@launch
                        selectedClient.addProfilePhoto(jpeg, thumbnail)
                        added++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failure = e.message ?: "Could not add that photo."
                        break
                    }
                }
                if (generation != model.sniffiesInboxGeneration) return@launch
                val fresh = selectedClient.myProfile()
                if (generation != model.sniffiesInboxGeneration) return@launch
                photos = fresh.photos
                original = original?.copy(photos = fresh.photos)
                if (failure != null) error = "Added $added of ${items.size}. Check your profile before retrying. $failure"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (generation == model.sniffiesInboxGeneration) {
                    error = "Confirmed $added of ${items.size} uploads. Could not refresh your profile."
                }
            } finally {
                photoBusy = false
            }
        }
    }

    val changedKeys = SniffiesField.all.map { it.key }.filter { key ->
        values[key] != original?.values?.get(key) ||
            ((values[key]?.isSet ?: false) && (visible[key] ?: true) != (original?.visible?.get(key) ?: true))
    }
    val aboutChanged = aboutMe.trim() != (original?.aboutMe ?: "").trim()
    val dirty = aboutChanged || changedKeys.isNotEmpty()
    val tooLong = aboutMe.length > SniffiesClient.blurbMax

    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = { Text("Sniffies profile", fontWeight = FontWeight.Bold) },
            actions = {
                TextButton(
                    onClick = {
                        scope.launch {
                            saving = true
                            try {
                                val changes = HashMap<String, FieldValue>()
                                for (key in changedKeys) values[key]?.let { changes[key] = it }
                                client.saveProfile(if (aboutChanged) aboutMe else null, changes, visible)
                                load()
                                model.notice = "Your Sniffies profile is updated."
                            } catch (e: Exception) {
                                error = e.message ?: "Could not save."
                            }
                            saving = false
                        }
                    },
                    enabled = dirty && !saving && !tooLong,
                ) { Text(if (saving) "Saving…" else "Save", color = if (dirty && !saving) CB.blue else CB.muted, fontWeight = FontWeight.Bold) }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            error?.let { Text(it, color = CB.danger, fontSize = 13.sp) }
            if (loading) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CB.blue) }
            } else if (original != null) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CB.card).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Photos", color = CB.text, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(CB.background)
                                .clickable(enabled = !photoBusy, onClickLabel = "Choose profile photos") {
                                    pickerGeneration = model.sniffiesInboxGeneration
                                    picker.launch("image/*")
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (photoBusy) Text("…", color = CB.blue, fontSize = 28.sp) else SymIcon(R.drawable.sym_add, tint = CB.blue, modifier = Modifier.size(28.dp))
                        }
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 220.dp).weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(photos, key = { it.path }) { photo ->
                                AnimItem {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).clickable { deleting = photo }) {
                                        AsyncImage(
                                            model = photo.urls.firstOrNull(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        if (photo.isPrimary) {
                                            SymIcon(R.drawable.sym_star, tint = CB.ink, modifier = Modifier.align(Alignment.TopStart).padding(3.dp).size(20.dp).clip(RoundedCornerShape(50)).background(CB.blue).padding(3.dp))
                                        }
                                        if (photo.pending) {
                                            Text("In review", color = CB.text, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomCenter).background(CB.background.copy(alpha = 0.7f)).padding(horizontal = 4.dp, vertical = 1.dp))
                                        }
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (!photo.isPrimary) {
                                            TextButton(onClick = {
                                                scope.launch { photoAction { client.setPrimaryPhoto(photo.path) } }
                                            }, enabled = !photoBusy) { Text("Make main", color = CB.blue, fontSize = 12.sp) }
                                        }
                                        TextButton(onClick = { deleting = photo }, enabled = !photoBusy) { Text("Remove", color = CB.danger, fontSize = 12.sp) }
                                    }
                                }
                                }
                            }
                        }
                    }
                    if (pickedPhotos.isNotEmpty()) {
                        androidx.compose.foundation.lazy.LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(pickedPhotos.size) { index ->
                                AsyncImage(
                                    model = pickedPhotos[index],
                                    contentDescription = "Selected photo " + (index + 1),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).background(CB.background),
                                )
                            }
                        }
                    }
                    Text("Tap a photo to make it your main one or remove it. New photos may show \"In review\" until Sniffies approves them.", color = CB.muted, fontSize = 12.sp)
                }

                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CB.card).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("About me", color = CB.text, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = aboutMe,
                        onValueChange = { aboutMe = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp),
                        placeholder = { Text("Say something about yourself") },
                        maxLines = 10,
                    )
                    Text(
                        "${aboutMe.length} / ${SniffiesClient.blurbMax}",
                        color = if (tooLong) CB.danger else CB.muted,
                        fontSize = 12.sp,
                    )
                }

                for (section in SniffiesField.sections) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CB.card).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(section, color = CB.text, fontWeight = FontWeight.Bold)
                        for (field in SniffiesField.all.filter { it.section == section }) {
                            val value = values[field.key] ?: FieldValue.empty(field.kind)
                            val shown = visible[field.key] ?: true
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { editing = field }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(field.label, color = CB.muted, modifier = Modifier.weight(1f), fontSize = 14.sp)
                                Text(
                                    fieldSummary(field, value),
                                    color = if (value.isSet) CB.text else CB.muted,
                                    fontSize = 13.sp,
                                    maxLines = 2,
                                )
                                if (value.isSet) {
                                    SymIcon(if (shown) R.drawable.sym_visibility else R.drawable.sym_visibility_off, tint = CB.muted, modifier = Modifier.clickable {
                                            visible = visible + (field.key to !shown)
                                        }.clip(androidx.compose.foundation.shape.CircleShape).padding(6.dp).size(20.dp))
                                }
                            }
                        }
                        if (section == "Health") {
                            Text("Tap the eye to keep a filled-in field off your public profile. It stays saved privately.", color = CB.muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        if (pickedPhotos.isNotEmpty()) {
            ProfilePhotoUploadBar(
                count = pickedPhotos.size,
                busy = photoBusy,
                onClear = { pickedPhotos = emptyList() },
                onUpload = ::addPickedPhotos,
            )
        }
    }

    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Remove this photo from your profile?") },
            confirmButton = {
                TextButton(onClick = {
                    val photo = deleting ?: return@TextButton
                    deleting = null
                    scope.launch { photoAction { client.deletePhoto(photo.path) } }
                }) { Text("Remove", color = CB.danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
            containerColor = CB.card,
            textContentColor = CB.text,
            titleContentColor = CB.text,
        )
    }

    editing?.let { field ->
        val current = values[field.key] ?: FieldValue.empty(field.kind)
        FieldEditorDialog(
            field = field,
            current = current,
            onPick = { picked ->
                values = values + (field.key to picked)
                editing = null
            },
            onClose = { editing = null },
        )
    }
}

private fun dayFormat(): SimpleDateFormat =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

private fun fieldSummary(field: SniffiesField, value: FieldValue): String = when (value) {
    is FieldValue.Num -> value.value?.let { n ->
        when (field.key) {
            "stats.heightInCm" -> "${Units.height(n.toDouble())} ($n cm)"
            "stats.weightInKg" -> "${Units.weight(n.toDouble())} ($n kg)"
            else -> n.toString()
        }
    } ?: "Not set"
    is FieldValue.One -> value.value?.let { SniffiesField.optionLabel(it) } ?: "Not set"
    is FieldValue.Many -> if (value.values.isEmpty()) "Not set" else value.values.joinToString(", ") { SniffiesField.optionLabel(it) }
    is FieldValue.Day -> value.value?.let { dayFormat().format(Date(it)) } ?: "Not set"
    is FieldValue.Endowment -> value.lengthCm?.let { cm ->
        String.format(Locale.US, "%.1f in (%d cm)", cm / 2.54, cm) +
            when (value.isCut) { true -> ", cut"; false -> ", uncut"; null -> "" }
    } ?: "Not set"
}

@Composable
private fun FieldEditorDialog(
    field: SniffiesField,
    current: FieldValue,
    onPick: (FieldValue) -> Unit,
    onClose: () -> Unit,
) {
    var dateText by remember { mutableStateOf((current as? FieldValue.Day)?.value?.let { dayFormat().format(Date(it)) } ?: "") }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(CB.background)
                .safeDrawingPadding()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(field.label, color = CB.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onClose) { Text("Close") }
            }
            when (val kind = field.kind) {
                is SniffiesField.Kind.Number -> {
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        item { OptionRow("Not set", current is FieldValue.Num && current.value == null) { onPick(FieldValue.Num(null)) } }
                        items((kind.min..kind.max).toList()) { n ->
                            val label = when (field.key) {
                                "stats.heightInCm" -> "${Units.height(n.toDouble())} ($n cm)"
                                "stats.weightInKg" -> "${Units.weight(n.toDouble())} ($n kg)"
                                else -> n.toString()
                            }
                            OptionRow(label, current is FieldValue.Num && current.value == n) { onPick(FieldValue.Num(n)) }
                        }
                    }
                }
                is SniffiesField.Kind.One -> {
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        item { OptionRow("Not set", current is FieldValue.One && current.value == null) { onPick(FieldValue.One(null)) } }
                        items(kind.options) { opt ->
                            OptionRow(SniffiesField.optionLabel(opt), current is FieldValue.One && current.value == opt) { onPick(FieldValue.One(opt)) }
                        }
                    }
                }
                is SniffiesField.Kind.Many -> {
                    var selection by remember { mutableStateOf((current as? FieldValue.Many)?.values ?: emptyList()) }
                    val max = kind.max
                    if (max != null) Text("Pick up to $max.", color = CB.muted, fontSize = 12.sp)
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(kind.options) { opt ->
                            val on = selection.contains(opt)
                            val allowed = on || max == null || selection.size < max
                            OptionRow(SniffiesField.optionLabel(opt), on, enabled = allowed) {
                                selection = if (on) selection - opt else selection + opt
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { selection = emptyList() }, enabled = selection.isNotEmpty()) { Text("Clear") }
                        Button(
                            onClick = { onPick(FieldValue.Many(selection)) },
                            colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                        ) { Text("Done") }
                    }
                }
                is SniffiesField.Kind.DateField -> {
                    Text("Enter the date as YYYY-MM-DD, or leave it empty for not set.", color = CB.muted, fontSize = 12.sp)
                    OutlinedTextField(value = dateText, onValueChange = { dateText = it }, placeholder = { Text("YYYY-MM-DD") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onPick(FieldValue.Day(null)) }) { Text("Clear") }
                        Button(
                            onClick = {
                                val clean = dateText.trim()
                                if (clean.isEmpty()) {
                                    onPick(FieldValue.Day(null))
                                } else {
                                    val parsed = try { dayFormat().parse(clean) } catch (e: Exception) { null }
                                    if (parsed != null && parsed.time <= System.currentTimeMillis() + 86_400_000L) onPick(FieldValue.Day(parsed.time))
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                        ) { Text("Save") }
                    }
                }
                is SniffiesField.Kind.Endowment -> {
                    val cur = current as? FieldValue.Endowment ?: FieldValue.Endowment(null, null)
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        item { OptionRow("Not set", cur.lengthCm == null) { onPick(FieldValue.Endowment(null, null)) } }
                        items((kind.min..kind.max).toList()) { cm ->
                            OptionRow(
                                String.format(Locale.US, "%.1f in (%d cm)", cm / 2.54, cm),
                                cur.lengthCm == cm,
                            ) { onPick(FieldValue.Endowment(cm, if (cm == null) null else cur.isCut)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionRow(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) CB.card else CB.background)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (enabled) CB.text else CB.muted, modifier = Modifier.weight(1f))
        if (selected) SymIcon(R.drawable.sym_check, tint = CB.blue, modifier = Modifier.size(20.dp))
    }
}

/** Pinned below the scrolling profile form, so uploading selected photos is always reachable. */
@Composable
internal fun ProfilePhotoUploadBar(count: Int, busy: Boolean, onClear: () -> Unit, onUpload: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(CB.card)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PhotoToolButton(R.drawable.sym_close, "Clear selected photos", enabled = !busy, onClick = onClear)
        Box(Modifier.weight(1f)) {
            PhotoSendButton(busy = busy, ready = count > 0, onSend = onUpload, label = if (count == 1) "Add 1 photo to profile" else "Add " + count + " photos to profile")
        }
    }
}
