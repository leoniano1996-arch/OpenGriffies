package website.ctrlaltorion.opengriffies

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import coil.Coil
import coil.ImageLoader
import coil.intercept.Interceptor
import coil.request.ImageResult
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class CommunityAuthorsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val me = "000000000000000000000099"
    private fun id(i: Int) = String.format("%024x", i + 1)
    private fun postId(i: Int) = String.format("%024x", i + 1000)

    private val requests = Collections.synchronizedList(ArrayList<Pair<String, String>>())
    private val images = Collections.synchronizedList(ArrayList<String>())

    @After
    fun tearDown() {
        HTTP.testTransport = null
        PrivacyState.on = false
        Coil.reset()
    }

    private fun session() = SniffiesSession(
        jar = mutableMapOf("access_token" to "test-token", "id" to me),
        apiHost = "uswapi.sniffies.com",
        email = "test@example.com",
        ownLoc = listOf(-111.89, 40.76),
        accountType = "paid",
    )

    private fun ok(body: Any, status: Int = 200) = HttpResult(status, body.toString(), emptyMap())

    private fun user(i: Int): JSONObject {
        val profile = JSONObject()
            .put("blurb", listOf("Coffee and weekend hikes", "New in town", "Always up for a walk", "")[i % 4])
            .put("blurbClassification", "SFW")
            .put("extended", JSONObject().put("stats", JSONObject().put("age", 28 + i)))
            .put(
                "images",
                if (i == 2) JSONArray() else JSONArray()
                    .put(JSONObject().put("path", "private-" + i + ".jpg").put("classification", "NSFW").put("isPrimary", true))
                    .put(JSONObject().put("path", "portrait-" + i + ".jpg").put("classification", "SFW").put("isPrimary", false)),
            )
        if (i == 0) profile.put("displayName", "Alex")
        val data = JSONObject()
            .put("profile", profile)
            .put("location", JSONObject().put("coordinates", JSONArray().put(-111.89).put(40.76 + 0.01 * (i + 1))))
            .put("isBroadcasting", i != 1)
            .put("isLive", i == 0)
        return JSONObject().put("_id", id(i)).put("data", data)
    }

    private fun message(i: Int): JSONObject = JSONObject()
        .put("_id", postId(i))
        .put("author", id(i))
        .put("body", listOf("Anyone up for coffee this morning?", "Hello everyone!", "Great weather today", "See you there")[i % 4])
        .put("createdAt", System.currentTimeMillis() - (4 - i) * 60_000L)

    private fun photo(i: Int, suffix: String = "") =
        "https://profile.sniffiesassets.com/" + id(i) + "/portrait-" + i + suffix + ".jpg"

    private fun body(request: Request): String {
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    private fun transport(batchStatus: Int = 200) {
        HTTP.testTransport = { request ->
            val path = request.url.encodedPath
            val payload = body(request)
            requests.add(path to payload)
            when (path) {
                "/api/global-message/fetch" -> {
                    val second = message(1).put("file", "https://chat.sniffiesassets.com/" + id(1) + "/scene.jpg")
                    ok(JSONObject()
                        .put("messages", JSONArray().put(message(0)))
                        .put("otherMessages", JSONArray().put(second).put(message(2))))
                }
                "/api/user/partials" -> {
                    if (batchStatus != 200) ok("{}", batchStatus)
                    else {
                        val ids = JSONObject(payload).getJSONArray("userIds")
                        val out = JSONArray()
                        for (n in 0 until ids.length()) {
                            val i = (0..10).first { id(it) == ids.getString(n) }
                            out.put(user(i))
                        }
                        out.put(user(9)) // Unrequested users must be ignored.
                        ok(out)
                    }
                }
                "/api/user/full" -> {
                    val uid = JSONObject(payload).getString("userId")
                    ok(JSONObject().put("user", user((0..10).first { id(it) == uid })))
                }
                else -> ok("{}")
            }
        }
    }

    private fun count(path: String) = synchronized(requests) { requests.count { it.first == path } }

    @Test
    fun communityReadsOnlyAuthorIdsAndResolvesThemInOneBatch() = runBlocking {
        transport()
        val client = SniffiesClient(session()) {}
        val posts = client.community()
        assertEquals(3, posts.size)
        assertTrue(posts.all { it.photo.isEmpty() && it.authorInfo == null })

        val authors = client.communityAuthors(posts.map { it.author } + posts.first().author, false, {}) {}
        assertEquals(1, count("/api/user/partials"))
        assertEquals(0, count("/api/user/full"))
        assertEquals(setOf(id(0), id(1), id(2)), authors.keys)
        val alex = authors.getValue(id(0))
        assertEquals("Alex", alex.name)
        assertEquals(28, alex.age)
        assertTrue(alex.online)
        assertEquals(photo(0), alex.photo.first())
        assertEquals(photo(0, "-thumb"), alex.photo.last())
        assertEquals(0.7, alex.distanceMiles!!, 0.01)
        assertTrue(authors.getValue(id(1)).distanceHidden)
        assertNull(authors.getValue(id(1)).distanceMiles)
        assertTrue(authors.getValue(id(2)).photo.isEmpty())
        assertEquals("", authors.getValue(id(1)).name)
    }

    @Test
    fun embeddedAuthorsAreUsedAndMismatchedAuthorsIgnored() = runBlocking {
        val withUser = message(0).put("partialUser", user(0))
        val mismatch = message(1).put("partialUser", user(0))
        HTTP.testTransport = {
            ok(
                JSONObject()
                    .put("messages", JSONArray().put(withUser).put(mismatch).put(message(2)))
                    .put("partialUsers", JSONArray().put(user(2))),
            )
        }
        val posts = SniffiesClient(session()) {}.community().associateBy { it.id }
        assertEquals("Alex", posts.getValue(postId(0)).authorInfo?.name)
        assertEquals(28, posts.getValue(postId(0)).age)
        assertNull(posts.getValue(postId(1)).authorInfo)
        assertEquals(30, posts.getValue(postId(2)).age)
    }

    @Test
    fun unsupportedBatchFallsBackToIndividualProfiles() = runBlocking {
        transport(batchStatus = 404)
        var unsupported = false
        var paced = 0
        val client = SniffiesClient(session()) {}
        val authors = client.communityAuthors(listOf(id(0), id(1)), false, { paced++ }) { unsupported = true }
        assertTrue(unsupported)
        assertEquals(2, authors.size)
        assertEquals(2, count("/api/user/full"))
        assertEquals(3, paced)
    }

    @Test
    fun cacheDeduplicatesExpiresAndBacksOff() = runBlocking {
        var now = 0L
        val cache = CommunityAuthorCache(clock = { now }, spacingMs = 0)
        val calls = ArrayList<List<String>>()
        val fetch: suspend (List<String>, suspend () -> Unit) -> Map<String, CommunityAuthor> = { ids, pace ->
            pace()
            calls.add(ids)
            ids.associateWith { CommunityAuthor(name = "Author", age = 30) }
        }
        cache.load(listOf(id(0), id(0), id(1)), fetch = fetch)
        cache.load(listOf(id(0), id(1)), fetch = fetch)
        assertEquals(listOf(listOf(id(0), id(1))), calls)
        assertEquals(30, cache.get(id(0))?.age)

        now += 5 * 60_000L + 1
        var failures = 0
        cache.load((0 until 100).map { id(it) }) { _, pace ->
            pace()
            failures++
            throw ApiError(429, "Too many requests")
        }
        assertEquals(1, failures)
        assertEquals("Author", cache.get(id(0))?.name)
        cache.load(listOf(id(5)), fetch = fetch)
        assertEquals(1, calls.size)

        now += 120_001L
        cache.load(listOf(id(0)), fetch = fetch)
        assertEquals(2, calls.size)

        cache.clear()
        assertNull(cache.get(id(0)))
        cache.load(listOf(id(0)), valid = { false }, fetch = fetch)
        assertEquals(2, calls.size)
    }

    @Suppress("UNCHECKED_CAST")
    private fun setState(model: AppModel, name: String, value: Any?) {
        val field = AppModel::class.java.declaredFields.first { it.name == name + '$' + "delegate" }
        field.isAccessible = true
        (field.get(model) as MutableState<Any?>).value = value
    }

    private fun sample(i: Int, landscape: Boolean = false): File {
        val width = if (landscape) 1200 else 600
        val height = if (landscape) 800 else 600
        val file = File(rule.activity.cacheDir, "community-sample-" + i + "-" + landscape + ".png")
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val palettes = listOf(
            0xFFE9A66B.toInt() to 0xFF8C4F70.toInt(),
            0xFF65B5C5.toInt() to 0xFF245A78.toInt(),
            0xFF91B978.toInt() to 0xFF386B58.toInt(),
        )
        val colors = palettes[i % palettes.size]
        p.shader = android.graphics.LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), colors.first, colors.second, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        p.shader = null
        if (landscape) {
            p.color = 0xFFFFE8A8.toInt()
            c.drawCircle(850f, 210f, 110f, p)
            p.color = 0xFF214B52.toInt()
            val path = android.graphics.Path().apply {
                moveTo(0f, 800f); lineTo(0f, 570f); lineTo(320f, 270f); lineTo(610f, 540f)
                lineTo(850f, 390f); lineTo(1200f, 600f); lineTo(1200f, 800f); close()
            }
            c.drawPath(path, p)
        } else {
            p.color = 0xFFFFF0DC.toInt()
            c.drawCircle(300f, 190f, 105f, p)
            c.drawOval(110f, 320f, 490f, 720f, p)
        }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    private fun settle(times: Int = 8) {
        repeat(times) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))
            rule.mainClock.advanceTimeBy(200)
            java.lang.Thread.sleep(60)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun capture(name: String, view: android.view.View) {
        val dir = System.getenv("OG_COMMUNITY_SHOTS") ?: return
        File(dir).mkdirs()
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        File(dir, name + ".png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun communityListShowsAuthorsAndOpensPhotos() {
        transport()
        val model = AppModel(rule.activity.applicationContext)
        val clientField = AppModel::class.java.getDeclaredField("sniffiesClients")
        clientField.isAccessible = true
        val client = (clientField.get(model) as List<*>)[0] as SniffiesClient
        val sessionField = SniffiesClient::class.java.getDeclaredField("session")
        sessionField.isAccessible = true
        sessionField.set(client, session())
        setState(model, "sniffiesAccounts", listOf(SniffiesAccountInfo("s1", "test@example.com", premium = true)))
        setState(model, "sniffiesEmail", "test@example.com")

        val samples = (0..2).map { sample(it) }
        val landscape = sample(1, landscape = true)
        Coil.setImageLoader(
            ImageLoader.Builder(rule.activity)
                .allowHardware(false)
                .crossfade(false)
                .components {
                    add(object : Interceptor {
                        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                            val data = chain.request.data
                            if (data !is String || !data.startsWith("https://")) return chain.proceed(chain.request)
                            images.add(data)
                            // The second author's full-size photo fails, so the thumbnail must be used.
                            if (data == photo(1)) {
                                return coil.request.ErrorResult(null, chain.request, java.io.IOException("Missing full-size photo"))
                            }
                            val file = if (data.contains("chat.sniffiesassets.com")) landscape
                                else samples[(0..2).firstOrNull { data.contains(id(it)) } ?: 0]
                            return chain.proceed(chain.request.newBuilder().data(file).build())
                        }
                    })
                }
                .build(),
        )

        var openedProfile: Card? = null
        rule.setContent {
            OpenGriffiesTheme {
                CommunityScreen(
                    model = model,
                    onOpenProfile = { openedProfile = it },
                    onOpenHarem = {},
                    onOpenPhoto = {},
                )
            }
        }
        var tries = 0
        while (tries++ < 30 && (model.communityPosts.size < 3 || CommunityAuthors.card(model, model.communityPosts.first()).age == null)) {
            settle(1)
        }
        settle()
        assertEquals(3, model.communityPosts.size)
        assertEquals(1, count("/api/user/partials"))

        val first = model.communityPosts.first { it.author == id(0) }
        assertEquals("Alex", CommunityAuthors.card(model, first).name)

        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        settle()

        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        settle(2)
        rule.onNodeWithText("Alex, 28").assertIsDisplayed()
        rule.onNodeWithText("0.7 mi ·").assertIsDisplayed()
        rule.onNode(hasText("En línea ·") or hasText("Online ·")).assertIsDisplayed()
        rule.onNodeWithText("Coffee and weekend hikes").assertIsDisplayed()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        settle(2)
        rule.onNodeWithText("New in town, 29").assertIsDisplayed()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        settle(2)
        assertTrue(images.contains(photo(1, "-thumb")))
        capture("community", rule.activity.window.decorView)

        // The screen's background loader may still be filling in full profiles.
        // Pulling up the same author again must reuse the cached batch.
        settle(4)
        assertEquals("Alex", CommunityAuthors.card(model, first).name)
        assertEquals(1, count("/api/user/partials"))

        rule.onAllNodesWithContentDescription("View profile photo of Alex", useUnmergedTree = true).onFirst().performClick()
        settle(2)
        rule.onNodeWithContentDescription("Close photo").assertIsDisplayed()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        if (dialog?.window != null) capture("community-fullscreen", dialog.window!!.decorView)
        rule.onNodeWithContentDescription("Close photo").performClick()
        settle(2)

        rule.onNodeWithText("Alex, 28").performClick()
        settle(1)
        assertEquals(id(0), openedProfile?.id)
        assertEquals("Alex", openedProfile?.name)

        // Signing out must not reuse the previous account's results.
        sessionField.set(client, null)
        setState(model, "sniffiesInboxGeneration", model.sniffiesInboxGeneration + 1)
        assertEquals("", CommunityAuthors.card(model, first).name)
    }
}
