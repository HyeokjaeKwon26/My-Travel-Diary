package com.traveler.feature.map.flat

import android.graphics.*
import com.traveler.feature.map.renderer.*
import kotlin.math.*

/**
 * Reproject the static ground only. Vectors, route, symbols and labels always use the
 * live camera. A 9% sampling reserve avoids enlarging source pixels during a zoom.
 * A changing palette or a rapid cut bypasses the cache rather than rasterizing extra area.
 */
internal class GroundWindow {
    private var area: TravelViewportCalculator? = null
    private var ground: Bitmap? = null
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst=RectF()
    private var last: TravelViewportCalculator? = null
    private var key: List<Any?> = emptyList()
    internal var hits=0
        private set

    fun draw(c:Canvas,v:TravelViewportCalculator,renderer:TravelMapRenderer,model:TravelMapRenderModel,
             land:Int, water:Int,coast:Int) {
        fun drawBase(on:Canvas, at:TravelViewportCalculator) {
            renderer.filmBase(on,at,model,land,water,coast)
        }
        val signature=listOf(land,water,coast,renderer.chart,renderer.art,renderer.art?.ecology,
            renderer.localLines,v.width,v.height)
        val prior=last
        last=v
        if (signature!=key || prior==null) {
            area=null
            key=signature
            drawBase(c,v)
            return
        }
        val width=v.width;val height=v.height
        val previous=area
        val sx=width/v.spanX
        val sy=height/v.spanY
        fun copy(a:TravelViewportCalculator) {
            val x=Math.IEEEremainder(a.viewportMinX-v.viewportMinX,1.0)*sx
            val y=(a.viewportMinY-v.viewportMinY)*sy
            dst.set(x.toFloat(),y.toFloat(),(x+a.spanX*sx).toFloat(),(y+a.spanY*sy).toFloat())
            c.drawBitmap(ground!!,null,dst,paint)
        }
        if(previous!=null) {
            val x=Math.IEEEremainder(v.viewportMinX-previous.viewportMinX,1.0)
            val y=v.viewportMinY-previous.viewportMinY
            if(x>=0 && y>=0 && x+v.spanX<=previous.spanX && y+v.spanY<=previous.spanY &&
                previous.width/previous.spanX/sx in 1.0..1.22) {
                copy(previous)
                hits++
                return
            }
        }
        if (width.toLong()*height>2_200_000 || v.spanX>.45 || v.spanX/prior.spanX !in 0.975..1.025 ||
            abs(v.viewportMinX-prior.viewportMinX)>v.spanX*.06 ||
            abs(v.viewportMinY-prior.viewportMinY)>v.spanY*.06 ||
            (renderer.chart?.installed==true && max(v.spanX,v.spanY) in 0.013..0.033)) {
            drawBase(c,v)
            return
        }
        val w=ceil(width*1.30).toInt();val h=ceil(height*1.30).toInt()
        val dx=w/(sx*1.09);val dy=h/(sy*1.09)
        val next=TravelViewportCalculator(w,h,SafeContentInsets(),v.referenceLng,
            v.viewportMinX+(v.spanX-dx)*.5,v.viewportMinY+(v.spanY-dy)*.5,dx,dy)
        // A hardware canvas can still own an older display list. Never recycle its bitmap.
        val b=ground?.takeIf { it.width==w && it.height==h && !c.isHardwareAccelerated }
            ?: Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        drawBase(Canvas(b),next)
        area=next
        ground=b
        copy(next)
    }
}
