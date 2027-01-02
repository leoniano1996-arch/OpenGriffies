package website.ctrlaltorion.opengriffies

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private val LayerSniffies = Color(0xFF87D9F5)
private val LayerRightNow = Color(0xFFFF9F0A)
private val LayerPlaces = Color(0xFFC9A6FF)

private fun layerColor(layer: MapLayer): Color = when (layer) {
    MapLayer.sniffies -> LayerSniffies
    MapLayer.rightNow -> LayerRightNow
    MapLayer.places -> LayerPlaces
}

/** Small «Perfiles | Mapa» switch shown under the Nearby top bar. */
@Composable
fun NearbyViewToggle(mapShown: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(CB.card).padding(2.dp),
        ) {
            SegmentPart(stringResource(R.string.nearby_map_profiles), !mapShown) { onChange(false) }
            SegmentPart(stringResource(R.string.nearby_map_map), mapShown) { onChange(true) }
        }
    }
}

@Composable
private fun SegmentPart(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) CB.blue else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .heightIn(min = 30.dp)
            .padding(horizontal = 18.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) CB.ink else CB.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private class NearbyMapState(context: Context) {
    private val prefs = context.getSharedPreferences("opengriffies", Context.MODE_PRIVATE)
    var sniffiesPins by mutableStateOf<List<MapPin>>(emptyList())
    var placePins by mutableStateOf<List<MapPin>>(emptyList())
    var rightNowPins by mutableStateOf<List<MapPin>>(emptyList())
    var sniffiesAt by mutableLongStateOf(0L)
    var rightNowAt by mutableLongStateOf(0L)
    var loading by mutableIntStateOf(0)
    var warnings by mutableStateOf<List<String>>(emptyList())
    var layers by mutableStateOf(
        MapLayer.entries.filter { prefs.getBoolean("nearbyMapLayer_" + it.key, true) }.toSet(),
    )

    fun toggleLayer(layer: MapLayer) {
        layers = if (layer in layers) layers - layer else layers + layer
        prefs.edit().putBoolean("nearbyMapLayer_" + layer.key, layer in layers).apply()
    }
}

