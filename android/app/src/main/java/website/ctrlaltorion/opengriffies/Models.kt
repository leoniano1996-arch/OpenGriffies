package website.ctrlaltorion.opengriffies

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class Source(val label: String) {
    sniffies("Sniffies"),
    grindr("Grindr");
}

/** Body, position and tribe as the desktop app's shared slugs, so one filter fits both networks. */
data class Traits(
    val heightCm: Int? = null,
    val weightKg: Double? = null,
    val body: String? = null,
    val position: String? = null,
    val tribes: List<String> = emptyList(),
)

enum class FilterKey { age, height, weight, bodies, positions, tribes }

object Choices {
    data class Choice(val id: Int, val slug: String, val label: String)

    val bodies = listOf(
        Choice(5, "slim", "Slim"), Choice(2, "average", "Average"), Choice(1, "toned", "Toned"),
        Choice(4, "muscular", "Muscular"), Choice(6, "stocky", "Stocky"), Choice(3, "large", "Large"),
    )
    val positions = listOf(
        Choice(1, "top", "Top"), Choice(5, "vers-top", "Vers top"), Choice(3, "versatile", "Versatile"),
        Choice(4, "vers-bottom", "Vers bottom"), Choice(2, "bottom", "Bottom"), Choice(6, "side", "Side"),
    )
    val tribes = listOf(
        Choice(1, "bear", "Bear"), Choice(2, "clean-cut", "Clean-cut"), Choice(3, "daddy", "Daddy"),
        Choice(4, "discreet", "Discreet"), Choice(5, "geek", "Geek"), Choice(6, "jock", "Jock"),
        Choice(7, "leather", "Leather"), Choice(8, "otter", "Otter"), Choice(9, "poz", "Poz"),
        Choice(10, "rugged", "Rugged"), Choice(11, "trans", "Trans"), Choice(12, "twink", "Twink"),
        Choice(13, "sober", "Sober"),
    )

    fun slug(table: List<Choice>, id: Int): String? = table.firstOrNull { it.id == id }?.slug

    fun ids(table: List<Choice>, slugs: Set<String>): List<Int> =
        table.filter { slugs.contains(it.slug) }.map { it.id }.sorted()

    fun label(table: List<Choice>, slug: String): String = table.firstOrNull { it.slug == slug }?.label ?: slug
}

/** A linked Sniffies login. key is "s1".."s7" for main accounts or "anon" for the anonymous burner. */
data class SniffiesAccountInfo(
    val key: String,
    val email: String,
    val premium: Boolean,
    val isAnon: Boolean = false,
)

/** One person on the grid. */
data class Card(
    val id: String,
    val source: Source,
    val name: String = "",
    val age: Int? = null,
    val distanceMiles: Double? = null,
    val online: Boolean = false,
    val photo: List<String> = emptyList(),
    val blurb: String = "",
    val conversationId: String? = null,
    val unread: Int = 0,
    val traits: Traits = Traits(),
    /** Grindr already applied these filter keys server-side, so a missing value still counts. */
    val serverFiltered: Set<FilterKey> = emptySet(),
    /** Which linked Sniffies account this card belongs to ("s1".."s7" or "anon"). */
    val accountKey: String = "",
    /** Grindr Right Now state: "HOSTING", "NOT_HOSTING" or "NOT_ACTIVE". */
    val rightNow: String? = null,
    val presence: Presence? = null,
)

data class Conversation(
    val conversationId: String,
    val userId: String,
    val source: Source,
    val name: String = "",
    val age: Int? = null,
    val photo: List<String> = emptyList(),
    val online: Boolean = false,
    val unread: Int = 0,
    val preview: String = "",
    val lastAt: Long? = null,
    val mine: Boolean = false,
    /** Which linked account this chat came from. */
    val accountKey: String = "",
    val presence: Presence? = null,
)

data class Message(
    val id: String,
    val text: String? = null,
    val image: List<String> = emptyList(),
    val mine: Boolean = false,
    val at: Long? = null,
    // Opt in only when the server identifies a regular, non-expiring photo.
    val canAppearInPhotoGallery: Boolean = false,
)

data class Thread(val messages: List<Message>, val theirReadId: String? = null, val presence: Presence? = null)

