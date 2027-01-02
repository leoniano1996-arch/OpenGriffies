package website.ctrlaltorion.opengriffies

import org.json.JSONArray
import org.json.JSONObject

internal enum class GroupMembership { NONE, HOST, ATTENDING, REQUESTED, INVITED, DENIED }
internal enum class GroupAction { REQUEST, ACCEPT, REJECT, LEAVE }

internal data class GroupMember(
    val id: String,
    val name: String = "",
    val photo: List<String> = emptyList(),
    val age: Int? = null,
    val online: Boolean = false,
    val host: Boolean = false,
    val hidden: Boolean = false,
)

internal data class CommunityGroup(
    val id: String,
    val source: Source,
    val name: String = "",
    val description: String = "",
    val photo: List<String> = emptyList(),
    val sensitivePhoto: Boolean = false,
    val memberCount: Int = 0,
    val distanceMiles: Double? = null,
    val lastActivity: Long? = null,
    val startsAt: Long? = null,
    val hostId: String = "",
    val membership: GroupMembership = GroupMembership.NONE,
    val members: List<GroupMember> = emptyList(),
    val closed: Boolean = false,
    val grindrTarget: Long? = null,
    val address: String = "",
) {
    val key: String get() = source.name + ":" + id
    val joined: Boolean get() = membership == GroupMembership.HOST || membership == GroupMembership.ATTENDING
    val full: Boolean get() = memberCount >= 75
    val canPost: Boolean get() = joined && !closed && (source == Source.sniffies || grindrTarget != null)
}

internal data class GroupMessage(
    val id: String,
    val groupId: String,
    val author: String,
    val body: String,
    val image: List<String> = emptyList(),
    val at: Long? = null,
    val mine: Boolean = false,
    val deleted: Boolean = false,
)

internal data class GroupFeed(
    val groups: List<CommunityGroup> = emptyList(),
    val messages: Map<String, List<GroupMessage>> = emptyMap(),
    val users: Map<String, GroupMember> = emptyMap(),
)

internal object GroupParser {
    private fun time(value: Any?): Long? = Dates.parse(value)?.time

    fun list(value: Any?): List<JSONObject> = when (value) {
        is JSONArray -> (0 until value.length()).mapNotNull { value.optJSONObject(it) }
        is JSONObject -> value.keys().asSequence().mapNotNull { value.optJSONObject(it) }.toList()
        else -> emptyList()
    }

    fun state(a: JSONObject): GroupMembership {
        if (a.opt("hostDenied") == true || a.opt("userDenied") == true) return GroupMembership.DENIED
        if (a.has("userConfirmed") || a.has("hostConfirmed")) {
            val user = a.opt("userConfirmed") == true
            val host = a.opt("hostConfirmed") == true
            return when {
                user && host -> GroupMembership.ATTENDING
                user -> GroupMembership.REQUESTED
                host -> GroupMembership.INVITED
                else -> GroupMembership.NONE
            }
        }
        return when (a.str("inviteState")) {
            "ATTENDING" -> GroupMembership.ATTENDING
            "PENDING_HOST_APPROVAL" -> GroupMembership.REQUESTED
            "PENDING_VISITOR_APPROVAL" -> GroupMembership.INVITED
            "HOST_DENIED", "USER_DENIED" -> GroupMembership.DENIED
            else -> GroupMembership.NONE
        }
    }

