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
        val images = profile.objs("images")
        var urls = SniffiesClient.primaryPhoto(id, images)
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
        val profile = person.obj("profile") ?: JSONObject()
        if (flagged(person.raw("isSuspended")) || flagged(person.raw("isHidden"))) {
            return CommunityAuthor(distanceHidden = true, unavailable = true)
        }
        val layers = listOfNotNull(node, person, profile, person.obj("options"), raw.takeIf { it !== node })
        val (negative, explicit) = explicitDistance(listOf(node, person, raw).distinct())
        val hidden = negative || hiddenDistance(layers)
        // The Sniffies website uses the location the server shares for this visitor.
        val location = ProfileGeo.point(person.obj("location")) ?: ProfileGeo.point(profile.obj("location"))
        val distance = if (hidden) null else explicit ?: between(home, location)
        val blurb = if (profile.str("blurbClassification") == "NSFW") "" else (profile.str("blurb") ?: "").trim()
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
        )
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

    fun clear() {
        epoch++
        entries = emptyMap()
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
        val ids = model.communityPosts.asReversed()
            .filter { !it.mine }
            .filter { post ->
                val inline = post.authorInfo
                val nearby = model.cards.firstOrNull { it.source == Source.sniffies && it.id == post.author }
                val knownInline = inline != null && (inline.unavailable || (inline.photo.isNotEmpty() && inline.age != null))
                val knownNearby = nearby != null && nearby.photo.isNotEmpty() && nearby.age != null
                !knownInline && !knownNearby
            }
            .map { it.author }
            .distinct()
        store.cache.load(ids, valid = { session(model) == session }) { batch, pace ->
            session.client.communityAuthors(batch, store.batchUnsupported, pace) {
                store.batchUnsupported = true
            }
        }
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

        val photo = if (fetched != null) {
            // The direct lookup is authoritative when the author removed their profile photo.
            fetched.photo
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
internal fun communityAuthorLabel(card: Card): String =
    card.name.ifBlank {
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
