package website.ctrlaltorion.opengriffies

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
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
@Config(sdk = [35], qualifiers = "es-w360dp-h720dp-xhdpi")
class CommunityGroupsUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val f = GroupFixtures

    private fun settle() {
        repeat(6) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(250)
            shadowOf(Looper.getMainLooper()).idle()
            java.lang.Thread.sleep(40)
        }
    }

    private fun picture(n: Int): List<String> {
        val colors = listOf(0xFF346C80, 0xFF786080, 0xFF4D735C, 0xFF8B6548, 0xFF455E8C)
        val bmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(colors[n % colors.size].toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0x66FFFFFF
        c.drawCircle(80f, 62f, 28f, p)
        c.drawCircle(80f, 150f, 54f, p)
        val file = File(rule.activity.cacheDir, "group-render-" + n + ".png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return listOf(file.toURI().toString())
    }

    private fun capture(name: String) {
        settle()
        val dir = System.getenv("OPENGRIFFIES_SCREENSHOTS") ?: return
        rule.runOnUiThread {
            val v = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bmp))
            File(dir).mkdirs()
            File(dir, name + ".png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun show(initial: String? = null, chat: Boolean = false, premium: Boolean = false): () -> List<GroupAction> {
        val feed = GroupParser.feed(f.feed(), f.me, LatLng(40.76, -111.89))
        val groups = GroupParser.sorted(feed.groups + GroupParser.grindr(f.grindr(), "111")).mapIndexed { i, g ->
            g.copy(photo = picture(i), members = g.members.mapIndexed { j, m ->
                if (g.source == Source.grindr) m.copy(photo = picture(j + 1)) else m
            })
        }
        val profiles = feed.users.entries.mapIndexed { i, e -> e.key to e.value.copy(photo = picture(i + 1)) }.toMap()
        var selected by mutableStateOf(groups.firstOrNull { it.id == initial })
        val actions = mutableListOf<GroupAction>()
        rule.setContent {
            OpenGriffiesTheme {
                CommunityGroupsContent(
                    groups = groups,
                    selected = selected,
                    messages = selected?.let { feed.messages[it.id] }.orEmpty(),
                    profiles = profiles,
                    premiumBlocked = if (premium && selected != null) setOf(selected!!.key) else emptySet(),
                    initialChat = chat,
                    onOpen = { selected = it },
                    onBack = { selected = null },
                    onAction = { _, a -> actions.add(a) },
                )
            }
        }
        settle()
        return { actions }
    }

    @Test fun spanishListChatAndMembers() {
        show()
        rule.onAllNodesWithText("Grupos")[0].assertIsDisplayed()
        capture("01-lista-es")
        rule.onNodeWithText("Café y conversación").performClick()
        settle()
        rule.onNodeWithText("Yo llego a las seis.").assertIsDisplayed()
        capture("02-chat-es")
        rule.onNodeWithText("Miembros (3)").performClick()
        settle()
        rule.onNodeWithText("Daniel, 34").assertIsDisplayed()
        capture("03-miembros-es")
    }

    @Test fun nonMemberSeesDisabledChatAndConfirmsRequest() {
        val actions = show(f.id(11))
        rule.onNodeWithText("Chat").performClick()
        settle()
        rule.onNodeWithText("Enviar").assertIsNotEnabled()
        capture("04-solicitar-union-es")
        rule.onNodeWithText("Solicitar unirse").performClick()
        settle()
        assertEquals(emptyList<GroupAction>(), actions())
        rule.onNodeWithText("Confirmar").performClick()
        settle()
        assertEquals(listOf(GroupAction.REQUEST), actions())
    }

    @Test
    @Config(sdk = [35], qualifiers = "es-w320dp-h568dp-xhdpi", fontScale = 1.5f)
    fun smallScreenLargeFont() {
        show()
        capture("05-lista-320-letra-grande")
        rule.onNodeWithText("Café y conversación").performClick()
        settle()
        rule.onNodeWithText("Enviar").assertIsDisplayed()
        capture("06-chat-320-letra-grande")
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w360dp-h720dp-xhdpi")
    fun englishPremiumDisabled() {
        show(f.id(10), chat = true, premium = true)
        rule.onNodeWithText("Members (3)").assertExists()
        rule.onNodeWithText("Send").assertIsNotEnabled()
        capture("07-chat-en-premium")
        rule.onNodeWithContentDescription("Back to Groups").performClick()
        settle()
        rule.onAllNodesWithText("Groups")[0].assertIsDisplayed()
    }
}