    /** Only trust HTTPS media from the service, or a relative path on its group CDN. */
    fun image(path: String?, chat: Boolean = false): List<String> {
        val p = path?.trim().orEmpty()
        if (p.isEmpty() || p.length > 4000) return emptyList()
        return try {
            val base = if (chat) "https://chat.sniffiesassets.com/" else "https://group.sniffiesassets.com/"
            val full = when {
                p.startsWith("https://") -> p
                p.contains(":") || p.startsWith("//") -> return emptyList()
                else -> base + p.trimStart('/')
            }
            val u = java.net.URI(full)
            val host = u.host?.lowercase() ?: return emptyList()
            val allowed = if (chat) setOf("chat.sniffiesassets.com") else
                setOf("group.sniffiesassets.com", "web.sniffiesassets.com", "content.sniffiesassets.com")
            if (u.scheme != "https" || u.userInfo != null || u.port != -1 || host !in allowed) return emptyList()
            if (u.path.orEmpty().split('/').any { it == ".." || it == "." }) return emptyList()
            listOf(full)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun user(id: String, raw: JSONObject, home: LatLng? = null): GroupMember {
        val a = CommunityAuthorParser.user(id, raw, home)
        return if (a.unavailable) GroupMember(id = id, hidden = true)
        else GroupMember(id = id, name = a.name, photo = a.photo, age = a.age, online = a.online)
    }

    fun sniffies(input: JSONObject, me: String, home: LatLng?, now: Long = System.currentTimeMillis()): CommunityGroup? {
        val g = input.obj("group") ?: input
        val id = g.str("_id") ?: return null
        if (!IDs.isSniffies(id)) return null
        val pub = g.obj("detailsPublic") ?: return null
        val host = g.str("hostId").orEmpty()
        val attendees = list(g.raw("attendees"))
        val mine = attendees.firstOrNull { it.str("_id") == me } ?: g.obj("currentVisitorAttendeeData")
        val membership = when {
            me.isNotEmpty() && host == me -> GroupMembership.HOST
            mine != null -> state(mine)
            else -> GroupMembership.NONE
        }
        val joined = membership == GroupMembership.HOST || membership == GroupMembership.ATTENDING
        val members = LinkedHashMap<String, GroupMember>()
        if (IDs.isSniffies(host)) members[host] = GroupMember(id = host, host = true)
        for (a in attendees) {
            val uid = a.str("_id") ?: continue
            if (!IDs.isSniffies(uid) || state(a) != GroupMembership.ATTENDING || members.containsKey(uid)) continue
            val hidden = a.opt("isHidden") == true && !joined && uid != me
            val node = a.obj("user") ?: a.takeIf { it.obj("data") != null || it.obj("profile") != null }
            val member = when {
                hidden -> GroupMember(id = uid, hidden = true)
                node != null -> user(uid, node, home)
                else -> GroupMember(id = uid)
            }
            members[uid] = member
        }
        val end = time(pub.raw("end"))
        val closed = g.opt("isCanceled") == true || (end != null && end < now)
        val coords = pub.optJSONArray("coordinates")
        val point = if (coords != null) ProfileGeo.point(JSONObject().put("coordinates", coords)) else null
        val explicit = JSONValue.number(g.raw("distance") ?: pub.raw("distance"))
        val distance = when {
            closed || membership == GroupMembership.HOST -> null
            CommunityAuthorParser.hiddenDistance(listOf(g, pub)) -> null
            explicit != null -> explicit.takeIf { it.isFinite() && it >= 0 && it <= 20000 }
            else -> CommunityAuthorParser.between(home, point)
        }
        val img = list(pub.raw("images")).firstOrNull()
        val classification = img?.str("classification").orEmpty()
        val violation = classification.startsWith("VIOLATION")
        val photo = if (img == null || violation) emptyList() else
            (image(img.str("thumb")) + image(img.str("path"))).distinct()
        val priv = if (joined) g.obj("detailsPrivate") else null
        val last = listOfNotNull(
            time(priv?.raw("lastMessageSentTime")),
            time(g.raw("lastMessageSentTime")),
            time(g.raw("updatedAt")),
            time(g.raw("createdAt")),
        ).maxOrNull()
        val originalAllowed = joined || membership == GroupMembership.INVITED
        fun text(key: String, redacted: String, cls: String, max: Int): String {
            val value = pub.str(key).orEmpty().trim()
            val type = pub.str(cls).orEmpty()
            if (!originalAllowed && type.isNotEmpty() && type != "SFW" && type != "NA") {
                return pub.str(redacted).orEmpty().trim().take(max)
            }
            return value.take(max)
        }
        return CommunityGroup(
            id = id,
            source = Source.sniffies,
            name = text("name", "redactedName", "nameClassification", 160),
            description = text("description", "redactedDescription", "descriptionClassification", 2000),
            photo = photo,
            sensitivePhoto = img != null && classification != "SFW" && classification != "NA",
            memberCount = members.size,
            distanceMiles = distance,
            lastActivity = last,
            startsAt = time(pub.raw("start")),
            hostId = host,
            membership = membership,
            members = members.values.toList(),
            closed = closed,
            address = priv?.str("address").orEmpty().take(300),
        )
    }

    fun messages(raw: List<JSONObject>, me: String, defaultGroup: String = ""): List<GroupMessage> {
        val out = LinkedHashMap<String, GroupMessage>()
        for (m in raw) {
            val id = m.str("_id") ?: m.str("id") ?: continue
            val group = m.str("groupId") ?: defaultGroup
            if (id.isEmpty() || !IDs.isSniffies(group)) continue
            val author = when (val v = m.raw("author")) {
                is String -> v
                is JSONObject -> v.str("_id") ?: ""
                else -> ""
            }
            val mine = author.isNotEmpty() && author == me
            val hidden = m.opt("isDeleted") == true || (m.opt("isHidden") == true && !mine)
            val files = mutableListOf<String>()
            if (!hidden) {
                fun add(v: Any?, depth: Int = 0) {
                    if (depth > 2) return
                    when (v) {
                        is String -> {
                            if (v.startsWith("https://")) files.addAll(image(v, chat = true))
                            else if (IDs.isSniffies(author)) {
                                val clean = v.trim().trim('/')
                                val path = if (clean.contains('/')) clean else author + "/" + clean
                                if (path.substringBefore('/') == author) files.addAll(image(path, chat = true))
                            }
                        }
                        is JSONObject -> {
                            val p = v.str("path") ?: v.str("url") ?: v.str("fileName")
                            if (p != null) add(p, depth + 1)
                        }
                        is JSONArray -> for (i in 0 until v.length()) add(v.opt(i), depth + 1)
                    }
                }
                add(m.raw("file"))
            }
            out[group + ":" + id] = GroupMessage(
                id = id, groupId = group, author = author,
                body = if (hidden) "" else m.str("body").orEmpty().take(4000),
                image = files.distinct(), at = time(m.raw("createdAt")), mine = mine, deleted = hidden,
            )
        }
        return out.values.sortedBy { it.at ?: Long.MIN_VALUE }
    }

    fun feed(data: JSONObject, me: String, home: LatLng?, now: Long = System.currentTimeMillis()): GroupFeed {
        val raw = data.raw("groups")
        if (raw != null && raw !is JSONArray && raw !is JSONObject) {
            throw ApiError(502, "Sniffies returned an unreadable group list.")
        }
        val users = CommunityAuthorParser.users(data).mapValues { (id, u) -> user(id, u, home) }
        val blocked = data.strList("blockedUserIds").toSet()
        val groups = LinkedHashMap<String, CommunityGroup>()
        for (item in list(raw)) {
            val g = sniffies(item, me, home, now) ?: continue
            if (g.hostId in blocked) continue
            if (g.closed && !g.joined) continue
            groups[g.key] = g
        }
        val rawMessages = list(data.raw("groupMessages")).toMutableList()
        for (item in list(raw)) {
            val g = item.obj("group") ?: item
            val id = g.str("_id") ?: continue
            if (groups[Source.sniffies.name + ":" + id]?.joined == true) {
                for (m in list(g.obj("detailsPrivate")?.raw("messages"))) {
                    rawMessages.add(JSONObject(m.toString()).put("groupId", id))
                }
            }
        }
        val messages = messages(rawMessages, me)
            .filter { groups[Source.sniffies.name + ":" + it.groupId]?.joined == true }
            .groupBy { it.groupId }
        return GroupFeed(
            groups = sorted(groups.values.map { g ->
                if (g.source == Source.sniffies) withActivity(g, messages[g.id].orEmpty()) else g
            }),
            messages = messages,
            users = users,
        )
    }

    fun withActivity(g: CommunityGroup, messages: List<GroupMessage>): CommunityGroup {
        val latest = messages.mapNotNull { it.at }.maxOrNull() ?: return g
        return g.copy(lastActivity = maxOf(g.lastActivity ?: Long.MIN_VALUE, latest))
    }

    fun sorted(groups: Collection<CommunityGroup>): List<CommunityGroup> =
        groups.distinctBy { it.key }.sortedWith(
            compareBy<CommunityGroup> { it.closed }
                .thenByDescending { it.membership == GroupMembership.INVITED }
                .thenByDescending { it.joined }
                .thenBy { it.distanceMiles ?: Double.POSITIVE_INFINITY }
                .thenByDescending { it.lastActivity ?: Long.MIN_VALUE },
        )

    fun safeGrindrId(id: String?): Boolean =
        id != null && id.length in 1..100 && id != "." && id != ".." &&
            id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' || it == ':' }

    /** Grindr's usual inbox is direct chats. Only accept explicitly labeled or multi-person groups. */
    fun grindr(data: JSONObject, me: String): List<CommunityGroup> {
        val out = LinkedHashMap<String, CommunityGroup>()
        for (entry in list(data.raw("entries"))) {
            val d = entry.obj("data") ?: continue
            val id = d.str("conversationId") ?: d.digits("conversationId") ?: continue
            if (!safeGrindrId(id)) continue
            val participants = list(d.raw("participants")).distinctBy { it.digits("profileId") }
                .filter { it.digits("profileId") != null }
            val type = (entry.str("type").orEmpty() + " " + d.str("type").orEmpty() + " " +
                d.str("conversationType").orEmpty()).lowercase()
            val explicit = type.contains("group")
            val others = participants.filter { it.digits("profileId") != me }
            if (!explicit && !(others.size >= 2 && !IDs.isGrindrConversation(id))) continue
            val members = participants.map { p ->
                val pid = p.digits("profileId")!!
                val hash = p.str("primaryMediaHash")?.takeIf { IDs.isGrindrHash(it) }
                GroupMember(
                    id = "g:$pid",
                    name = (p.str("displayName") ?: p.str("name")).orEmpty().take(60),
                    photo = hash?.let { GrindrClient.photoURLs(it) } ?: emptyList(),
                    age = if (p.opt("showAge") == false) null else JSONValue.age(p.raw("age")),
                    online = PresenceParser.grindr(p, PresenceSource.partial).online == true,
                )
            }
            val name = d.str("name").orEmpty().trim().ifEmpty {
                members.filter { it.id != "g:$me" }.map { it.name }.filter { it.isNotBlank() }.take(3).joinToString(", ")
            }
            val target = d.digits("groupId")?.toLongOrNull()?.takeIf { it > 0 }
                ?: if (explicit) id.toLongOrNull()?.takeIf { it > 0 } else null
            val g = CommunityGroup(
                id = id, source = Source.grindr, name = name.take(160),
                photo = members.firstOrNull { it.id != "g:$me" && it.photo.isNotEmpty() }?.photo.orEmpty(),
                memberCount = members.size, lastActivity = time(d.raw("lastActivityTimestamp")),
                membership = GroupMembership.ATTENDING, members = members, grindrTarget = target,
            )
            out[g.key] = g
        }
        return out.values.toList()
    }

    fun grindrMessages(data: JSONObject, group: String, me: String): List<GroupMessage> {
        val out = LinkedHashMap<String, GroupMessage>()
        for (m in list(data.raw("messages"))) {
            val id = m.str("messageId") ?: m.digits("messageId") ?: continue
            if (id.isEmpty() || id.length > 100) continue
            val sender = m.digits("senderId").orEmpty()
            val body = m.obj("body") ?: JSONObject()
            val deleted = m.opt("unsent") == true
            val kind = m.str("type").orEmpty()
            var photos = emptyList<String>()
            if (!deleted && kind == "Image") {
                val url = body.str("url").orEmpty()
                try {
                    val u = java.net.URI(url)
                    val h = u.host?.lowercase().orEmpty()
                    if (u.scheme == "https" && u.userInfo == null && u.port == -1 &&
                        (h == "cdns.grindr.com" || h == "cdn.grindr.com" || h.endsWith(".cloudfront.net"))) photos = listOf(url)
                } catch (_: Exception) { }
            }
            val text = if (deleted) "" else body.str("text").orEmpty().take(2000)
                .ifEmpty { if (photos.isEmpty()) kind else "" }
            out[id] = GroupMessage(id, group, if (sender.isEmpty()) "" else "g:$sender", text, photos,
                time(m.raw("timestamp")), sender.isNotEmpty() && sender == me, deleted)
        }
        return out.values.sortedBy { it.at ?: Long.MIN_VALUE }
    }
}
