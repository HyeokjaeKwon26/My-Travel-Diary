package com.traveler.feature.map.renderer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import org.junit.Test

class UrbanTintAndroidTest {
    @Test fun cachedIslandRejectionMatchesFullClipAcrossProjectionChanges() {
        val tint = UrbanTint()
        val city = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addCircle(53.25f, 74.75f, 38f, Path.Direction.CW)
            addCircle(53.25f, 74.75f, 8f, Path.Direction.CW)
            addRect(104.5f, 0f, 110f, 148f, Path.Direction.CW)
        }
        val full = Bitmap.createBitmap(192, 144, Bitmap.Config.ARGB_8888)
        val cached = Bitmap.createBitmap(192, 144, Bitmap.Config.ARGB_8888)
        try {
            val a = Canvas(full)
            val b = Canvas(cached)
            for (offset in listOf(0f, 40.5f, -36.25f, 225f, 0f)) {
                full.eraseColor(Color.BLUE)
                cached.eraseColor(Color.BLUE)
                tint.project(city, offset, 0f, 1f, 1f, 161)
                for (x in -5..198 step 11) for (y in 0..149 step 9) {
                    val island = Path().apply {
                        addCircle(x + .25f, y + .75f, 4.1f, Path.Direction.CW)
                    }
                    tint.onLand(a, island)
                    tint.onLand(b, island, cachedGround = true)
                }
                check(full.sameAs(cached)) { "Urban coverage changed at offset $offset" }
                if (offset == 0f) check(cached.getPixel(50, 91) != Color.BLUE)
                if (offset == 225f) check(cached.getPixel(50, 91) == Color.BLUE)
            }
        } finally {
            full.recycle()
            cached.recycle()
        }
    }
}