/** Where a chat screen points. A new chat has no conversation id yet. */
data class ChatTarget(
    val conversationId: String?,
    val userId: String,
    val source: Source,
    val title: String,
    val photo: List<String> = emptyList(),
    val sniffiesGeneration: Long? = null,
    /** Which linked Sniffies account sends and reads this chat. */
    val accountKey: String? = null,
)

object Units {
    fun miles(value: Double?): String? {
        if (value == null) return null
        if (value < 0.1) return "< 0.1 mi"
        return if (value < 10) String.format(Locale.US, "%.1f mi", value) else String.format(Locale.US, "%.0f mi", value)
    }

    fun height(cm: Double): String {
        val inches = Math.round(cm / 2.54).toInt()
        return "${inches / 12}′${inches % 12}″"
    }

    fun weight(kg: Double): String = "${Math.round(kg * 2.20462).toInt()} lb"
}

data class StatRow(val label: String, val value: String)

/** One entry in the Grindr "Viewed Me" list. Locked previews have no profile id. */
data class ViewCard(
    val id: String,
    val locked: Boolean,
    val name: String,
    val photo: List<String>,
    val distanceMiles: Double?,
    val online: Boolean,
    val viewedAt: Long?,
    val viewedCount: Int,
    val secret: Boolean,
    val age: Int? = null,
    /** Grindr photo hash, used to match this viewer to a profile already loaded. */
    val photoHash: String? = null,
    /** True when the details came from a grid or chat profile with the same photo. */
    val matched: Boolean = false,
)

data class GrindrViews(
    val total: Int,
    val unlocked: List<ViewCard>,
    val locked: List<ViewCard>,
)

/** One profile saved in the Harem. Photos are local file names in the Harem folder. */
data class HaremProfile(
    val userId: String,
    val source: Source,
    val name: String,
    val age: Int?,
    val distanceMiles: Double?,
    val online: Boolean,
    val blurb: String,
    val stats: List<StatRow>,
    val photos: List<String>,
    val savedAt: Long,
) {
    val id: String get() = "${source.name}:$userId"
}

/** One photo in the shared photo drawer (Sniffies saved chat photos and the Grindr drawer). */
data class DrawerPhoto(
    val id: String,
    val source: Source,
    val urls: List<String>,
    val sniffiesFile: String? = null,
    val grindrMediaId: String? = null,
    val sniffiesGeneration: Long? = null,
)

data class Profile(
    val id: String,
    val source: Source,
    val name: String,
    val age: Int?,
    val distanceMiles: Double?,
    val online: Boolean,
    val photos: List<List<String>>,
    val blurb: String,
    val stats: List<StatRow>,
    val conversationId: String?,
    /** Neighborhood (and city, when known) from the profile's shared location. */
    val neighborhood: String = "",
    /** Shared or approximate coordinates, when the network sends them. */
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Grindr Right Now state: "HOSTING", "NOT_HOSTING" or "NOT_ACTIVE". */
    val rightNow: String? = null,
    val presence: Presence? = null,
)

/** Your own Grindr Right Now post. `postStatus` is ACTIVE, HIDDEN, EXPIRED and so on. */
data class RightNowPost(
    val id: Long,
    val text: String = "",
    val hosting: Boolean = false,
    val postStatus: String = "",
    val expiration: Long? = null,
) {
    val active: Boolean get() = postStatus != "HIDDEN" && postStatus != "EXPIRED"
}

/** What Grindr hands back after a Right Now photo upload. */
data class RightNowMedia(val mediaId: Long, val thumbnailUrl: String)

/** One album another profile shared with you (POST /v3/pressie-albums/feed). */
data class OwnedAlbum(val id: Long, val name: String, val count: Int, val shareable: Boolean) {
    val title: String get() = name.ifBlank { "Untitled album" }
}

enum class AlbumShareExpiry(val label: String) {
    ONE_DAY("24 hours"), ONE_HOUR("1 hour"), TEN_MINUTES("10 minutes"), ONCE("View once"), INDEFINITE("No expiration"),
}

