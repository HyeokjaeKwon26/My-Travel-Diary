package com.traveler.feature.video

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.WebMercator
import com.traveler.feature.map.renderer.TravelViewportCalculator
import com.traveler.feature.map.renderer.ViewportReference
import kotlin.math.abs

/** Reuse Mercator latitude samples while keeping longitude unwrap camera-relative.
 * The active vehicle seam continues to use the original, exact timeline point. */
internal class ProjectedCourse(private val points:List<GeoPoint>) {
    private val worldY = DoubleArray(points.size) { WebMercator.project(points[it]).y }

    fun project(v:TravelViewportCalculator, i:Int, out:FloatArray) {
        val unwrapped = WebMercator.unwrapLongitude(v.referenceLng,points[i].longitude)
        val x = (unwrapped+180.0)/360.0
        out[0]=v.insets.left+((x-v.viewportMinX)/v.spanX*v.contentW).toFloat()
        out[1]=v.insets.top+((worldY[i]-v.viewportMinY)/v.spanY*v.contentH).toFloat()
    }

    fun intersects(v:TravelViewportCalculator, b:ViewportReference, bleed:Float):Boolean {
        val marginY=v.spanY*bleed/v.contentH
        if (b.maxY<v.viewportMinY-marginY || b.minY>v.viewportMinY+v.spanY+marginY) return false
        val length=b.maxX-b.minX
        // Large and winding routes may use multiple wraps. Keep them intact.
        if (length>=.49 || v.spanX>=.49) return true
        val offset=Math.IEEEremainder((b.minX+b.maxX)*.5-v.viewportMinX-v.spanX*.5,1.0)
        return abs(offset) <= (length+v.spanX)*.5+v.spanX*bleed/v.contentW
    }
}
