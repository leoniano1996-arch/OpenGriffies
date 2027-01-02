package website.ctrlaltorion.opengriffies

import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

internal object GroupFixtures {
    fun id(n: Int): String = n.toString(16).padStart(24, '0')
    val me = id(1)
    val host = id(2)
    val friend = id(3)
    val pending = id(4)

    fun attendee(id: String, user: Boolean = true, host: Boolean = true): JSONObject =
        JSONObject().put("_id", id).put("userConfirmed", user).put("hostConfirmed", host)
            .put("hostDenied", false).put("userDenied", false)

    fun group(n: Int, name: String, membership: String = "joined", hostId: String = host): JSONObject {
        val attendees = JSONArray().put(attendee(friend)).put(attendee(pending, true, false))
        when (membership) {
            "joined" -> attendees.put(attendee(me))
            "invited" -> attendees.put(attendee(me, false, true))
            "requested" -> attendees.put(attendee(me, true, false))
        }
        val now = System.currentTimeMillis()
        val g = JSONObject().put("_id", id(n)).put("hostId", hostId).put("isCanceled", false)
            .put("attendees", attendees)
            .put("detailsPublic", JSONObject()
                .put("name", name).put("nameClassification", "SFW")
                .put("description", "Una tarde para conversar y conocer gente nueva.")
                .put("descriptionClassification", "SFW")
                .put("coordinates", JSONArray().put(-111.90).put(40.77))
                .put("start", now - 3_600_000L).put("end", now + 86_400_000L)
                .put("images", JSONArray()))
        if (membership == "joined" || hostId == me) {
            g.put("detailsPrivate", JSONObject().put("address", "Calle Principal 10")
                .put("lastMessageSentTime", now - 300_000L))
        }
        return g
    }

    fun user(id: String, name: String, age: Int, online: Boolean = true): JSONObject =
        JSONObject().put("_id", id).put("data", JSONObject()
            .put("isOnline", online)
            .put("profile", JSONObject().put("displayName", name).put("age", age).put("images", JSONArray())))

    fun message(n: Int, group: Int, author: String, body: String): JSONObject =
        JSONObject().put("_id", id(n)).put("groupId", id(group)).put("author", author)
            .put("body", body).put("createdAt", System.currentTimeMillis() - (1000 - n % 1000) * 1000L)
            .put("file", JSONObject.NULL)

    fun grindr(): JSONObject = JSONObject().put("entries", JSONArray()
        .put(JSONObject().put("type", "full_conversation_v1").put("data", JSONObject()
            .put("conversationId", "111:222").put("name", "Directo")
            .put("participants", JSONArray().put(JSONObject().put("profileId", 111)).put(JSONObject().put("profileId", 222)))))
        .put(JSONObject().put("type", "group").put("data", JSONObject()
            .put("conversationId", "900").put("groupId", 900).put("name", "Caminata del domingo")
            .put("lastActivityTimestamp", System.currentTimeMillis() - 120_000L)
            .put("participants", JSONArray()
                .put(JSONObject().put("profileId", 111).put("displayName", "Yo").put("age", 31))
                .put(JSONObject().put("profileId", 222).put("displayName", "Leo").put("age", 29)
                    .put("onlineUntil", System.currentTimeMillis() + 60_000L))
                .put(JSONObject().put("profileId", 333).put("displayName", "Max").put("age", 35))))))