private const val SNIFFIES_REFRESH_MS = 60_000L
private const val RIGHT_NOW_REFRESH_MS = 5 * 60_000L
private const val LOADED_RADIUS_MILES = 20.0

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun NearbyMapPane(
    model: AppModel,
    onOpenProfile: (Card) -> Unit,
    onOpenChat: (ChatTarget) -> Unit,
    onOpenPlace: (Place) -> Unit,
    previewPins: List<MapPin>? = null,
    previewSelection: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember { NearbyMapState(context.applicationContext) }
    val sniffiesGate = remember { MapRefreshGate(minGapMs = 45_000L) }
    val rightNowGate = remember { MapRefreshGate(minGapMs = 60_000L) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    var center by remember { mutableStateOf<LatLng?>(null) }
    var loadedCenter by remember { mutableStateOf<LatLng?>(null) }
    var selected by remember { mutableStateOf<String?>(previewSelection) }
    var clusterKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    var foreground by remember { mutableStateOf(true) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var panJob by remember { mutableStateOf<Job?>(null) }
    val preview = previewPins != null

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) foreground = true
            if (event == Lifecycle.Event.ON_STOP) foreground = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    suspend fun loadSniffies(manual: Boolean) {
        if (preview) return
        val t = System.currentTimeMillis()
        if (!sniffiesGate.allowed(t, manual)) return
        val accounts = model.nearbyMapSniffiesAccounts()
        if (accounts.isEmpty()) return
        sniffiesGate.started(t)
        state.loading += 1
        val point = model.nearbyMapCenter()
        center = point ?: center
        val people = ArrayList<MapPin>()
        val spots = ArrayList<MapPin>()
        val warnings = ArrayList<String>()
        var ok = false
        for ((key, client) in accounts) {
            try {
                val feed = client.nearbyMapFeed(point)
                people += NearbyMapParser.sniffiesProfiles(feed, key)
                spots += NearbyMapParser.sniffiesPlaces(feed, point)
                spots += NearbyMapParser.sniffiesGroups(feed, point)
                ok = true
            } catch (e: Exception) {
                warnings += "Sniffies: ${e.message}"
            }
        }
        if (ok) {
            sniffiesGate.succeeded()
            state.sniffiesPins = people
            state.placePins = spots
            state.sniffiesAt = System.currentTimeMillis()
            loadedCenter = point
        } else {
            sniffiesGate.failed(System.currentTimeMillis())
        }
        state.warnings = warnings
        state.loading -= 1
    }

    suspend fun loadRightNow(manual: Boolean) {
        if (preview) return
        val t = System.currentTimeMillis()
        if (!rightNowGate.allowed(t, manual)) return
        val grindr = model.nearbyMapGrindr ?: return
        rightNowGate.started(t)
        state.loading += 1
        try {
            state.rightNowPins = NearbyMapParser.rightNowPosts(grindr.rightNowFeed())
            state.rightNowAt = System.currentTimeMillis()
            rightNowGate.succeeded()
        } catch (e: Exception) {
            rightNowGate.failed(System.currentTimeMillis())
            state.warnings = state.warnings.filterNot { it.startsWith("Grindr") } + "Grindr Right Now: ${e.message}"
        }
        state.loading -= 1
    }

    val allPins = remember(state.sniffiesPins, state.placePins, state.rightNowPins, model.cards, previewPins) {
        previewPins ?: NearbyMapMerge.merge(state.sniffiesPins + state.rightNowPins + state.placePins, model.cards)
    }
    val shownPins = allPins.filter { it.layer in state.layers }

    fun pushPins(web: WebView?) {
        val arr = JSONArray()
        for (p in shownPins) {
            arr.put(
                JSONObject()
                    .put("key", p.key)
                    .put("layer", p.layer.key)
                    .put("kind", when (p.kind) {
                        MapPinKind.place -> "place"
                        MapPinKind.group -> "group"
                        else -> "person"
                    })
                    .put("lat", p.lat)
                    .put("lng", p.lng)
                    .put("photo", p.photo.firstOrNull() ?: "")
                    .put("name", p.name)
                    .put("online", p.online == true),
            )
        }
        web?.evaluateJavascript("setPins(${JSONObject.quote(arr.toString())})", null)
    }

    LaunchedEffect(Unit) {
        if (preview) {
            center = LatLng(previewPins!!.map { it.lat }.average(), previewPins.map { it.lng }.average())
            state.sniffiesAt = System.currentTimeMillis() - 2 * 60_000L
            return@LaunchedEffect
        }
        center = model.nearbyMapCenter() ?: model.mapStart()
    }

    // Sniffies layers: on open, then every 60 s while visible and in the foreground.
    LaunchedEffect(foreground, preview) {
        if (preview || !foreground) return@LaunchedEffect
        while (true) {
            loadSniffies(manual = false)
            delay(SNIFFIES_REFRESH_MS)
        }
    }
    // Right Now: on open, then every 5 minutes while visible and in the foreground.
    LaunchedEffect(foreground, preview) {
        if (preview || !foreground) return@LaunchedEffect
        while (true) {
            loadRightNow(manual = false)
            delay(RIGHT_NOW_REFRESH_MS)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    LaunchedEffect(shownPins, ready) {
        if (ready) pushPins(webView)
    }
    LaunchedEffect(center, ready) {
        val c = center ?: return@LaunchedEffect
        if (ready) webView?.evaluateJavascript("setCenter(${c.lat}, ${c.lng}, null)", null)
    }

    fun onMoved(lat: Double, lng: Double, radius: Double) {
        if (preview) return
        panJob?.cancel()
        panJob = scope.launch {
            delay(1_500)
            if (!foreground) return@launch
            if (mapMovedBeyond(loadedCenter, LOADED_RADIUS_MILES, LatLng(lat, lng), radius)) {
                // The Sniffies feed is centered on the app's own location; re-read it (rate limited).
                loadSniffies(manual = false)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(CB.background)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (layer in MapLayer.entries) {
                    val on = layer in state.layers
                    val count = allPins.count { it.layer == layer }
                    val label = stringResource(
                        when (layer) {
                            MapLayer.sniffies -> R.string.nearby_map_layer_sniffies
                            MapLayer.rightNow -> R.string.nearby_map_layer_rightnow
                            MapLayer.places -> R.string.nearby_map_layer_places
                        },
                    )
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (on) layerColor(layer).copy(alpha = 0.22f) else CB.card)
                            .border(1.dp, if (on) layerColor(layer) else CB.card, RoundedCornerShape(50))
                            .clickable(role = Role.Checkbox) { state.toggleLayer(layer) }
                            .heightIn(min = 28.dp)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (on) layerColor(layer) else CB.muted))
                        Text(
                            if (count > 0) "$label $count" else label,
                            color = if (on) CB.text else CB.muted,
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable {
                    center?.let { c -> webView?.evaluateJavascript("setCenter(${c.lat}, ${c.lng}, 13)", null) }
                },
                contentAlignment = Alignment.Center,
            ) { SymIcon(R.drawable.sym_my_location, contentDescription = stringResource(R.string.nearby_map_recenter), tint = CB.text) }
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable {
                    scope.launch {
                        loadSniffies(manual = true)
                        loadRightNow(manual = true)
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                if (state.loading > 0) CircularProgressIndicator(Modifier.size(18.dp), color = CB.blue, strokeWidth = 2.dp)
                else SymIcon(R.drawable.sym_refresh, contentDescription = stringResource(R.string.nearby_map_refresh), tint = CB.text)
            }
        }
        val updatedAt = maxOf(state.sniffiesAt, state.rightNowAt)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                updatedLabel(updatedAt, now),
                color = CB.muted, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1,
            )
            Text(stringResource(R.string.nearby_map_count, shownPins.size), color = CB.muted, fontSize = 11.sp, maxLines = 1)
        }
        state.warnings.forEach {
            Text(it, color = CB.danger, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
            val signedIn = preview || model.sniffiesEmail != null || model.grindrEmail != null
            if (!signedIn) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.nearby_map_signin), color = CB.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
                }
            } else {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = true
                            setBackgroundColor(android.graphics.Color.parseColor("#0B0B0B"))
                            val view = this
                            addJavascriptInterface(object {
                                @JavascriptInterface
                                fun postMessage(json: String) {
                                    try {
                                        val msg = JSONObject(json)
                                        when (msg.optString("type")) {
                                            "ready" -> view.post { ready = true }
                                            "pin" -> view.post {
                                                clusterKeys = emptyList()
                                                selected = msg.optString("key")
                                            }
                                            "cluster" -> view.post {
                                                selected = null
                                                val keys = msg.optJSONArray("keys") ?: JSONArray()
                                                clusterKeys = (0 until keys.length()).map { keys.optString(it) }
                                            }
                                            "move" -> {
                                                val lat = msg.optDouble("lat")
                                                val lng = msg.optDouble("lng")
                                                val radius = msg.optDouble("radius")
                                                if (!lat.isNaN() && !lng.isNaN()) view.post { onMoved(lat, lng, if (radius.isNaN()) 0.0 else radius) }
                                            }
                                        }
                                    } catch (e: Exception) {
                                        // Ignore malformed messages.
                                    }
                                }
                            }, "AndroidNearbyMap")
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String?) {
                                    val c = center
                                    val lat = c?.lat ?: 39.8
                                    val lng = c?.lng ?: -98.5
                                    val zoom = if (c == null) 3.5 else 13.0
                                    view.evaluateJavascript("init(${JSONObject.quote(MapConfig.styleURL)}, $lat, $lng, $zoom)", null)
                                }
                            }
                            loadUrl("file:///android_asset/map/nearby.html")
                            webView = this
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (signedIn && shownPins.isEmpty() && state.loading == 0 && updatedAt != 0L) {
                    Text(
                        stringResource(R.string.nearby_map_empty),
                        color = CB.text,
                        fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                            .clip(RoundedCornerShape(50)).background(CB.card.copy(alpha = 0.9f)).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            val pin = selected?.let { key -> allPins.firstOrNull { it.key == key } }
            if (pin != null) {
                PinSheet(
                    pin = pin,
                    now = now,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    onClose = { selected = null },
                    onOpenProfile = {
                        selected = null
                        onOpenProfile(pin.card())
                    },
                    onChat = {
                        selected = null
                        val card = pin.card()
                        onOpenChat(model.chatTargetFor(card, null))
                    },
                    onOpenPlace = {
                        selected = null
                        pin.place?.let(onOpenPlace)
                    },
                )
            } else if (clusterKeys.isNotEmpty()) {
                val members = clusterKeys.mapNotNull { key -> allPins.firstOrNull { it.key == key } }
                ClusterSheet(
                    members = members,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    onClose = { clusterKeys = emptyList() },
                    onPick = {
                        clusterKeys = emptyList()
                        selected = it.key
                    },
                )
            }
        }
    }
}

