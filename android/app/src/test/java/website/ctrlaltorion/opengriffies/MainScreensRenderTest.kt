package website.ctrlaltorion.opengriffies

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import coil.Coil
import coil.ImageLoader
import coil.intercept.Interceptor
import coil.request.ImageResult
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-xhdpi")
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
class MainScreensRenderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val me = "000000000000000000000099"
    private fun id(i: Int) = String.format("%024x", i + 1)
    private fun cid(i: Int) = String.format("%024x", i + 3000)
    private fun pid(i: Int) = String.format("%024x", i + 5000)
    private val now = System.currentTimeMillis()
    private val names = listOf("Alex", "Marco", "Daniel", "Sam", "Chris", "Jordan", "Leo", "Andrés", "Noah", "Eli", "Tom", "Luis", "Ben", "Omar")
    private fun photo(i: Int) = "https://profile.sniffiesassets.com/" + id(i) + "/portrait-" + i + ".jpg"
    private lateinit var model: AppModel
    private var keyboard = false

    @After fun cleanup() {
        HTTP.testTransport = null
        Coil.reset()
        PrivacyState.on = false
    }

    @Suppress("UNCHECKED_CAST")
    private fun setState(name: String, value: Any?) {
        val field = AppModel::class.java.declaredFields.first { it.name == name + '$' + "delegate" }
        field.isAccessible = true
        (field.get(model) as MutableState<Any?>).value = value
    }

    private fun user(i: Int): JSONObject {
        val stats = JSONObject().put("age", 25 + i).put("heightInCm", 170 + i).put("weightInKg", 70 + i).put("body", "athletic")
        val extended = JSONObject()
            .put("stats", stats)
            .put("identity", JSONObject().put("ethnicity", "latino"))
            .put("sexuality", JSONObject().put("attitude", "vers").put("expression", JSONArray().put("jock")))
        val profile = JSONObject()
            .put("blurb", if (i % 2 == 0) "Coffee, music and weekend hikes in the mountains" else "New in town and always up for a walk")
            .put("blurbClassification", "SFW")
            .put("displayName", names[i % names.size])
            .put("extended", extended)
            .put("images", JSONArray().put(JSONObject().put("path", "portrait-" + i + ".jpg").put("classification", "SFW").put("isPrimary", true)))
        val data = JSONObject()
            .put("profile", profile)
            .put("distance", 0.4 + i * 0.7)
            .put("isBroadcasting", true)
            .put("connectUpdateTime", now - (i + 1) * 10 * 60_000L)
            .put("disconnectTime", if (i % 3 == 0) now - (i + 2) * 20 * 60_000L else now - i * 60_000L - 600_000L)
        if (i % 3 != 0) data.put("connectUpdateTime", now - 60_000L).put("disconnectTime", now - 120_000L)
        return JSONObject().put("_id", id(i)).put("data", data)
    }

    private fun arr(n: Int, f: (Int) -> Any): JSONArray = JSONArray().also { a -> for (i in 0 until n) a.put(f(i)) }

    private fun message(i: Int, mine: Boolean = false) = JSONObject()
        .put("_id", String.format("%024x", i + 1000))
        .put("author", if (mine) me else id((names.size - 1 - i) % names.size))
        .put("body", listOf(
            "Anyone up for coffee this morning near the park?",
            "The weather looks great for a walk today.",
            "Hello everyone! Happy new year.",
            "I'll be at the café around noon.",
        )[i % 4])
        .put("createdAt", now - (8 - i) * 60_000L)
        .also { if (i == 6) it.put("file", "https://chat.sniffiesassets.com/" + id(0) + "/scene.jpg") }

    private fun place(i: Int) = JSONObject()
        .put("_id", String.format("%024x", i + 5000))
        .put("distance", 0.3 + i * 0.8)
        .put("data", JSONObject()
            .put("name", listOf("Downtown Coffee House", "City Park", "Central Fitness", "The Corner Bar", "Riverside Café", "Sunset Lounge")[i])
            .put("type", if (i % 2 == 0) "cafe" else "bar")
            .put("description", "A friendly neighborhood spot.")
            .put("images", if (i == 3) JSONArray() else JSONArray().put(JSONObject()))
        )

    private fun sample(i: Int, landscape: Boolean): File {
        val w = if (landscape) 900 else 600
        val h = if (landscape) 600 else 600
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val palette = listOf(
            0xFFE9A66B.toInt() to 0xFF8C4F70.toInt(),
            0xFF65B5C5.toInt() to 0xFF245A78.toInt(),
            0xFF91B978.toInt() to 0xFF386B58.toInt(),
            0xFFB7A5E8.toInt() to 0xFF51457E.toInt(),
        )[i]
        p.shader = android.graphics.LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), palette.first, palette.second, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = 0xFFF7E8D5.toInt()
        if (landscape) {
            c.drawCircle(w * .72f, h * .28f, h * .12f, p)
            p.color = 0xFF244A50.toInt()
            c.drawRect(0f, h * .65f, w.toFloat(), h.toFloat(), p)
        } else {
            c.drawCircle(300f, 200f, 105f, p)
            c.drawOval(100f, 330f, 500f, 720f, p)
        }
        val f = File(rule.activity.cacheDir, "screen-" + i + "-" + landscape + ".png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    private fun composeView(v: View = rule.activity.window.decorView): View? {
        if (v.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return v
        if (v is ViewGroup) for (i in 0 until v.childCount) composeView(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun applyInsets() {
        val d = rule.activity.resources.displayMetrics.density
        fun px(dp: Int) = (dp * d).toInt()
        val top = Insets.of(0, px(28), 0, 0)
        val bottom = Insets.of(0, 0, 0, px(24))
        val ime = Insets.of(0, 0, 0, if (keyboard) px(300) else 0)
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), top)
            .setInsets(WindowInsetsCompat.Type.navigationBars(), bottom)
            .setInsets(WindowInsetsCompat.Type.tappableElement(), bottom)
            .setInsets(WindowInsetsCompat.Type.ime(), ime)
            .setVisible(WindowInsetsCompat.Type.statusBars(), true)
            .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
            .setVisible(WindowInsetsCompat.Type.ime(), keyboard)
            .build()
        rule.runOnUiThread { composeView()?.let { ViewCompat.dispatchApplyWindowInsets(it, insets) } }
    }

    private fun settle(n: Int = 5) {
        repeat(n) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(150))
            rule.mainClock.advanceTimeBy(150)
            java.lang.Thread.sleep(30)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun capture(name: String, suffix: String) {
        applyInsets()
        settle(3)
        applyInsets()
        settle(2)
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        rule.runOnUiThread { view.draw(c) }
        val d = rule.activity.resources.displayMetrics.density
        val dir = File(System.getenv("OG_SCREEN_SHOTS") ?: File(rule.activity.cacheDir, "screens").absolutePath)
        dir.mkdirs()
        if (name == "community" && suffix == "normal") {
            val out = File("/workspace/opengriffies-neglax/community/compact.png")
            if (System.getenv("OG_SCREEN_SHOTS") != null) out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // Mark the simulated system areas so overlap is easy to see.
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xCC28384A.toInt()
        c.drawRect(0f, 0f, bmp.width.toFloat(), 28 * d, p)
        p.color = android.graphics.Color.WHITE
        p.textSize = 11 * d
        c.drawText("10:30", 12 * d, 18 * d, p)
        if (keyboard) {
            val top = bmp.height - 300 * d
            p.color = 0xEE30343A.toInt()
            c.drawRect(0f, top, bmp.width.toFloat(), bmp.height.toFloat(), p)
            p.color = 0xFF555B63.toInt()
            for (row in 0..3) for (col in 0..9) {
                val x = 4 * d + col * (bmp.width - 8 * d) / 10f
                val y = top + 20 * d + row * 62 * d
                c.drawRoundRect(x + 2 * d, y, x + (bmp.width - 8 * d) / 10f - 2 * d, y + 52 * d, 4 * d, 4 * d, p)
            }
        } else {
            p.color = 0xCC28384A.toInt()
            c.drawRect(0f, bmp.height - 24 * d, bmp.width.toFloat(), bmp.height.toFloat(), p)
            p.color = android.graphics.Color.WHITE
            c.drawRoundRect(bmp.width / 2f - 45 * d, bmp.height - 12 * d, bmp.width / 2f + 45 * d, bmp.height - 8 * d, 3 * d, 3 * d, p)
        }
        File(dir, name + "-" + suffix + ".png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun normalFont() = render(1f, "normal")
    @Test fun largeFont() = render(1.3f, "font130")

    private fun render(font: Float, suffix: String) {
        rule.runOnUiThread {
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(rule.activity.window, false)
        }
        model = AppModel(rule.activity.applicationContext)
        val cf = AppModel::class.java.getDeclaredField("sniffiesClients").apply { isAccessible = true }
        val client = (cf.get(model) as List<*>)[0] as SniffiesClient
        SniffiesClient::class.java.getDeclaredField("session").apply { isAccessible = true }.set(client,
            SniffiesSession(jar = mutableMapOf("access_token" to "test-token", "id" to me),
                apiHost = "uswapi.sniffies.com", email = "test@example.com", ownLoc = listOf(-111.89, 40.76), accountType = "paid"))
        setState("sniffiesAccounts", listOf(SniffiesAccountInfo("s1", "test@example.com", premium = true)))
        setState("sniffiesEmail", "test@example.com")

        val portraits = (0..3).map { sample(it, false) }
        val landscape = sample(1, true)
        Coil.setImageLoader(ImageLoader.Builder(rule.activity).allowHardware(false).crossfade(false).components {
            add(object : Interceptor {
                override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                    val data = chain.request.data
                    if (data !is String || !data.startsWith("https://")) return chain.proceed(chain.request)
                    val index = (0 until 14).firstOrNull { data.contains("/" + id(it) + "/") } ?: 0
                    return chain.proceed(chain.request.newBuilder().data(if (data.contains("chat.")) landscape else portraits[index % 4]).build())
                }
            })
        }.build())

        val inbox = JSONObject()
            .put("partialVisitorData", arr(12) { user(it) })
            .put("conversationData", JSONObject().put("conversations", arr(12) { i ->
                JSONObject().put("id", cid(i)).put("author1", me).put("author2", id(i))
                    .put("unreadCount", if (i == 1) 3 else 0)
                    .put("lastSentMessage", JSONObject()
                        .put("author", if (i % 3 == 0) me else id(i))
                        .put("body", if (i % 2 == 0) "Sounds good, see you tomorrow afternoon!" else "Are you free for coffee this weekend?")
                        .put("createdAt", now - (i + 1) * 7 * 60_000L))
            }))
        val feed = JSONObject()
            .put("nearbyVisitors", JSONObject().put("visitors", arr(14) { user(it) }))
            .put("places", JSONObject().put("places", arr(6) { place(it) })
                .put("activeVisits", arr(6) { JSONObject().put("placeId", String.format("%024x", 5000 + it)).put("userId", id(it)) }))
        val chat = JSONObject().put("messages", arr(9) { i ->
            JSONObject().put("id", String.format("%024x", 7000 + i))
                .put("author", if (i % 2 == 1) me else id(0))
                .put("body", listOf(
                    "Hey! How is your week going?",
                    "Pretty good, thanks. I went hiking on Sunday.",
                    "Nice! Which trail did you take?",
                    "The one near the lake. The views were really good and it wasn't crowded at all.",
                    "I'll have to try that one.",
                    "Definitely. Want to grab coffee tomorrow?",
                    "Yes, tomorrow afternoon works for me.",
                    "Great, see you at three.",
                    "Perfect, see you then!",
                )[i])
                .put("createdAt", now - (10 - i) * 60_000L)
        })

        HTTP.testTransport = { request ->
            val path = request.url.encodedPath
            val buffer = okio.Buffer()
            request.body?.writeTo(buffer)
            val payload = runCatching { JSONObject(buffer.readUtf8()) }.getOrDefault(JSONObject())
            val result: Any = when (path) {
                "/api/post-authentication" -> feed
                "/api/v2/post-authentication/chat-data" -> inbox
                "/api/global-message/fetch" -> JSONObject().put("messages", arr(8) { message(it, mine = it == 4) })
                "/api/user/partials" -> {
                    val ids = payload.optJSONArray("userIds") ?: JSONArray()
                    JSONArray().also { out ->
                        for (n in 0 until ids.length()) {
                            val i = (0 until 14).firstOrNull { id(it) == ids.getString(n) }
                            if (i != null) out.put(user(i))
                        }
                    }
                }
                "/api/user/full" -> {
                    val i = (0 until 14).firstOrNull { id(it) == payload.optString("userId") } ?: 0
                    JSONObject().put("user", user(i))
                }
                "/api/messages" -> chat
                "/api/place/metadata" -> JSONObject().put("place", place(0))
                    .put("activeVisits", arr(4) { JSONObject().put("userId", id(it)) })
                    .put("messages", arr(3) { message(it) })
                "/api/blocking/get-batch" -> JSONObject().put("blocked", JSONArray())
                else -> JSONObject()
            }
            HttpResult(200, result.toString(), emptyMap())
        }

        val saved = (0 until 9).map { i ->
            val file = File(model.haremPhotoPath("render-" + i + ".png"))
            portraits[i % 4].copyTo(file, overwrite = true)
            HaremProfile(id(i), Source.sniffies, names[i], 25 + i, .4 + i * .7, i % 3 != 0,
                "Coffee and weekend hikes", listOf(StatRow("Height", "5′11″")), listOf(file.name), now)
        }
        setState("harem", saved)

        var detail by mutableStateOf<String?>(null)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, font)) {
                OpenGriffiesTheme {
                    Box(Modifier.fillMaxSize()) {
                        val current = detail
                        if (current == null) Root(model)
                        else if (current == "groups") androidx.compose.material3.Scaffold(containerColor = CB.background) { pad ->
                            Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
                                var selectedGroup by remember { mutableStateOf<CommunityGroup?>(null) }
                                val groupFeed = remember { GroupParser.feed(GroupFixtures.feed(), GroupFixtures.me, LatLng(40.76, -111.89)) }
                                val groupList = remember {
                                    GroupParser.sorted(groupFeed.groups + GroupParser.grindr(GroupFixtures.grindr(), "111")).mapIndexed { i, g ->
                                        g.copy(photo = listOf(portraits[i % portraits.size].toURI().toString()),
                                            members = g.members.mapIndexed { j, m -> m.copy(photo = listOf(portraits[j % portraits.size].toURI().toString())) })
                                    }
                                }
                                CommunityGroupsContent(
                                    groups = groupList,
                                    selected = selectedGroup,
                                    messages = selectedGroup?.let { groupFeed.messages[it.id] }.orEmpty(),
                                    profiles = groupFeed.users.mapValues { e -> e.value.copy(photo = listOf(portraits[1].toURI().toString())) },
                                    onOpen = { selectedGroup = it },
                                    onBack = { selectedGroup = null },
                                )
                            }
                        }
                        else if (current == "map-preview") androidx.compose.material3.Scaffold(containerColor = CB.background) { pad ->
                            Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
                                androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                                    TopAppBar(title = { androidx.compose.material3.Text("Nearby") })
                                    NearbyViewToggle(mapShown = true) {}
                                    Box(Modifier.weight(1f)) {
                                        NearbyMapPane(model, {}, {}, {}, previewPins = listOf(
                                            MapPin(MapLayer.sniffies, MapPinKind.sniffiesProfile, Source.sniffies, id(0), 40.761, -111.891,
                                                headline = "Coffee later?", age = 29, distanceMiles = 0.4, online = true)),
                                            previewSelection = MapPin(MapLayer.sniffies, MapPinKind.sniffiesProfile, Source.sniffies, id(0), 40.761, -111.891).key)
                                    }
                                }
                            }
                        }
                        else DetailScreenInsets {
                            when (current) {
                                "conversation" -> ChatScreen(model, model.chatTargetFor(model.conversations.first()), {}, {}, {})
                                "profile" -> ProfileScreen(model, model.cards.first(), {}, {}, {}, {}, {})
                                "place" -> PlaceDetailScreen(model, model.places.first(), {}, {}, {})
                                else -> {}
                            }
                        }
                    }
                }
            }
        }
        settle(10)
        var tries = 0
        while (tries++ < 15 && (model.cards.isEmpty() || model.conversations.isEmpty())) settle(2)
        assertTrue("Nearby fixtures should load", model.cards.isNotEmpty())
        assertTrue("Chat fixtures should load", model.conversations.isNotEmpty())

        fun tab(label: String) {
            rule.onAllNodesWithText(label).onLast().performClick()
            settle(5)
        }
        capture("nearby", suffix)
        rule.onNodeWithText("Map").performClick()
        settle(5)
        capture("nearby-map", suffix)
        rule.onNodeWithText("Profiles").performClick()
        settle(3)
        tab("Chats"); capture("chats", suffix)
        tab("Places"); settle(4); capture("places", suffix)
        tab("Community"); settle(8); capture("community", suffix)

        keyboard = true
        applyInsets(); settle(3)
        capture("community-keyboard", suffix)
        assertAboveKeyboard("Message the community")
        keyboard = false
        applyInsets(); settle(3)

        tab("Accounts"); capture("accounts", suffix)
        rule.onNodeWithText("Widgets and chat markers").performScrollTo().performClick()
        settle(3)
        capture("accounts-expanded", suffix)

        detail = "conversation"; settle(8)
        capture("conversation", suffix)
        rule.onNodeWithContentDescription("From contact: Perfect, see you then!").assertIsDisplayed()
        keyboard = true
        applyInsets(); settle(3)
        capture("conversation-keyboard", suffix)
        assertAboveKeyboard("Message")
        rule.onNodeWithContentDescription("From contact: Perfect, see you then!").assertIsDisplayed()
        keyboard = false
        applyInsets(); settle(2)

        detail = "profile"; settle(5); capture("profile", suffix)

        detail = "place"; settle(6); capture("place-chat", suffix)
        keyboard = true
        applyInsets(); settle(3)
        capture("place-chat-keyboard", suffix)
        assertAboveKeyboard("Message this place")
        keyboard = false
        applyInsets(); settle(2)

        detail = null; settle(5)
        tab("Community")
        rule.onNodeWithContentDescription("Harem").performClick()
        settle(5)
        capture("harem", suffix)

        detail = "groups"; settle(5)
        capture("community-groups", suffix)
        rule.onNodeWithText("Café y conversación").performClick()
        settle(5)
        capture("community-group-chat", suffix)
        keyboard = true
        applyInsets(); settle(3)
        capture("community-group-chat-keyboard", suffix)
        assertAboveKeyboard("Message the group")
        keyboard = false
        applyInsets(); settle(2)

        detail = "map-preview"; settle(5)
        capture("nearby-map-selected", suffix)
    }

    private fun assertAboveKeyboard(placeholder: String) {
        val node = rule.onNode(hasText(placeholder), useUnmergedTree = true).assertIsDisplayed()
        val d = rule.activity.resources.displayMetrics.density
        val height = rule.activity.window.decorView.height
        val bounds = node.fetchSemanticsNode().boundsInRoot
        assertTrue("Composer must be above the keyboard: " + bounds + " screen height " + height,
            bounds.bottom <= height - 300 * d + 2)
    }
}
