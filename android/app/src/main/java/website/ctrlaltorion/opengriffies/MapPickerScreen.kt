package website.ctrlaltorion.opengriffies

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** Amazon Location map settings, copied from the iOS app's AWSMap.plist. */
object MapConfig {
    // Style URL uses the same public key bundled with the iOS app (maps.geo.us-east-1.amazonaws.com).
    const val awsKey = "v1.public.eyJqdGkiOiIyMDQzN2E0ZS02YzA3LTRjNTMtYjBmOC02NzcyYjk5MWY2YzMifVJkSBulPMFt0VngFHinqftvUZPdm6KJc_4pp_8ye4yZ5kX0-B2MoUhFbF8rqTd-UwRJCvvTWfyurczJG9dPMnaxX-jhQxn8wAPVa4x2HRIurLWJeBIb39HJzKVbnhryu0hifxJpfOR1C6ARldfy9wRo-h9UoKMxvqtgRqRO0RhLmYDzFPgnuJDNLrKj1txXlttAC3P0L7U8IGDV0swphvKtF7GAopYgkKeAfwyZYylfuTZEmBOHh98oSx3SGy2Qr-PyYMtexDFmOlYDDBoVj5AbaN0Ck1vJphYniar_Mly727Tpy8DocTuf9O1aYE16AaHrt7gy6gRTqsujH9YB1No.ZWU0ZWIzMTktMWRhNi00Mzg0LTllMzYtNzlmMDU3MjRmYTkx"
    const val region = "us-east-1"

    val styleURL: String
        get() = "https://maps.geo.$region.amazonaws.com/v2/styles/Monochrome/descriptor?color-scheme=Dark&key=" +
            URLEncoder.encode(awsKey, "UTF-8")
}

/** A point returned by the OpenStreetMap place search. */
private data class PlaceHit(val name: String, val detail: String, val lat: Double, val lng: Double)

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MapPickerScreen(model: AppModel, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var chosen by remember { mutableStateOf<LatLng?>(null) }
    var ready by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<PlaceHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var start by remember { mutableStateOf<LatLng?>(null) }

    fun flyTo(web: WebView, point: LatLng, zoom: Int = 13) {
        web.evaluateJavascript("setPin(${point.lat}, ${point.lng}, $zoom)", null)
    }

    LaunchedEffect(Unit) {
        start = model.mapStart()
    }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        val web = webView ?: return@LaunchedEffect
        val point = start
        val lat = point?.lat ?: 39.8
        val lng = point?.lng ?: -98.5
        val zoom = if (point == null) 3.5 else 12.0
        val pinned = point != null && model.locationMode != LocationMode.home
        if (pinned) chosen = point
        val style = JSONObject.quote(MapConfig.styleURL)
        web.evaluateJavascript("start($style, $lat, $lng, $zoom, $pinned)", null)
    }

    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = { Text("Choose location", fontWeight = FontWeight.Bold) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        Column(Modifier.padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search for a place") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        val text = query.trim()
                        if (text.length < 2 || searching) return@Button
                        scope.launch {
                            searching = true
                            error = null
                            hits = emptyList()
                            try {
                                val around = chosen ?: start
                                val url = "https://nominatim.openstreetmap.org/search?format=json&limit=5&q=" +
                                    URLEncoder.encode(text, "UTF-8") +
                                    (around?.let { "&viewbox=${it.lng - 1.0},${it.lat + 1.0},${it.lng + 1.0},${it.lat - 1.0}&bounded=0" } ?: "")
                                val result = HTTP.send(
                                    "GET", url,
                                    listOf("User-Agent" to "opengriffies/1.0", "Accept" to "application/json"),
                                    null, "place search",
                                )
                                val arr = try { JSONArray(result.body) } catch (e: Exception) { JSONArray() }
                                val out = ArrayList<PlaceHit>()
                                for (i in 0 until arr.length()) {
                                    val o = arr.optJSONObject(i) ?: continue
                                    val lat = o.optString("lat").toDoubleOrNull() ?: continue
                                    val lng = o.optString("lon").toDoubleOrNull() ?: continue
                                    out.add(PlaceHit(o.optString("name").ifEmpty { o.optString("display_name") }, o.optString("display_name"), lat, lng))
                                }
                                hits = out
                                if (out.isEmpty()) error = "No places found."
                            } catch (e: Exception) {
                                error = "No places found."
                            }
                            searching = false
                        }
                    },
                    enabled = !searching,
                    colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                ) { Text(if (searching) "…" else "Search") }
            }
            if (hits.isNotEmpty()) {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 200.dp).clip(RoundedCornerShape(18.dp)).background(CB.card),
                ) {
                    items(hits) { hit ->
                        val label = hit.name
                        val detail = hit.detail
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val point = LatLng(hit.lat, hit.lng)
                                    chosen = point
                                    hits = emptyList()
                                    query = label
                                    webView?.let { flyTo(it, point) }
                                }
                                .padding(10.dp),
                        ) {
                            Text(label, color = CB.text, fontWeight = FontWeight.SemiBold)
                            if (detail.isNotEmpty() && detail != label) {
                                Text(detail, color = CB.muted, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
            error?.let { Text(it, color = CB.danger, fontSize = 13.sp) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = true
                        setBackgroundColor(android.graphics.Color.parseColor("#0B0B0B"))
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun postMessage(json: String) {
                                try {
                                    val msg = JSONObject(json)
                                    when (msg.optString("type")) {
                                        "ready" -> ready = true
                                        "pick" -> {
                                            val lat = msg.optDouble("lat")
                                            val lng = msg.optDouble("lng")
                                            if (!lat.isNaN() && !lng.isNaN()) {
                                                chosen = LatLng(lat, lng)
                                                hits = emptyList()
                                            }
                                        }
                                        "error" -> {
                                            // AWS may refuse its tiles; the map still works with the fallback style.
                                        }
                                    }
                                } catch (e: Exception) {
                                    // Ignore malformed messages.
                                }
                            }
                        }, "AndroidMap")
                        webViewClient = WebViewClient()
                        loadUrl("file:///android_asset/map/index.html")
                        webView = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(
            Modifier.fillMaxWidth().background(CB.background.copy(alpha = 0.95f)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val point = chosen
            Text(
                if (point == null) "Tap the map to drop a pin." else String.format(Locale.US, "%.4f, %.4f", point.lat, point.lng),
                color = CB.muted,
                fontSize = 12.sp,
            )
            Button(
                onClick = {
                    val p = chosen ?: return@Button
                    scope.launch {
                        try {
                            model.usePinnedLocation(p.lat, p.lng)
                            onBack()
                        } catch (e: Exception) {
                            error = e.message ?: "Could not set the location."
                        }
                    }
                },
                enabled = chosen != null && !model.updatingLocation,
                colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (model.updatingLocation) "Setting…" else "Set location here", fontWeight = FontWeight.Bold) }
            Text("Moves your Sniffies and Grindr profiles to this spot.", color = CB.muted, fontSize = 11.sp)
        }
    }
}
