package com.traveler.feature.map.flat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.traveler.feature.map.renderer.*
import org.junit.Test

class GroundArrivalAndroidTest {
    @Test fun lateCartographyReplacesCachedWaterWithoutMovingCamera() {
        val bitmap=Bitmap.createBitmap(320,200,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        val renderer=TravelMapRenderer()
        val ground=GroundWindow()
        val model=TravelMapRenderModel(emptyList(),emptyList())
        val view=TravelViewportCalculator(320,200,SafeContentInsets(),0.0,.49,.49,.02,.02)
        fun draw(): Int {
            ground.draw(canvas,view,renderer,model,Color.GREEN,Color.BLUE,Color.BLACK)
            return bitmap.getPixel(160,100)
        }
        try {
            repeat(3) { check(draw()==Color.BLUE) }
            check(ground.hits>0)
            val ring=PreparedPolygonRing(.495f,.505f,.495f,.505f,
                floatArrayOf(.495f,.495f,.505f,.495f,.505f,.505f,.495f,.505f,.495f,.495f))
            val land=PreparedBasemapPolygon("test",false,.495f,.505f,.495f,.505f,listOf(ring))
            renderer.setPreparedRegionalBasemap(PreparedBasemap(listOf(land),emptyList(),emptyList(),5))
            repeat(3) { check(draw()==Color.GREEN) }
            renderer.setPreparedRegionalBasemap(PreparedBasemap(emptyList(),emptyList(),emptyList(),0))
            check(draw()==Color.BLUE)
        } finally { bitmap.recycle() }
    }
}
