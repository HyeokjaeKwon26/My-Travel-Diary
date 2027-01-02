package com.traveler.feature.map.flat

import android.graphics.*
import com.traveler.feature.map.renderer.*
import kotlin.math.*

/**
 * Reproject the static ground only. Vectors, route, symbols and labels always use the
 * live camera. A velocity-dependent sampling reserve avoids enlarging source pixels during a zoom.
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
            renderer.groundMap,renderer.localLines,renderer.networks,renderer.surface,v.width,v.height)
        val prior=last
        last=v
        if (signature!=key || prior==null) {
            area=null
            key=signature
            drawBase(c,v)
            return
        }
        val width=v.width;val height=v.height
        // The ground is a continuous geographic texture. Retain a larger strip
        // along the road when the camera is moving and keep all labels, vector
        // tiles, vehicle and route in the full-resolution live pass.
        val regional=renderer.surface!=null && max(v.spanX,v.spanY)<.009 &&
            renderer.chart?.installed!=true && width.toLong()*height<=1100000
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
                previous.width/previous.spanX/sx in 1.0..(if (regional) 1.45 else 1.22)) {
                copy(previous)
                hits++
                return
            }
        }
        val vx=Math.IEEEremainder(v.viewportMinX-prior.viewportMinX+(v.spanX-prior.spanX)*.5,1.0)
        val vy=v.viewportMinY-prior.viewportMinY+(v.spanY-prior.spanY)*.5
        val zoom=v.spanX/prior.spanX
        if (width.toLong()*height>2_200_000 || v.spanX>.45 || zoom !in .95..1.05 ||
            abs(vx)>v.spanX*.06 ||
            abs(vy)>v.spanY*.06 ||
            (renderer.chart?.installed==true && max(v.spanX,v.spanY) in 0.013..0.033)) {
            drawBase(c,v)
            return
        }
        val w=ceil(width*(if(regional && width>=height) 1.64 else 1.30)).toInt()
        val h=ceil(height*(if(regional && height>width) 1.64 else 1.30)).toInt()
        // Bias the overscan toward the camera velocity. Keep the entire current
        // viewport in bounds even if a gesture immediately reverses direction.
        val reserve=if (regional && zoom>=.998) 1.012 else (1.09+3*(1-zoom)).coerceIn(1.025,1.17)
        val dx=w/(sx*reserve);val dy=h/(sy*reserve)
        fun lead(velocity:Double,margin:Double)=(velocity*(if (regional) 9 else 4)).coerceIn(-margin*.40,margin*.40)
        val next=TravelViewportCalculator(w,h,SafeContentInsets(),v.referenceLng,
            v.viewportMinX+(v.spanX-dx)*.5+lead(vx,dx-v.spanX),
            v.viewportMinY+(v.spanY-dy)*.5+lead(vy,dy-v.spanY),dx,dy)
        // A hardware canvas can still own an older display list. Never recycle its bitmap.
        val b=ground?.takeIf { it.width==w && it.height==h && !c.isHardwareAccelerated }
            ?: Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        // An opaque water fill covers the cache before the base map draws.
        // Preserve alpha for themed art, charts and translucent backgrounds.
        val needsAlpha = (water ushr 24) != 255 || renderer.art != null || renderer.chart?.installed == true
        if (b.hasAlpha() != needsAlpha) b.setHasAlpha(needsAlpha)
        renderer.filmBase(Canvas(b),next,model,land,water,coast,cachedGround = true)
        area=next
        ground=b
        copy(next)
    }
}
