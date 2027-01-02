package website.ctrlaltorion.opengriffies

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Which map layer a pin belongs to. */
enum class MapLayer(val key: String) {
    sniffies("sniffies"),
    rightNow("rightnow"),
    places("places");

    companion object {
        fun fromKey(key: String?): MapLayer? = entries.firstOrNull { it.key == key }
    }
}

enum class MapPinKind { sniffiesProfile, rightNowPost, place, group }

/**
 * One pin on the Nearby map. [lat]/[lng] are always the position the service itself returned
 * for its own map (Sniffies `data.location.coordinates`, place/group coordinates, Right Now
 * `lat`/`lon`). Nothing here is derived from distances.
 */
data class MapPin(
    val layer: MapLayer,
    val kind: MapPinKind,
    val source: Source?,
    /** Profile id for people, place/group id for places. */
    val id: String,
    val lat: Double,
    val lng: Double,
    val name: String = "",
    val headline: String = "",
    val age: Int? = null,
    val distanceMiles: Double? = null,
    val online: Boolean? = null,
    val lastSeen: Long? = null,
    val photo: List<String> = emptyList(),
    val rightNowText: String = "",
    val rightNow: Boolean = false,
    val hosting: Boolean = false,
    val accountKey: String = "",
    val detail: String = "",
    val place: Place? = null,
) {
    /** Same-service identity. Grindr ids are stored without the "g:" prefix. */
    val key: String
        get() = when (kind) {
            MapPinKind.place -> "place:$id"
            MapPinKind.group -> "group:$id"
            MapPinKind.sniffiesProfile -> "sniffies:$id"
            MapPinKind.rightNowPost -> if (source == Source.grindr && id.isNotEmpty()) "grindr:$id" else "rightnow:$id"
        }
}