    fun feed(): JSONObject {
        val joined = group(10, "Café y conversación")
        return JSONObject()
            .put("groups", JSONArray()
                .put(joined)
                .put(JSONObject(joined.toString()))
                .put(group(11, "Noche de juegos", "none"))
                .put(group(12, "Fotografía urbana", "invited"))
                .put(group(13, "Club de música", "joined", me)))
            .put("partialVisitorData", JSONArray()
                .put(user(me, "Alex", 31))
                .put(user(host, "Daniel", 34))
                .put(user(friend, "Sam", 28, false)))
            .put("groupMessages", JSONArray()
                .put(message(101, 10, host, "¡Hola! ¿Quién se apunta esta tarde?"))
                .put(message(102, 10, me, "Yo llego a las seis."))
                .put(message(102, 10, me, "Yo llego a las seis."))
                .put(message(103, 10, friend, "Perfecto, nos vemos allí."))
                .put(message(104, 11, host, "Mensaje privado")))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CommunityGroupsTest {
    private val f = GroupFixtures
    private data class Call(val method: String, val path: String, val body: String, val cookie: String?)
    private val calls = ArrayList<Call>()

    @After fun tearDown() { HTTP.testTransport = null }

    private fun sniffies() = SniffiesClient(
        SniffiesSession(
            jar = mutableMapOf("access_token" to "test-token", "id" to f.me),
            apiHost = "uswapi.sniffies.com", email = "test@example.com",
            ownLoc = listOf(-111.89, 40.76),
        ),
    ) {}

    private fun grindr() = GrindrClient(
        GrindrSession(
            email = "test@example.com", profileId = "111",
            sessionId = "0123456789abcdefghijklmnopqrstuvwxyz", authToken = "test-auth-token",
            device = "device;GLOBAL;2", exp = (System.currentTimeMillis() / 1000 + 3600).toInt(), geohash = "",
        ),
    ) {}

    private fun transport(sendStatus: Int = 200, sendBody: String = "") {
        val data = f.feed()
        HTTP.testTransport = { r ->
            val b = Buffer()
            r.body?.writeTo(b)
            val path = r.url.encodedPath
            calls.add(Call(r.method, path + (r.url.encodedQuery?.let { "?" + it } ?: ""), b.readUtf8(), r.header("Cookie")))
            fun ok(s: String) = HttpResult(200, s, emptyMap())
            when {
                path == "/api/post-authentication" -> ok(data.toString())
                path == "/api/group/id" -> {
                    val wanted = r.url.queryParameter("groupId")
                    val g = GroupParser.list(data.raw("groups")).first { it.str("_id") == wanted }
                    ok(g.toString())
                }
                path == "/api/user/partials" -> ok(data.getJSONArray("partialVisitorData").toString())
                path == "/api/group/submit-message" -> HttpResult(sendStatus, sendBody, emptyMap())
                path == "/api/v2/post-authentication/chat-data" -> ok(
                    JSONObject().put("conversationData", JSONObject().put("conversations", JSONArray()
                        .put(JSONObject().put("author1", f.me).put("author2", f.host)))).toString())
                path == "/v4/inbox" -> ok(f.grindr().toString())
                path == "/v5/chat/conversation/900/message" -> ok(
                    """{"messages":[{"messageId":"m1","senderId":222,"type":"Text","body":{"text":"Hola"},"timestamp":1800000000000}]}""")
                else -> ok("")
            }
        }
    }

    @Test fun parsesSniffiesGroupsMembersAndPrivateMessages() {
        val feed = GroupParser.feed(f.feed(), f.me, LatLng(40.76, -111.89))
        assertEquals(4, feed.groups.size)
        val g = feed.groups.first { it.id == f.id(10) }
        assertEquals("Café y conversación", g.name)
        assertEquals(GroupMembership.ATTENDING, g.membership)
        assertEquals(3, g.memberCount)
        assertEquals(listOf(f.host, f.friend, f.me), g.members.map { it.id })
        assertTrue(g.members.first().host)
        assertNotNull(g.distanceMiles)
        assertEquals("Calle Principal 10", g.address)
        assertEquals(3, feed.messages[g.id]!!.size)
        assertTrue(feed.messages[g.id]!!.any { it.mine })
        assertNull(feed.messages[f.id(11)])
        val other = feed.groups.first { it.id == f.id(11) }
        assertFalse(other.canPost)
        assertEquals("", other.address)
        assertEquals(GroupMembership.INVITED, feed.groups.first { it.id == f.id(12) }.membership)
        val hosted = feed.groups.first { it.id == f.id(13) }
        assertEquals(GroupMembership.HOST, hosted.membership)
        assertNull(hosted.distanceMiles)
        assertEquals("Daniel", feed.users[f.host]!!.name)
        assertEquals(34, feed.users[f.host]!!.age)
        assertTrue(feed.users[f.host]!!.online)
    }

    @Test fun respectsHiddenDetailsAndRejectsUnsafeMedia() {
        val g = f.group(20, "Privado", "none")
        g.put("detailsPrivate", JSONObject().put("address", "Dirección secreta"))
        g.getJSONObject("detailsPublic").put("hideLocation", true)
            .put("nameClassification", "NSFW").put("redactedName", "Grupo")
            .put("images", JSONArray().put(JSONObject().put("path", "cover.jpg").put("classification", "NSFW")))
        val parsed = GroupParser.sniffies(g, f.me, LatLng(40.76, -111.89))!!
        assertEquals("", parsed.address)
        assertNull(parsed.distanceMiles)
        assertEquals("Grupo", parsed.name)
        assertTrue(parsed.sensitivePhoto)
        assertEquals(listOf("https://group.sniffiesassets.com/cover.jpg"), parsed.photo)
        assertTrue(GroupParser.image("https://example.com/a.jpg").isEmpty())
        assertTrue(GroupParser.image("http://group.sniffiesassets.com/a.jpg").isEmpty())
        assertTrue(GroupParser.image("../a.jpg").isEmpty())
        val hidden = f.user(f.friend, "Sam", 28)
        hidden.getJSONObject("data").put("isHidden", true)
        assertTrue(GroupParser.user(f.friend, hidden).hidden)
        val deleted = f.message(110, 10, f.host, "Borrado").put("isDeleted", true)
        assertEquals("", GroupParser.messages(listOf(deleted), f.me).single().body)
        assertTrue(GroupParser.feed(JSONObject().put("groups", JSONArray()), f.me, null).groups.isEmpty())
    }

    @Test fun parsesOnlyGrindrGroupConversations() {
        val data = f.grindr()
        data.getJSONArray("entries").put(data.getJSONArray("entries").getJSONObject(1))
        val g = GroupParser.grindr(data, "111").single()
        assertEquals("900", g.id)
        assertEquals(3, g.memberCount)
        assertEquals("Leo", g.members[1].name)
        assertEquals(29, g.members[1].age)
        assertTrue(g.canPost)
        val messages = GroupParser.grindrMessages(JSONObject(
            """{"messages":[{"messageId":"1","senderId":111,"type":"Text","body":{"text":"Hola"}},{"messageId":"2","senderId":222,"type":"Text","unsent":true,"body":{"text":"Oculto"}}]}"""
        ), g.id, "111")
        assertTrue(messages[0].mine)
        assertEquals("", messages[1].body)
    }

    @Test fun usesAuthenticatedCachedRequestsAndSendsExplicitPayloads() = runBlocking {
        transport()
        val client = sniffies()
        val store = CommunityGroupsStore(client, grindr(), spacingMs = 0)
        store.refreshList()
        assertNull(store.error)
        assertEquals(5, store.groups.size)
        val initial = calls.size
        store.refreshList()
        assertEquals(initial, calls.size)
        val key = "sniffies:" + f.id(10)
        store.open(key)
        assertNull(store.error)
        assertEquals(f.id(10), store.selected?.id)
        assertTrue(calls.any { it.path.startsWith("/api/group/id?groupId=" + f.id(10)) })
        assertTrue(calls.filter { it.path.startsWith("/api/") }.all { it.cookie?.contains("access_token=test-token") == true })

        assertTrue(store.send(key, "  Hola grupo  "))
        val sent = JSONObject(calls.single { it.path == "/api/group/submit-message" }.body)
        assertEquals(f.id(10), sent.getString("groupId"))
        assertEquals("Hola grupo", sent.getString("body"))
        assertTrue(sent.isNull("file"))

        assertFalse(store.send("sniffies:" + f.id(11), "No permitido"))
        assertEquals(1, calls.count { it.path == "/api/group/submit-message" })

        val other = "sniffies:" + f.id(11)
        assertTrue(store.act(other, GroupAction.REQUEST, false))
        assertEquals(f.id(11), JSONObject(calls.single { it.path == "/api/group/send-invite-request-to-host" }.body).getString("groupId"))
        assertEquals(GroupMembership.REQUESTED, store.groups.first { it.key == other }.membership)

        assertTrue(store.act("sniffies:" + f.id(12), GroupAction.ACCEPT, false))
        assertTrue(store.act(key, GroupAction.LEAVE, false))
        assertTrue(store.messages[key].isNullOrEmpty())

        val gk = "grindr:900"
        store.open(gk)
        assertEquals("Hola", store.messages[gk]!!.single().body)
        assertTrue(store.send(gk, "Saludos"))
        val gs = JSONObject(calls.single { it.path == "/v4/chat/message/send" }.body)
        assertEquals("Group", gs.getJSONObject("target").getString("type"))
        assertEquals(900, gs.getJSONObject("target").getInt("targetId"))

        client.logout()
        val before = calls.size
        assertFalse(store.send("sniffies:" + f.id(13), "Otra sesión"))
        assertEquals(before, calls.size)
    }

    @Test fun premiumRejectionDisablesFurtherSending() = runBlocking {
        transport(402, """{"message":"Premium required"}""")
        val store = CommunityGroupsStore(sniffies(), null, spacingMs = 0)
        store.refreshList()
        val key = "sniffies:" + f.id(10)
        assertFalse(store.send(key, "Hola"))
        assertTrue(key in store.premiumBlocked)
        assertEquals(R.string.groups_premium, store.error?.resource)
        assertFalse(store.send(key, "Hola otra vez"))
        assertEquals(1, calls.count { it.path == "/api/group/submit-message" })
    }

    @Test fun rateLimitStopsRepeatedRequests() = runBlocking {
        var count = 0
        HTTP.testTransport = {
            count++
            HttpResult(429, "{}", mapOf("Retry-After" to listOf("60")))
        }
        val store = CommunityGroupsStore(sniffies(), null, spacingMs = 0)
        store.refreshList()
        assertEquals(R.string.groups_error_rate, store.error?.resource)
        store.refreshList(force = true)
        assertEquals(1, calls.size + count)
    }
}
