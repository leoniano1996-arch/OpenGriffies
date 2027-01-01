package website.ctrlaltorion.opengriffies
import androidx.compose.foundation.layout.size

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** A profile's location on a map: coordinates, neighborhood, distance away and directions. */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ProfileSpotScreen(spot: ProfileSpot, onBack: () -> Unit) {
    val context = LocalContext.current
    var coordinate by remember { mutableStateOf<LatLng?>(null) }
    var loading by remember { mutableStateOf(true) }
    var approximate by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }

    suspend fun resolve() {
        val lat = spot.latitude
        val lng = spot.longitude
        if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)) {
            coordinate = LatLng(lat, lng)
            approximate = false
            loading = false
            return
        }
        val hood = spot.neighborhood.trim()
        if (hood.isEmpty()) {
            note = "This profile does not share coordinates or a neighborhood."
            loading = false
            return
        }
        try {
            val url = "https://nominatim.openstreetmap.org/search?format=json&limit=1&q=" + URLEncoder.encode(hood, "UTF-8")
            val result = HTTP.send(
                "GET", url,
                listOf("User-Agent" to "opengriffies/1.0", "Accept" to "application/json"),
                null, "place search",
            )
            val arr = try { JSONArray(result.body) } catch (e: Exception) { JSONArray() }
            val first = arr.optJSONObject(0)
            val pLat = first?.optString("lat")?.toDoubleOrNull()
            val pLng = first?.optString("lon")?.toDoubleOrNull()
            if (pLat != null && pLng != null) {
                coordinate = LatLng(pLat, pLng)
                approximate = true
            } else {
                note = "Could not find $hood on the map. Get directions still opens Google Maps."
            }
        } catch (e: Exception) {
            note = "Could not find $hood on the map. Get directions still opens Google Maps."
        }
        loading = false
    }

    LaunchedEffect(Unit) { resolve() }
    LaunchedEffect(ready, coordinate) {
        if (!ready) return@LaunchedEffect
        val point = coordinate ?: return@LaunchedEffect
        val style = JSONObject.quote(MapConfig.styleURL)
        webView?.evaluateJavascript("view($style, ${point.lat}, ${point.lng}, 13)", null)
    }

    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = { Text("Location", fontWeight = FontWeight.Bold) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(spot.name, color = CB.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Units.miles(spot.distanceMiles)?.let {
                    IconLabel(R.drawable.sym_location_on, "$it away", color = CB.blue, fontWeight = FontWeight.SemiBold)
                }
                if (spot.neighborhood.isNotEmpty()) {
                    IconLabel(R.drawable.sym_location_on, spot.neighborhood.toString(), color = CB.muted, fontSize = 14.sp)
                }
            }
            Box(
                Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(18.dp)).background(CB.card),
                contentAlignment = Alignment.Center,
            ) {
                val point = coordinate
                if (point != null) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = true
                                setBackgroundColor(android.graphics.Color.parseColor("#0B0B0B"))
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) { ready = true }
                                }
                                loadUrl("file:///android_asset/map/index.html")
                                webView = this
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (loading) {
                    CircularProgressIndicator(color = CB.blue)
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                        SymIcon(R.drawable.sym_location_on, tint = CB.text, modifier = Modifier.size(28.dp))
                        Text(
                            note ?: "No location to show.",
                            color = CB.muted,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            coordinate?.let { point ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CB.card).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Coordinates", color = CB.muted, fontSize = 11.sp)
                    Text(
                        String.format(Locale.US, "%.5f, %.5f", point.lat, point.lng),
                        color = CB.text,
                        fontSize = 13.sp,
                    )
                    Text(
                        if (approximate) "Approximate point for this neighborhood. The exact position is not shared."
                        else "Approximate point shared by this profile.",
                        color = CB.muted,
                        fontSize = 11.sp,
                    )
                }
            }
            note?.let { if (coordinate != null) Text(it, color = CB.muted, fontSize = 12.sp) }
            val directionsUrl = if (coordinate != null || spot.neighborhood.isNotEmpty()) {
                val point = coordinate
                Directions.url(
                    name = spot.name,
                    address = spot.neighborhood,
                    latitude = point?.lat ?: spot.latitude,
                    longitude = point?.lng ?: spot.longitude,
                    travelmode = "driving",
                )
            } else null
            if (directionsUrl != null) {
                Button(
                    onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(directionsUrl)))
                        } catch (e: Exception) {
                            note = "No browser is available to open directions."
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
                ) { Text("Get directions", fontWeight = FontWeight.Bold) }
            } else if (!loading) {
                Text("This person does not share a location.", color = CB.muted, fontSize = 14.sp)
            }
        }
    }
}
