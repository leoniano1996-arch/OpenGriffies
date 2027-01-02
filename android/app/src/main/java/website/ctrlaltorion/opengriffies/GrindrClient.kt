package website.ctrlaltorion.opengriffies

import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.TimeZone
import java.util.UUID

class GrindrSession(
    var email: String,
    var profileId: String,
    var sessionId: String,
    var authToken: String,
    var device: String,
    var exp: Int,
    var geohash: String,
    /** Private key for signed Grindr uploads, as base64 PKCS#8. Empty until needed. */
    var deviceKey: String = "",
    var deviceKeyId: String = "",
) {
    val signedIn: Boolean get() = sessionId.length >= 20 && authToken.length >= 8 && device.contains(";")

    fun toJson(): JSONObject = JSONObject()
        .put("email", email)
        .put("profileId", profileId)
        .put("sessionId", sessionId)
        .put("authToken", authToken)
        .put("device", device)
        .put("exp", exp)
        .put("geohash", geohash)
        .put("deviceKey", deviceKey)
        .put("deviceKeyId", deviceKeyId)

    companion object {
        fun fromJson(text: String): GrindrSession? = try {
            val o = JSONObject(text)
            GrindrSession(
                email = o.optString("email"),
                profileId = o.optString("profileId"),
                sessionId = o.optString("sessionId"),
                authToken = o.optString("authToken"),
                device = o.optString("device"),
                exp = o.optInt("exp"),
                geohash = o.optString("geohash"),
                deviceKey = o.optString("deviceKey"),
                deviceKeyId = o.optString("deviceKeyId"),
            )
        } catch (e: Exception) {
            null
        }
    }
}

/** Grindr wants the account's phone number checked by text message before it gives out a session. */
class GrindrVerificationNeeded(val profileId: String) :
    Exception("Grindr needs to verify this account by text message. Enter the phone number for the account.")

private data class PendingVerification(
    val email: String,
    val password: String,
    val device: String,
    val profileId: String,
)

/** Port of the Grindr half of ctrlaltorion's server.py. */
class GrindrClient(session: GrindrSession?, private val persist: (GrindrSession?) -> Unit) {
    companion object {
        const val origin = "https://grindr.mobi"
        const val userAgent = "grindr3/26.25.0.197500;197500;Free;Android 14;Pixel 8;Google"

        fun photoURLs(hash: String, large: Boolean = false): List<String> {
            val thumb = "https://cdns.grindr.com/images/thumb/320x320/$hash"
            val full = "https://cdns.grindr.com/images/profile/1024x1024/$hash"
            return if (large) listOf(full, thumb) else listOf(thumb, full)
        }

        /** True when Grindr says the account must pass a phone check first. */
        private fun verificationRequired(data: JSONObject): Boolean {
            val code = JSONValue.number(data.raw("code"))?.toInt() ?: -1
            val message = (data.str("message") ?: data.str("title") ?: data.str("type") ?: "").lowercase()
            return code == 30 || message.contains("verification_required") || message.contains("verification required")
        }

        private fun digitsOnly(text: String): String = text.filter { it in '0'..'9' }

        private fun smsMessage(result: HttpResult): String {
            if (result.looksBlocked) return "Grindr's network check refused the request from this phone."
            val data = result.json()
            val message = data?.str("message") ?: ""
            if (message.isNotEmpty()) return message
            if (result.status == 401 || result.status == 403) return "Grindr did not accept that phone number or code."
            return "Grindr did not accept the request (${result.status})."
        }
    }

    @Volatile
    private var session: GrindrSession? = if (session?.signedIn == true) session else null
    private val removed = java.util.Collections.synchronizedSet(HashSet<String>())
    /** The sign-in that asked for phone verification, kept until the code is checked. */
    @Volatile
    private var pendingVerification: PendingVerification? = null

    val signedIn: Boolean get() = session?.signedIn == true
    val email: String? get() = session?.email
    val profileId: String get() = session?.profileId ?: ""
    val savedGeohash: String? get() = session?.geohash?.takeIf { Geohash.isValid(it) }

    // MARK: Requests

    private fun newDevice(): String {
        val bytes = ByteArray(8)
        SecureRandom().nextBytes(bytes)
        val hex = bytes.joinToString("") { String.format("%02x", it) }
        return "$hex;GLOBAL;2;8026152960;2400x1080;${UUID.randomUUID().toString().lowercase()}"
    }

    private fun headers(device: String, sessionId: String?, realDevice: Boolean, contentType: String?): List<Pair<String, String>> {
        val list = ArrayList<Pair<String, String>>()
        if (realDevice) list.add("requirerealdeviceinfo" to "true")
        if (sessionId != null) list.add("authorization" to "Grindr3 $sessionId")
        list.add("l-time-zone" to TimeZone.getDefault().id)
        if (sessionId != null) list.add("l-grindr-roles" to "[FREE]")
        list.add("l-device-info" to device)
        list.add("accept" to "application/json")
        list.add("user-agent" to userAgent)
        list.add("l-locale" to "en_US")
        list.add("accept-language" to "en-US")
        if (contentType != null) list.add("content-type" to contentType)
        return list
    }

    private suspend fun raw(
        method: String,
        path: String,
        body: JSONObject? = null,
        bytes: Pair<ByteArray, String>? = null,
        device: String,
        sessionId: String?,
        realDevice: Boolean = false,
        extraHeaders: List<Pair<String, String>> = emptyList(),
    ): HttpResult {
        val url = HTTP.url(origin, path)
        val payload = bytes?.first ?: body?.toString()?.toByteArray(Charsets.UTF_8)
        val contentType = bytes?.second ?: if (payload == null) null else "application/json; charset=utf-8"
        return HTTP.send(
            method, url,
            headers(device, sessionId, realDevice, contentType) + extraHeaders,
            payload, "Grindr",
            grindr = true,
        )
    }

    /** Signed-in call. Renews the session first when it is about to expire, and once on a 401. */
    private suspend fun call(
        method: String,
        path: String,
        body: JSONObject? = null,
        bytes: Pair<ByteArray, String>? = null,
    ): HttpResult {
        refreshIfNeeded()
        val current = session ?: throw ApiError(401, "Sign in to Grindr.")
        var result = raw(method, path, body, bytes, current.device, current.sessionId)
        if (result.status == 401) {
            refreshIfNeeded(force = true)
            val renewed = session ?: throw ApiError(401, "Sign in to Grindr.")
            result = raw(method, path, body, bytes, renewed.device, renewed.sessionId)
        }
        return result
    }

    private fun errorMessage(result: HttpResult): String {
        if (result.looksBlocked) return "Grindr's network check refused the request from this phone."
        val data = result.json()
        if (data != null) {
            val message = data.str("message") ?: data.str("title") ?: ""
            if (verificationRequired(data)) {
                return "Grindr needs to verify this account by text message."
            }
            if (message.uppercase().replace(" ", "_") == "INVALID_INPUT_PARAMETERS") {
                return "That Grindr email or password was not accepted."
            }
            if (message == "ACCOUNT_BANNED") {
                return "Grindr blocked the sign-in. Open the official app once, then try again."
            }
            if (data.str("type") == "urn:gr:err:geo_hash_decode") {
                return "Grindr needs a location. Turn on Live location."
            }
        }
        if (result.status == 401 || result.status == 403) return "Grindr asked you to sign in again."
        return "Grindr did not accept the request (${result.status})."
    }

    private fun requireOK(result: HttpResult, ok: Set<Int> = setOf(200)): HttpResult {
        if (!ok.contains(result.status)) {
            throw ApiError(if (result.status == 0) 502 else result.status, errorMessage(result))
        }
        return result
    }

