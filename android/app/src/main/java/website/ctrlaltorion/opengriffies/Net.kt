package website.ctrlaltorion.opengriffies

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.TlsVersion
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.OffsetDateTime
import java.util.Date
import java.util.concurrent.TimeUnit

class ApiError(val status: Int, override val message: String) : Exception(message)

data class HttpResult(val status: Int, val body: String, val headerFields: Map<String, List<String>>) {
    fun header(name: String): String? =
        headerFields.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

    fun json(): JSONObject? = try {
        JSONObject(body)
    } catch (e: Exception) {
        null
    }

    /** Cloudflare answers with an HTML page instead of JSON when it refuses a request. */
    val looksBlocked: Boolean
        get() {
            val s = body.take(600).trim().lowercase()
            return s.startsWith("<") || s.contains("cloudflare")
        }

    /** Cookies set by this response, by name. */
    fun cookies(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((k, list) in headerFields) {
            if (!k.equals("Set-Cookie", ignoreCase = true)) continue
            for (raw in list) {
                raw.split(";").forEachIndexed { index, part ->
                    val clean = part.trim()
                    if (index > 0 && !clean.contains("=")) return@forEachIndexed
                    val idx = clean.indexOf('=')
                    if (idx <= 0) return@forEachIndexed
                    val name = clean.substring(0, idx).trim()
                    val value = clean.substring(idx + 1).trim()
                    if (name.isNotEmpty()) out[name] = value
                }
            }
        }
        return out
    }
}

object HTTP {
    /** Lets unit tests inspect requests. Always null in the app. */
    @Volatile
    internal var testTransport: ((Request) -> HttpResult)? = null

    /**
     * Cipher suites in the order Grindr's Android app (OkHttp) sends them.
     * Open Grind documents this list in its Grindr API notes.
     */
    private val grindrCiphers = listOf(
        "TLS_AES_128_GCM_SHA256",
        "TLS_AES_256_GCM_SHA384",
        "TLS_CHACHA20_POLY1305_SHA256",
        "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
        "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
        "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384",
        "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
        "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256",
        "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256",
        "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA",
        "TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA",
        "TLS_RSA_WITH_AES_128_GCM_SHA256",
        "TLS_RSA_WITH_AES_256_GCM_SHA384",
        "TLS_RSA_WITH_AES_128_CBC_SHA",
        "TLS_RSA_WITH_AES_256_CBC_SHA",
    )

    private val modernTls = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
        .cipherSuites(*grindrCiphers.toTypedArray())
        .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
        .build()

    /** Plain client: normal redirects, for photos, maps and AI calls. */
    private val plainClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Grindr client set up like the official Android app, as Open Grind describes:
     * HTTP/2 first, no redirects, modern TLS with the app's cipher order,
     * no more than 20 requests to one host. OkHttp also sends the same HTTP/2
     * settings (16 MiB window) and adds Accept-Encoding: gzip itself.
     */
    private val grindrClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply { maxRequestsPerHost = 20 }
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectionSpecs(listOf(modernTls, ConnectionSpec.CLEARTEXT))
            .followRedirects(false)
            .followSslRedirects(false)
            .dispatcher(dispatcher)
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    private fun clientFor(grindr: Boolean): OkHttpClient = if (grindr) grindrClient else plainClient

    suspend fun send(
        method: String,
        url: String,
        headers: List<Pair<String, String>>,
        body: ByteArray? = null,
        service: String,
        grindr: Boolean = false,
    ): HttpResult = withContext(Dispatchers.IO) {
        try {
            val builder = Request.Builder().url(url)
            for ((k, v) in headers) builder.addHeader(k, v)
            val needsBody = method == "POST" || method == "PUT" || method == "PATCH"
            val contentType = headers.firstOrNull { it.first.equals("content-type", ignoreCase = true) }?.second
            val requestBody = when {
                body != null -> body.toRequestBody(contentType?.toMediaTypeOrNull())
                needsBody -> ByteArray(0).toRequestBody(null)
                else -> null
            }
            builder.method(method, requestBody)
            val request = builder.build()
            testTransport?.let { return@withContext it(request) }
            val call = clientFor(grindr).newCall(request)
            call.execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                return@withContext HttpResult(response.code, bytes.toString(Charsets.UTF_8), response.headers.toMultimap())
            }
        } catch (e: ApiError) {
            throw e
        } catch (e: Exception) {
            throw ApiError(502, "Could not reach $service.")
        }
    }

    /** GET raw bytes, for photos and other binary files. */
    suspend fun getBytes(url: String, headers: List<Pair<String, String>>, service: String): Pair<Int, ByteArray> = withContext(Dispatchers.IO) {
        try {
            val builder = Request.Builder().url(url).get()
            for ((k, v) in headers) builder.addHeader(k, v)
            val call = plainClient.newCall(builder.build())
            call.execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                return@withContext response.code to bytes
            }
        } catch (e: Exception) {
            throw ApiError(502, "Could not reach $service.")
        }
    }

    fun url(base: String, path: String, query: List<Pair<String, String>> = emptyList()): String {
        if (query.isEmpty()) return base + path
        val sb = StringBuilder(base + path)
        sb.append(if (base.contains("?")) "&" else "?")
        sb.append(query.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" })
        return sb.toString()
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
}

// MARK: Loose JSON reading, like the iOS app's JSON.swift

fun JSONObject.obj(key: String): JSONObject? = optJSONObject(key)
fun JSONObject.arr(key: String): JSONArray = optJSONArray(key) ?: JSONArray()

fun JSONObject.objs(key: String): List<JSONObject> {
    val a = optJSONArray(key) ?: return emptyList()
    val out = ArrayList<JSONObject>(a.length())
    for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }
    return out
}

