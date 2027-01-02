package website.ctrlaltorion.opengriffies

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
@Config(sdk = [35], qualifiers = "es-w360dp-h740dp-xhdpi")
class NearbyMapRenderTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val pins = listOf(
        MapPin(MapLayer.sniffies, MapPinKind.sniffiesProfile, Source.sniffies, "65a0000000000000000000a1", 40.761, -111.891,
            headline = "Coffee later?", age = 29, distanceMiles = 0.4, online = true),
        MapPin(MapLayer.sniffies, MapPinKind.sniffiesProfile, Source.sniffies, "65a0000000000000000000a2", 40.75, -111.88,
            headline = "Gym and dinner", age = 35, distanceMiles = 1.1, online = false, lastSeen = System.currentTimeMillis() - 25 * 60_000),
        MapPin(MapLayer.rightNow, MapPinKind.rightNowPost, Source.grindr, "858", 40.755, -111.885,
            name = "Ada", age = 31, distanceMiles = 0.5, online = true, rightNowText = "Here for coffee, hosting tonight", rightNow = true, hosting = true),
        MapPin(MapLayer.places, MapPinKind.place, Source.sniffies, "65b0000000000000000000b1", 40.77, -111.9,
            name = "City Park", distanceMiles = 0.8, detail = "3"),
        MapPin(MapLayer.places, MapPinKind.group, Source.sniffies, "65c0000000000000000000c1", 40.72, -111.85,
            name = "Friday meetup", headline = "Drinks", distanceMiles = 2.3, detail = "5"),
    )

    private fun settle(n: Int = 5) {
        repeat(n) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(200)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun capture(name: String) {
        settle(3)
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bmp)) }
        val dir = File(System.getenv("OG_MAP_SHOTS") ?: return)
        dir.mkdirs()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun mapWithRightNowSheet() {
        val model = AppModel(rule.activity.applicationContext)
        rule.setContent {
            OpenGriffiesTheme {
                Column(Modifier.fillMaxSize()) {
                    NearbyViewToggle(mapShown = true) {}
                    Box(Modifier.weight(1f)) {
                        NearbyMapPane(model, {}, {}, {}, previewPins = pins, previewSelection = "grindr:858")
                    }
                }
            }
        }
        rule.onNodeWithText("Here for coffee, hosting tonight").assertExists()
        capture("01-mapa-right-now")
    }

    @Test
    fun mapWithSniffiesSheetLargeFont() {
        val model = AppModel(rule.activity.applicationContext)
        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, 1.3f)) {
                OpenGriffiesTheme {
                    Column(Modifier.fillMaxSize()) {
                        NearbyViewToggle(mapShown = true) {}
                        Box(Modifier.weight(1f)) {
                            NearbyMapPane(model, {}, {}, {}, previewPins = pins, previewSelection = "sniffies:65a0000000000000000000a2")
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("Gym and dinner").assertExists()
        capture("02-mapa-sniffies-fuente-1.3")
    }

    @Test
    fun nearbyToggleSwitchesBetweenProfilesAndMap() {
        val model = AppModel(rule.activity.applicationContext)
        rule.activity.getSharedPreferences("opengriffies", 0).edit().putBoolean("nearbyMapShown", false).commit()
        rule.setContent {
            OpenGriffiesTheme {
                GridScreen(model, {}, {}, {}, {}, {})
            }
        }
        settle()
        capture("03-nearby-perfiles")
        rule.onNodeWithText("Mapa").performClick()
        settle()
        rule.onNodeWithText("Right Now").assertExists()
        capture("04-nearby-mapa")
    }
}