    private fun jwtExp(token: String): Int {
        val parts = token.split(".")
        if (parts.size < 2) return 0
        var part = parts[1].replace('-', '+').replace('_', '/')
        part += "=".repeat((4 - part.length % 4) % 4)
        return try {
            val data = android.util.Base64.decode(part, android.util.Base64.DEFAULT)
            val claims = JSONObject(String(data, Charsets.UTF_8))
            (JSONValue.number(claims.opt("exp")) ?: 0.0).toInt()
        } catch (e: Exception) {
            0
        }
    }

    @Synchronized
    private fun store(email: String, data: JSONObject, device: String) {
        val sessionId = data.str("sessionId")
        val authToken = data.str("authToken")
        if (sessionId == null || authToken == null) throw ApiError(502, "Grindr did not return a session.")
        val fresh = GrindrSession(
            email = email,
            profileId = data.digits("profileId") ?: session?.profileId ?: "",
            sessionId = sessionId,
            authToken = authToken,
            device = device,
            exp = jwtExp(sessionId),
            geohash = if (session?.email.equals(email, ignoreCase = true)) (session?.geohash ?: "") else "",
            deviceKey = if (session?.email.equals(email, ignoreCase = true)) (session?.deviceKey ?: "") else "",
            deviceKeyId = if (session?.email.equals(email, ignoreCase = true)) (session?.deviceKeyId ?: "") else "",
        )
        session = fresh
        persist(fresh)
    }

    // MARK: Sign-in

    suspend fun login(email: String, password: String) {
        val clean = email.trim()
        if (!clean.contains("@") || clean.length > 200 || clean.any { it.isWhitespace() }) {
            throw ApiError(400, "Enter the email on the Grindr account.")
        }
        if (password.isEmpty() || password.length > 200) {
            throw ApiError(400, "Enter the password.")
        }
        val device = if (session?.email.equals(clean, ignoreCase = true)) (session?.device ?: newDevice()) else newDevice()
        val body = JSONObject()
            .put("email", clean)
            .put("password", password)
            .put("token", JSONObject.NULL)
            .put("geohash", JSONObject.NULL)
        pendingVerification = null
        val result = raw("POST", "/v8/sessions", body, device = device, sessionId = null, realDevice = true)
        if (result.status == 403) {
            val err = result.json()
            if (err != null && verificationRequired(err)) {
                val profileId = err.digits("profileId")
                    ?: throw ApiError(403, "Grindr needs to verify this account by text message. Open the official app once to verify it, then try again.")
                pendingVerification = PendingVerification(clean, password, device, profileId)
                throw GrindrVerificationNeeded(profileId)
            }
        }
        val data = if (result.status == 200 && !result.looksBlocked) result.json() else null
        if (data == null) {
            val status = if (result.status == 401 || result.status == 403) 401 else 502
            throw ApiError(status, errorMessage(result))
        }
        store(clean, data, device)
        removed.clear()
    }

    // MARK: Phone verification

    /** Ask Grindr to text a code to the phone number on the account. */
    suspend fun sendVerificationCode(countryCode: String, phoneNumber: String): String {
        val pending = pendingVerification
            ?: throw ApiError(400, "Sign in with the Grindr email and password first.")
        val country = digitsOnly(countryCode)
        val number = digitsOnly(phoneNumber)
        if (country.length !in 1..4) throw ApiError(400, "Enter the phone country code, for example 1.")
        if (number.length !in 6..15) throw ApiError(400, "Enter the phone number for the Grindr account.")
        val body = JSONObject().put("country_code", country).put("phone_number", number)
        val result = raw(
            "POST", "/v4/sms/verification/${pending.profileId}/sendcode", body,
            device = pending.device, sessionId = null, realDevice = true,
        )
        val data = result.json()
        if (result.status != 200 || data == null) {
            throw ApiError(if (result.status == 0) 502 else result.status, smsMessage(result))
        }
        val message = data.str("message") ?: ""
        return if (message.isEmpty()) "Code sent. Check the text messages on that phone." else message
    }

    /** Check the code Grindr texted, then finish the sign-in with the saved email and password. */
    suspend fun verifyCode(countryCode: String, phoneNumber: String, entered: String) {
        val pending = pendingVerification
            ?: throw ApiError(400, "Sign in with the Grindr email and password first.")
        val country = digitsOnly(countryCode)
        val number = digitsOnly(phoneNumber)
        val code = entered.trim()
        if (country.length !in 1..4 || number.length !in 6..15) {
            throw ApiError(400, "Enter the phone country code and number again.")
        }
        if (code.isEmpty() || code.length > 10) throw ApiError(400, "Enter the code from the text message.")
        val body = JSONObject()
            .put("country_code", country)
            .put("phone_number", number)
            .put("code", code)
        val result = raw(
            "POST", "/v4/sms/verification/${pending.profileId}/verifycode", body,
            device = pending.device, sessionId = null, realDevice = true,
        )
        if (result.status != 200) {
            throw ApiError(if (result.status == 0) 502 else result.status, smsMessage(result))
        }
        val signInBody = JSONObject()
            .put("email", pending.email)
            .put("password", pending.password)
            .put("token", JSONObject.NULL)
            .put("geohash", JSONObject.NULL)
        val signIn = raw("POST", "/v8/sessions", signInBody, device = pending.device, sessionId = null, realDevice = true)
        val signInData = signIn.json()
        if (signIn.status != 200 || signIn.looksBlocked || signInData == null || signInData.str("sessionId") == null) {
            if (signInData != null && verificationRequired(signInData)) {
                throw ApiError(403, "Grindr still needs a phone check on this account. Open the official app once to finish it, then try again.")
            }
            throw ApiError(if (signIn.status == 401 || signIn.status == 403) 401 else 502, errorMessage(signIn))
        }
        removed.clear()
        pendingVerification = null
        store(pending.email, signInData, pending.device)
    }

    fun clearVerification() {
        pendingVerification = null
    }

    @Synchronized
    fun logout() {
        session = null
        removed.clear()
        pendingVerification = null
        persist(null)
    }

    private suspend fun refreshIfNeeded(force: Boolean = false) {
        val current = session
        if (current == null || !current.signedIn) throw ApiError(401, "Sign in to Grindr.")
        if (!force && current.exp > System.currentTimeMillis() / 1000 + 90) return
        val body = JSONObject()
            .put("email", current.email)
            .put("authToken", current.authToken)
            .put("token", JSONObject.NULL)
            .put("geohash", JSONObject.NULL)
        val result = raw("POST", "/v8/sessions", body, device = current.device, sessionId = null, realDevice = true)
        val data = result.json()
        if (result.status != 200 || data == null || data.str("sessionId") == null) {
            throw ApiError(401, "Grindr asked you to sign in again.")
        }
        synchronized(this) {
            // A refresh that started before logout or a switch must not replace the active account.
            val active = session?.takeIf { it.email == current.email && it.profileId == current.profileId }
                ?: throw ApiError(401, "Sign in to Grindr.")
            if (active.sessionId == current.sessionId) store(current.email, data, current.device)
        }
    }

    // MARK: Location

    suspend fun moveAccount(geohash: String) {
        requireOK(call("PUT", "/v4/location", JSONObject().put("geohash", geohash)), setOf(200, 201, 204))
        rememberGeohash(geohash)
    }

    private fun rememberGeohash(geohash: String) {
        if (!Geohash.isValid(geohash)) return
        synchronized(this) {
            val current = session ?: return
            if (current.geohash == geohash) return
            current.geohash = geohash
            persist(current)
        }
    }

    // MARK: Grid

