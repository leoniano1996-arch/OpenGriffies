package website.ctrlaltorion.opengriffies

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
class PhotoEditorFullRenderTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun settle() {
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(250)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun photoFile(width: Int, height: Int): File {
        val file = File.createTempFile("editor-", ".jpg", rule.activity.cacheDir)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, height.toFloat(), 0xFF3E7C9A.toInt(), 0xFFE8B878.toInt(),
            android.graphics.Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        p.shader = null
        p.color = 0xFFFFF1C1.toInt()
        c.drawCircle(width * 0.7f, height * 0.25f, width * 0.1f, p)
        p.color = 0xFF264E52.toInt()
        val path = android.graphics.Path().apply {
            moveTo(0f, height.toFloat())
            lineTo(width * 0.35f, height * 0.4f)
            lineTo(width * 0.7f, height * 0.75f)
            lineTo(width * 0.85f, height * 0.55f)
            lineTo(width.toFloat(), height * 0.7f)
            lineTo(width.toFloat(), height.toFloat())
            close()
        }
        c.drawPath(path, p)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()
        return file
    }

    private fun dialogView(): android.view.View {
        val views = android.view.inspector.WindowInspector.getGlobalWindowViews()
        return views.lastOrNull { it !== rule.activity.window.decorView && it.width > 0 }
            ?: rule.activity.window.decorView
    }

    private fun applySystemInsets(navBottomDp: Int = 24) {
        val v = dialogView()
        val d = v.resources.displayMetrics.density
        val insets = androidx.core.view.WindowInsetsCompat.Builder()
            .setInsets(
                androidx.core.view.WindowInsetsCompat.Type.statusBars(),
                androidx.core.graphics.Insets.of(0, (28 * d).toInt(), 0, 0),
            )
            .setInsets(
                androidx.core.view.WindowInsetsCompat.Type.navigationBars(),
                androidx.core.graphics.Insets.of(0, 0, 0, (navBottomDp * d).toInt()),
            )
            .build()
        rule.runOnUiThread { androidx.core.view.ViewCompat.dispatchApplyWindowInsets(v, insets) }
        settle()
    }

    private fun open(width: Int = 2400, height: Int = 3200, grindr: Boolean = true) {
        val file = photoFile(width, height)
        rule.setContent {
            OpenGriffiesTheme {
                PhotoCropDialog(
                    context = rule.activity,
                    uri = Uri.fromFile(file),
                    takenOnGrindrAvailable = grindr,
                    onSend = { _, _ -> },
                    onCancel = {},
                )
            }
        }
        rule.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            try {
                rule.onNodeWithContentDescription("What is being added").fetchSemanticsNode()
                true
            } catch (e: AssertionError) {
                false
            }
        }
        settle()
    }

    private fun bounds(block: () -> androidx.compose.ui.test.SemanticsNodeInteraction): Rect {
        val n = block().fetchSemanticsNode()
        val pos = n.positionInRoot
        return Rect(pos.x, pos.y, pos.x + n.size.width, pos.y + n.size.height)
    }

    private fun check(ratio: Float) {
        val editor = bounds { rule.onNodeWithTag("photo-editor") }
        val top = bounds { rule.onNodeWithTag("photo-editor-top") }
        val preview = bounds { rule.onNodeWithTag("photo-editor-preview") }
        val bottom = bounds { rule.onNodeWithTag("photo-editor-bottom") }
        val image = bounds { rule.onNodeWithContentDescription("What is being added") }
        val sendInteraction = rule.onNodeWithText("Send")
        sendInteraction.assertIsDisplayed()
        val send = bounds { rule.onNodeWithText("Send") }

        assertTrue("send outside editor: " + send + " / " + editor, send.top >= editor.top - 1 && send.bottom <= editor.bottom + 1)
        assertTrue("send should sit above the tool row", send.bottom <= bounds { rule.onNodeWithContentDescription("Cancel") }.top + 1)
        assertTrue("photo above preview area", image.top >= preview.top - 1 && image.bottom <= preview.bottom + 1)
        assertTrue("photo wider than preview area", image.left >= preview.left - 1 && image.right <= preview.right + 1)
        assertTrue("photo overlaps bottom controls", image.bottom <= bottom.top + 1)
        assertTrue("photo overlaps top bar", image.top >= top.bottom - 1)
        assertTrue("photo area collapsed", image.width > 0 && image.height > 0)
        assertEquals("photo aspect ratio", ratio, image.width / image.height, 0.02f)

        val labels = listOf("Cancel", "Crop", "Flip", "Rotate", "Reset edits")
        val tools = labels.map { label ->
            rule.onNodeWithContentDescription(label).assertIsDisplayed()
            bounds { rule.onNodeWithContentDescription(label) }
        }
        val density = rule.activity.resources.displayMetrics.density
        for (tool in tools) {
            assertEquals("tools in one row", tools.first().center.y, tool.center.y, 1f)
            assertTrue("touch target width", tool.width >= 47 * density)
            assertTrue("touch target height", tool.height >= 47 * density)
            assertTrue("tool inside editor", tool.left >= editor.left - 1 && tool.right <= editor.right + 1)
        }
    }

    private fun capture(name: String) {
        applySystemInsets()
        rule.runOnUiThread {
            val v = dialogView()
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            v.draw(c)
            val d = v.resources.displayMetrics.density
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = 0xCC28384A.toInt()
            c.drawRect(0f, 0f, bmp.width.toFloat(), 28 * d, p)
            c.drawRect(0f, bmp.height - 24 * d, bmp.width.toFloat(), bmp.height.toFloat(), p)
            p.color = android.graphics.Color.WHITE
            p.textSize = 11 * d
            c.drawText("10:30", 12 * d, 18 * d, p)
            c.drawRoundRect(bmp.width / 2f - 45 * d, bmp.height - 12 * d, bmp.width / 2f + 45 * d, bmp.height - 8 * d, 3 * d, 3 * d, p)
            val dir = File(System.getenv("OG_SCREEN_SHOTS") ?: rule.activity.cacheDir.absolutePath)
            dir.mkdirs()
            File(dir, "photo-editor-" + name + ".png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun normalFont() {
        open()
        applySystemInsets()
        check(0.75f)
        verifyInsets()
        capture("normal")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun largeFont() {
        open()
        applySystemInsets()
        check(0.75f)
        verifyInsets()
        capture("font130")
    }

    private fun verifyInsets() {
        val v = dialogView()
        val d = v.resources.displayMetrics.density
        val cancel = bounds { rule.onNodeWithContentDescription("Cancel") }
        val top = bounds { rule.onNodeWithTag("photo-editor-top") }
        assertTrue("controls above navigation bar", cancel.bottom <= v.height - 24 * d + 2)
        assertTrue("editor below status bar", top.top >= 28 * d - 2)
    }
}
