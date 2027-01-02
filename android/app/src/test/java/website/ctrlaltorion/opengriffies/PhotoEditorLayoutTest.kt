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
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class PhotoEditorLayoutTest {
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

    private fun applySystemInsets(navBottomDp: Int = 32) {
        val v = dialogView()
        val d = v.resources.displayMetrics.density
        val insets = androidx.core.view.WindowInsetsCompat.Builder()
            .setInsets(
                androidx.core.view.WindowInsetsCompat.Type.statusBars(),
                androidx.core.graphics.Insets.of(0, (24 * d).toInt(), 0, 0),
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
        val dir = System.getenv("OPENGRIFFIES_SCREENSHOTS") ?: return
        rule.runOnUiThread {
            val v = dialogView()
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bmp))
            File(dir).mkdirs()
            File(dir, name + ".png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun smallScreenNormalFont() {
        open()
        applySystemInsets()
        check(0.75f)
        capture("01-360x640-normal")
        rule.onNodeWithContentDescription("Rotate").performClick()
        settle()
        check(3200f / 2400f)
        rule.onNodeWithContentDescription("Crop").performClick()
        settle()
        capture("02-360x640-rotated-crop")
    }

    @Test
    @Config(fontScale = 1.3f)
    fun smallScreenFont13() {
        open()
        applySystemInsets()
        assertEquals(1.3f, rule.activity.resources.configuration.fontScale, 0.01f)
        check(0.75f)
        capture("03-360x640-font-1.3")
    }

    @Test
    @Config(fontScale = 1.5f)
    fun smallScreenFont15() {
        open()
        applySystemInsets()
        assertEquals(1.5f, rule.activity.resources.configuration.fontScale, 0.01f)
        check(0.75f)
        capture("04-360x640-font-1.5")
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-640dpi", fontScale = 1.5f)
    fun largeDisplaySize() {
        open(width = 3200, height = 1800, grindr = false)
        applySystemInsets()
        check(3200f / 1800f)
        capture("05-320x568-large-display-font-1.5")
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi", fontScale = 1.5f)
    fun landscapeLargeFont() {
        open()
        applySystemInsets()
        check(0.75f)
        capture("06-640x360-landscape-font-1.5")
    }

    @Test
    @Config(fontScale = 1.5f)
    fun profileUploadBar() {
        var uploaded = false
        rule.setContent {
            OpenGriffiesTheme {
                androidx.compose.foundation.layout.Column(
                    Modifier.fillMaxSize().background(CB.background),
                ) {
                    val image = androidx.compose.runtime.remember {
                        val f = photoFile(800, 600)
                        android.graphics.BitmapFactory.decodeFile(f.path)
                    }
                    androidx.compose.foundation.layout.Column(
                        Modifier.fillMaxWidth().weight(1f).padding(14.dp),
                    ) {
                        androidx.compose.foundation.Image(
                            bitmap = image.asImageBitmap(),
                            contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    ProfilePhotoUploadBar(count = 3, busy = false, onClear = {}, onUpload = { uploaded = true })
                }
            }
        }
        settle()
        rule.onNodeWithText("Add 3 photos to profile").assertIsDisplayed().performClick()
        assertTrue(uploaded)
        capture("07-profile-upload-bar-font-1.5")
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-xxhdpi")
    fun phonePortraitEdgeToEdge() {
        open()
        applySystemInsets(navBottomDp = 48)
        check(0.75f)
        val send = bounds { rule.onNodeWithText("Send") }
        val cancel = bounds { rule.onNodeWithContentDescription("Cancel") }
        assertTrue("send above tools", send.bottom <= cancel.top + 1)
        val dialog = dialogView()
        val density = dialog.resources.displayMetrics.density
        assertTrue("send above 48dp nav bar", send.bottom <= dialog.height - 48 * density + 2)
        capture("08-411x914-portrait-nav48")
    }

    @Test
    @Config(qualifiers = "w914dp-h411dp-land-xxhdpi")
    fun phoneLandscapeEdgeToEdge() {
        open()
        applySystemInsets(navBottomDp = 48)
        check(0.75f)
        val send = bounds { rule.onNodeWithText("Send") }
        val cancel = bounds { rule.onNodeWithContentDescription("Cancel") }
        assertTrue("send above tools", send.bottom <= cancel.top + 1)
        val dialog = dialogView()
        val density = dialog.resources.displayMetrics.density
        assertTrue("send above 48dp nav bar", send.bottom <= dialog.height - 48 * density + 2)
        capture("09-914x411-landscape-nav48")
    }
}
