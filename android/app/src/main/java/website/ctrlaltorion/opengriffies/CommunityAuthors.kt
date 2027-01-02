package website.ctrlaltorion.opengriffies

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.WeakHashMap
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Public author details shown directly in the Community list. */
data class CommunityAuthor(
    val name: String = "",
    val photo: List<String> = emptyList(),
    val age: Int? = null,
    val distanceMiles: Double? = null,
    val online: Boolean = false,
    val blurb: String = "",
    val distanceHidden: Boolean = false,
    val unavailable: Boolean = false,
    val headline: String = "",
    val chips: List<String> = emptyList(),
    val lastSeen: Long? = null,
    val statusKnown: Boolean = false,
    val photoKnown: Boolean = true,
    val photoExplicit: Boolean = false,
)

internal object CommunityAuthorParser {
    private fun flagged(value: Any?): Boolean =
        value == true || (value is Number && value.toInt() == 1) ||
            (value is String && (value.equals("true", true) || value == "1"))

    private fun disabled(value: Any?): Boolean =
        value == false || (value is Number && value.toInt() == 0) ||
            (value is String && (value.equals("false", true) || value == "0"))

    fun hiddenDistance(layers: List<JSONObject>): Boolean = layers.any { layer ->
        disabled(layer.raw("showDistance")) ||
            listOf("hideDistance", "distanceHidden", "isDistanceHidden", "hideLocation").any { flagged(layer.raw(it)) } ||
            disabled(layer.raw("isBroadcasting"))
    }

