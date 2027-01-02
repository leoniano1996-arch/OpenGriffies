@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package website.ctrlaltorion.opengriffies

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale

object PresenceText {
    fun spanish(locale: Locale): Boolean = locale.language.equals("es", ignoreCase = true)

    fun ago(at: Long, now: Long, locale: Locale): String {
        val es = spanish(locale)
        val minutes = (now - at).coerceAtLeast(0) / 60_000
        return when {
            minutes < 1 -> if (es) "ahora" else "just now"
            minutes < 60 -> if (es) "hace $minutes min" else "$minutes min ago"
            minutes < 24 * 60 -> {
                val h = minutes / 60
                if (es) "hace $h h" else "$h h ago"
            }
            else -> {
                val d = minutes / (24 * 60)
                val unit = if (es) (if (d == 1L) "día" else "días") else (if (d == 1L) "day" else "days")
                if (es) "hace $d $unit" else "$d $unit ago"
            }
        }
    }

    fun status(record: PresenceRecord, now: Long, locale: Locale, detailed: Boolean = false): String? {
        val es = spanish(locale)
        if (record.isOnline(now)) return if (es) "En línea" else "Online"
        val actual = record.lastSeen
        if (actual != null) {
            val relative = ago(actual, now, locale)
            return if (detailed) (if (es) "Última conexión: $relative" else "Last seen: $relative") else relative
        }
        if (record.online != null) return if (es) "Desconectado" else "Offline"
        return if (detailed) (if (es) "Estado no disponible" else "Status unavailable") else null
    }

    fun distanceValue(miles: Double, locale: Locale): String {
        if (spanish(locale)) {
            val km = miles * 1.609344
            return when {
                km < 1 -> "" + Math.max(1L, Math.round(km * 1000)) + " m"
                Math.abs(km - Math.rint(km)) < 0.05 -> "" + Math.round(km) + " km"
                km < 10 -> String.format(locale, "%.1f km", km)
                else -> String.format(locale, "%.0f km", km)
            }
        }
        return Units.miles(miles) ?: ""
    }

    fun distance(record: PresenceRecord, now: Long, locale: Locale, showHidden: Boolean = true): String? {
        val es = spanish(locale)
        val miles = record.distanceMiles
        if (record.distanceState == DistanceState.visible && miles != null) return distanceValue(miles, locale)
        if (miles != null) {
            val previous = "~" + distanceValue(miles, locale)
            val at = record.distanceAt
            return if (at != null) {
                previous + (if (es) " · visto " else " · seen ") + ago(at, now, locale)
            } else {
                previous + (if (es) " · distancia anterior" else " · previous distance")
            }
        }
        if (!showHidden) return null
        return if (es) "Distancia oculta" else "Distance hidden"
    }
}

val PresenceGreen = Color(0xFF34D163)

@Composable
fun PresenceInfo(
    record: PresenceRecord,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    overlay: Boolean = false,
    grid: Boolean = false,
    detailed: Boolean = false,
    showDistance: Boolean = true,
) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    val online = record.isOnline(now)
    val status = PresenceText.status(record, now, locale, detailed)
    val distance = if (showDistance) PresenceText.distance(record, now, locale, showHidden = detailed || !compact || record.distanceState == DistanceState.hidden) else null
    if (status == null && distance == null) return
    val normal = if (overlay) Color.White else CB.muted
    val green = if (overlay) Color(0xFF6FF29A) else PresenceGreen
    val size = if (overlay || compact) 11.sp else if (detailed) 14.sp else 12.sp

    if (overlay || detailed || grid) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(if (detailed) 4.dp else 1.dp)) {
            if (status != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (online) Box(Modifier.size(if (detailed) 9.dp else 6.dp).background(green, CircleShape))
                    Text(status, color = if (online) green else normal, fontSize = size, lineHeight = if (detailed) 18.sp else 15.sp)
                }
            }
            if (distance != null) {
                val hiddenPrevious = detailed && record.distanceState != DistanceState.visible && record.distanceMiles != null
                val prefix = if (hiddenPrevious) (if (PresenceText.spanish(locale)) "Distancia oculta: " else "Distance hidden: ") else ""
                Text(prefix + distance, color = normal, fontSize = if (detailed) 13.sp else size,
                    lineHeight = if (detailed) 18.sp else 15.sp)
            }
        }
    } else {
        androidx.compose.foundation.layout.FlowRow(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            if (status != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (online) Box(Modifier.size(6.dp).background(green, CircleShape))
                    Text(status, color = if (online) green else normal, fontSize = size,
                        lineHeight = if (compact) 14.sp else 16.sp)
                }
            }
            if (distance != null) {
                Text((if (status != null) "· " else "") + distance, color = normal, fontSize = size,
                    lineHeight = if (compact) 14.sp else 16.sp)
            }
        }
    }
}