    private fun primaryHash(person: JSONObject): String? {
        for (key in listOf("profileImageMediaHash", "mediaHash", "primaryMediaHash")) {
            val value = person.str(key)
            if (IDs.isGrindrHash(value)) return value
        }
        person.str("primaryImageUrl")?.let { url ->
            val name = try { java.net.URL(url).path.substringAfterLast('/') } catch (e: Exception) { null }
            if (IDs.isGrindrHash(name)) return name
        }
        return person.strList("photoMediaHashes").firstOrNull { IDs.isGrindrHash(it) }
    }

    private fun miles(person: JSONObject): Double? {
        if (person.opt("showDistance") == false) return null
        val meters = JSONValue.bounded(person.raw("distanceMeters") ?: person.raw("distanceMetres") ?: person.raw("distance"), 0.0, 20_000_000.0)
            ?: return null
        return Math.round(meters / 1609.344 * 10) / 10.0
    }

    suspend fun grid(geohash: String, filters: GridFilters = GridFilters()): List<Card> {
        val params = ArrayList<Pair<String, String>>()
        params.add("nearbyGeoHash" to geohash)
        params.add("pageNumber" to "1")
        if (filters.onlineOnly) params.add("onlineOnly" to "true")
        if (filters.photoOnly) params.add("photoOnly" to "true")
        if (filters.ageActive) {
            params.add("ageMin" to filters.ageMin.toString())
            params.add("ageMax" to filters.ageMax.toString())
        }
        filters.heightMinCm?.let { params.add("heightCmMin" to it.toString()) }
        filters.heightMaxCm?.let { params.add("heightCmMax" to it.toString()) }
        filters.weightMinKg?.let { params.add("weightGramsMin" to Math.round(it * 1000).toString()) }
        filters.weightMaxKg?.let { params.add("weightGramsMax" to Math.round(it * 1000).toString()) }
        Choices.ids(Choices.bodies, filters.bodies).takeIf { it.isNotEmpty() }?.let { params.add("bodyTypes" to it.joinToString(",")) }
        Choices.ids(Choices.positions, filters.positions).takeIf { it.isNotEmpty() }?.let { params.add("sexualPositions" to it.joinToString(",")) }
        Choices.ids(Choices.tribes, filters.tribes).takeIf { it.isNotEmpty() }?.let { params.add("tribes" to it.joinToString(",")) }
        val path = HTTP.url("", "/v4/cascade", params)
        val result = requireOK(call("GET", path))
        val data = result.json() ?: throw ApiError(502, "Grindr returned an unreadable grid.")
        rememberGeohash(geohash)
        val hidden = HashSet<String>()
        val hiddenArr = data.optJSONArray("hiddenProfiles")
        if (hiddenArr != null) {
            for (i in 0 until hiddenArr.length()) {
                val v = hiddenArr.opt(i)
                when (v) {
                    is Number -> hidden.add(v.toLong().toString())
                    is String -> hidden.add(v)
                }
            }
        }
        val seen = HashSet<String>()
        val cards = ArrayList<Card>()
        for (item in data.objs("items")) {
            val kind = item.str("type")
            if (!kind.isNullOrEmpty() && !kind.lowercase().contains("profile")) continue
            val person = item.obj("data") ?: item
            val pid = person.digits("profileId") ?: continue
            if (hidden.contains(pid) || removed.contains(pid) || !seen.add(pid)) continue
            val presence = PresenceParser.grindr(person, PresenceSource.grid, filteredOnline = filters.onlineOnly)
            val online = presence.online == true
            cards.add(
                Card(
                    id = "g:$pid",
                    source = Source.grindr,
                    name = (person.str("displayName") ?: "").trim().take(40),
                    age = JSONValue.age(person.raw("age")),
                    distanceMiles = presence.distanceMiles,
                    online = online,
                    presence = presence,
                    photo = primaryHash(person)?.let { photoURLs(it) } ?: emptyList(),
                    blurb = (person.str("aboutMe") ?: "").trim().take(400),
                    traits = TraitParsing.grindr(person),
                    rightNow = person.str("rightNow"),
                ),
            )
        }
        return cards
    }

    // MARK: Inbox

    private fun previewText(preview: JSONObject): String {
        if (preview.opt("unsent") == true) return ""
        val text = preview.str("text")?.trim()
        if (!text.isNullOrEmpty()) return text.take(180)
        return when (preview.str("type") ?: "") {
            "Image", "ExpiringImage" -> "Photo"
            "Video", "PrivateVideo" -> "Video"
            "Audio" -> "Audio"
            "Location" -> "Location"
            "Giphy" -> "GIF"
            "Gaymoji" -> "Sticker"
            "Album", "ExpiringAlbum", "ExpiringAlbumV2" -> "Album"
            else -> ""
        }
    }

    suspend fun conversations(): List<Conversation> {
        val body = JSONObject()
            .put("unreadOnly", false)
            .put("chemistryOnly", false)
            .put("favoritesOnly", false)
            .put("rightNowOnly", false)
            .put("onlineNowOnly", false)
            .put("distanceMeters", JSONObject.NULL)
            .put("positions", JSONArray())
        val result = requireOK(call("POST", "/v4/inbox?page=1", body))
        val data = result.json() ?: throw ApiError(502, "Grindr returned an unreadable inbox.")
        val me = session?.profileId ?: ""
        val items = ArrayList<Conversation>()
        for (entry in data.objs("entries")) {
            val person = entry.obj("data") ?: JSONObject()
            val convoId = person.str("conversationId") ?: continue
            if (!IDs.isGrindrConversation(convoId)) continue
            val other = person.objs("participants").firstOrNull { p ->
                val id = p.digits("profileId")
                id != null && id != me
            } ?: continue
            val otherId = other.digits("profileId") ?: continue
            val preview = person.obj("preview") ?: JSONObject()
            val hash = other.str("primaryMediaHash")?.takeIf { IDs.isGrindrHash(it) }
            // Some inbox responses put onlineUntil on the conversation rather than the participant.
            val conversationStatus = person.raw("onlineUntil")?.let { JSONObject().put("onlineUntil", it) }
            val presence = PresenceParser.grindr(other, PresenceSource.partial, wrapper = conversationStatus)
            val online = presence.online == true
            items.add(
                Conversation(
                    conversationId = convoId,
                    userId = "g:$otherId",
                    source = Source.grindr,
                    name = (person.str("name") ?: "").trim().take(40),
                    age = null,
                    photo = hash?.let { photoURLs(it) } ?: emptyList(),
                    online = online,
                    unread = maxOf(0, (JSONValue.number(person.raw("unreadCount")) ?: 0.0).toInt()),
                    preview = previewText(preview),
                    lastAt = Dates.parse(person.raw("lastActivityTimestamp"))?.time,
                    mine = preview.digits("senderId") == me,
                    presence = presence,
                ),
            )
        }
        return items
    }

    // MARK: Threads

    private fun cdnURL(value: Any?): String? {
        val text = value as? String ?: return null
        if (text.length > 4000) return null
        val url = try { java.net.URL(text) } catch (e: Exception) { return null }
        if (url.protocol != "https" || url.userInfo != null) return null
        if (url.port != -1 && url.port != 443) return null
        val host = url.host.lowercase()
        if (host == "cdns.grindr.com" || host == "cdn.grindr.com") return text
        val suffix = ".cloudfront.net"
        if (host.endsWith(suffix)) {
            val label = host.removeSuffix(suffix)
            if (label.isNotEmpty() && label.all { it.isLetterOrDigit() || it == '-' }) return text
        }
        return null
    }