    fun between(a: LatLng?, b: LatLng?): Double? {
        if (a == null || b == null) return null
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLng / 2).pow(2)
        val miles = 3958.8 * 2 * asin(sqrt(h.coerceIn(0.0, 1.0)))
        return Math.round(miles * 10) / 10.0
    }

    private fun explicitDistance(layers: List<JSONObject>): Pair<Boolean, Double?> {
        for (layer in layers) {
            for (key in listOf("distance", "distanceInMiles")) {
                val raw = layer.raw(key) ?: continue
                val n = JSONValue.number(raw) ?: continue
                if (!n.isFinite()) continue
                if (n < 0) return true to null
                if (n <= 20000) return false to Math.round(n * 10) / 10.0
            }
        }
        return false to null
    }

    fun photos(id: String, profile: JSONObject): List<String> {
        val gated = (profile.objs("gatedImages") + profile.objs("images").filter { it.opt("gated") == true })
            .mapNotNull { it.str("path") }.toSet()
        val images = ArrayList<JSONObject>()
        for (image in profile.objs("images")) {
            val rawPath = image.str("path") ?: continue
            if (rawPath in gated) continue
            val prefix = "https://profile.sniffiesassets.com/$id/"
            val path = rawPath.removePrefix(prefix)
            val copy = JSONObject(image.toString()).put("path", path)
            image.str("classification")?.let { copy.put("classification", it.trim().uppercase(Locale.US)) }
            images.add(copy)
        }
        var urls = SniffiesClient.primaryPhoto(id, images)
        // Some partial profiles carry only profile.photo. Use it when no image
        // list contradicts it, and never when that photo is gated or explicit.
        if (urls.isEmpty() && profile.str("photo") != null) {
            val prefix = "https://profile.sniffiesassets.com/$id/"
            val legacy = profile.str("photo")!!.removePrefix(prefix)
            val matches = profile.objs("images").filter { it.str("path")?.removePrefix(prefix) == legacy }
            val classification = profile.str("photoClassification")?.uppercase(Locale.US)
            val safeClassification = classification == null || classification in listOf("SFW", "NA")
            if (legacy !in gated && matches.isEmpty() && !profile.has("images") && safeClassification &&
                IDs.isFileName(legacy) &&
                listOf(".jpg", ".jpeg", ".png", ".webp", ".gif").any { legacy.lowercase(Locale.US).endsWith(it) }
            ) {
                urls = SniffiesClient.photoURLs(id, legacy)
            }
        }
        val first = urls.firstOrNull() ?: return emptyList()
        val dot = first.lastIndexOf('.')
        val thumb = if (dot > first.lastIndexOf('/')) first.substring(0, dot) + "-thumb" + first.substring(dot) else null
        return (urls + listOfNotNull(thumb)).distinct()
    }

    private fun name(layers: List<JSONObject>): String {
        for (layer in layers) {
            for (key in listOf("displayName", "nickname", "name", "username")) {
                val value = layer.str(key)?.trim().orEmpty()
                if (value.isNotEmpty() && !value.contains('@')) return value.take(60)
            }
        }
        return ""
    }

    fun user(id: String, raw: JSONObject, home: LatLng?): CommunityAuthor {
        val node = raw.obj("user") ?: raw.obj("visitor") ?: raw
        val person = node.obj("data") ?: node
        val profile = person.obj("profile") ?: person.obj("publicProfile") ?: JSONObject()
        recordDebug(raw)
        if (flagged(person.raw("isSuspended")) || flagged(person.raw("isHidden"))) {
            return CommunityAuthor(distanceHidden = true, unavailable = true)
        }
        val layers = listOfNotNull(node, person, profile, person.obj("options"), raw.takeIf { it !== node })
        val (negative, explicit) = explicitDistance(listOf(node, person, raw).distinct())
        val hidden = negative || hiddenDistance(layers)
        // The Sniffies website uses the location the server shares for this visitor.
        val location = ProfileGeo.point(person.obj("location")) ?: ProfileGeo.point(profile.obj("location"))
        val distance = if (hidden) null else explicit ?: between(home, location)
        val textHidden = profile.str("blurbClassification")?.equals("NSFW", ignoreCase = true) == true
        val blurb = if (textHidden) "" else (
            listOf("blurb", "bio", "about", "aboutMe", "description").firstNotNullOfOrNull {
                profile.str(it)?.trim()?.takeIf { text -> text.isNotEmpty() }
            } ?: ""
        ).trim()
        val headline = if (textHidden || profile.str("headlineClassification")?.equals("NSFW", true) == true) "" else
            listOfNotNull(profile.str("headline"), person.str("headline"))
                .firstOrNull { it.isNotBlank() }?.replace('\n', ' ')?.trim()?.take(80).orEmpty()
        val presence = PresenceParser.sniffies(raw, PresenceSource.partial)
        val online = SniffiesClient.online(person) ||
            flagged(person.raw("isLive")) || flagged(person.raw("isOnline"))
        return CommunityAuthor(
            name = name(listOf(profile, person)),
            photo = photos(id, profile),
            age = JSONValue.age(profile.obj("extended")?.obj("stats")?.raw("age"))
                ?: JSONValue.age(profile.raw("age")),
            distanceMiles = distance,
            online = online,
            blurb = blurb.replace('\n', ' ').take(160),
            distanceHidden = hidden,
            headline = headline,
            chips = CommunityDetails.chips(if (person.has("profile")) person else JSONObject(person.toString()).put("profile", profile)),
            lastSeen = presence.lastSeen,
            statusKnown = presence.online != null || flagged(person.raw("isLive")) || flagged(person.raw("isOnline")),
            photoKnown = profile.has("images") || profile.has("photo"),
            photoExplicit = profile.has("images") && photos(id, profile).isEmpty() &&
                (profile.objs("images").isNotEmpty() || profile.objs("gatedImages").isNotEmpty()),
        )
    }

    @Volatile
    var debugLogging: Boolean = false
    private val loggedFields = HashSet<String>()

    private fun recordDebug(raw: JSONObject) {
        if (!debugLogging) return
        synchronized(loggedFields) {
            val fresh = CommunityDetails.fields(listOf(raw)).filter { loggedFields.add(it) }
            if (fresh.isNotEmpty()) {
                android.util.Log.d("CommunityAuthors", "Profile fields returned: " + fresh.joinToString(", "))
            }
        }
    }

    fun users(data: JSONObject): Map<String, JSONObject> {
        val out = LinkedHashMap<String, JSONObject>()
        for (key in listOf("partialUsers", "partialVisitorData", "users", "authors")) {
            for (entry in data.objs(key)) {
                val id = entry.str("_id") ?: entry.str("id") ?: continue
                if (IDs.isSniffies(id)) out[id] = entry
            }
        }
        return out
    }

    fun inline(msg: JSONObject, id: String, users: Map<String, JSONObject>, home: LatLng?): CommunityAuthor? {
        val embedded = listOfNotNull(
            msg.obj("partialUser"), msg.obj("authorData"), msg.obj("authorProfile"),
            msg.obj("user"), msg.obj("author"), users[id],
        ).firstOrNull { node ->
            val nodeId = node.str("_id") ?: node.str("id")
            nodeId == null || nodeId == id
        }
        var author = embedded?.let { user(id, it, home) }
        if (author?.unavailable == true) return author
        val authorName = listOf("authorName", "authorDisplayName").firstNotNullOfOrNull { key ->
            msg.str(key)?.trim()?.takeIf { it.isNotEmpty() && !it.contains('@') }?.take(60)
        }
        val (negative, explicit) = explicitDistance(listOf(msg))
        val hidden = negative || hiddenDistance(listOf(msg)) || author?.distanceHidden == true
        val distance = if (hidden) null else explicit
            ?: author?.distanceMiles
        if (author == null && (authorName != null || distance != null || hidden)) author = CommunityAuthor()
        return author?.copy(
            name = authorName ?: author.name,
            distanceMiles = if (hidden) null else distance,
            distanceHidden = hidden,
        )
    }

    fun batch(body: String): List<JSONObject> {
        val text = body.trim()
        val array = if (text.startsWith("[")) {
            JSONArray(text)
        } else {
            val obj = JSONObject(text)
            listOf("partialUsers", "partialVisitorData", "users", "data")
                .firstNotNullOfOrNull { obj.optJSONArray(it) }
                ?: throw ApiError(502, "Sniffies returned unreadable community profiles.")
        }
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }
}