private fun MapPin.card(): Card = Card(
    id = if (source == Source.grindr) "g:" + id else id,
    source = source ?: Source.sniffies,
    name = name,
    age = age,
    distanceMiles = distanceMiles,
    online = online == true,
    photo = photo,
    blurb = headline,
    accountKey = accountKey,
)

@Composable
private fun updatedLabel(updatedAt: Long, now: Long): String {
    if (updatedAt == 0L) return stringResource(R.string.nearby_map_updated_never)
    val minutes = ((now - updatedAt) / 60_000L).toInt()
    return if (minutes < 1) stringResource(R.string.nearby_map_updated_now)
    else stringResource(R.string.nearby_map_updated_min, minutes)
}

@Composable
private fun pinTitle(pin: MapPin): String = when {
    pin.name.isNotBlank() -> pin.name
    pin.source == Source.sniffies && pin.kind == MapPinKind.sniffiesProfile -> "Sniffies · " + pin.id.takeLast(4).uppercase(Locale.US)
    pin.kind == MapPinKind.rightNowPost -> stringResource(R.string.nearby_map_grindr_profile)
    else -> pin.source?.label ?: ""
}

@Composable
private fun statusText(pin: MapPin, now: Long): String? {
    if (pin.online == true) return stringResource(R.string.nearby_map_online)
    val last = pin.lastSeen ?: return null
    val minutes = ((now - last) / 60_000L).toInt().coerceAtLeast(0)
    return when {
        minutes < 60 -> stringResource(R.string.nearby_map_seen_min, minutes)
        minutes < 60 * 24 -> stringResource(R.string.nearby_map_seen_hours, minutes / 60)
        else -> stringResource(R.string.nearby_map_seen_days, minutes / (60 * 24))
    }
}

