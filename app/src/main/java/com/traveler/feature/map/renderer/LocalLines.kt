package com.traveler.feature.map.renderer

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color
import kotlin.math.min

/** Reuse the bundled road and river layer without scanning it on every playback frame. */
internal class LocalLines(private val detail: PreparedBasemap) {
    private val path = Path()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var west = 0.0
    private var east = 0.0
    private var north = 0.0
    private var south = 0.0
    private var nearby = emptyList<PreparedBasemapBoundary>()

    fun draw(canvas: Canvas, view: TravelViewportCalculator, land: Int, art: com.traveler.feature.map.MapArt? = null, riverWeight:Float=1f) {
        // Ease the bundled layer through the same scale thresholds in either direction.
        val span=maxOf(view.spanX,view.spanY)
        if (span >= .021) return
        fun opacity(value:Double, limit:Double):Float {
            val t=((limit-value)/(limit*.3)).coerceIn(0.0,1.0)
            return (t*t*(3-2*t)).toFloat()
        }
        val rivers=opacity(span,.021)
        val roads=min(rivers,opacity(view.spanX,.009))
        val x = view.viewportMinX
        val y = view.viewportMinY
        val right = x + view.spanX
        val bottom = y + view.spanY
        if (x < west || y < north || right > east || bottom > south || east - west > view.spanX * 8) {
            west = x - view.spanX * .6
            east = right + view.spanX * .6
            north = y - view.spanY * .6
            south = bottom + view.spanY * .6
            nearby = detail.boundaries.filter { it.intersectsViewport(west, east, north, south) }
        }
        val density = min(view.width, view.height) / 360f
        val dusk = com.traveler.feature.video.easeFilm((190f-Color.green(land))/135f)
        fun tint(day:Int, night:Int)=com.traveler.feature.video.mixInk(day,night,dusk)
        val sx = view.contentW / view.spanX
        val sy = view.contentH / view.spanY
        for (feature in nearby) {
            if (!feature.intersectsViewport(x, right, y, bottom)) continue
            val river = feature.boundaryType == "RIVER"
            if (!river && (feature.boundaryType != "ROAD" || view.spanX > .009)) continue
            val opacity=if (river) rivers*riverWeight else roads
            if (opacity<=0f) continue
            val shift = if (feature.minWx > right) -1 else if (feature.maxWx < x) 1 else 0
            path.rewind()
            val points = feature.worldCoords
            for (i in points.indices step 2) {
                val px = ((points[i].toDouble() + shift - x) * sx + view.insets.left).toFloat()
                val py = ((points[i + 1].toDouble() - y) * sy + view.insets.top).toFloat()
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            if (river && art != null) {
                art.river(canvas,path,feature.name,opacity)
                continue
            }
            if (!river) {
                pen.color = tint(0x66A18E71,0x6643555A)
                pen.alpha=(pen.alpha*opacity).toInt()
                pen.strokeWidth = 2.8f * density
                canvas.drawPath(path, pen)
            }
            pen.color = if (river) tint(0xC675A9BF.toInt(),0xB45492A6.toInt())
                else tint(0xD9FFF9E7.toInt(),0x855D7372.toInt())
            pen.alpha=(pen.alpha*opacity).toInt()
            pen.strokeWidth = (if (river) 1.45f else 1.65f) * density
            canvas.drawPath(path, pen)
        }
    }
}