/** Serial, rate-limited, in-memory cache. Used from the main thread. */
internal class CommunityAuthorCache(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val spacingMs: Long = 800L,
) {
    private data class Entry(val author: CommunityAuthor?, val expires: Long)

    private var entries by mutableStateOf<Map<String, Entry>>(emptyMap())
    private val mutex = Mutex()
    private var lastRequest: Long? = null
    private var blockedUntil = 0L
    private var epoch = 0L
    private val recentRequests = ArrayDeque<Long>()

    fun get(id: String): CommunityAuthor? = entries[id]?.author
    fun hasResult(id: String): Boolean = entries[id]?.author != null

    private val enriched = LinkedHashMap<String, Long>()

    suspend fun enrich(
        ids: List<String>,
        valid: () -> Boolean,
        fetch: suspend (String, suspend () -> Unit) -> CommunityAuthor?,
    ) {
        mutex.withLock {
            val start = epoch
            fun active() = start == epoch && valid()
            for (id in ids.distinct()) {
                if (!active() || clock() < blockedUntil) return
                val current = entries[id]?.author ?: continue
                if (!CommunityDetails.needsFull(current)) continue
                val attempted = enriched[id]
                if (attempted != null && clock() - attempted < 30 * 60_000L) continue
                enriched.remove(id)
                enriched[id] = clock()
                while (enriched.size > 300) enriched.remove(enriched.keys.first())
                try {
                    val full = fetch(id) {
                        if (!active()) throw CancellationException("Community session changed.")
                        pace()
                        if (!active()) throw CancellationException("Community session changed.")
                    }
                    if (!active()) return
                    if (full != null) {
                        val entry = entries[id] ?: continue
                        val next = LinkedHashMap(entries)
                        next[id] = entry.copy(author = CommunityDetails.merge(entry.author ?: current, full))
                        entries = next
                    }
                } catch (e: CancellationException) {
                    enriched.remove(id)
                    throw e
                } catch (e: Exception) {
                    if (!active()) return
                    val status = (e as? ApiError)?.status
                    if (status == 429 || status == 401 || status == 403 || status == 502 || status == 0) {
                        blockedUntil = clock() + 120_000L
                        return
                    }
                }
            }
        }
    }

    fun restoreFull(id: String): CommunityAuthor? = fullResults[id]?.let {
        if (clock() - it.first < 30 * 60_000L) it.second else null
    }

    fun rememberFull(id: String, author: CommunityAuthor) {
        fullResults.remove(id)
        fullResults[id] = clock() to author
        while (fullResults.size > 300) fullResults.remove(fullResults.keys.first())
    }

    private val fullResults = LinkedHashMap<String, Pair<Long, CommunityAuthor>>()

    fun clear() {
        epoch++
        entries = emptyMap()
        enriched.clear()
        fullResults.clear()
        blockedUntil = 0L
    }

    private fun put(id: String, author: CommunityAuthor?, ttl: Long) {
        val next = LinkedHashMap(entries)
        val previous = next.remove(id)
        // Keep the last good details on a transient failure.
        next[id] = Entry(author ?: previous?.author, clock() + ttl)
        while (next.size > 300) next.remove(next.keys.first())
        entries = next
    }

    suspend fun pace() {
        while (true) {
            val now = clock()
            while (recentRequests.isNotEmpty() && now - recentRequests.first() >= 60_000L) recentRequests.removeFirst()
            val spacing = lastRequest?.let { it + spacingMs - now } ?: 0L
            val window = if (recentRequests.size >= 20) recentRequests.first() + 60_000L - now else 0L
            val wait = maxOf(spacing, window)
            if (wait <= 0) break
            delay(wait)
        }
        val now = clock()
        lastRequest = now
        recentRequests.addLast(now)
    }

    suspend fun load(
        ids: List<String>,
        valid: () -> Boolean = { true },
        fetch: suspend (List<String>, suspend () -> Unit) -> Map<String, CommunityAuthor>,
    ) {
        mutex.withLock {
            val start = epoch
            fun active() = start == epoch && valid()
            val now = clock()
            val pending = ids.distinct().filter { id ->
                IDs.isSniffies(id) && (entries[id]?.expires ?: Long.MIN_VALUE) <= now
            }
            for (batch in pending.chunked(40)) {
                if (!active() || clock() < blockedUntil) return
                try {
                    val found = fetch(batch) {
                        if (!active()) throw CancellationException("Community session changed.")
                        pace()
                        if (!active()) throw CancellationException("Community session changed.")
                    }
                    if (!active()) return
                    for (id in batch) {
                        val author = found[id]
                        if (author != null) {
                            // A successful lookup replaces the old profile completely.
                            val next = LinkedHashMap(entries)
                            next.remove(id)
                            entries = next
                            put(id, author, 5 * 60_000L)
                        } else {
                            val next = LinkedHashMap(entries)
                            next.remove(id)
                            entries = next
                            put(id, null, 2 * 60_000L)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!active()) return
                    for (id in batch) put(id, null, 60_000L)
                    val status = (e as? ApiError)?.status
                    if (status == 429 || status == 401 || status == 403) {
                        blockedUntil = clock() + if (status == 429) 120_000L else 180_000L
                        return
                    }
                    if (status == 502 || status == 0) {
                        blockedUntil = clock() + 60_000L
                        return
                    }
                }
            }
        }
    }
}

internal object CommunityAuthors {
    private data class Session(
        val client: SniffiesClient,
        val generation: Long,
        val account: String?,
        val user: String?,
    )

    private class Store {
        var session: Session? = null
        val cache = CommunityAuthorCache()
        var batchUnsupported by mutableStateOf(false)
    }

    private val stores = WeakHashMap<AppModel, Store>()

    private fun store(model: AppModel): Store = synchronized(stores) {
        stores.getOrPut(model) { Store() }
    }

    private fun session(model: AppModel) = Session(
        client = model.communityAuthorClient(),
        generation = model.sniffiesInboxGeneration,
        account = model.communityAccountKey,
        user = model.communityAuthorClient().inboxAccountId,
    )

    private fun current(model: AppModel, store: Store): Boolean = store.session == session(model)

    private fun sync(model: AppModel, store: Store): Session {
        val now = session(model)
        if (store.session != now) {
            store.cache.clear()
            store.batchUnsupported = false
            store.session = now
        }
        return now
    }

    suspend fun load(model: AppModel) {
        val store = store(model)
        val session = sync(model, store)
        if (!session.client.signedIn) return
        CommunityAuthorParser.debugLogging = CommunityDetails.debug(model.communityContext)
        val ids = model.communityPosts.asReversed()
            .filter { !it.mine }
            .filter { post -> post.authorInfo?.unavailable != true }
            .map { it.author }
            .distinct()
        store.cache.load(ids, valid = { session(model) == session }) { batch, pace ->
            val found = session.client.communityAuthors(batch, store.batchUnsupported, pace) {
                store.batchUnsupported = true
            }
            if (CommunityAuthorParser.debugLogging) {
                android.util.Log.d("CommunityAuthors", "Author lookup requested " + batch.size + ", returned " + found.size)
            }
            found.mapValues { (id, author) ->
                store.cache.restoreFull(id)?.let { CommunityDetails.merge(author, it) } ?: author
            }
        }
        // Publish the batch first, then fill missing details one profile at a time.
        store.cache.enrich(ids, valid = { session(model) == session }) { id, pace ->
            val full = session.client.communityAuthors(listOf(id), true, pace) {}[id]
            if (full != null && session(model) == session) store.cache.rememberFull(id, full)
            full
        }
    }

    fun details(model: AppModel, post: CommunityPost): CommunityAuthor? {
        val store = store(model)
        return (if (current(model, store)) store.cache.get(post.author) else null) ?: post.authorInfo
    }

    fun chips(model: AppModel, post: CommunityPost): List<String> {
        val detail = details(model, post)
        if (detail?.unavailable == true) return emptyList()
        if (detail != null && detail.chips.isNotEmpty()) return detail.chips
        val nearby = model.cards.firstOrNull { it.source == Source.sniffies && it.id == post.author }
        nearby?.let { CommunityDetails.fromTraits(it.traits) }?.takeIf { it.isNotEmpty() }?.let { return it }
        val saved = model.harem.firstOrNull { it.source == Source.sniffies && it.userId == post.author }
        return saved?.let { CommunityDetails.fromHarem(it) }.orEmpty()
    }

    fun card(model: AppModel, post: CommunityPost): Card {
        val base = model.cardFor(post)
        val store = store(model)
        val fetched = if (current(model, store)) store.cache.get(post.author) else null
        val inline = post.authorInfo
        if (fetched?.unavailable == true || (fetched == null && inline?.unavailable == true)) {
            return base.copy(name = "", age = null, distanceMiles = null, online = false, photo = emptyList(), blurb = "")
        }
        val nearby = model.cards.firstOrNull { it.source == Source.sniffies && it.id == post.author }
        val chat = model.conversations.firstOrNull { it.source == Source.sniffies && it.userId == post.author }
        val saved = model.harem.firstOrNull { it.source == Source.sniffies && it.userId == post.author }

        val name = listOf(saved?.name, nearby?.name, chat?.name, fetched?.name, inline?.name)
            .firstOrNull { !it.isNullOrBlank() }.orEmpty()

        val localSaved = saved?.photos?.firstOrNull()?.let { file ->
            val path = File(model.haremPhotoPath(file))
            if (path.isFile) listOf(path.toURI().toString()) else emptyList()
        }.orEmpty()

        val photo = if (fetched != null && fetched.photoKnown && (fetched.photo.isNotEmpty() || fetched.photoExplicit || !fetched.photoKnown)) {
            // The direct lookup is authoritative when the author removed their profile photo.
            fetched.photo
        } else if (fetched != null) {
            // Partials may omit photos; use a safe profile photo already loaded elsewhere.
            listOf(post.photo, inline?.photo.orEmpty(), nearby?.photo.orEmpty(), chat?.photo.orEmpty(), localSaved, base.photo)
                .firstOrNull { it.isNotEmpty() }.orEmpty()
        } else {
            listOf(post.photo, inline?.photo.orEmpty(), nearby?.photo.orEmpty(), chat?.photo.orEmpty(), localSaved, base.photo)
                .firstOrNull { it.isNotEmpty() }.orEmpty()
        }

        val presence = model.presenceFor(Source.sniffies, post.author)
        val hidden = fetched?.distanceHidden == true || (fetched == null && inline?.distanceHidden == true) ||
            presence.distanceState == DistanceState.hidden || nearby?.presence?.distanceState == DistanceState.hidden
        val distance = if (hidden || post.mine) null else
            nearby?.distanceMiles ?: fetched?.distanceMiles ?: inline?.distanceMiles

        return base.copy(
            name = name,
            age = fetched?.age ?: nearby?.age ?: inline?.age ?: post.age ?: chat?.age ?: saved?.age,
            distanceMiles = distance,
            online = when {
                presence.online != null -> presence.isOnline()
                nearby != null -> nearby.online
                fetched != null -> fetched.online
                inline != null -> inline.online
                chat != null -> chat.online
                else -> post.online
            },
            photo = photo,
            blurb = fetched?.blurb?.takeIf { it.isNotEmpty() }
                ?: nearby?.blurb?.takeIf { it.isNotEmpty() }
                ?: inline?.blurb?.takeIf { it.isNotEmpty() }
                ?: saved?.blurb.orEmpty(),
        )
    }
}

/** Sniffies profiles usually have no public name; a short, stable label still tells authors apart. */
internal fun communityAuthorLabel(card: Card, headline: String = ""): String =
    card.name.ifBlank { headline.ifBlank { card.blurb.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty() } }.ifBlank {
        if (IDs.isSniffies(card.id)) "Sniffies · " + card.id.takeLast(4).uppercase(Locale.US) else card.source.label
    }

@Composable
internal fun CommunityAuthorsEffect(model: AppModel) {
    val generation = model.sniffiesInboxGeneration
    val account = model.communityAccountKey
    LaunchedEffect(model, generation, account) {
        coroutineScope {
            val signals = Channel<Unit>(Channel.CONFLATED)
            launch {
                snapshotFlow {
                    model.communityPosts.map { if (it.mine) "" else it.author }.distinct() to model.cards.size
                }.collect { signals.trySend(Unit) }
            }
            launch {
                while (true) {
                    delay(30_000L)
                    signals.trySend(Unit)
                }
            }
            for (signal in signals) CommunityAuthors.load(model)
        }
    }
}
