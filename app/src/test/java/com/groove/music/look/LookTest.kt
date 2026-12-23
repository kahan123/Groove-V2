package com.groove.music.look

import android.graphics.Bitmap
import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.sp
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Takes pictures of screens. Slow, so it only runs with GROOVE_LOOK=1; pictures land in app/build/look. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi", application = android.app.Application::class)
class LookTest {
    @get:Rule
    val rule = createComposeRule()

    private fun shoot(name: String) {
        val out = File("build/look").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `a shader and some words can be seen`() {
        assumeTrue(System.getenv("GROOVE_LOOK") == "1")
        rule.setContent {
            val s = RuntimeShader("uniform float2 size; half4 main(float2 p) { float2 u = p / size; float w = 0.5 + 0.5 * sin(length(u - 0.5) * 60.0); return half4(u.x * w, 0.2, u.y, 1.0); }")
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) { s.setFloatUniform("size", size.width, size.height); drawRect(ShaderBrush(s)) }
                Text("Groove गाना", color = Color.White, fontSize = 40.sp)
            }
        }
        shoot("first")
    }
}