data class SharedAlbum(
    val albumId: Long,
    val name: String = "",
    val viewable: Boolean = true,
    val unseen: Boolean = false,
    val ownerId: Long? = null,
    val ownerName: String = "",
    val ownerPhoto: String? = null,
    val cover: String? = null,
    val imageCount: Int = 0,
    val videoCount: Int = 0,
    val online: Boolean = false,
)

data class AlbumContent(
    val contentId: Long,
    val contentType: String,
    val url: String,
    val thumbUrl: String,
    val isVideo: Boolean = false,
)

/** An album ready to show. `locked` means these are only blurred paywall previews. */
data class AlbumDetail(
    val albumId: Long,
    val name: String = "",
    val profileId: Long? = null,
    val content: List<AlbumContent> = emptyList(),
    val locked: Boolean = false,
)

/** One Sniffies blocked pair: the blocked user id, plus the profile pulled with the anonymous burner. */
data class BlockedPairProfile(
    val userId: String,
    val profile: Profile? = null,
    val error: String? = null,
    /** Which linked account could still load this profile. */
    val accountKey: String? = null,
)

/** Where a profile is, for the map and Get directions screen. */
data class ProfileSpot(
    val name: String,
    val neighborhood: String,
    val distanceMiles: Double?,
    val latitude: Double?,
    val longitude: Double?,
)

/** Reads a neighborhood label and coordinates from a profile's location block. */
object ProfileGeo {
    private fun clean(value: Any?): String = (value as? String)?.trim() ?: ""

    /** First non-empty neighborhood and city as "Neighborhood, City". */
    fun label(hood: List<Any?>, city: List<Any?>, name: List<Any?>): String {
        fun first(list: List<Any?>): String {
            for (item in list) {
                val text = clean(item)
                if (text.isNotEmpty()) return text.take(80)
            }
            return ""
        }
        val h = first(hood)
        val c = first(city)
        if (h.isNotEmpty() && c.isNotEmpty()) {
            return if (h.equals(c, ignoreCase = true)) h else "$h, $c"
        }
        if (h.isNotEmpty()) return h
        if (c.isNotEmpty()) return c
        return first(name)
    }

    /** Coordinates from [lng, lat], lat/lng keys, or a nested location block. */
    fun point(info: JSONObject?): LatLng? {
        if (info == null) return null
        fun valid(lat: Double, lng: Double): LatLng? {
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0 || (lat == 0.0 && lng == 0.0)) return null
            return LatLng(lat, lng)
        }
        fun read(block: JSONObject): LatLng? {
            val arr = block.optJSONArray("coordinates")
            if (arr != null && arr.length() >= 2) {
                val lng = JSONValue.number(arr.opt(0))
                val lat = JSONValue.number(arr.opt(1))
                if (lng != null && lat != null) valid(lat, lng)?.let { return it }
            }
            val lat = JSONValue.number(block.raw("lat") ?: block.raw("latitude"))
            val lng = JSONValue.number(block.raw("lng") ?: block.raw("longitude"))
            if (lat != null && lng != null) valid(lat, lng)?.let { return it }
            return null
        }
        read(info)?.let { return it }
        for (key in listOf("location", "geo", "point")) {
            val nested = info.obj(key) ?: continue
            read(nested)?.let { return it }
        }
        return null
    }
}

/** One post in the Sniffies community chat. */
data class CommunityPost(
    val id: String,
    val author: String,
    val mine: Boolean,
    val body: String,
    val image: List<String>,
    val at: Long?,
    val deleted: Boolean,
    val photo: List<String>,
    val age: Int?,
    val online: Boolean,
    val authorInfo: CommunityAuthor? = null,
)

/** One Sniffies place near you. */
data class Place(
    val id: String,
    val name: String,
    val type: String,
    val distanceMiles: Double?,
    val photo: List<String>,
    val visitors: Int,
    val visits: Int,
    val campus: Boolean,
    val darkroom: Boolean,
    val address: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
)

data class PlacePerson(
    val id: String,
    val photo: List<String>,
    val age: Int?,
    val online: Boolean,
)

