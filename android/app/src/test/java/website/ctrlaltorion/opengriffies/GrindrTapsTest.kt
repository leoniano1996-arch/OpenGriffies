package website.ctrlaltorion.opengriffies

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Modifier

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GrindrTapsTest {
    private data class Sent(val request: Request, val body: String)
    private val sent = mutableListOf<Sent>()
    private var status = 200
    private var response = """{"isMutual":false}"""
    private lateinit var field: java.lang.reflect.Field
    private var original: Any? = null

    private fun session(id: String = "111111") = GrindrSession(
        email = "test@example.com",
        profileId = id,
        sessionId = "test-session-id-0123456789",
        authToken = "test-auth-token",
        device = "device;GLOBAL",
        exp = (System.currentTimeMillis() / 1000 + 3600).toInt(),
        geohash = "",
    )

    private fun setField(value: Any?) {
        try {
            field.set(HTTP, value)
        } catch (e: IllegalAccessException) {
            val unsafeField = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe")
            unsafeField.isAccessible = true
            val unsafe = unsafeField.get(null)
            val c = unsafe.javaClass
            val base = c.getMethod("staticFieldBase", java.lang.reflect.Field::class.java).invoke(unsafe, field)
            val offset = c.getMethod("staticFieldOffset", java.lang.reflect.Field::class.java).invoke(unsafe, field) as Long
            c.getMethod("putObject", Any::class.java, Long::class.javaPrimitiveType, Any::class.java)
                .invoke(unsafe, base, offset, value)
        }
    }

    @Before
    fun intercept() {
        field = HTTP::class.java.declaredFields.first {
            it.name.startsWith("grindrClient") && it.name != "grindrCiphers" || it.name == "grindrClient"
        }
        field.isAccessible = true
        original = field.get(if (Modifier.isStatic(field.modifiers)) null else HTTP)
        val fake = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val buffer = Buffer()
            request.body?.writeTo(buffer)
            sent += Sent(request, buffer.readUtf8())
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("test")
                .body(response.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        setField(if (field.name != "grindrClient") lazyOf(fake) else fake)
    }

    @After
    fun restore() {
        setField(original)
    }

    @Test
    fun sendsEachTapTypeAsAuthenticatedJson() = runBlocking {
        val client = GrindrClient(session()) {}
        assertFalse(client.sendTap("g:222222", GrindrTapType.Friendly))
        response = """{"isMutual":true}"""
        assertTrue(client.sendTap("g:222222", GrindrTapType.Hot))
        response = """{"isMutual":false}"""
        assertFalse(client.sendTap("g:3000000000", GrindrTapType.Looking))

        assertEquals(3, sent.size)
        val recipients = listOf(222222L, 222222L, 3000000000L)
        sent.forEachIndexed { index, item ->
            assertEquals("POST", item.request.method)
            assertEquals("https://grindr.mobi/v2/taps/add", item.request.url.toString())
            assertEquals("Grindr3 test-session-id-0123456789", item.request.header("authorization"))
            assertEquals("application/json", item.request.body?.contentType()?.let { "${it.type}/${it.subtype}" })
            val body = JSONObject(item.body)
            assertEquals(setOf("recipientId", "tapType"), body.keys().asSequence().toSet())
            assertTrue(body.get("recipientId") is Number)
            assertTrue(body.get("tapType") is Number)
            assertEquals(recipients[index], body.getLong("recipientId"))
            assertEquals(index, body.getInt("tapType"))
        }
    }

    @Test
    fun reportsDuplicateAndServerErrorsWithoutRetrying() = runBlocking {
        val client = GrindrClient(session()) {}
        for (code in listOf(425, 400, 403, 500)) {
            status = code
            response = ""
            val error = try {
                client.sendTap("g:222222", GrindrTapType.Friendly)
                null
            } catch (e: ApiError) {
                e
            }
            assertEquals(code, error?.status)
        }
        assertEquals(4, sent.size)
    }

    @Test
    fun modelRoutesOnlyGrindrProfilesAndRejectsInvalidTargets() = runBlocking {
        val context: Context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("opengriffies", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("grindr", session().toJson().toString()).commit()
        try {
            val model = AppModel(context)
            val grindr = Card(id = "g:222222", source = Source.grindr)
            val sniffies = Card(id = "g:222222", source = Source.sniffies)
            assertTrue(model.canSendGrindrTap(grindr))
            assertFalse(model.canSendGrindrTap(sniffies))
            assertFalse(model.canSendGrindrTap(Card(id = "g:111111", source = Source.grindr)))
            assertFalse(model.canSendGrindrTap(Card(id = "g:bad", source = Source.grindr)))

            model.sendGrindrTap(grindr, GrindrTapType.Hot)
            assertEquals(1, sent.size)

            val rejected = listOf<suspend () -> Unit>(
                { model.sendGrindrTap(sniffies, GrindrTapType.Friendly) },
                { GrindrClient(session()) {}.sendTap("g:111111", GrindrTapType.Friendly) },
                { GrindrClient(session()) {}.sendTap("g:bad", GrindrTapType.Friendly) },
                { GrindrClient(null) {}.sendTap("g:222222", GrindrTapType.Friendly) },
            )
            val codes = rejected.map { action ->
                try {
                    action()
                    null
                } catch (e: ApiError) {
                    e.status
                }
            }
            assertEquals(listOf<Int?>(400, 400, 400, 401), codes)
            assertEquals(1, sent.size)
        } finally {
            prefs.edit().clear().commit()
        }
    }
}
