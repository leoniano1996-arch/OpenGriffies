package website.ctrlaltorion.opengriffies

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "es")
class GrindrTapUiTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun menuShowsErrorAllowsRetryAndPreventsDuplicateAfterSuccess() {
        val sent = mutableListOf<GrindrTapType>()
        rule.setContent {
            GrindrTapControl { type ->
                sent += type
                if (sent.size == 1) throw ApiError(500, "error")
                false
            }
        }
        rule.onNodeWithText("Enviar Tap").performClick()
        rule.onNodeWithText("👋  Amistoso").assertExists()
        rule.onNodeWithText("🔥  Atracción").assertExists()
        rule.onNodeWithText("😈  Buscando").assertExists()
        rule.onNodeWithText("🔥  Atracción").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("No se pudo enviar el Tap (error 500).").assertExists()
        rule.onNodeWithText("Enviar Tap").assertIsEnabled().performClick()
        rule.onNodeWithText("👋  Amistoso").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Tap enviado.").assertExists()
        rule.onNodeWithText("Tap registrado").assertIsNotEnabled()
        assertEquals(listOf(GrindrTapType.Hot, GrindrTapType.Friendly), sent)
    }

    @Test
    @Config(sdk = [34], qualifiers = "en")
    fun englishShowsAlreadyTappedMessage() {
        rule.setContent {
            GrindrTapControl { throw ApiError(425, "already") }
        }
        rule.onNodeWithText("Send Tap").performClick()
        rule.onNodeWithText("😈  Looking").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("You already sent a Tap to this profile in the last 24 hours.").assertExists()
        rule.onNodeWithText("Tap recorded").assertIsNotEnabled()
    }
}