/** A Sniffies place with its Place Wall chat and the people checked in. */
data class PlaceDetail(
    val id: String,
    val name: String,
    val type: String,
    val photos: List<List<String>>,
    val address: String,
    val description: String,
    val summary: String,
    val campus: Boolean,
    val darkroom: Boolean,
    val visitors: Int,
    val visits: Int,
    val latitude: Double?,
    val longitude: Double?,
    val people: List<PlacePerson>,
    val messages: List<CommunityPost>,
)

/** A maps link for a place: transit directions on Google Maps, the Android match. */
object Directions {
    fun url(
        name: String,
        address: String,
        latitude: Double?,
        longitude: Double?,
        travelmode: String = "transit",
    ): String {
        val target = if (latitude != null && longitude != null) {
            String.format(Locale.US, "%.6f,%.6f", latitude, longitude)
        } else if (address.isNotEmpty()) address else name
        return "https://www.google.com/maps/dir/?api=1&destination=" + java.net.URLEncoder.encode(target, "UTF-8") + "&travelmode=" + travelmode
    }
}

/** Sniffies profile links: `sniffies.com/profile/<userId>`. */
object ProfileLink {
    fun string(userId: String): String = "sniffies.com/profile/$userId"

    fun userId(text: String): String? {
        val raw = text.trim()
        if (raw.isEmpty()) return null
        val idx = raw.lowercase().indexOf("profile/")
        if (idx >= 0) {
            val rest = raw.substring(idx + "profile/".length)
            val id = rest.takeWhile { it.isLetterOrDigit() }
            return clean(id)
        }
        val candidate = if (raw.contains("://")) raw else "https://$raw"
        try {
            val url = java.net.URL(candidate)
            if (url.host.lowercase().contains("sniffies.com")) {
                val last = url.path.split("/").lastOrNull { it.isNotEmpty() }
                if (last != null) return clean(last)
            }
        } catch (e: Exception) {
            // Not a link: try it as a raw id below.
        }
        return clean(raw)
    }

    private fun clean(value: String): String? {
        val id = value.trim()
        if (id.length !in 6..64 || !id.all { it.isLetterOrDigit() }) return null
        return id
    }
}