object NearbyMapParser {
    private fun valid(lat: Double?, lng: Double?): Boolean =
        lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)

    private fun flag(value: Any?): Boolean? = when (value) {
        is Boolean -> value
        is String -> when (value.lowercase()) { "true" -> true; "false" -> false; else -> null }
        else -> null
    }

    /** [lng, lat] arrays, as Sniffies stores GeoJSON points. */
    private fun lngLat(array: JSONArray?): LatLng? {
        if (array == null || array.length() < 2) return null
        val lng = JSONValue.number(array.opt(0)) ?: return null
        val lat = JSONValue.number(array.opt(1)) ?: return null
        return if (valid(lat, lng)) LatLng(lat, lng) else null
    }

    private fun milesBetween(a: LatLng?, lat: Double, lng: Double): Double? {
        if (a == null) return null
        val r = 3958.8
        val dLat = Math.toRadians(lat - a.lat)
        val dLng = Math.toRadians(lng - a.lng)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(lat)) * sin(dLng / 2) * sin(dLng / 2)
        return Math.round(2 * r * asin(sqrt(h)) * 10) / 10.0
    }

    /**
     * Sniffies map profiles from POST /api/post-authentication (`nearbyVisitors.visitors`).
     * The website draws each marker at `user.data.location.coordinates` ([lng, lat]) and only
     * shows users that are broadcasting, not hidden and not suspended
     * (userCanBeDisplayedOnMap). Profiles without coordinates are left out.
     */
    fun sniffiesProfiles(feed: JSONObject, accountKey: String = ""): List<MapPin> {
        val out = ArrayList<MapPin>()
        for (raw in feed.obj("nearbyVisitors")?.objs("visitors") ?: emptyList()) {
            val userId = raw.str("_id") ?: continue
            if (!IDs.isSniffies(userId)) continue
            val person = raw.obj("data") ?: continue
            if (person.opt("isSuspended") == true || person.opt("isHidden") == true) continue
            if (flag(person.raw("isBroadcasting")) == false) continue
            val point = lngLat(person.obj("location")?.optJSONArray("coordinates")) ?: continue
            val profile = person.obj("profile") ?: JSONObject()
            var blurb = profile.str("blurb") ?: ""
            if (profile.str("blurbClassification") == "NSFW") blurb = ""
            val presence = PresenceParser.sniffies(raw, PresenceSource.grid)
            out.add(
                MapPin(
                    layer = MapLayer.sniffies,
                    kind = MapPinKind.sniffiesProfile,
                    source = Source.sniffies,
                    id = userId,
                    lat = point.lat,
                    lng = point.lng,
                    headline = blurb.trim().take(160),
                    age = JSONValue.age(profile.obj("extended")?.obj("stats")?.raw("age")),
                    distanceMiles = presence.distanceMiles,
                    online = presence.online,
                    lastSeen = presence.lastSeen,
                    photo = SniffiesClient.primaryPhoto(userId, profile.objs("images")),
                    accountKey = accountKey,
                ),
            )
        }
        return out
    }

    /** Sniffies places (cruising spots) from the same feed, at their own map coordinates. */
    fun sniffiesPlaces(feed: JSONObject, center: LatLng? = null): List<MapPin> {
        val out = ArrayList<MapPin>()
        val block = feed.obj("places") ?: return out
        val counts = HashMap<String, Int>()
        for (visit in block.objs("activeVisits")) {
            val pid = visit.str("placeId") ?: continue
            counts[pid] = (counts[pid] ?: 0) + 1
        }
        for (raw in block.objs("places")) {
            val id = raw.str("_id") ?: raw.str("id") ?: continue
            if (!IDs.isSniffies(id)) continue
            val info = raw.obj("data") ?: JSONObject()
            val point = lngLat(info.obj("location")?.optJSONArray("coordinates"))
                ?: lngLat(raw.obj("location")?.optJSONArray("coordinates"))
                ?: continue
            val name = (info.str("name") ?: "").trim().ifEmpty { "Place" }.take(80)
            val photo = info.objs("images")
                .filter { it.str("classification") in listOf(null, "SFW", "NA") }
                .mapNotNull { it.str("path") }
                .firstOrNull()
            val visitors = counts[id] ?: 0
            out.add(
                MapPin(
                    layer = MapLayer.places,
                    kind = MapPinKind.place,
                    source = Source.sniffies,
                    id = id,
                    lat = point.lat,
                    lng = point.lng,
                    name = name,
                    distanceMiles = JSONValue.bounded(raw.raw("distance"), 0.0, 19999.999)?.let { Math.round(it * 10) / 10.0 }
                        ?: milesBetween(center, point.lat, point.lng),
                    photo = photo?.let { placePhoto(it) } ?: emptyList(),
                    detail = visitors.toString(),
                    place = Place(
                        id = id,
                        name = name,
                        type = "",
                        distanceMiles = null,
                        photo = emptyList(),
                        visitors = visitors,
                        visits = 0,
                        campus = info.opt("isCampus") == true,
                        darkroom = info.opt("hasDarkroom") == true,
                        latitude = point.lat,
                        longitude = point.lng,
                    ),
                ),
            )
        }
        return out
    }

    private fun placePhoto(path: String): List<String> {
        val clean = path.trim()
        if (clean.isEmpty() || clean.contains("..")) return emptyList()
        return listOf(if (clean.startsWith("https://")) clean else "https://place.sniffiesassets.com/" + clean.trimStart('/'))
    }

    /** Sniffies groups (events) from the same feed, at `detailsPublic.coordinates` ([lng, lat]). */
    fun sniffiesGroups(feed: JSONObject, center: LatLng? = null, now: Long = System.currentTimeMillis()): List<MapPin> {
        val out = ArrayList<MapPin>()
        val list = when (val g = feed.raw("groups")) {
            is JSONArray -> (0 until g.length()).mapNotNull { g.optJSONObject(it) }
            is JSONObject -> g.objs("groups")
            else -> emptyList()
        }
        for (raw in list) {
            val id = raw.str("_id") ?: raw.str("id") ?: continue
            if (raw.opt("isCanceled") == true) continue
            val details = raw.obj("detailsPublic") ?: continue
            val point = lngLat(details.optJSONArray("coordinates")) ?: continue
            val end = PresenceParser.time(details.raw("end"))
            if (end != null && end < now) continue
            val name = (details.str("name") ?: details.str("title") ?: "").trim().take(80)
            out.add(
                MapPin(
                    layer = MapLayer.places,
                    kind = MapPinKind.group,
                    source = Source.sniffies,
                    id = id,
                    lat = point.lat,
                    lng = point.lng,
                    name = name.ifEmpty { "Event" },
                    headline = (details.str("description") ?: "").trim().take(200),
                    distanceMiles = milesBetween(center, point.lat, point.lng),
                    detail = raw.objs("attendees").size.toString(),
                ),
            )
        }
        return out
    }

    /**
     * Grindr Right Now feed (GET /v4/rightnow/feed). Each post carries the `lat`/`lon` Grindr
     * shows for it; posts without them (for example your own active post, or authors who do
     * not share a map position) are left out. Discreet posts have no profile id.
     */
    fun rightNowPosts(feed: JSONObject, now: Long = System.currentTimeMillis()): List<MapPin> {
        val out = ArrayList<MapPin>()
        for (item in feed.objs("items")) {
            val type = item.str("type") ?: continue
            if (type !in setOf("right_now_post_v3", "locked_post_v1", "discreet_right_now_post_v1", "discreet_locked_post_v1")) continue
            val data = item.obj("data") ?: continue
            val lat = JSONValue.number(data.raw("lat"))
            val lon = JSONValue.number(data.raw("lon") ?: data.raw("lng"))
            if (!valid(lat, lon)) continue
            val expiration = JSONValue.number(data.raw("expiration"))?.toLong()
            if (expiration != null && expiration in 1 until now) continue
            val postId = data.digits("id") ?: continue
            val profileId = data.digits("profileId") ?: ""
            val meters = JSONValue.bounded(data.raw("distance"), 0.0, 20_000_000.0)
            val media = data.objs("media").firstOrNull()?.obj("data")
            val thumb = media?.str("thumbnailUrl")?.takeIf { it.startsWith("https://") }
            val onlineUntil = JSONValue.number(data.raw("onlineUntil"))?.toLong()
            out.add(
                MapPin(
                    layer = MapLayer.rightNow,
                    kind = MapPinKind.rightNowPost,
                    source = Source.grindr,
                    id = profileId.ifEmpty { "post:$postId" },
                    lat = lat!!,
                    lng = lon!!,
                    name = (data.str("displayName") ?: "").trim().take(40),
                    distanceMiles = meters?.let { Math.round(it / 1609.344 * 10) / 10.0 },
                    online = onlineUntil?.let { it > now },
                    photo = listOfNotNull(thumb),
                    rightNowText = (data.str("text") ?: "").trim().take(300),
                    rightNow = true,
                    hosting = data.opt("hosting") == true,
                    detail = postId,
                ),
            )
        }
        return out
    }
}

