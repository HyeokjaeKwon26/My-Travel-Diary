package com.traveler.feature.map

import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.feature.map.renderer.SurveyRelief
import org.junit.Test

class SurveyParityTest {
    @Test fun allPixelsAndBoundsMatchTheOriginalComputation() {
        val assets=InstrumentationRegistry.getInstrumentation().targetContext.assets
        check(SurveyRelief(assets).identical("grand_canyon"))
    }

    @Test fun reliefFadesToTheBaseWithoutTileCuts() {
        val assets=InstrumentationRegistry.getInstrumentation().targetContext.assets
        val survey=SurveyRelief(assets)
        // Cover each of the four real survey edges, at full strength and through the zoom ramp.
        val data=java.io.DataInputStream(assets.open("terrain/grand_canyon.survey"))
        val bounds=data.use { it.readInt(); DoubleArray(4) { _ -> it.readDouble() } }
        val (l,r,t,b)=bounds
        val bitmap=android.graphics.Bitmap.createBitmap(768,768,android.graphics.Bitmap.Config.ARGB_8888)
        val canvas=android.graphics.Canvas(bitmap)
        try {
            for(scale in listOf(125000.0,250000.0,500000.0)) for (satellite in listOf(false,true)) {
                bitmap.eraseColor(0)
                val x=l-22/scale
                val y=t-22/scale
                survey.draw(canvas,x,y,scale,scale,satellite)
                val right=22+((r-l)*scale).toInt()
                val bottom=22+((b-t)*scale).toInt()
                var edge=0
                var peak=0
                for (j in 21..bottom+1) for (i in 21..right+1) {
                    val alpha=bitmap.getPixel(i,j) ushr 24
                    if(i<=22 || i>=right-1 || j<=22 || j>=bottom-1) edge=maxOf(edge,alpha)
                    peak=maxOf(peak,alpha)
                }
                // Allow one subpixel of bilinear sampling, never an opaque straight edge.
                check(edge<=16 && peak>=40) { "scale=$scale imagery=$satellite edge=$edge peak=$peak" }
                check((0..767).all { bitmap.getPixel(20,it)==0 && bitmap.getPixel(it,20)==0 })
            }
        } finally { bitmap.recycle() }
    }
}
