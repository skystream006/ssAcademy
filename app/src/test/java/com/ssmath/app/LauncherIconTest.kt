package com.ssmath.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconTest {
    @Test fun launcherUsesStandardBitmapAndPreservesCompleteArtworkAtDifferentSizes() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val launcher = requireNotNull(context.getDrawable(R.mipmap.ic_launcher))
        assertTrue("Use a standard bitmap, not a cropped adaptive foreground", launcher is BitmapDrawable)
        val artwork = (launcher as BitmapDrawable).bitmap
        assertEquals(192, artwork.width)
        assertEquals(192, artwork.height)
        listOf(108, 216).forEach { size ->
            val foreground = requireNotNull(context.getDrawable(R.mipmap.ic_launcher))
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            try {
                foreground.setBounds(0, 0, size, size)
                foreground.draw(Canvas(bitmap))
                val pixels = IntArray(size * size)
                bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
                val visible = pixels.indices.filter { pixels[it] ushr 24 != 0 }
                assertTrue("Badge remains visible at size $size", visible.isNotEmpty())
                val margin = size / 10
                assertTrue("Badge reaches the left edge at size $size",
                    visible.minOf { it % size } < margin)
                assertTrue("Badge reaches the right edge at size $size",
                    visible.maxOf { it % size } >= size - margin)
                assertTrue("Badge reaches the top edge at size $size",
                    visible.minOf { it / size } < margin)
                assertTrue("Badge reaches the bottom edge at size $size",
                    visible.maxOf { it / size } >= size - margin)
            } finally {
                bitmap.recycle()
            }
        }
    }
}
