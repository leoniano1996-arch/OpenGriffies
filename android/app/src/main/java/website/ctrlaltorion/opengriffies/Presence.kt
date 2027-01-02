package website.ctrlaltorion.opengriffies

import org.json.JSONObject
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale

enum class DistanceState { unknown, visible, hidden }
enum class PresenceSource { grid, detail, partial }

/** Presence and distance exactly as a service returned them. No distance is derived from coordinates. */
data class Presence(
    val online: Boolean? = null,
    val lastSeen: Long? = null,
    val onlineUntil: Long? = null,
    val distanceState: DistanceState = DistanceState.unknown,
    val distanceMiles: Double? = null,
) {
    val hasStatus: Boolean get() = online != null || lastSeen != null
}

object PresenceParser {
    fun time(value: Any?, depth: Int = 0): Long? {
        if (value == null || value == JSONObject.NULL || depth > 2) return null
        if (value is JSONObject) {
            val inner = value.raw("$" + "date") ?: return null
            return time(if (inner is JSONObject) inner.raw("$" + "numberLong") else inner, depth + 1)
        }
        val number: Double? = when (value) {
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull()
            else -> return null
        }
        if (number != null) {
            if (!number.isFinite() || number <= 0) return null
            val ms = when {
                number < 10_000_000_000.0 -> number * 1000
                number >= 10_000_000_000_000_000.0 -> number / 1_000_000
                number >= 10_000_000_000_000.0 -> number / 1000
                else -> number
            }
            return ms.toLong().takeIf { it > 0 && it < 253_402_300_000_000L }
        }
        val text = (value as String).trim()
        if (text.isEmpty()) return null
        return try {
            OffsetDateTime.parse(text).toInstant().toEpochMilli()
        } catch (_: Exception) {
            try {
                LocalDateTime.parse(text.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun flag(value: Any?): Boolean? = when (value) {
        is Boolean -> value
        is Number -> when (value.toDouble()) { 1.0 -> true; 0.0 -> false; else -> null }
        is String -> when (value.trim().lowercase(Locale.ROOT)) {
            "true", "1", "online", "live" -> true
            "false", "0", "offline" -> false
            else -> null
        }
        else -> null
    }

    private fun firstTime(layers: List<JSONObject>, keys: List<String>): Long? {
        for (key in keys) for (layer in layers) time(layer.raw(key))?.let { return it }
        return null
    }

    private fun explicitOnline(layers: List<JSONObject>): Boolean? {
        for (key in listOf("isLive", "isOnline", "online", "onlineStatus")) {
            for (layer in layers) flag(layer.raw(key))?.let { return it }
        }
        return null
    }

    private fun hidden(layers: List<JSONObject>): Boolean = layers.any { layer ->
        flag(layer.raw("showDistance")) == false ||
            flag(layer.raw("hideDistance")) == true ||
            flag(layer.raw("distanceHidden")) == true ||
            flag(layer.raw("isDistanceHidden")) == true ||
            flag(layer.raw("hideLocation")) == true
    }

    private fun distance(base: Presence, layers: List<JSONObject>, grindr: Boolean, kind: PresenceSource, extraHidden: Boolean = false): Presence {
        val keys = if (grindr) listOf("distanceMeters", "distanceMetres", "distance") else listOf("distance", "distanceInMiles")
        if (extraHidden || hidden(layers)) return base.copy(distanceState = DistanceState.hidden, distanceMiles = null)
        for (key in keys) {
            for (layer in layers) {
                val n = JSONValue.number(layer.raw(key)) ?: continue
                if (!n.isFinite()) continue
                if (n < 0) return base.copy(distanceState = DistanceState.hidden)
                val miles = if (grindr) {
                    if (n > 20_000_000) continue
                    Math.round(n / 1609.344 * 10) / 10.0
                } else {
                    if (n > 20000) continue
                    Math.round(n * 10) / 10.0
                }
                return base.copy(distanceState = DistanceState.visible, distanceMiles = miles)
            }
        }
        val supplied = layers.any { layer -> keys.any { layer.has(it) } }
        // Sniffies profile details commonly omit distance; keep the last nearby value then.
        val authoritative = kind == PresenceSource.grid || (kind == PresenceSource.detail && grindr)
        return if (supplied || authoritative) base.copy(distanceState = DistanceState.hidden) else base
    }

    fun grindr(
        person: JSONObject,
        kind: PresenceSource = PresenceSource.detail,
        wrapper: JSONObject? = null,
        now: Long = System.currentTimeMillis(),
        filteredOnline: Boolean = false,
    ): Presence {
        val layers = listOfNotNull(person, person.obj("profile"))
        val statusLayers = if (wrapper != null) layers + wrapper else layers
        val until = firstTime(statusLayers, listOf("onlineUntil"))
        val last = firstTime(statusLayers, listOf("lastOnline", "seen", "lastSeen"))
        val online = when {
            until != null -> until > now
            else -> explicitOnline(statusLayers) ?: if (filteredOnline) true else if (last != null || statusLayers.any { it.has("onlineUntil") }) false else null
        }
        return distance(Presence(online = online, lastSeen = last, onlineUntil = until), layers, true, kind)
    }

    /** The Sniffies website marks a visitor live when connectUpdateTime is newer than disconnectTime. */
    fun sniffies(
        node: JSONObject,
        kind: PresenceSource = PresenceSource.partial,
        outer: JSONObject? = null,
    ): Presence {
        val wrapped = node.obj("user") ?: node.obj("visitor") ?: node
        val data = wrapped.obj("data")
        val person = data ?: wrapped
        val layers = unique(listOfNotNull(
            data, wrapped, person.obj("profile"), outer, node,
        ))
        val connected = firstTime(layers, listOf("connectUpdateTime", "connectedUpdateTime"))
        val disconnected = firstTime(layers, listOf("disconnectTime"))
        val alternative = firstTime(layers, listOf("lastActive", "lastSeen", "lastOnline", "lastActivity"))
        val online: Boolean?
        val last: Long?
        if (connected != null) {
            online = disconnected == null || connected > disconnected
            last = listOfNotNull(connected, disconnected).maxOrNull()
        } else if (disconnected != null) {
            online = false
            last = disconnected
        } else {
            online = explicitOnline(layers) ?: if (alternative != null) false else null
            last = alternative
        }
        val distanceLayers = unique(listOfNotNull(outer, node, wrapped, data, person.obj("profile"), person.obj("options")))
        // A visitor who stopped broadcasting no longer shares a current location.
        val notBroadcasting = flag(person.raw("isBroadcasting")) == false
        return distance(Presence(online = online, lastSeen = last), distanceLayers, false, kind, notBroadcasting)
    }

    private fun unique(list: List<JSONObject>): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        for (item in list) if (out.none { it === item }) out.add(item)
        return out
    }
}

/** Merged state across Nearby, inbox, conversations and profile details. */
data class PresenceRecord(
    val online: Boolean? = null,
    val lastSeen: Long? = null,
    val onlineUntil: Long? = null,
    val statusAt: Long? = null,
    val distanceState: DistanceState = DistanceState.unknown,
    /** Last distance received while the service shared it. */
    val distanceMiles: Double? = null,
    val distanceAt: Long? = null,
) {
    fun isOnline(now: Long = System.currentTimeMillis()): Boolean =
        online == true && (onlineUntil == null || onlineUntil > now)

    fun merge(next: Presence, now: Long = System.currentTimeMillis()): PresenceRecord {
        var out = this
        if (next.hasStatus) {
            out = out.copy(
                online = next.online,
                lastSeen = next.lastSeen ?: lastSeen,
                onlineUntil = next.onlineUntil,
                statusAt = now,
            )
        }
        return when (next.distanceState) {
            DistanceState.visible -> out.copy(distanceState = DistanceState.visible, distanceMiles = next.distanceMiles, distanceAt = now)
            DistanceState.hidden -> out.copy(distanceState = DistanceState.hidden)
            DistanceState.unknown -> out
        }
    }

    fun distanceJson(): JSONObject? {
        if (distanceMiles == null) return null
        return JSONObject().put("miles", distanceMiles).put("at", distanceAt ?: 0L)
    }

    companion object {
        fun historical(miles: Double?, at: Long?): PresenceRecord =
            if (miles != null && miles >= 0 && miles.isFinite()) {
                PresenceRecord(distanceState = DistanceState.hidden, distanceMiles = miles, distanceAt = at?.takeIf { it > 0 })
            } else PresenceRecord()

        fun restore(o: JSONObject): PresenceRecord =
            historical(JSONValue.number(o.raw("miles")), JSONValue.number(o.raw("at"))?.toLong())
    }
}
