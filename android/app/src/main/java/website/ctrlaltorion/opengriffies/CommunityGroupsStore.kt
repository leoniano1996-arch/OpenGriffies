package website.ctrlaltorion.opengriffies

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.WeakHashMap

internal data class GroupError(val resource: Int, val detail: String = "")

/** Serialized, throttled, memory-only cache bound to the accounts that created it. */
internal class CommunityGroupsStore(
    val sniffies: SniffiesClient?,
    val grindr: GrindrClient?,
    private val spacingMs: Long = 650L,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val sniffiesSession = sniffies?.groupsSession
    private val sniffiesUser = sniffies?.inboxAccountId
    private val grindrUser = grindr?.takeIf { it.signedIn }?.profileId
    private val mutex = Mutex()
    private var lastRequest: Long? = null
    private val requests = ArrayDeque<Long>()
    private var blockedUntil = 0L
    private var feedAt: Long? = null
    private var feedLocation: LatLng? = null
    private var grindrAt: Long? = null
    private var sniffiesGroups: List<CommunityGroup> = emptyList()
    private var grindrGroups: List<CommunityGroup> = emptyList()
    private val detailAt = HashMap<String, Long>()
    private val threadAt = HashMap<String, Long>()
    private val profileAt = HashMap<String, Long>()

    var groups by mutableStateOf<List<CommunityGroup>>(emptyList())
        private set
    var messages by mutableStateOf<Map<String, List<GroupMessage>>>(emptyMap())
        private set
    var profiles by mutableStateOf<Map<String, GroupMember>>(emptyMap())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<GroupError?>(null)
    var premiumBlocked by mutableStateOf<Set<String>>(emptySet())
        private set
    var selectedKey by mutableStateOf<String?>(null)
    val drafts = HashMap<String, String>()

    val selected: CommunityGroup? get() = groups.firstOrNull { it.key == selectedKey }

    fun matches(s: SniffiesClient?, g: GrindrClient?): Boolean =
        s === sniffies && g === grindr &&
            (sniffies == null || (sniffies.signedIn && sniffies.groupsSession === sniffiesSession && sniffies.inboxAccountId == sniffiesUser)) &&
            (grindr == null || (grindr.signedIn && grindr.profileId == grindrUser))

    private fun check() {
        if (!matches(sniffies, grindr)) throw ApiError(409, "Session changed.")
    }

    private fun fresh(at: Long?, ttl: Long = 60_000L): Boolean =
        at != null && clock() - at in 0 until ttl

    private fun publish() {
        groups = GroupParser.sorted(sniffiesGroups + grindrGroups)
    }

    private suspend fun request(
        source: Source,
        method: String,
        path: String,
        body: JSONObject? = null,
        query: List<Pair<String, String>> = emptyList(),
        ok: Set<Int> = setOf(200, 201, 204),
    ): HttpResult {
        check()
        if (clock() < blockedUntil) throw ApiError(429, "")
        while (true) {
            val now = clock()
            while (requests.isNotEmpty() && now - requests.first() >= 60_000L) requests.removeFirst()
            val spacing = lastRequest?.let { it + spacingMs - now } ?: 0L
            val window = if (requests.size >= 24) requests.first() + 60_000L - now else 0L
            val wait = maxOf(spacing, window)
            if (wait <= 0L) break
            delay(wait)
            check()
        }
        check()
        lastRequest = clock()
        requests.addLast(clock())
        val result = if (source == Source.sniffies) {
            (sniffies ?: throw ApiError(401, "")).groupsRequest(method, path, body, query)
        } else {
            (grindr ?: throw ApiError(401, "")).groupsRequest(method, path, body)
        }
        check()
        if (result.status !in ok) {
            if (result.status == 429) {
                val retry = result.header("Retry-After")?.toLongOrNull()?.coerceIn(1L, 600L)
                blockedUntil = clock() + (retry ?: 120L) * 1000L
            }
            val json = result.json()
            val detail = listOf("message", "shortReasonKey", "error", "title")
                .firstNotNullOfOrNull { json?.str(it)?.takeIf { s -> s.isNotBlank() } }
            throw ApiError(if (result.status == 0) 502 else result.status, detail.orEmpty().take(200))
        }
        return result
    }

    private fun json(result: HttpResult): JSONObject =
        result.json() ?: throw ApiError(502, "")

    fun describe(e: Exception, action: GroupAction? = null): GroupError {
        val api = e as? ApiError
        val status = api?.status
        val resource = when {
            status == 429 -> R.string.groups_error_rate
            status == 409 -> R.string.groups_error_session
            status == 401 -> R.string.groups_error_signin
            isPremium(e) -> R.string.groups_premium
            action == GroupAction.REQUEST && status == 403 -> R.string.groups_need_conversation
            action == GroupAction.REQUEST && status == 404 -> R.string.groups_full
            else -> R.string.groups_error
        }
        return GroupError(resource, if (resource == R.string.groups_error) {
            listOfNotNull(api?.message?.takeIf { it.isNotBlank() }, status?.toString()).joinToString(" · ")
        } else "")
    }

    private fun isPremium(e: Exception): Boolean {
        val a = e as? ApiError ?: return false
        if (a.status == 402) return true
        val m = a.message.lowercase()
        return (a.status == 403) && listOf("premium", "subscription", "upgrade", "paid").any { m.contains(it) }
    }

    private suspend fun <T> operation(block: suspend () -> T): T? = mutex.withLock {
        loading = true
        try {
            check()
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = describe(e)
            null
        } finally {
            loading = false
        }
    }

    private suspend fun sniffiesFeed() {
        val client = sniffies ?: return
        val hadLocation = client.homeCoords != null
        val center = client.groupsLocation()
        val here = JSONObject().put("lat", center.lat).put("lng", center.lng)
        val body = JSONObject()
            .put("countryCode", client.country)
            .put("physicalLocation", here)
            .put("virtualLocation", here)
            .put("place", JSONObject().put("radius", 20))
            .put("currentConversationUserIds", JSONArray())
            .put("otherConversationUserIds", JSONArray())
            .put("filters", JSONObject())
            .put("privateExtendedProfile", JSONObject())
        val data = json(request(Source.sniffies, "POST", "/api/post-authentication", body, listOf("timeThreshold" to "0")))
        val feed = GroupParser.feed(data, sniffiesUser.orEmpty(), center)
        check()
        sniffiesGroups = feed.groups
        val next = HashMap<String, List<GroupMessage>>()
        for ((k, v) in messages) if (k.startsWith(Source.grindr.name + ":")) next[k] = v
        for (g in feed.groups) if (g.joined) {
            next[g.key] = feed.messages[g.id].orEmpty()
        }
        messages = next
        profiles = profiles + feed.users
        val now = clock()
        feed.users.keys.forEach { profileAt[it] = now }
        feedAt = now
        feedLocation = if (hadLocation) center else client.homeCoords ?: center
        publish()
    }

    private suspend fun grindrFeed() {
        if (grindr == null) return
        val found = LinkedHashMap<String, CommunityGroup>()
        var page = 1
        for (i in 0 until 3) {
            val body = JSONObject()
                .put("unreadOnly", false).put("chemistryOnly", false).put("favoritesOnly", false)
                .put("rightNowOnly", false).put("onlineNowOnly", false)
                .put("distanceMeters", JSONObject.NULL).put("positions", JSONArray())
            val data = json(request(Source.grindr, "POST", "/v4/inbox?page=$page", body))
            for (g in GroupParser.grindr(data, grindrUser.orEmpty())) found[g.key] = g
            val next = JSONValue.number(data.raw("nextPage"))?.toInt() ?: break
            if (next <= page) break
            page = next
        }
        check()
        grindrGroups = found.values.toList()
        grindrAt = clock()
        publish()
    }

    private suspend fun load(force: Boolean, only: Source? = null) {
        val errors = ArrayList<GroupError>()
        if (sniffies != null && (only == null || only == Source.sniffies)) {
            val cached = fresh(feedAt) && feedLocation == sniffies.homeCoords
            if (force || !cached) {
                try {
                    sniffiesFeed()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors.add(describe(e))
                }
            }
        }
        if (grindr != null && (only == null || only == Source.grindr)) {
            if (force || !fresh(grindrAt)) {
                try {
                    grindrFeed()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors.add(describe(e))
                }
            }
        }
        if (errors.isNotEmpty()) error = errors.first()
    }

    suspend fun refreshList(force: Boolean = false) {
        operation {
            error = null
            load(force)
        }
    }

    private fun replace(g: CommunityGroup) {
        if (g.source == Source.sniffies) {
            val old = sniffiesGroups.any { it.key == g.key }
            val enriched = GroupParser.withActivity(g, messages[g.key].orEmpty())
            sniffiesGroups = if (old) sniffiesGroups.map { if (it.key == g.key) enriched else it } else sniffiesGroups + enriched
        } else {
            grindrGroups = grindrGroups.map { if (it.key == g.key) g else it }
        }
        if (!g.joined) messages = messages - g.key
        publish()
    }

    suspend fun open(key: String, force: Boolean = false) {
        selectedKey = key
        operation {
            error = null
            val g = groups.firstOrNull { it.key == key } ?: return@operation
            if (g.source == Source.sniffies) {
                if (force) {
                    load(true, Source.sniffies)
                    detailAt.remove(key)
                }
                if (force || !fresh(detailAt[key])) {
                    val data = request(
                        Source.sniffies, "GET", "/api/group/id",
                        query = listOf("groupId" to g.id, "includeCanceled" to "true"),
                    ).json()
                    if (data == null) throw ApiError(502, "")
                    val parsed = GroupParser.sniffies(data, sniffiesUser.orEmpty(), sniffies?.homeCoords)
                        ?: throw ApiError(502, "")
                    if (parsed.id != g.id) throw ApiError(502, "")
                    val inline = CommunityAuthorParser.users(data).mapValues { (id, u) -> GroupParser.user(id, u) }
                    profiles = profiles + inline
                    var combined = parsed
                    if (combined.joined) {
                        val nested = GroupParser.messages(
                            GroupParser.list(data.raw("groupMessages")) + GroupParser.list(data.raw("messages")),
                            sniffiesUser.orEmpty(), g.id,
                        ).filter { it.groupId == g.id }
                        if (nested.isNotEmpty()) {
                            val byId = LinkedHashMap<String, GroupMessage>()
                            (messages[key].orEmpty() + nested).forEach { byId[it.id] = it }
                            messages = messages + (key to byId.values.sortedBy { it.at ?: Long.MIN_VALUE })
                        }
                        combined = GroupParser.withActivity(combined, messages[key].orEmpty())
                    }
                    replace(combined)
                    detailAt[key] = clock()
                    if (combined.joined && !fresh(feedAt)) load(true, Source.sniffies)
                }
            } else if (force || !fresh(threadAt[key])) {
                if (!GroupParser.safeGrindrId(g.id)) throw ApiError(400, "")
                val data = json(request(Source.grindr, "GET", "/v5/chat/conversation/" + g.id + "/message"))
                messages = messages + (key to GroupParser.grindrMessages(data, g.id, grindrUser.orEmpty()))
                threadAt[key] = clock()
            }
        }
        loadProfiles(key)
    }

    /** Only called while the detail screen is visible. */
    suspend fun poll(key: String) {
        if (selectedKey != key || mutex.isLocked) return
        operation {
            val g = groups.firstOrNull { it.key == key } ?: return@operation
            if (!g.joined || g.closed) return@operation
            if (g.source == Source.sniffies) {
                if (!fresh(feedAt, 30_000L)) sniffiesFeed()
            } else if (!fresh(threadAt[key], 30_000L) && GroupParser.safeGrindrId(g.id)) {
                val data = json(request(Source.grindr, "GET", "/v5/chat/conversation/" + g.id + "/message"))
                messages = messages + (key to GroupParser.grindrMessages(data, g.id, grindrUser.orEmpty()))
                threadAt[key] = clock()
            }
        }
    }

    private suspend fun loadProfiles(key: String) {
        operation {
            val g = groups.firstOrNull { it.key == key } ?: return@operation
            if (g.source != Source.sniffies || sniffies == null) return@operation
            val ids = (g.members.filter { !it.hidden }.map { it.id } + messages[key].orEmpty().map { it.author })
                .filter { IDs.isSniffies(it) }.distinct()
                .filter { !fresh(profileAt[it], 5 * 60_000L) }
                .take(80)
            for (batch in ids.chunked(40)) {
                val result = request(Source.sniffies, "POST", "/api/user/partials", JSONObject().put("userIds", JSONArray(batch)))
                val found = HashMap<String, GroupMember>()
                for (entry in CommunityAuthorParser.batch(result.body)) {
                    val id = entry.str("_id") ?: entry.str("id") ?: continue
                    if (id in batch) found[id] = GroupParser.user(id, entry, sniffies.homeCoords)
                }
                profiles = profiles + found
                val now = clock()
                batch.forEach { profileAt[it] = now }
            }
        }
    }

    suspend fun send(key: String, text: String): Boolean = mutex.withLock {
        try {
            check()
            val g = groups.firstOrNull { it.key == key } ?: return@withLock false
            val clean = text.trim()
            if (!g.canPost || key in premiumBlocked) throw ApiError(403, "")
            if (clean.isEmpty() || clean.length > 2000) throw ApiError(400, "")
            try {
                if (g.source == Source.sniffies) {
                    request(Source.sniffies, "PUT", "/api/group/submit-message",
                        JSONObject().put("groupId", g.id).put("body", clean).put("file", JSONObject.NULL))
                } else {
                    val target = g.grindrTarget ?: throw ApiError(403, "")
                    request(Source.grindr, "POST", "/v4/chat/message/send",
                        JSONObject().put("type", "Text")
                            .put("target", JSONObject().put("type", "Group").put("targetId", target))
                            .put("body", JSONObject().put("text", clean)))
                }
            } catch (e: ApiError) {
                if (isPremium(e)) premiumBlocked = premiumBlocked + key
                throw e
            }
            error = null
            drafts.remove(key)
            val author = if (g.source == Source.sniffies) sniffiesUser.orEmpty() else "g:" + grindrUser.orEmpty()
            val local = GroupMessage("local-" + java.util.UUID.randomUUID(), g.id, author, clean, at = clock(), mine = true)
            messages = messages + (key to (messages[key].orEmpty() + local))
            // Sending succeeded even if reloading the conversation fails. Never resend automatically.
            try {
                if (g.source == Source.sniffies) {
                    sniffiesFeed()
                    val current = messages[key].orEmpty()
                    if (current.none { it.mine && it.body == clean && (it.at ?: 0L) >= (local.at ?: 0L) - 120_000L }) {
                        messages = messages + (key to (current + local))
                    }
                } else {
                    val data = json(request(Source.grindr, "GET", "/v5/chat/conversation/" + g.id + "/message"))
                    val fetched = GroupParser.grindrMessages(data, g.id, grindrUser.orEmpty())
                    messages = messages + (key to if (fetched.any { it.mine && it.body == clean }) fetched else fetched + local)
                    threadAt[key] = clock()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = describe(e)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = describe(e)
            false
        }
    }

    /** Join requests follow the website: the host must approve, and an existing conversation is required. */
    suspend fun act(key: String, action: GroupAction, hasHostConversation: Boolean): Boolean = mutex.withLock {
        try {
            check()
            val g = groups.firstOrNull { it.key == key } ?: return@withLock false
            if (g.source != Source.sniffies) throw ApiError(400, "")
            val path = when (action) {
                GroupAction.REQUEST -> {
                    if (g.closed || g.membership != GroupMembership.NONE) throw ApiError(400, "")
                    if (g.full) {
                        error = GroupError(R.string.groups_full)
                        return@withLock false
                    }
                    var known = hasHostConversation
                    if (!known) {
                        val inbox = json(request(Source.sniffies, "GET", "/api/v2/post-authentication/chat-data"))
                        val cd = inbox.obj("conversationData") ?: JSONObject()
                        known = g.hostId in cd.strList("userIdsForChatHistoryFilter") ||
                            (GroupParser.list(cd.raw("conversations")) + GroupParser.list(cd.raw("pinnedConversations"))).any { c ->
                                c.str("author1") == g.hostId || c.str("author2") == g.hostId ||
                                    c.str("participants") == g.hostId || g.hostId in c.strList("participants")
                            }
                    }
                    if (!known) {
                        error = GroupError(R.string.groups_need_conversation)
                        return@withLock false
                    }
                    "/api/group/send-invite-request-to-host"
                }
                GroupAction.ACCEPT -> {
                    if (g.closed || g.membership != GroupMembership.INVITED) throw ApiError(400, "")
                    "/api/group/accept-hosts-invite"
                }
                GroupAction.REJECT -> {
                    if (g.membership != GroupMembership.INVITED) throw ApiError(400, "")
                    "/api/group/reject-invite"
                }
                GroupAction.LEAVE -> {
                    if (g.membership != GroupMembership.ATTENDING && g.membership != GroupMembership.REQUESTED) throw ApiError(400, "")
                    "/api/group/leave"
                }
            }
            request(Source.sniffies, "PUT", path, JSONObject().put("groupId", g.id))
            error = null
            val next = when (action) {
                GroupAction.REQUEST -> GroupMembership.REQUESTED
                GroupAction.ACCEPT -> GroupMembership.ATTENDING
                GroupAction.REJECT -> GroupMembership.DENIED
                GroupAction.LEAVE -> GroupMembership.NONE
            }
            val me = sniffiesUser.orEmpty()
            val members = when (next) {
                GroupMembership.ATTENDING -> if (g.members.any { it.id == me }) g.members else g.members + GroupMember(me)
                else -> g.members.filterNot { it.id == me && !it.host }
            }
            replace(g.copy(
                membership = next,
                members = members,
                memberCount = members.size,
                address = if (next == GroupMembership.ATTENDING) g.address else "",
            ))
            detailAt.remove(key)
            feedAt = null
            feedAt = null
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = describe(e, action)
            false
        }
    }
}

internal object CommunityGroupsStores {
    private val stores = WeakHashMap<AppModel, CommunityGroupsStore>()

    fun sniffies(model: AppModel): SniffiesClient? = model.communityAuthorClient().takeIf { it.signedIn }
    fun grindr(model: AppModel): GrindrClient? =
        if (model.anonymousMode) null else model.communityGroupsGrindr().takeIf { it.signedIn }

    fun get(model: AppModel): CommunityGroupsStore = synchronized(stores) {
        val s = sniffies(model)
        val g = grindr(model)
        val old = stores[model]
        if (old != null && old.matches(s, g)) old
        else CommunityGroupsStore(s, g).also { stores[model] = it }
    }
}