object NearbyMapMerge {
    /**
     * One pin per (service, profileId). Later lists fill gaps in earlier ones but never move a
     * pin. A Grindr profile already loaded in Nearby is merged into that person's Right Now pin
     * (photo, age, name, presence). Grindr and Sniffies profiles are never merged.
     */
    fun merge(pins: List<MapPin>, grindrCards: List<Card> = emptyList()): List<MapPin> {
        val byKey = LinkedHashMap<String, MapPin>()
        for (pin in pins) {
            val old = byKey[pin.key]
            byKey[pin.key] = if (old == null) pin else combine(old, pin)
        }
        val cards = grindrCards.filter { it.source == Source.grindr }.associateBy { it.id.removePrefix("g:") }
        return byKey.values.map { pin ->
            if (pin.kind != MapPinKind.rightNowPost || pin.source != Source.grindr) return@map pin
            val card = cards[pin.id] ?: return@map pin
            pin.copy(
                name = pin.name.ifEmpty { card.name },
                age = pin.age ?: card.age,
                photo = card.photo.ifEmpty { pin.photo },
                online = card.presence?.online ?: pin.online ?: card.online,
                lastSeen = card.presence?.lastSeen ?: pin.lastSeen,
                distanceMiles = pin.distanceMiles ?: card.distanceMiles,
                headline = pin.headline.ifEmpty { card.blurb.take(160) },
                accountKey = "grindr",
            )
        }
    }

    private fun combine(a: MapPin, b: MapPin): MapPin = a.copy(
        name = a.name.ifEmpty { b.name },
        headline = a.headline.ifEmpty { b.headline },
        age = a.age ?: b.age,
        distanceMiles = a.distanceMiles ?: b.distanceMiles,
        online = a.online ?: b.online,
        lastSeen = a.lastSeen ?: b.lastSeen,
        photo = a.photo.ifEmpty { b.photo },
        rightNowText = a.rightNowText.ifEmpty { b.rightNowText },
        rightNow = a.rightNow || b.rightNow,
        hosting = a.hosting || b.hosting,
        accountKey = a.accountKey.ifEmpty { b.accountKey },
    )
}

/** Rate limits and backoff for map refreshes. */
class MapRefreshGate(
    private val minGapMs: Long,
    private val maxBackoffMs: Long = 10 * 60_000L,
) {
    var lastStart = 0L
        private set
    var failures = 0
        private set
    private var blockedUntil = 0L

    fun allowed(now: Long, manual: Boolean = false): Boolean {
        if (now < blockedUntil) return false
        val gap = if (manual) minOf(minGapMs, 10_000L) else minGapMs
        return lastStart == 0L || now - lastStart >= gap
    }

    fun started(now: Long) {
        lastStart = now
    }

    fun succeeded() {
        failures = 0
        blockedUntil = 0L
    }

    fun failed(now: Long) {
        failures += 1
        val wait = minOf(maxBackoffMs, 30_000L shl minOf(failures - 1, 10))
        blockedUntil = now + wait
    }

    fun blockedFor(now: Long): Long = (blockedUntil - now).coerceAtLeast(0L)
}

/** True when the visible map moved outside the area loaded around [loaded]. */
fun mapMovedBeyond(loaded: LatLng?, loadedRadiusMiles: Double, center: LatLng, visibleRadiusMiles: Double): Boolean {
    if (loaded == null) return true
    val r = 3958.8
    val dLat = Math.toRadians(center.lat - loaded.lat)
    val dLng = Math.toRadians(center.lng - loaded.lng)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(loaded.lat)) * cos(Math.toRadians(center.lat)) * sin(dLng / 2) * sin(dLng / 2)
    val moved = 2 * r * asin(sqrt(h))
    // Panned more than a third of the loaded radius, or zoomed out well past it.
    return moved > maxOf(0.5, loadedRadiusMiles / 3) || visibleRadiusMiles > loadedRadiusMiles * 1.6
}
