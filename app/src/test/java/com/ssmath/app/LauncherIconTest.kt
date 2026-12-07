package com.ssmath.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconTest {
    @Test fun completeBadgeFitsCircularSafeZoneAtDifferentLauncherSizes() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        listOf(108, 216).forEach { size ->
            val foreground = requireNotNull(context.getDrawable(R.drawable.ic_launcher_foreground))
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            try {
                foreground.setBounds(0, 0, size, size)
                foreground.draw(Canvas(bitmap))
                val pixels = IntArray(size * size)
                bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
                val radius = size * 33.0 / 108
                var visiblePixels = 0
                pixels.forEachIndexed { index, pixel ->
                    if (pixel ushr 24 != 0) {
                        visiblePixels++
                        val x = index % size + 0.5 - size / 2.0
                        val y = index / size + 0.5 - size / 2.0
                        assertTrue("Badge pixel at ($x, $y) would be clipped at size $size",
                            x * x + y * y <= radius * radius)
                    }
                }
                assertTrue("Badge remains visible at size $size", visiblePixels > size * size / 10)
            } finally {
                bitmap.recycle()
            }
        }
    }
}