data class GridFilters(
    val photoOnly: Boolean = false,
    val onlineOnly: Boolean = false,
    val source: Source? = null,
    val ageMin: Int = 18,
    val ageMax: Int = 99,
    val maxMiles: Double? = null,
    val heightMinCm: Int? = null,
    val heightMaxCm: Int? = null,
    val weightMinKg: Double? = null,
    val weightMaxKg: Double? = null,
    val bodies: Set<String> = emptySet(),
    val positions: Set<String> = emptySet(),
    val tribes: Set<String> = emptySet(),
) {
    val ageActive: Boolean get() = ageMin > 18 || ageMax < 99
    val isActive: Boolean get() = this != GridFilters()

    /** Number of filters in use, for the badge. */
    val count: Int
        get() = listOf(
            photoOnly, onlineOnly, source != null, ageActive, maxMiles != null,
            heightMinCm != null || heightMaxCm != null, weightMinKg != null || weightMaxKg != null,
            bodies.isNotEmpty(), positions.isNotEmpty(), tribes.isNotEmpty(),
        ).count { it }

    /** The part Grindr's grid request can apply. Changing these means fetching Grindr again. */
    var grindrKey: String = ""
        private set

    init {
        grindrKey = key()
    }

    private fun key(): String = listOf(
        if (photoOnly) "p" else "", if (onlineOnly) "o" else "", "$ageMin-$ageMax",
        "${heightMinCm ?: 0}-${heightMaxCm ?: 0}", "${weightMinKg ?: 0}-${weightMaxKg ?: 0}",
        bodies.sorted().joinToString(","), positions.sorted().joinToString(","),
        tribes.sorted().joinToString(","),
    ).joinToString("|")

    /** A copy with the Grindr key refreshed (data class copy does not run init logic). */
    fun withKey(): GridFilters {
        val k = key()
        return copy().also { it.grindrKey = k }
    }

    fun matches(card: Card): Boolean {
        if (source != null && card.source != source) return false
        if (photoOnly && card.photo.isEmpty()) return false
        if (onlineOnly && !card.online) return false
        if (maxMiles != null && (card.distanceMiles ?: Double.POSITIVE_INFINITY) > maxMiles) return false
        val t = card.traits
        if (ageActive && !inRange(card.age?.toDouble(), ageMin.toDouble(), ageMax.toDouble(), FilterKey.age, card)) return false
        if ((heightMinCm != null || heightMaxCm != null) &&
            !inRange(t.heightCm?.toDouble(), heightMinCm?.toDouble(), heightMaxCm?.toDouble(), FilterKey.height, card)
        ) return false
        if ((weightMinKg != null || weightMaxKg != null) &&
            !inRange(t.weightKg, weightMinKg, weightMaxKg, FilterKey.weight, card)
        ) return false
        if (!anyOf(if (t.body != null) listOf(t.body) else emptyList(), bodies, FilterKey.bodies, card)) return false
        if (!anyOf(if (t.position != null) listOf(t.position) else emptyList(), positions, FilterKey.positions, card)) return false
        if (!anyOf(t.tribes, tribes, FilterKey.tribes, card)) return false
        return true
    }

    private fun inRange(value: Double?, lo: Double?, hi: Double?, key: FilterKey, card: Card): Boolean {
        if (value == null) return card.serverFiltered.contains(key)
        if (lo != null && value < lo) return false
        if (hi != null && value > hi) return false
        return true
    }

    private fun anyOf(have: List<String>, wanted: Set<String>, key: FilterKey, card: Card): Boolean {
        if (wanted.isEmpty()) return true
        if (have.isEmpty()) return card.serverFiltered.contains(key)
        return have.any { wanted.contains(it) }
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
            .put("photoOnly", photoOnly)
            .put("onlineOnly", onlineOnly)
            .put("source", source?.name ?: JSONObject.NULL)
            .put("ageMin", ageMin)
            .put("ageMax", ageMax)
            .put("maxMiles", maxMiles ?: JSONObject.NULL)
            .put("heightMinCm", heightMinCm ?: JSONObject.NULL)
            .put("heightMaxCm", heightMaxCm ?: JSONObject.NULL)
            .put("weightMinKg", weightMinKg ?: JSONObject.NULL)
            .put("weightMaxKg", weightMaxKg ?: JSONObject.NULL)
            .put("bodies", JSONArray(bodies.toList()))
            .put("positions", JSONArray(positions.toList()))
            .put("tribes", JSONArray(tribes.toList()))
        return o
    }

    companion object {
        fun fromJson(text: String?): GridFilters {
            if (text.isNullOrEmpty()) return GridFilters()
            return try {
                val o = JSONObject(text)
                fun strings(key: String): Set<String> {
                    val a = o.optJSONArray(key) ?: return emptySet()
                    val out = HashSet<String>()
                    for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotEmpty() }?.let { out.add(it) }
                    return out
                }
                val src = o.str("source")
                GridFilters(
                    photoOnly = o.optBoolean("photoOnly", false),
                    onlineOnly = o.optBoolean("onlineOnly", false),
                    source = Source.entries.firstOrNull { it.name == src },
                    ageMin = o.optInt("ageMin", 18).coerceIn(18, 99),
                    ageMax = o.optInt("ageMax", 99).coerceIn(18, 99),
                    maxMiles = JSONValue.number(o.opt("maxMiles")),
                    heightMinCm = JSONValue.number(o.opt("heightMinCm"))?.toInt(),
                    heightMaxCm = JSONValue.number(o.opt("heightMaxCm"))?.toInt(),
                    weightMinKg = JSONValue.number(o.opt("weightMinKg")),
                    weightMaxKg = JSONValue.number(o.opt("weightMaxKg")),
                    bodies = strings("bodies"),
                    positions = strings("positions"),
                    tribes = strings("tribes"),
                ).withKey()
            } catch (e: Exception) {
                GridFilters()
            }
        }
    }
}

object TraitParsing {
    private val bodyAlias = mapOf(
        "slim" to "slim", "skinny" to "slim", "thin" to "slim",
        "toned" to "toned", "athletic" to "toned", "fit" to "toned",
        "average" to "average",
        "muscular" to "muscular", "muscle" to "muscular",
        "stocky" to "stocky",
        "large" to "large",
    )
    private val positionAlias = mapOf(
        "top" to "top", "bottom" to "bottom", "side" to "side",
        "vers" to "versatile", "versatile" to "versatile",
        "vers top" to "vers-top", "vers-top" to "vers-top", "versatile top" to "vers-top",
        "vers bottom" to "vers-bottom", "vers-bottom" to "vers-bottom", "versatile bottom" to "vers-bottom",
    )
    private val tribeAlias: Map<String, String> = Choices.tribes.associate { it.slug to it.slug } + ("clean cut" to "clean-cut")