@Composable
internal fun PinSheet(
    pin: MapPin,
    now: Long,
    modifier: Modifier = Modifier,
    onClose: () -> Unit,
    onOpenProfile: () -> Unit,
    onChat: () -> Unit,
    onOpenPlace: () -> Unit,
) {
    val person = pin.kind == MapPinKind.sniffiesProfile || pin.kind == MapPinKind.rightNowPost
    Column(
        modifier
            .fillMaxWidth()
            .padding(8.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(CB.card)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(if (person) CircleShape else RoundedCornerShape(10.dp))
                    .background(CB.background)
                    .border(2.dp, layerColor(pin.layer), if (person) CircleShape else RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (pin.photo.isNotEmpty()) {
                    AsyncImage(model = pin.photo.first(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Text(if (person) "•" else if (pin.kind == MapPinKind.group) "★" else "◆", color = layerColor(pin.layer), fontSize = 18.sp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(pinTitle(pin), color = CB.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    pin.age?.let { Text(stringResource(R.string.nearby_map_years, it), color = CB.muted, fontSize = 12.sp, maxLines = 1) }
                }
                val meta = ArrayList<String>()
                meta += stringResource(
                    when (pin.kind) {
                        MapPinKind.place -> R.string.nearby_map_place
                        MapPinKind.group -> R.string.nearby_map_event
                        MapPinKind.sniffiesProfile -> R.string.nearby_map_sniffies_profile
                        MapPinKind.rightNowPost -> R.string.nearby_map_grindr_profile
                    },
                )
                pin.distanceMiles?.let { meta += stringResource(R.string.nearby_map_miles, String.format(Locale.US, "%.1f", it)) }
                if (person) statusText(pin, now)?.let { meta += it }
                if (pin.kind == MapPinKind.place) pin.detail.toIntOrNull()?.takeIf { it > 0 }?.let { meta += stringResource(R.string.nearby_map_visitors, it) }
                if (pin.kind == MapPinKind.group) pin.detail.toIntOrNull()?.takeIf { it > 0 }?.let { meta += stringResource(R.string.nearby_map_attendees, it) }
                if (pin.hosting) meta += stringResource(R.string.nearby_map_hosting)
                Text(meta.joinToString(" · "), color = if (pin.online == true) CB.text else CB.muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (pin.headline.isNotBlank()) {
                    Text(pin.headline, color = CB.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                SymIcon(R.drawable.sym_close, contentDescription = stringResource(R.string.nearby_map_close), tint = CB.muted)
            }
        }
        if (pin.rightNow && pin.rightNowText.isNotBlank()) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(LayerRightNow.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.nearby_map_rightnow_label), color = LayerRightNow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(pin.rightNowText, color = CB.text, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (person && !(pin.source == Source.grindr && pin.id.startsWith("post:"))) {
                SheetButton(stringResource(R.string.nearby_map_open_profile), filled = true, onClick = onOpenProfile)
                SheetButton(stringResource(R.string.nearby_map_chat), filled = false, onClick = onChat)
            } else if (pin.kind == MapPinKind.place && pin.place != null) {
                SheetButton(stringResource(R.string.nearby_map_open_place), filled = true, onClick = onOpenPlace)
            }
            Spacer(Modifier.weight(1f))
        }
        Text(stringResource(R.string.nearby_map_approximate), color = CB.muted, fontSize = 11.sp, maxLines = 2)
    }
}

@Composable
private fun SheetButton(label: String, filled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) CB.blue else Color.Transparent)
            .border(1.dp, CB.blue, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .heightIn(min = 34.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (filled) CB.ink else CB.blue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ClusterSheet(
    members: List<MapPin>,
    modifier: Modifier = Modifier,
    onClose: () -> Unit,
    onPick: (MapPin) -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(8.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(CB.card)
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.nearby_map_cluster_title, members.size), color = CB.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                SymIcon(R.drawable.sym_close, contentDescription = stringResource(R.string.nearby_map_close), tint = CB.muted)
            }
        }
        LazyColumn(Modifier.heightIn(max = 220.dp)) {
            items(members, key = { it.key }) { pin ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(pin) }.padding(vertical = 5.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(CB.background).border(2.dp, layerColor(pin.layer), CircleShape)) {
                        if (pin.photo.isNotEmpty()) AsyncImage(model = pin.photo.first(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f)) {
                        Text(pinTitle(pin), color = CB.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val line = pin.rightNowText.ifBlank { pin.headline }
                        if (line.isNotBlank()) Text(line, color = CB.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/**
 * Nearby «Perfiles | Mapa» switch. Shows [profiles] (the existing grid) by default, or the
 * unified map. The choice is remembered.
 */
@Composable
fun NearbyMapHost(
    model: AppModel,
    onOpenProfile: (Card) -> Unit,
    onOpenChat: (ChatTarget) -> Unit,
    onOpenPlace: (Place) -> Unit,
    profiles: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("opengriffies", Context.MODE_PRIVATE) }
    var mapShown by rememberSaveable { mutableStateOf(prefs.getBoolean("nearbyMapShown", false)) }
    Column(Modifier.fillMaxSize()) {
        NearbyViewToggle(mapShown) {
            mapShown = it
            prefs.edit().putBoolean("nearbyMapShown", it).apply()
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (mapShown) {
                NearbyMapPane(model, onOpenProfile, onOpenChat, onOpenPlace)
            } else {
                Column(Modifier.fillMaxSize()) { profiles() }
            }
        }
    }
}