    suspend fun thread(conversationId: String): Thread {
        if (!IDs.isGrindrConversation(conversationId)) throw ApiError(400, "Unknown conversation.")
        val result = requireOK(call("GET", "/v5/chat/conversation/$conversationId/message"))
        val data = result.json() ?: throw ApiError(502, "Grindr returned an unreadable chat.")
        val me = session?.profileId ?: ""
        val messages = ArrayList<Message>()
        for (raw in data.objs("messages")) {
            val id = raw.str("messageId") ?: continue
            if (id.isEmpty() || id.length > 80) continue
            val sender = raw.digits("senderId") ?: ""
            val body = raw.obj("body") ?: JSONObject()
            val kind = raw.str("type") ?: ""
            val unsent = raw.opt("unsent") == true
            var image: List<String> = emptyList()
            if ((kind == "Image" || kind == "ExpiringImage") && !unsent) {
                cdnURL(body.raw("url"))?.let { image = listOf(it) }
            }
            var text: String? = null
            if (image.isEmpty() && !unsent) {
                val clean = (body.str("text") ?: "").trim()
                text = if (clean.isEmpty()) previewText(JSONObject().put("type", kind)) else clean.take(2000)
                if (text.isEmpty()) text = null
            }
            messages.add(
                Message(
                    id = id,
                    text = text,
                    image = image,
                    mine = sender.isNotEmpty() && sender == me,
                    at = Dates.parse(raw.raw("timestamp"))?.time,
                    canAppearInPhotoGallery = kind == "Image" && !unsent && image.isNotEmpty(),
                ),
            )
        }
        messages.sortBy { it.at ?: Long.MIN_VALUE }
        // Grindr reports when they last read, not which message. Seen = our latest message at or before it.
        var seen: String? = null
        val readAt = Dates.parse(data.raw("lastReadTimestamp"))?.time
        if (readAt != null) {
            seen = messages.lastOrNull { it.mine && (it.at ?: Long.MAX_VALUE) <= readAt }?.id
        }
        val otherProfile = data.obj("profile")
        val otherId = conversationId.split(":").firstOrNull { it != me }
        val threadPresence = otherProfile?.takeIf {
            it.digits("profileId") == null || it.digits("profileId") == otherId
        }?.let { PresenceParser.grindr(it, PresenceSource.partial) }
        return Thread(messages, seen, threadPresence)
    }

    private fun otherId(userId: String, conversationId: String?): String? {
        if (userId.startsWith("g:")) {
            val id = userId.removePrefix("g:")
            if (id.isNotEmpty() && id.all { it in '0'..'9' }) return id
        }
        val me = session?.profileId ?: ""
        if (conversationId != null && IDs.isGrindrConversation(conversationId) && me.isNotEmpty()) {
            val parts = conversationId.split(":")
            if (parts[0] == me) return parts[1]
            if (parts[1] == me) return parts[0]
        }
        return null
    }

    /** Send a text. Returns the conversation id. */
    suspend fun send(conversationId: String?, userId: String, text: String): String? {
        val clean = text.trim()
        if (clean.isEmpty()) throw ApiError(400, "Message is empty.")
        if (clean.length > 2000) throw ApiError(400, "Message is too long.")
        return deliver(conversationId, userId, "Text", JSONObject().put("text", clean))
    }

    private suspend fun deliver(conversationId: String?, userId: String, type: String, body: JSONObject): String? {
        val other = otherId(userId, conversationId) ?: throw ApiError(400, "Unknown profile.")
        val target = other.toIntOrNull() ?: throw ApiError(400, "Unknown profile.")
        val payload = JSONObject()
            .put("type", type)
            .put("target", JSONObject().put("type", "Direct").put("targetId", target))
            .put("body", body)
        val result = call("POST", "/v4/chat/message/send", payload)
        if (result.status == 403) throw ApiError(403, "Grindr will not deliver a message to that profile.")
        requireOK(result, setOf(200, 201))
        val convoId = result.json()?.str("conversationId")
        if (IDs.isGrindrConversation(convoId)) return convoId
        session?.profileId?.toIntOrNull()?.let { me ->
            return "${minOf(me, target)}:${maxOf(me, target)}"
        }
        return conversationId
    }

