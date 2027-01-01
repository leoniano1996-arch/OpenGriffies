package website.ctrlaltorion.opengriffies

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The crop window in the photo editor must follow the finger for the whole drag. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PhotoCropDragTest {
    @get:Rule
    val rule = createComposeRule()

    private var latest = ImagePrep.CropBox(0.2f, 0.2f, 0.5f, 0.5f)
    private var frameWidthPx = 0f

    private fun showEditor() {
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        rule.setContent {
            var crop by remember { mutableStateOf(latest) }
            Box(Modifier.testTag("frame")) {
                PhotoCropFrame(
                    bitmap = bitmap,
                    crop = crop,
                    stamp = false,
                    frameW = 300.dp,
                    frameH = 300.dp,
                    onCrop = {
                        crop = it
                        latest = it
                    },
                )
            }
        }
        rule.waitForIdle()
        frameWidthPx = rule.onNodeWithTag("frame").fetchSemanticsNode().size.width.toFloat()
    }

    /** Drags in several small steps, the way a finger moves across the screen. */
    private fun dragInSteps(from: Offset, dx: Float, dy: Float, steps: Int = 10) {
        rule.onNodeWithTag("frame").performTouchInput {
            down(from)
            for (i in 1..steps) {
                moveTo(Offset(from.x + dx * i / steps, from.y + dy * i / steps))
            }
            up()
        }
        rule.waitForIdle()
    }

    @Test
    fun movingTheCropWindowFollowsTheWholeDrag() {
        showEditor()
        val w = frameWidthPx
        // Start in the middle of the crop window (0.2..0.7 of the frame).
        dragInSteps(Offset(w * 0.45f, w * 0.45f), dx = w * 0.2f, dy = w * 0.1f)
        assertEquals(0.4f, latest.x, 0.02f)
        assertEquals(0.3f, latest.y, 0.02f)
        assertEquals(0.5f, latest.w, 0.001f)
        assertEquals(0.5f, latest.h, 0.001f)
    }

    @Test
    fun draggingTheSouthEastHandleResizesByTheWholeDrag() {
        showEditor()
        val w = frameWidthPx
        // South-east corner of the crop window is at 0.7, 0.7.
        dragInSteps(Offset(w * 0.7f, w * 0.7f), dx = w * 0.15f, dy = w * 0.1f)
        assertEquals(0.2f, latest.x, 0.001f)
        assertEquals(0.2f, latest.y, 0.001f)
        assertEquals(0.65f, latest.w, 0.02f)
        assertEquals(0.6f, latest.h, 0.02f)
    }

    @Test
    fun touchTargetsPickHandlesFirstThenTheWindow() {
        val crop = ImagePrep.CropBox(0.2f, 0.2f, 0.5f, 0.5f)
        assertEquals("nw", cropDragTarget(Offset(62f, 58f), crop, 300f, 300f, 22f))
        assertEquals("se", cropDragTarget(Offset(210f, 210f), crop, 300f, 300f, 22f))
        assertEquals("move", cropDragTarget(Offset(135f, 135f), crop, 300f, 300f, 22f))
        assertNull(cropDragTarget(Offset(10f, 10f), crop, 300f, 300f, 22f))
    }
}
