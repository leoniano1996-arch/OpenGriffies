package website.ctrlaltorion.opengriffies

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoUploadRequestTest {
    data class Captured(val method: String, val url: String, val contentType: String?, val body: ByteArray)

    private val requests = ArrayList<Captured>()

    @After
    fun tearDown() {
        HTTP.testTransport = null
    }

    private fun image(width: Int = 300, height: Int = 200, format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.TRANSPARENT)
        return ByteArrayOutputStream().use {
            bmp.compress(format, 90, it)
            it.toByteArray()
        }
    }

    private fun capture(grindrUploadStatus: Int = 200, sniffiesRegisterStatus: Int = 200) {
        HTTP.testTransport = { request: Request ->
            val buffer = Buffer()
            request.body?.writeTo(buffer)
            val url = request.url.toString()
            requests.add(
                Captured(
                    request.method,
                    url,
                    request.header("Content-Type") ?: request.body?.contentType()?.toString(),
                    buffer.readByteArray(),
                ),
            )
            when {
                url.endsWith("/api/upload-signature") -> {
                    val name = JSONObject(String(requests.last().body, Charsets.UTF_8)).getString("fileName")
                    HttpResult(
                        200,
                        JSONObject()
                            .put("url", "https://sniffies-chat-photos.s3.us-west-2.amazonaws.com/tmp/" + name)
                            .put("key", "tmp/" + name)
                            .toString(),
                        emptyMap(),
                    )
                }
                url.endsWith("/api/visitor/current/set-chat-photo") -> HttpResult(sniffiesRegisterStatus, if (sniffiesRegisterStatus == 415) """{"error":"rejected"}""" else "{}", emptyMap())
                url.contains("/chat/media/upload") -> HttpResult(grindrUploadStatus, JSONObject().put("mediaId", 123).toString(), emptyMap())
                else -> HttpResult(200, "{}", emptyMap())
            }
        }
    }

    private fun sniffies() = SniffiesClient(
        SniffiesSession(
            jar = mutableMapOf("access_token" to "test-token", "id" to "0123456789abcdef01234567"),
            apiHost = "uswapi.sniffies.com",
            email = "test@example.com",
            ownLoc = null,
        ),
    ) {}

    private fun grindr() = GrindrClient(
        GrindrSession(
            email = "test@example.com",
            profileId = "111",
            sessionId = "0123456789abcdefghijklmnopqrstuvwxyz",
            authToken = "test-auth-token",
            device = "device;GLOBAL;2",
            exp = (System.currentTimeMillis() / 1000 + 3600).toInt(),
            geohash = "",
        ),
    ) {}

    private fun contentTypes(request: Captured) = request.contentType

    @Test
    fun sniffiesUploadsJpegToPresignedUrlLikeTheWebsite() = runBlocking {
        capture()
        val name = sniffies().uploadChatPhoto(image())
        assertEquals(3, requests.size)

        val signature = requests[0]
        assertEquals("POST", signature.method)
        assertEquals("https://uswapi.sniffies.com/api/upload-signature", signature.url)
        assertEquals("application/json", contentTypes(signature))
        val payload = JSONObject(String(signature.body, Charsets.UTF_8))
        assertEquals("chat", payload.getString("photoGroup"))
        assertEquals(name, payload.getString("fileName"))
        assertTrue(name.endsWith("-chat-pic.jpeg"))

        val put = requests[1]
        assertEquals("PUT", put.method)
        assertTrue(put.url.startsWith("https://sniffies-chat-photos.s3.us-west-2.amazonaws.com/"))
        assertEquals("image/jpeg", put.contentType)
        assertTrue(ImagePrep.isJpeg(put.body))
        val decoded = BitmapFactory.decodeByteArray(put.body, 0, put.body.size)
        assertEquals(Color.WHITE, decoded.getPixel(0, 0))

        val register = requests[2]
        assertEquals("POST", register.method)
        assertTrue(register.url.endsWith("/api/visitor/current/set-chat-photo"))
        assertEquals("application/json", register.contentType)
        assertEquals(name, JSONObject(String(register.body, Charsets.UTF_8)).getString("fileName"))
    }

    @Test
    fun sniffies415ReportsStepStatusAndBody() = runBlocking {
        capture(sniffiesRegisterStatus = 415)
        val error = runCatching { sniffies().uploadChatPhoto(image(format = Bitmap.CompressFormat.JPEG)) }.exceptionOrNull()
        assertTrue(error is ApiError)
        assertEquals(415, (error as ApiError).status)
        assertTrue(error.message, error.message.contains("415"))
        assertTrue(error.message, error.message.contains("set-chat-photo"))
        assertTrue(error.message, error.message.contains("rejected"))
        assertFalse(error.message.contains("may contain text"))
        val register = requests.first { it.url.endsWith("/api/visitor/current/set-chat-photo") }
        assertEquals("application/json", register.contentType)
        assertFalse(register.contentType!!.contains("charset"))
    }

    @Test
    fun grindrUploadsRawJpegNoLargerThan1024() = runBlocking {
        capture()
        grindr().sendPhoto("111:222", "g:222", image(width = 2400, height = 1600))
        val upload = requests.first { it.url.contains("/chat/media/upload") }
        assertEquals("POST", upload.method)
        assertEquals("https://grindr.mobi/v5/chat/media/upload?takenOnGrindr=false", upload.url)
        assertEquals("image/jpeg", upload.contentType)
        assertTrue(ImagePrep.isJpeg(upload.body))
        assertTrue(upload.body.size <= 1024 * 1024)
        val decoded = BitmapFactory.decodeByteArray(upload.body, 0, upload.body.size)
        assertEquals(1024, maxOf(decoded.width, decoded.height))
        val message = requests.first { it.url.endsWith("/v4/chat/message/send") }
        val body = JSONObject(String(message.body, Charsets.UTF_8))
        assertEquals("Image", body.getString("type"))
        assertEquals(123, body.getJSONObject("body").getInt("mediaId"))
    }

    @Test
    fun grindrUploadFailureNamesTheFailedStep() = runBlocking {
        capture(grindrUploadStatus = 500)
        val error = runCatching {
            grindr().sendPhoto("111:222", "g:222", image(format = Bitmap.CompressFormat.JPEG))
        }.exceptionOrNull()
        assertTrue(error is ApiError)
        assertEquals(500, (error as ApiError).status)
        assertTrue(error.message, error.message.startsWith("Photo upload: 500 at POST /v5/chat/media/upload"))
        assertFalse(requests.any { it.url.endsWith("/v4/chat/message/send") })
    }
}