    /**
     * Upload a JPEG to Grindr's chat media and send it.
     *
     * `takenOnGrindr` uses the signed upload. Grindr then marks the photo as
     * "Taken on Grindr" and adds its timestamp stamp, the same as a photo from
     * the official in-app camera.
     */
    suspend fun sendPhoto(conversationId: String?, userId: String, image: ByteArray, takenOnGrindr: Boolean = false): String? {
        val jpeg = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ImagePrep.grindrChatJpeg(image) }
        var upload: HttpResult? = null
        var lastError: Exception? = null
        val attempts = if (takenOnGrindr) 2 else 1
        for (attempt in 0 until attempts) {
            try {
                val result = if (takenOnGrindr) {
                    signedChatUpload(jpeg)
                } else {
                    call("POST", "/v5/chat/media/upload?takenOnGrindr=false", bytes = jpeg to "image/jpeg")
                }
                if (result.status in 200..201) {
                    upload = result
                    break
                }
                val step = if (takenOnGrindr) {
                    "POST /v6/chat/media/upload"
                } else {
                    "POST /v5/chat/media/upload"
                }
                lastError = ApiError(
                    if (result.status == 0) 502 else result.status,
                    uploadFailure(step, result),
                )
            } catch (e: Exception) {
                lastError = e
            }
        }
        val ok = upload ?: throw lastError ?: ApiError(502, "Grindr did not accept the photo upload.")
        val mediaId = ok.json()?.let { JSONValue.number(it.opt("mediaId")) }?.toInt() ?: 0
        if (mediaId <= 0) throw ApiError(502, "Grindr did not accept the photo upload.")
        // Keep it in your Grindr photo drawer too, as the official app does. Not required to send.
        try { call("PUT", "/v4/chat/media/drawer/$mediaId") } catch (e: Exception) { /* best effort */ }
        return try {
            deliver(conversationId, userId, "Image", JSONObject().put("mediaId", mediaId))
        } catch (e: ApiError) {
            throw ApiError(e.status, "Photo upload: ${e.status} at POST /v4/chat/message/send: ${e.message.take(120)}")
        }
    }

    private fun uploadFailure(step: String, result: HttpResult): String {
        val snippet = result.body.replace(Regex("\\s+"), " ").trim().take(120)
        return "Photo upload: ${result.status} at $step: $snippet"
    }

    // MARK: Signed uploads (Taken on Grindr)

    private class DeviceSigningKey(val privateKey: PrivateKey, val keyId: String)

    private fun b64url(data: ByteArray): String =
        android.util.Base64.encodeToString(data, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)

    private fun b64urlDecode(text: String): ByteArray =
        android.util.Base64.decode(text, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING)

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun ecdsaSign(privateKey: PrivateKey, data: ByteArray): ByteArray {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(data)
        return signer.sign()
    }

    private fun androidId(): String = session?.device?.substringBefore(";") ?: ""

    /** The device key for this session. Makes and registers one the first time it is needed. */
    private suspend fun ensureDeviceKey(): DeviceSigningKey {
        val current = session ?: throw ApiError(401, "Sign in to Grindr.")
        if (current.deviceKey.isNotEmpty() && current.deviceKeyId.isNotEmpty()) {
            try {
                val key = KeyFactory.getInstance("EC")
                    .generatePrivate(PKCS8EncodedKeySpec(android.util.Base64.decode(current.deviceKey, android.util.Base64.DEFAULT)))
                return DeviceSigningKey(key, current.deviceKeyId)
            } catch (e: Exception) {
                /* make a new key below */
            }
        }
        val pair = try {
            val generator = KeyPairGenerator.getInstance("EC")
            generator.initialize(ECGenParameterSpec("secp256r1"))
            generator.generateKeyPair()
        } catch (e: Exception) {
            throw ApiError(502, "This phone could not make the key for a Taken on Grindr photo.")
        }
        val spki = pair.public.encoded
        val publicKey = b64url(spki)
        val keyId = b64url(sha256(spki))
        val challengeResult = call("POST", "/v1/verification/device-keys/challenge")
        val challenge = requireOK(challengeResult).json()?.str("challenge") ?: ""
        if (challenge.isEmpty()) throw ApiError(502, "Grindr did not send a device key challenge.")
        val message = "${current.profileId}|$keyId|$publicKey|${current.device.substringBefore(";")}|$challenge"
        val body = JSONObject()
            .put("publicKey", publicKey)
            .put("keyId", keyId)
            .put("registrationSignature", b64url(ecdsaSign(pair.private, message.toByteArray(Charsets.UTF_8))))
        requireOK(call("POST", "/v1/verification/device-keys", body))
        val latest = session ?: throw ApiError(401, "Sign in to Grindr.")
        latest.deviceKey = android.util.Base64.encodeToString(pair.private.encoded, android.util.Base64.NO_WRAP)
        latest.deviceKeyId = keyId
        persist(latest)
        return DeviceSigningKey(pair.private, keyId)
    }

    /** Upload to the signed endpoint. Grindr marks this media as Taken on Grindr. */
    private suspend fun signedChatUpload(jpeg: ByteArray): HttpResult {
        refreshIfNeeded()
        val key = ensureDeviceKey()
        val live = session ?: throw ApiError(401, "Sign in to Grindr.")
        val nonceBytes = ByteArray(32)
        SecureRandom().nextBytes(nonceBytes)
        val nonce = b64url(nonceBytes)
        val timestamp = System.currentTimeMillis().toString()
        val message = "${b64url(sha256(jpeg))}|$timestamp|${live.profileId}|${androidId()}|$nonce"
        val headers = listOf(
            "X-Key-Id" to key.keyId,
            "X-Sig" to b64url(ecdsaSign(key.privateKey, message.toByteArray(Charsets.UTF_8))),
            "X-Timestamp" to timestamp,
            "X-Nonce" to nonce,
        )
        return raw(
            "POST", "/v6/chat/media/upload?takenOnGrindr=true",
            bytes = jpeg to "image/jpeg",
            device = live.device, sessionId = live.sessionId,
            extraHeaders = headers,
        )
    }

    /** Your Grindr photo drawer (GET /v4/chat/media/drawer), newest photos first. */
    suspend fun drawerPhotos(albumAccount: String? = null): List<DrawerPhoto> {
        val result = if (albumAccount != null) ownedAlbumCall("GET", "/v4/chat/media/drawer", albumAccount)
            else call("GET", "/v4/chat/media/drawer")
        if (result.status != 200) return emptyList()
        val items = ArrayList<JSONObject>()
        // The answer is a list, or an object whose values hold the list.
        if (result.body.trimStart().startsWith("[")) {
            val arr = try { JSONArray(result.body) } catch (e: Exception) { null }
            if (arr != null) for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { items.add(it) }
        } else {
            val root = result.json() ?: return emptyList()
            for (key in root.keys()) {
                val arr = root.optJSONArray(key) ?: continue
                var got = 0
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { items.add(it); got++ }
                if (got > 0) break
            }
        }
        val out = ArrayList<DrawerPhoto>()
        for (item in items) {
            val mediaId = mediaIdString(item.raw("id")) ?: continue
            val url = drawerURL(item.raw("url")) ?: continue
            val ctype = (item.str("contentType") ?: "").substringBefore(";").trim().lowercase()
            if (ctype.startsWith("video/") || ctype.startsWith("audio/")) continue
            if (ctype.isNotEmpty() && !ctype.startsWith("image/")) continue
            if (ctype.isEmpty()) {
                val path = runCatching { java.net.URL(url).path.lowercase() }.getOrDefault("")
                if (listOf(".jpg", ".jpeg", ".png", ".webp", ".gif").none { path.endsWith(it) }) continue
            }
            val id = "grindr:$mediaId"
            if (out.any { it.id == id }) continue
            out.add(DrawerPhoto(id, Source.grindr, listOf(url), grindrMediaId = mediaId))
        }
        return out
    }

    /** Send a photo that is already in your Grindr drawer. */
    suspend fun sendDrawerPhoto(conversationId: String?, userId: String, mediaId: String): String? {
        val id = mediaId.toIntOrNull() ?: throw ApiError(400, "Unknown photo.")
        if (id <= 0) throw ApiError(400, "Unknown photo.")
        return deliver(conversationId, userId, "Image", JSONObject().put("mediaId", id))
    }

    private fun mediaIdString(value: Any?): String? {
        if (value is String) return value.takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }
        if (value is Number) {
            val n = value.toLong()
            return if (n > 0) n.toString() else null
        }
        return null
    }

    /** Only https Grindr CDN or CloudFront URLs are allowed in the drawer. */
    private fun drawerURL(value: Any?): String? {
        val text = value as? String ?: return null
        if (text.isEmpty() || text.length > 4000) return null
        val url = try { java.net.URL(text) } catch (e: Exception) { return null }
        if (url.protocol != "https") return null
        val host = url.host.lowercase()
        if (host == "cdns.grindr.com" || host == "cdn.grindr.com") return text
        val suffix = ".cloudfront.net"
        if (host.endsWith(suffix)) {
            val label = host.removeSuffix(suffix)
            if (label.isNotEmpty() && label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) return text
        }
        return null
    }

    // MARK: Profile and blocks

    fun allHashes(person: JSONObject): List<String> {
        val out = ArrayList<String>()
        primaryHash(person)?.let { out.add(it) }
        for (key in listOf("photoMediaHashes", "mediaHashes")) {
            val arr = person.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) {
                val v = arr.opt(i)
                val hash = when (v) {
                    is String -> v
                    is JSONObject -> v.str("mediaHash")
                    else -> null
                }
                if (IDs.isGrindrHash(hash) && !out.contains(hash)) out.add(hash!!)
            }
        }
        for (media in person.objs("medias")) {
            val hash = media.str("mediaHash")
            if (IDs.isGrindrHash(hash) && !out.contains(hash)) out.add(hash!!)
        }
        return out.take(12)
    }

    private fun names(value: Any?, table: Map<Int, String>): List<String> {
        val list: List<Any?> = when (value) {
            is JSONArray -> (0 until value.length()).map { value.opt(it) }
            null -> emptyList()
            else -> listOf(value)
        }
        val out = ArrayList<String>()
        for (item in list) {
            val n = JSONValue.number(item) ?: continue
            val name = table[n.toInt()] ?: continue
            if (!out.contains(name)) out.add(name)
        }
        return out
    }

    private fun statRows(person: JSONObject, distance: Double?): List<StatRow> {
        val rows = ArrayList<StatRow>()
        JSONValue.age(person.raw("age"))?.let { rows.add(StatRow("Age", it.toString())) }
        JSONValue.bounded(person.raw("height") ?: person.raw("heightCm"), 120.0, 230.0)?.let {
            rows.add(StatRow("Height", Units.height(it)))
        }
        var grams = JSONValue.number(person.raw("weight") ?: person.raw("weightGrams"))
        if (grams != null) {
            if (grams > 400) grams /= 1000
            if (grams in 40.0..320.0) rows.add(StatRow("Weight", Units.weight(grams)))
        }
        val bodies = mapOf(1 to "Toned", 2 to "Average", 3 to "Large", 4 to "Muscular", 5 to "Slim", 6 to "Stocky")
        val positions = mapOf(1 to "Top", 2 to "Bottom", 3 to "Versatile", 4 to "Vers bottom", 5 to "Vers top", 6 to "Side")
        val tribes = mapOf(
            1 to "Bear", 2 to "Clean-cut", 3 to "Daddy", 4 to "Discreet", 5 to "Geek", 6 to "Jock",
            7 to "Leather", 8 to "Otter", 9 to "Poz", 10 to "Rugged", 11 to "Trans", 12 to "Twink", 13 to "Sober",
        )
        names(person.raw("bodyType"), bodies).firstOrNull()?.let { rows.add(StatRow("Body type", it)) }
        names(person.raw("sexualPosition"), positions).firstOrNull()?.let { rows.add(StatRow("Position", it)) }
        val tribeList = names(person.raw("grindrTribes") ?: person.raw("tribes"), tribes)
        if (tribeList.isNotEmpty()) rows.add(StatRow("Tribes", tribeList.joinToString(", ")))
        val ethnicities = mapOf(
            1 to "Asian", 2 to "Black", 3 to "Latino", 4 to "Middle Eastern", 5 to "Mixed",
            6 to "Native American", 7 to "White", 8 to "Other", 9 to "South Asian",
        )
        val hivStatuses = mapOf(1 to "Negative", 2 to "Negative, on PrEP", 3 to "Positive", 4 to "Positive, undetectable")
        val ethnicity = optionLabels(person.raw("ethnicity"), ethnicities)
        if (ethnicity.isNotEmpty()) rows.add(StatRow("Ethnicity", ethnicity.joinToString(", ")))
        val hiv = optionLabels(person.raw("hivStatus"), hivStatuses)
        if (hiv.isNotEmpty()) rows.add(StatRow("HIV status", hiv.joinToString(", ")))
        Units.miles(distance)?.let { rows.add(StatRow("Distance", it)) }
        return rows
    }

    /** Read a Grindr field that can hold an id, a label, or a list of either. */
    private fun optionLabels(value: Any?, table: Map<Int, String>): List<String> {
        val list: List<Any?> = when (value) {
            is JSONArray -> (0 until value.length()).map { value.opt(it) }
            else -> listOf(value)
        }
        val out = ArrayList<String>()
        for (item in list) {
            val name = when (item) {
                is Number -> table[item.toInt()]
                is String -> item.takeIf { it.isNotEmpty() }
                else -> null
            } ?: continue
            if (!out.contains(name)) out.add(name)
        }
        return out
    }

    suspend fun profile(userId: String, card: Card?): Profile {
        val pid = otherId(userId, null) ?: throw ApiError(400, "Unknown profile.")
        val result = call("GET", "/v7/profiles/$pid")
        var person: JSONObject? = null
        if (result.status == 200) {
            val data = result.json()
            if (data != null) {
                person = data.objs("profiles").firstOrNull() ?: if (data.raw("profileId") != null) data else null
            }
        }
        if (person == null) {
            if (card != null) {
                return Profile(
                    id = userId, source = Source.grindr, name = card.name, age = card.age,
                    distanceMiles = card.distanceMiles, online = card.online, presence = Presence(),
                    photos = if (card.photo.isEmpty()) emptyList() else listOf(card.photo),
                    blurb = card.blurb, stats = emptyList(), conversationId = null,
                )
            }
            throw ApiError(if (result.status == 200) 404 else result.status, errorMessage(result))
        }
        val presence = PresenceParser.grindr(person, PresenceSource.detail)
        val distance = when (presence.distanceState) {
            DistanceState.visible -> presence.distanceMiles
            DistanceState.hidden -> null
            DistanceState.unknown -> card?.distanceMiles
        }
        val loc = person.obj("location") ?: JSONObject()
        val neighborhood = ProfileGeo.label(
            hood = listOf(
                person.raw("neighbourhood"), person.raw("neighborhood"), person.raw("suburb"), person.raw("district"),
                person.raw("area"), loc.raw("neighbourhood"), loc.raw("neighborhood"), loc.raw("suburb"), loc.raw("district"),
            ),
            city = listOf(person.raw("city"), person.raw("town"), loc.raw("city"), loc.raw("town")),
            name = listOf(person.raw("locationName"), person.raw("displayLocation"), loc.raw("name"), person.raw("city"), loc.raw("city")),
        )
        val point = ProfileGeo.point(person) ?: ProfileGeo.point(loc)
        return Profile(
            id = userId,
            source = Source.grindr,
            name = (person.str("displayName") ?: card?.name ?: "").take(40),
            age = JSONValue.age(person.raw("age")) ?: card?.age,
            distanceMiles = distance,
            presence = presence,
            online = presence.online ?: (card?.online ?: false),
            photos = allHashes(person).map { photoURLs(it, large = true) },
            blurb = (person.str("aboutMe") ?: card?.blurb ?: "").take(400),
            stats = statRows(person, distance),
            conversationId = null,
            neighborhood = neighborhood,
            latitude = point?.lat,
            longitude = point?.lng,
            rightNow = person.str("rightNow"),
        )
    }

    /** Sends one tap. Returns true when the other person also tapped us. */
    suspend fun sendTap(userId: String, type: GrindrTapType): Boolean {
        val pid = GrindrTaps.recipient(userId) ?: throw ApiError(400, "Unknown profile.")
        if (pid.toString() == session?.profileId) throw ApiError(400, "You can't tap your own profile.")
        val result = call("POST", GrindrTaps.path, GrindrTaps.body(pid, type))
        requireOK(result, setOf(200, 201, 204))
        return result.json()?.bool("isMutual") == true
    }

    /** Grindr only keeps a block for people you've chatted with, so a block that does not stick falls back to hiding the profile. */
    suspend fun block(userId: String) {
        val pid = otherId(userId, null) ?: throw ApiError(400, "Unknown profile.")
        if (pid == session?.profileId) throw ApiError(400, "You can't block your own profile.")
        requireOK(call("POST", "/v3/me/blocks/$pid"), setOf(200, 201, 204))
        val list = try { call("GET", "/v3.1/me/blocks") } catch (e: Exception) { null }
        val blocking = list?.json()?.optJSONArray("blocking") ?: JSONArray()
        var stuck = false
        for (i in 0 until blocking.length()) {
            val item = blocking.opt(i)
            val got = when (item) {
                is JSONObject -> item.digits("profileId")
                is Number -> item.toLong().toString()
                is String -> item
                else -> null
            }
            if (got == pid) stuck = true
        }
        if (list?.status == 200 && !stuck) {
            requireOK(call("POST", "/v1/me/hides/$pid"), setOf(200, 201, 204))
        }
        removed.add(pid)
    }

    // MARK: Views ("Viewed Me")

    /** Record that you opened a profile: POST /v5/views/{pid}. Best effort. */
    suspend fun recordView(profileId: String) {
        val me = session?.profileId ?: return
        if (!profileId.all { it in '0'..'9' } || profileId.isEmpty() || profileId == me) return
        try {
            call("POST", "/v5/views/$profileId", JSONObject().put("source", "UNKNOWN").put("foundVia", JSONObject.NULL))
        } catch (e: Exception) {
            // Recording a view is best effort.
        }
    }

    /** Grindr's "Viewed Me" list. Free accounts get locked previews without a profile id. */
    suspend fun views(): GrindrViews {
        val result = requireOK(call("GET", "/v7/views/list"))
        val data = result.json() ?: throw ApiError(502, "Grindr returned an unreadable view list.")
        val totalRaw = JSONValue.number(data.raw("totalViewers") ?: data.raw("totalCount") ?: data.raw("total")) ?: 0.0
        val total = totalRaw.toInt()

        fun viewer(person: JSONObject, locked: Boolean, row: Int): ViewCard? {
            val pid = person.digits("profileId")
            val hash = primaryHash(person)
            val id = when {
                pid != null -> "g:$pid"
                hash != null -> "h:$hash"
                else -> (if (locked) "locked:" else "viewer:") + row
            }
            val until = PresenceParser.time(person.raw("onlineUntil"))
            val photo = hash?.let { photoURLs(it) } ?: emptyList()
            val name = (person.str("displayName") ?: "").trim().take(40)
            if (pid == null && photo.isEmpty() && name.isEmpty()) return null
            val count = person.obj("viewedCount")?.let { JSONValue.number(it.raw("totalCount")) }?.toInt()
            val distance = if (pid != null) miles(person) else null
            val epoch = viewedEpoch(person.raw("lastViewed"))
            return ViewCard(
                id = id,
                locked = locked,
                name = name,
                photo = photo,
                distanceMiles = distance,
                online = until != null && until > System.currentTimeMillis(),
                viewedAt = epoch,
                viewedCount = count ?: 0,
                secret = person.opt("isSecretAdmirer") == true,
                age = JSONValue.age(person.raw("age")),
                photoHash = hash,
            )
        }

        val full = ArrayList<JSONObject>()
        val masked = ArrayList<JSONObject>()
        val items = data.optJSONArray("items")
        if (items != null) {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val kind = (item.str("type") ?: "").lowercase()
                if (kind.contains("advert")) continue
                val person = item.obj("data") ?: item
                if (kind.contains("full") || person.digits("profileId") != null) full.add(person) else masked.add(person)
            }
        } else {
            full.addAll(data.objs("profiles"))
            masked.addAll(data.objs("previews"))
        }
        val unlocked = ArrayList<ViewCard>()
        val seenIds = HashSet<String>()
        for ((i, person) in full.withIndex()) {
            val v = viewer(person, false, i) ?: continue
            if (!seenIds.add(v.id)) continue
            unlocked.add(v)
        }
        val unlockedHashes = unlocked.mapNotNull { it.photoHash }.toHashSet()
        val locked = ArrayList<ViewCard>()
        val lockedIds = HashSet<String>()
        for ((i, person) in masked.withIndex()) {
            val v = viewer(person, true, i) ?: continue
            if (unlocked.any { it.id == v.id }) continue
            if (v.photoHash != null && unlockedHashes.contains(v.photoHash)) continue
            if (!lockedIds.add(v.id)) continue
            locked.add(v)
        }
        unlocked.sortByDescending { it.viewedAt ?: 0L }
        locked.sortByDescending { it.viewedAt ?: 0L }
        return GrindrViews(maxOf(total, unlocked.size + locked.size), unlocked, locked)
    }

    private fun viewedEpoch(value: Any?): Long? {
        val n = JSONValue.number(value) ?: return null
        return if (n > 10_000_000_000) n.toLong() else (n * 1000).toLong()
    }

    // MARK: Right Now

    private fun ownRightNow(data: JSONObject): RightNowPost? {
        val post = data.optJSONObject("post") ?: data.takeIf { it.opt("id") != null } ?: return null
        val id = JSONValue.number(post.raw("id"))?.toLong() ?: return null
        if (id <= 0) return null
        return RightNowPost(
            id = id,
            text = post.str("activeText") ?: "",
            hosting = post.opt("hosting") == true,
            postStatus = (post.str("postStatus") ?: "").uppercase(),
            expiration = Dates.parse(post.raw("expiration"))?.time,
        )
    }

    /** How many Right Now posts the account may use. Zero means none. */
    /**
     * Nearby Right Now posts (GET /v4/rightnow/feed). Items carry the lat/lon Grindr shows
     * for each post. Read-only.
     */
    internal suspend fun rightNowFeed(): JSONObject {
        val result = requireOK(call("GET", "/v4/rightnow/feed?sort=NEWEST"))
        return result.json() ?: throw ApiError(502, "Grindr returned an unreadable Right Now feed.")
    }

    suspend fun rightNowEntitlements(): Int {
        val result = call("GET", "/v1/entitlements")
        if (result.status != 200) return 0
        val data = result.json() ?: return 0
        return (JSONValue.number(data.raw("rightNow")) ?: 0.0).toInt().coerceAtLeast(0)
    }

    /** Your post that is still up, or null when there is none. */
    suspend fun activeRightNowPost(): RightNowPost? {
        val result = call("GET", "/v3/rightnow/active-post")
        if (result.status == 404) return null
        if (result.status != 200) throw ApiError(result.status, errorMessage(result))
        val data = result.json() ?: return null
        val post = ownRightNow(data) ?: return null
        return post.takeIf { it.postStatus != "EXPIRED" }
    }

    /** Upload the photo for a Right Now post. Grindr wants a centred square crop. */
    suspend fun uploadRightNowMedia(jpeg: ByteArray, width: Int, height: Int): RightNowMedia {
        if (jpeg.isEmpty() || width <= 0 || height <= 0) throw ApiError(400, "That photo couldn't be read.")
        val side = minOf(width, height)
        val left = (width - side) / 2
        val top = (height - side) / 2
        val query = "?img_1_top=$top&img_1_left=$left&img_1_right=${left + side}&img_1_bottom=${top + side}"
        val result = call("POST", "/v1/media/upload$query", bytes = jpeg to "image/jpeg")
        requireOK(result, setOf(200, 201))
        val data = result.json()
        val id = JSONValue.number(data?.raw("mediaId"))?.toLong() ?: 0L
        if (id <= 0) throw ApiError(502, "Grindr did not accept the photo upload.")
        return RightNowMedia(mediaId = id, thumbnailUrl = data?.str("thumbnailUrl") ?: "")
    }

    private fun rightNowMedia(mediaId: Long?): JSONArray {
        val arr = JSONArray()
        if (mediaId != null) {
            arr.put(JSONObject().put("type", "image_v1").put("data", JSONObject().put("id", mediaId)))
        }
        return arr
    }

    private fun rightNowText(text: String): String {
        val clean = text.trim()
        if (clean.length > 140) throw ApiError(400, "Right Now text can be up to 140 characters.")
        return clean
    }

    /** Put a post up. `hosting` adds the purple house emblem. */
    suspend fun createRightNowPost(text: String, hosting: Boolean, mediaId: Long?): RightNowPost? {
        val clean = rightNowText(text)
        val point = savedGeohash?.let { Geohash.decode(it) }
        val body = JSONObject()
            .put("text", if (clean.isEmpty()) JSONObject.NULL else clean)
            .put("shareLocation", if (point == null) "NONE" else "DISTANCE_ONLY")
            .put("lat", point?.lat ?: JSONObject.NULL)
            .put("lon", point?.lng ?: JSONObject.NULL)
            .put("locationRadius", JSONObject.NULL)
            .put("media", rightNowMedia(mediaId))
            .put("hosting", hosting)
            .put("sharedFields", JSONArray())
        val result = call("POST", "/v3/rightnow/posts", body)
        requireOK(result, setOf(200, 201))
        return result.json()?.let { ownRightNow(it) }
    }

    /** Change your post. `hidden = true` takes it down. `mediaId = null` leaves no photo. */
    suspend fun updateRightNowPost(id: Long, text: String, hosting: Boolean, mediaId: Long?, hidden: Boolean? = null): RightNowPost? {
        val clean = rightNowText(text)
        val patch = JSONObject()
            .put("text", if (clean.isEmpty()) JSONObject.NULL else clean)
            .put("hosting", hosting)
            .put("media", rightNowMedia(mediaId))
            .put("sharedFields", JSONArray())
        if (hidden != null) patch.put("hidden", hidden)
        val result = call("PATCH", "/v3/rightnow/posts/$id", patch)
        requireOK(result, setOf(200, 201, 204))
        return result.json()?.let { ownRightNow(it) }
    }

    // MARK: Albums

    private fun safeHttps(value: Any?): String? {
        val text = value as? String ?: return null
        if (text.isEmpty() || text.length > 4000) return null
        val url = try { java.net.URL(text) } catch (e: Exception) { return null }
        if (url.protocol != "https" || url.userInfo != null) return null
        return text
    }

    /** Bind album reads and writes to the account that opened the picker. Do not replay writes. */
    private suspend fun ownedAlbumCall(method: String, path: String, account: String, body: JSONObject? = null): HttpResult {
        if (session?.email != account) throw ApiError(401, "Sign in to Grindr.")
        refreshIfNeeded()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val current = session?.takeIf { it.email == account } ?: throw ApiError(401, "Sign in to Grindr.")
        val result = raw(method, path, body, device = current.device, sessionId = current.sessionId)
        if (session?.email != account) throw ApiError(401, "The Grindr account changed.")
        return requireOK(result, setOf(200, 201, 202, 204))
    }

    suspend fun ownedAlbums(account: String): List<OwnedAlbum> {
        val rows = ownedAlbumCall("GET", "/v1/albums", account).json()?.optJSONArray("albums")
            ?: throw ApiError(502, "Grindr returned an unreadable album list.")
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.digits("albumId")?.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            OwnedAlbum(id, row.str("albumName").orEmpty(), row.optJSONArray("content")?.length() ?: 0, row.opt("isShareable") == true)
        }.distinctBy { it.id }
    }

    suspend fun createOwnedAlbum(name: String, account: String) {
        if (name.isEmpty() || name.length > 255) throw ApiError(400, "Enter an album name of up to 255 characters.")
        ownedAlbumCall("POST", "/v2/albums", account, JSONObject().put("albumName", name))
    }

    suspend fun addOwnedAlbumPhoto(mediaId: Long, albumId: Long, account: String) {
        if (mediaId <= 0 || albumId <= 0) throw ApiError(400, "Invalid album or photo.")
        ownedAlbumCall("POST", "/v1/albums/$albumId/content/chat/list-by-id?isFresh=false", account,
            JSONObject().put("ids", JSONArray().put(mediaId)))
    }

    suspend fun shareOwnedAlbum(albumId: Long, profileId: Long, expiry: AlbumShareExpiry, account: String) {
        if (albumId <= 0 || profileId <= 0) throw ApiError(400, "Invalid album or recipient.")
        ownedAlbumCall("POST", "/v4/albums/$albumId/shares", account, JSONObject().put("profiles", JSONArray()
            .put(JSONObject().put("profileId", profileId).put("expirationType", expiry.name))))
    }

    /** Albums other profiles shared with you (POST /v3/pressie-albums/feed). */
    suspend fun sharedAlbums(): List<SharedAlbum> {
        val result = requireOK(call("POST", "/v3/pressie-albums/feed", JSONObject()))
        val data = result.json() ?: throw ApiError(502, "Grindr returned an unreadable album list.")
        val out = ArrayList<SharedAlbum>()
        for (item in data.objs("sharedAlbums")) {
            val albumId = JSONValue.number(item.raw("albumId"))?.toLong() ?: continue
            if (albumId <= 0 || out.any { it.albumId == albumId }) continue
            val cover = item.obj("coverContent")
            val profile = item.obj("profile")
            val ownerId = profile?.digits("profileId")?.toLongOrNull() ?: item.digits("ownerProfileId")?.toLongOrNull()
            val until = PresenceParser.time(profile?.raw("onlineUntil"))
            out.add(
                SharedAlbum(
                    albumId = albumId,
                    name = (item.str("name") ?: "").trim().take(80),
                    viewable = item.opt("albumViewable") != false,
                    unseen = item.opt("hasUnseenContent") == true,
                    ownerId = ownerId,
                    ownerName = (profile?.str("name") ?: "").trim().take(40),
                    ownerPhoto = safeHttps(profile?.raw("profileUrl")),
                    cover = safeHttps(cover?.raw("location")) ?: safeHttps(cover?.raw("coverContent")),
                    imageCount = (JSONValue.number(item.raw("imageCount")) ?: 0.0).toInt(),
                    videoCount = (JSONValue.number(item.raw("videoCount")) ?: 0.0).toInt(),
                    online = until != null && until > System.currentTimeMillis(),
                ),
            )
        }
        return out
    }

    /** Open a shared album. Locked or expired albums come back with no content. */
    suspend fun album(albumId: Long): AlbumDetail {
        val result = requireOK(call("GET", "/v2/albums/$albumId"))
        val data = result.json() ?: throw ApiError(502, "Grindr returned an unreadable album.")
        val content = ArrayList<AlbumContent>()
        for (item in data.objs("content")) {
            val kind = (item.str("contentType") ?: "").lowercase()
            val url = safeHttps(item.raw("url")) ?: continue
            val thumb = safeHttps(item.raw("thumbUrl")) ?: safeHttps(item.raw("coverUrl")) ?: url
            val cid = JSONValue.number(item.raw("contentId"))?.toLong() ?: -(content.size + 1).toLong()
            if (content.any { it.contentId == cid }) continue
            content.add(AlbumContent(contentId = cid, contentType = kind, url = url, thumbUrl = thumb, isVideo = kind.startsWith("video/")))
        }
        return AlbumDetail(
            albumId = JSONValue.number(data.raw("albumId"))?.toLong() ?: albumId,
            name = (data.str("albumName") ?: data.str("name") ?: "").trim(),
            profileId = data.digits("profileId")?.toLongOrNull(),
            content = content,
        )
    }

    /** Tells Grindr you opened a shared album. Best effort. */
    suspend fun markAlbumViewed(albumId: Long) {
        try {
            call("GET", "/v3/albums/$albumId/view")
        } catch (e: Exception) {
            // Marking a view is best effort.
        }
    }

    /** Blurred teaser previews for an album the account cannot open. */
    suspend fun paywallAlbum(albumId: Long, ownerId: Long?): AlbumDetail? {
        suspend fun find(counterparty: Any): JSONObject? {
            val result = call("POST", "/v3/pressie-albums/feed/paywall/", JSONObject().put("counterpartyId", counterparty))
            if (result.status != 200) return null
            val data = result.json() ?: return null
            return data.objs("albumPaywallContent").firstOrNull { JSONValue.number(it.raw("albumId"))?.toLong() == albumId }
        }
        val entry = (if (ownerId != null) find(ownerId) else null) ?: find(JSONObject.NULL)
        val urls = ArrayList<String>()
        val seen = HashSet<String>()
        val list = entry?.arr("paywallUrls")
        if (list != null) {
            for (i in 0 until list.length()) {
                val url = safeHttps(list.opt(i)) ?: continue
                if (seen.add(url.substringBefore('?'))) urls.add(url)
            }
        }
        safeHttps(entry?.raw("paywallCoverUrl"))?.let { url ->
            if (seen.add(url.substringBefore('?'))) urls.add(url)
        }
        if (urls.isEmpty()) return null
        val content = urls.mapIndexed { i, url ->
            AlbumContent(contentId = -(i + 1).toLong(), contentType = "image/jpeg", url = url, thumbUrl = url)
        }
        return AlbumDetail(albumId = albumId, profileId = ownerId, content = content, locked = true)
    }

    suspend fun markRead(conversationId: String, messageId: String) {
        if (!IDs.isGrindrConversation(conversationId)) return
        if (messageId.isEmpty() || messageId.length > 80) return
        if (!messageId.all { it.isLetterOrDigit() || it in "_.:-" }) return
        val escaped = java.net.URLEncoder.encode(messageId, "UTF-8").replace("+", "%20")
        try {
            call("POST", "/v4/chat/conversation/$conversationId/read/$escaped")
        } catch (e: Exception) {
            // Read receipts are best effort.
        }
    }

    internal suspend fun groupsRequest(method: String, path: String, body: JSONObject? = null): HttpResult {
        val expected = session
        val result = call(method, path, body)
        val current = session
        if (expected == null || current == null || expected.profileId != current.profileId) {
            throw ApiError(409, "Grindr session changed. Reopen this view.")
        }
        return result
    }

}