    private fun normalize(text: String): String =
        text.lowercase().replace("_", " ").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    private fun choice(value: Any?, aliases: Map<String, String>): String? {
        val raw: String = when (value) {
            is String -> value
            is Number -> if (value.toDouble() % 1.0 == 0.0) value.toInt().toString() else value.toString()
            else -> return null
        }
        val text = normalize(raw.replace("-", " "))
        return aliases[text] ?: aliases[text.replace(" ", "-")]
    }

    private fun labels(value: Any?): List<String> {
        val list: List<Any?> = when (value) {
            is String -> listOf(value)
            is JSONArray -> (0 until value.length()).map { value.opt(it) }
            else -> emptyList()
        }
        val out = ArrayList<String>()
        for (item in list) {
            if (item !is String) continue
            val clean = normalize(item)
            if (clean.isNotEmpty() && !out.contains(clean)) out.add(clean)
        }
        return out
    }

    fun weightKg(value: Any?): Double? {
        var n = JSONValue.bounded(value, 40.0, 400_000.0) ?: return null
        if (n > 400) n /= 1000
        return if (n in 40.0..320.0) Math.round(n * 10) / 10.0 else null
    }

    fun sniffies(person: JSONObject): Traits {
        val extended = person.obj("profile")?.obj("extended") ?: JSONObject()
        val stats = extended.obj("stats") ?: JSONObject()
        val sexuality = extended.obj("sexuality") ?: JSONObject()
        val identity = extended.obj("identity") ?: JSONObject()
        val scene = extended.obj("scene") ?: JSONObject()
        val sources = ArrayList<String>()
        sources += labels(identity.raw("ethnicity"))
        sources += labels(identity.raw("gender"))
        for (key in listOf("hosting", "public", "attraction", "fetishes", "kinks", "action", "interaction")) {
            sources += labels(scene.raw(key))
        }
        sources += labels(sexuality.raw("expression"))
        val tags = ArrayList<String>()
        for (label in sources) {
            val tribe = tribeAlias[label] ?: tribeAlias[label.replace(" ", "-")]
            if (tribe != null && !tags.contains(tribe)) tags.add(tribe)
        }
        return Traits(
            heightCm = JSONValue.bounded(stats.raw("heightInCm"), 120.0, 230.0)?.let { Math.round(it).toInt() },
            weightKg = weightKg(stats.raw("weightInKg")),
            body = choice(stats.raw("body"), bodyAlias),
            position = choice(sexuality.raw("attitude") ?: sexuality.raw("position"), positionAlias),
            tribes = tags,
        )
    }

    private fun slugs(value: Any?, table: List<Choices.Choice>): List<String> {
        val list: List<Any?> = when (value) {
            is JSONArray -> (0 until value.length()).map { value.opt(it) }
            else -> listOf(value)
        }
        val out = ArrayList<String>()
        for (item in list) {
            val n = JSONValue.number(item) ?: continue
            val slug = Choices.slug(table, n.toInt()) ?: continue
            if (!out.contains(slug)) out.add(slug)
        }
        return out
    }

    fun grindr(person: JSONObject): Traits {
        val height = JSONValue.bounded(person.raw("heightCm") ?: person.raw("height"), 120.0, 230.0)
        val tribesRaw = person.optJSONArray("tribes") ?: person.opt("grindrTribes")
        return Traits(
            heightCm = height?.let { Math.round(it).toInt() },
            weightKg = weightKg(person.raw("weightGrams") ?: person.raw("weight")),
            body = slugs(person.raw("bodyType"), Choices.bodies).firstOrNull(),
            position = slugs(person.raw("sexualPosition"), Choices.positions).firstOrNull(),
            tribes = slugs(tribesRaw, Choices.tribes),
        )
    }
}