fun JSONObject.str(key: String): String? = if (opt(key) is String) optString(key) else null

fun JSONObject.num(key: String): Double? = JSONValue.number(opt(key))

/** An id that may arrive as a number or a digit string. */
fun JSONObject.digits(key: String): String? {
    val v = opt(key)
    if (v is Boolean || v == null || v == JSONObject.NULL) return null
    if (v is Number) return v.toLong().toString()
    if (v is String && v.isNotEmpty() && v.all { it in '0'..'9' }) return v
    return null
}

fun JSONObject.raw(key: String): Any? = opt(key)?.takeIf { it != JSONObject.NULL }

fun JSONObject.strList(key: String): List<String> {
    val a = optJSONArray(key) ?: return emptyList()
    val out = ArrayList<String>()
    for (i in 0 until a.length()) {
        val v = a.opt(i)
        if (v is String) out.add(v) else if (v is JSONObject) {
            out.addAll(listOfNotNull(v.str("mediaHash")))
        }
    }
    return out
}

fun JSONObject.bool(key: String): Boolean = opt(key) as? Boolean ?: false

object JSONValue {
    fun number(value: Any?): Double? = when (value) {
        null, JSONObject.NULL, is Boolean -> null
        is Number -> value.toDouble()
        is String -> value.trim().toDoubleOrNull()
        else -> null
    }

    fun bounded(value: Any?, lo: Double, hi: Double): Double? {
        val n = number(value) ?: return null
        return if (n >= lo && n <= hi) n else null
    }

    fun age(value: Any?): Int? = bounded(value, 18.0, 120.0)?.toInt()
}

object Dates {
    /** ISO text or an epoch in seconds or milliseconds. */
    fun parse(value: Any?): Date? {
        when (value) {
            is Number -> {
                var n = value.toDouble()
                if (n <= 0) return null
                if (n < 10_000_000_000) n *= 1000
                return Date(n.toLong())
            }
            is String -> {
                val text = value.trim()
                if (text.isEmpty()) return null
                if (text.all { it in '0'..'9' }) return parse(text.toLong())
                return try {
                    Date.from(OffsetDateTime.parse(text).toInstant())
                } catch (e: Exception) {
                    null
                }
            }
            else -> return null
        }
    }
}

object IDs {
    /** A Sniffies object id: 24 lowercase hex characters. */
    fun isSniffies(value: String?): Boolean =
        value != null && value.length == 24 && value.all { it in '0'..'9' || it in 'a'..'f' }

    /** A Grindr conversation id: "<profileId>:<profileId>". */
    fun isGrindrConversation(value: String?): Boolean {
        if (value == null) return false
        val parts = value.split(":")
        return parts.size == 2 && parts.all { p -> p.isNotEmpty() && p.all { it in '0'..'9' } }
    }

    fun isGrindrHash(value: String?): Boolean =
        value != null && value.length in 6..128 && value.all { it.isAsciiLetterOrDigit() || it == '_' || it == '-' }

    fun isFileName(value: String?): Boolean =
        value != null && value.length in 1..96 &&
            value.all { it.isAsciiLetterOrDigit() || it == '.' || it == '_' || it == '-' }

    fun Char.isAsciiLetterOrDigit(): Boolean = this.code < 128 && (this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9')
}

object Geohash {
    private const val alphabet = "0123456789bcdefghjkmnpqrstuvwxyz"

    /** 12-character geohash, the precision Grindr's location call takes. */
    fun encode(lat: Double, lng: Double, length: Int = 12): String {
        var latLo = -90.0
        var latHi = 90.0
        var lngLo = -180.0
        var lngHi = 180.0
        val bits = intArrayOf(16, 8, 4, 2, 1)
        var even = true
        var bit = 0
        var chunk = 0
        val out = StringBuilder()
        while (out.length < length) {
            if (even) {
                val mid = (lngLo + lngHi) / 2
                if (lng >= mid) { chunk = chunk or bits[bit]; lngLo = mid } else lngHi = mid
            } else {
                val mid = (latLo + latHi) / 2
                if (lat >= mid) { chunk = chunk or bits[bit]; latLo = mid } else latHi = mid
            }
            even = !even
            if (bit < 4) bit++ else {
                out.append(alphabet[chunk])
                bit = 0
                chunk = 0
            }
        }
        return out.toString()
    }

    fun isValid(value: String?): Boolean =
        value != null && value.length == 12 && value.all { alphabet.contains(it) }

    /** The centre point of a geohash. */
    fun decode(value: String): LatLng? {
        if (value.isEmpty() || value.any { !alphabet.contains(it) }) return null
        var latLo = -90.0
        var latHi = 90.0
        var lngLo = -180.0
        var lngHi = 180.0
        var even = true
        for (c in value) {
            val index = alphabet.indexOf(c)
            if (index < 0) return null
            for (mask in intArrayOf(16, 8, 4, 2, 1)) {
                if (even) {
                    val mid = (lngLo + lngHi) / 2
                    if (index and mask != 0) lngLo = mid else lngHi = mid
                } else {
                    val mid = (latLo + latHi) / 2
                    if (index and mask != 0) latLo = mid else latHi = mid
                }
                even = !even
            }
        }
        return LatLng((latLo + latHi) / 2, (lngLo + lngHi) / 2)
    }

    /** Grindr locks an account when its location is set inside the UK. */
    fun inUK(lat: Double, lng: Double): Boolean = lat in 49.5..61.0 && lng in -8.5..2.0
}

data class LatLng(val lat: Double, val lng: Double)
