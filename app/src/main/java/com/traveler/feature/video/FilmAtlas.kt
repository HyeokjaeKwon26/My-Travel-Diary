package com.traveler.feature.video

import android.graphics.*
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.journey.SharedRouteGeometry
import com.traveler.core.model.TransportMode
import com.traveler.feature.map.flat.FlatMapTiles
import com.traveler.feature.map.renderer.*
import com.traveler.feature.map.story.StoryEpisode
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlin.math.*

/** Projection and distance samples are prepared once per export, never written back to the trip. */
internal class FilmCourse(val leg: StoryEpisode.MovementEpisode) {
    val points = SharedRouteGeometry.sampledPath(leg.segment, leg.pathPoints)
    val ref = TravelViewportCalculator.computeReference(points)
    val distances = DoubleArray(points.size)
    val estimated = leg.segment.geometryProvenance.name !in setOf("OBSERVED", "SIMPLIFIED_OBSERVED") ||
        (leg.segment.simplifiedPoints.size < 2 && leg.segment.rawPoints.size < 2)

    init {
        for (i in 1 until points.size) {
            distances[i] = distances[i-1] + GeodesicUtils.distanceMeters(points[i-1], points[i])
        }
    }

    fun cut(fraction: Double): Int {
        val index = distances.binarySearch(distances.last() * fraction.coerceIn(0.0, 1.0))
        return if (index < 0) -index-1 else index
    }
}

internal class FilmAtlas(
    private val renderer: TravelMapRenderer, private val streets: FlatMapTiles,
    private val model: TravelMapRenderModel, private val timeline: TravelStoryTimeline, private val hasTiles: Boolean
) {
    private val courses = timeline.episodes.map { ep ->
        (ep as? StoryEpisode.MovementEpisode)?.takeUnless { it.segment.isRecordingGap }?.let(::FilmCourse)
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val serif = Typeface.create("serif", Typeface.NORMAL)
    private val point = FloatArray(2)
    private val path = Path()
    private val bounds = mutableListOf<RectF>()
    private val start = FloatArray(timeline.episodes.size)
    private val names = model.visits.mapNotNull { it.placeName }.toHashSet()
    private var unit = 1f
    private var light = FilmLight.PAPER
    private lateinit var view: TravelViewportCalculator

    init {
        var cursor = timeline.titleCard?.durationSeconds ?: 0f
        timeline.episodes.forEachIndexed { index, ep -> start[index] = cursor; cursor += ep.durationStorySeconds }
    }

    private data class Lens(val center: GeoPoint, val span: Double)

    private fun lens(state: TravelPlaybackState, aspect: Double): Lens {
        val index = state.episodeIndex
        val pos = if (state.isRecordingGap) state.cameraCenter else state.currentPosition
        val leg = courses.getOrNull(index)
        fun span(course: FilmCourse): Double {
            val ref = course.ref
            return max((ref.maxX-ref.minX) / aspect * 1.64, (ref.maxY-ref.minY) * 2.25)
                .coerceIn(.00032, min(.92, .98 / aspect))
        }
        if (leg == null) {
            val near = listOfNotNull(courses.getOrNull(index-1), courses.getOrNull(index+1))
            val size = near.maxOfOrNull { span(it) } ?: .004
            return Lens(pos, if (state.isRecordingGap) size else max(.00032, size * .48))
        }
        val f = state.routeFraction ?: 0.0
        val length = leg.leg.totalDistanceMeters
        val travel = CameraRail.ease((length-700.0)/14000.0)
        val t = CameraRail.ease(min(f,1.0-f)*2.5)
        val mid = com.traveler.feature.map.renderer.VehicleHeadingCalculator.interpolatePointAtDistance(
            leg.leg.pathPoints, leg.leg.cumulativeDistances, leg.leg.totalDistanceMeters*(.5 + .12*t))
        val context = if (leg.ref.maxX - leg.ref.minX > .27) 0.0 else .72
        val center = GeodesicUtils.interpolate(pos, mid, context * t)
        return Lens(center, span(leg) * (.56 + (.06 + .38*travel)*t))
    }

    fun previewCamera(w: Int, h: Int, seconds: Float) =
        camera(w,h,timeline.evaluateAtStoryTime(seconds),seconds,0f)

    private fun rawLens(w: Int, h: Int, state: TravelPlaybackState, seconds: Float): Lens {
        val ratio = w.toDouble() / h
        var lens = lens(state, ratio)
        // Continuity across a stop, a jump and the following departure is camera-only.
        for (i in state.episodeIndex..state.episodeIndex+1) {
            if (i !in 1 until start.size) continue
            val fade = min(.92f, min(timeline.episodes[i-1].durationStorySeconds, timeline.episodes[i].durationStorySeconds)*.34f)
            if (fade <= 0 || abs(seconds - start[i]) >= fade) continue
            val a = lens(timeline.evaluateAtStoryTime(start[i]-fade), ratio)
            val b = lens(timeline.evaluateAtStoryTime(start[i]+fade), ratio)
            val f = easeFilm((seconds - start[i] + fade) / (2*fade)).toDouble()
            lens = Lens(GeodesicUtils.interpolate(a.center, b.center, f), exp(ln(a.span)*(1-f)+ln(b.span)*f))
        }
        return lens
    }

    private class Track(val fps: Int, n: Int) {
        val x = DoubleArray(n)
        val y = DoubleArray(n)
        val span = DoubleArray(n)
        val zoom = DoubleArray(n)
        fun index(t: Float) = (t*fps).roundToInt().coerceIn(x.indices)
    }
    private var track: Track? = null
    private val live = LiveCamera<Lens>()
    private fun liveLens(w: Int,h: Int,seconds: Float,state: TravelPlaybackState): Lens {
        val raw = rawLens(w,h,state,seconds)
        val begin = timeline.titleCard?.durationSeconds ?: 0f
        val end = max(begin,timeline.totalStoryDurationSeconds-(timeline.endCard?.durationSeconds ?: 0f)-.001f)
        val center = WebMercator.project(raw.center)
        var dx = 0.0
        var dy = 0.0
        var scale = 0.0
        live.sample(w,h,seconds,{ time ->
            val at = time.coerceIn(begin,end)
            rawLens(w,h,timeline.evaluateAtStoryTime(at),at)
        }) { frame, weight ->
            val p = WebMercator.project(frame.center)
            dx += (CameraRail.unwrap(center.x,p.x)-center.x)*weight
            dy += (p.y-center.y)*weight
            scale += ln(frame.span)*weight
        }
        val span = exp(scale)
        val x = center.x + CameraRail.correction(dx,span*.08*w/h)
        val y = center.y + CameraRail.correction(dy,span*.08)
        return Lens(WebMercator.unproject(com.traveler.core.common.geo.WorldPoint(x-floor(x),y)),span)
    }

    fun prepare(w: Int, h: Int, fps: Int, count: Int, stateAt: (Float) -> TravelPlaybackState,
                mediaAt: (TravelPlaybackState, Float) -> Float, check: (Int) -> Unit) {
        val path = Track(fps,count)
        val ratio = w.toDouble()/h
        val media = DoubleArray(count)
        for (i in 0 until count) {
            if (i%32 == 0) check(i)
            val time = i.toFloat()/fps
            val state = stateAt(time)
            val lens = rawLens(w,h,state,time)
            val p = WebMercator.project(lens.center)
            path.x[i] = if (i==0) p.x else CameraRail.unwrap(path.x[i-1],p.x)
            path.y[i] = p.y
            path.span[i] = ln(lens.span)
            media[i] = mediaAt(state,time).toDouble()
        }
        val x = CameraRail.smooth(path.x,fps)
        val y = CameraRail.smooth(path.y,fps)
        val scales = CameraRail.zoom(path.span,fps)
        val framing = CameraRail.smooth(media,fps,.12)
        for (i in 0 until count) {
            val sy = exp(scales[i])
            val sx = sy * ratio
            path.x[i] += CameraRail.correction(x[i]-path.x[i],sx*.09)
            path.y[i] += CameraRail.correction(y[i]-path.y[i],sy*.09)
            if (w>h) path.x[i] += .29*framing[i]*sx else path.y[i] -= .325*framing[i]*sy
            path.span[i] = sy
            path.zoom[i] = com.traveler.feature.map.flat.StreetTilePlan.filmZoom(sx,sy,w,h)
        }
        track = path
    }

    private fun camera(w: Int, h: Int, state: TravelPlaybackState, seconds: Float, media: Float): TravelViewportCalculator {
        val route = track
        val ratio = w.toDouble()/h
        if (route != null) {
            val i = route.index(seconds)
            val sy = route.span[i]
            val sx = sy * ratio
            val x = route.x[i] - floor(route.x[i])
            return TravelViewportCalculator(w,h,SafeContentInsets(),x*360-180,
                x - sx*.5,route.y[i] - sy*.465,sx,sy)
        }
        val lens = liveLens(w,h,seconds,state)
        val center = WebMercator.project(lens.center)
        val sy = lens.span
        val sx = sy * ratio
        return TravelViewportCalculator(w,h,SafeContentInsets(),lens.center.longitude,
            center.x - sx * (if (w > h) .50 - .29*media else .50),
            center.y - sy * (if (w > h) .465 else .465 + .325*media),sx,sy)
    }

    fun anticipate(scope: kotlinx.coroutines.CoroutineScope, w: Int, h: Int, seconds: Float) {
        val route = track ?: return
        val i = route.index(seconds)
        val sy = route.span[i]
        val sx = sy*w/h
        val x = route.x[i] - floor(route.x[i])
        renderer.art?.anticipate(scope, TravelViewportCalculator(w,h,SafeContentInsets(),x*360-180,
            x - sx*.5,route.y[i] - sy*.465,sx,sy))
    }

    private val theme get() = renderer.art?.theme

    private fun brush(color: Int, alpha: Float = 1f, thickness: Float = 0f): Paint {
        ink.color = color
        ink.alpha = (255 * alpha.coerceIn(0f,1f)).roundToInt()
        ink.style = if (thickness > 0) Paint.Style.STROKE else Paint.Style.FILL
        ink.strokeWidth = thickness * unit
        ink.shader = null
        ink.pathEffect = null
        return ink
    }

    fun draw(c: Canvas, w: Int, h: Int, state: TravelPlaybackState, seconds: Float, shot: FilmShot, live: Boolean = false) {
        unit = min(w,h)/360f
        light = shot.light
        view = camera(w,h,state,seconds,shot.media)
        val places = renderer.filmBase(c, view, model, theme?.land ?: light.land, theme?.water ?: light.water, theme?.ink ?: light.coast)
        if (hasTiles) {
            val layer = c.saveLayerAlpha(0f,0f,w.toFloat(),h.toFloat(),if (theme != null) 99 else if (light.dark) 48 else 142)
            val path = track
            if (path == null) streets.draw(c,view)
            else streets.drawFilm(c,view,path.zoom[path.index(seconds)])
            c.restoreToCount(layer)
        }
        if (theme == null) grid(c) else streets.geometry(c,view)
        bounds.clear()
        project(state.currentPosition)
        val x = point[0]
        val y = point[1]
        if (!state.isRecordingGap) bounds += RectF(x-23*unit,y-23*unit,x+23*unit,y+23*unit)
        for (i in courses.indices) {
            val course = courses[i] ?: continue
            if (i == state.episodeIndex && !state.isRecordingGap) route(c,course,state)
            else if (course.leg.endTimestampEpochMs <= state.storyTimeMs) route(c,course,null)
        }
        if (shot.media < .15f) for (visit in model.visits) {
            project(visit.location)
            val vx = point[0]
            val vy = point[1]
            if (vx !in 4*unit..w-4*unit || vy !in 4*unit..h-4*unit) continue
            if (hypot(x-vx,y-vy) > unit*15) {
                renderer.art?.let { art ->
                    val box = RectF(vx-22*unit,vy-42*unit,vx+22*unit,vy)
                    if (bounds.size<16 && bounds.none { RectF.intersects(it,box) }) {
                        art.symbols.draw(c,1,vx,vy-18*unit,48*unit)
                        bounds += box
                    }
                }
                c.drawCircle(vx,vy,3.6f*unit,brush(theme?.ink ?: light.ink,.86f))
                c.drawCircle(vx,vy,2.3f*unit,brush(light.land))
            }
            val name = visit.placeName ?: continue
            if (theme == null && visit != state.currentVisit && name != "Private place" && name != "Stop")
                label(c,vx,vy,name,true)
        }
        if (shot.media < .15f) renderer.art?.lettering?.flat(c,view,model,state,film = !live,symbols = true)
        if (theme == null && shot.media < .15f) for (city in places) {
            if (city.rank > 4 || bounds.size > 12 || city.name in names ||
                shot.title.contains(city.name,ignoreCase=true)) continue
            val wx = city.wx + round(view.viewportMinX + view.spanX*.5 - city.wx)
            val cx = ((wx - view.viewportMinX) / view.spanX * w).toFloat()
            val cy = ((city.wy - view.viewportMinY) / view.spanY * h).toFloat()
            if (cx in 0f..w.toFloat() && cy in 0f..h.toFloat()) label(c,cx,cy,city.name,false)
        }
        if (!state.isRecordingGap && (state.currentVisit != null || state.currentSegment != null))
            vehicle(c,x,y,state,seconds)
    }

    private fun grid(c: Canvas) {
        val px = view.width / view.spanX
        val level = log2(72*unit/px)
        val base = floor(level)
        val f = easeFilm((level-base).toFloat())
        gridLevel(c,px,2.0.pow(base),1f-f)
        gridLevel(c,px,2.0.pow(base+1),f)
    }

    private fun gridLevel(c: Canvas, px: Double, step: Double, alpha: Float) {
        if (alpha < .01f) return
        fun start(min: Double) = ((ceil(min/step)*step-min)*px).toFloat()
        val stride = (step*px).toFloat()
        var x = start(view.viewportMinX)
        val grid = brush(light.ink,.075f*alpha,.42f)
        while (x < view.width) { c.drawLine(x,0f,x,view.height.toFloat(),grid); x += stride }
        var y = start(view.viewportMinY)
        while (y < view.height) { c.drawLine(0f,y,view.width.toFloat(),y,grid); y += stride }
    }

    private fun project(p: GeoPoint) = view.toScreen(p.latitude,p.longitude,point)

    private fun route(c: Canvas, course: FilmCourse, active: TravelPlaybackState?) {
        val cut = if (active == null) course.points.size else course.cut(active.routeFraction ?: 0.0)
        path.rewind()
        var priorX = 0f
        var first = true
        fun add(p: GeoPoint) {
            project(p)
            // Never draw a chord across the back of the globe.
            if (first || abs(point[0]-priorX) > view.width / view.spanX * .5)
                path.moveTo(point[0],point[1])
            else path.lineTo(point[0],point[1])
            first = false
            priorX = point[0]
        }
        for (i in 0 until cut) add(course.points[i])
        // Deliberately use the exact marker sample as the seam on both strokes.
        if (active != null) add(active.currentPosition)
        val weight = if (active == null) .46f else 1f
        val dash = if (course.estimated) DashPathEffect(floatArrayOf(5*unit,3*unit),0f) else null
        brush(theme?.casing ?: light.land,.86f*weight,if (theme!=null) 7.5f else 4.6f).pathEffect = dash
        c.drawPath(path,ink)
        brush(theme?.route ?: light.gold,weight,if (theme!=null) 4.7f else 2.65f).pathEffect = dash
        c.drawPath(path,ink)
        if (active == null) return
        path.rewind()
        first = true
        add(active.currentPosition)
        for (i in cut until course.points.size) add(course.points[i])
        theme?.let {
            val dots = DashPathEffect(floatArrayOf(1.2f*unit,7f*unit),0f)
            brush(it.casing,.92f,5f).pathEffect = dots
            c.drawPath(path,ink)
            brush(it.ahead,1f,3f).pathEffect = dots
            c.drawPath(path,ink)
            return
        }
        brush(light.ink,.52f,1.35f).pathEffect = DashPathEffect(floatArrayOf(.7f*unit,4.4f*unit),0f)
        c.drawPath(path,ink)
    }

    private fun label(c: Canvas, x: Float, y: Float, text: String, primary: Boolean) {
        ink.typeface = when {
            !primary -> Typeface.DEFAULT
            theme == com.traveler.feature.map.JourneyTheme.PIXEL -> Typeface.MONOSPACE
            theme == com.traveler.feature.map.JourneyTheme.MINI -> Typeface.DEFAULT_BOLD
            else -> serif
        }
        ink.textSize = unit * if (primary) 14f else 9f
        ink.textAlign = Paint.Align.CENTER
        val half = ink.measureText(text)/2f
        if (half > view.width * .25f) return
        for (sign in intArrayOf(-1,1)) {
            val cy = y + sign * (if (primary && theme != null && sign<0) 55 else if (primary) 20 else 10) * unit
            val rect = RectF(x-half-5*unit,cy-ink.textSize*.7f,x+half+5*unit,cy+ink.textSize*.7f)
            if (rect.left < 9*unit || rect.right > view.width - 9*unit ||
                rect.top < 46*unit || rect.bottom > view.height - 92*unit ||
                bounds.any { RectF.intersects(rect,it) }) continue
            val base = cy - (ink.ascent()+ink.descent())*.5f
            c.drawText(text,x,base,brush(theme?.land ?: light.land,.78f,2.2f))
            c.drawText(text,x,base,brush(theme?.ink ?: light.ink,if (primary) 1f else .65f))
            if (!primary) c.drawCircle(x,y,unit*1.25f,brush(light.ink,.54f))
            bounds += rect
            break
        }
    }

    private fun vehicle(c: Canvas, x: Float, y: Float, state: TravelPlaybackState, time: Float) {
        val save = c.save()
        c.translate(x,y)
        c.scale(unit,unit)
        val art = renderer.art
        if (art != null && state.currentVisit == null && state.currentTransportMode == TransportMode.CAR) {
            val radians = Math.toRadians(state.currentHeadingDegrees.toDouble())
            val flip = sin(radians)<0
            c.drawOval(-19f,-3f,19f,7f,brush(art.theme.ink,.24f))
            if (flip) c.scale(-1f,1f)
            c.rotate((-cos(radians)*14).toFloat())
            art.symbols.draw(c,3,0f,-6f,54f)
            c.restoreToCount(save)
            return
        }
        val glow = 22f+sin(time*3f)*2f
        brush(Color.WHITE).shader = RadialGradient(0f,0f,glow,0xafffb85b.toInt(),0x00ffb85b,Shader.TileMode.CLAMP)
        c.drawCircle(0f,0f,glow,ink)
        val dark = 0xff253344.toInt()
        val ivory = 0xfffff5e1.toInt()
        val gold = 0xffeb9945.toInt()
        c.drawOval(-9f,1f,10f,9f,brush(dark,.19f))
        c.rotate(state.currentHeadingDegrees)
        fun box(l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int) =
            c.drawRoundRect(l,t,r,b,radius,radius,brush(color))
        val mode = state.currentTransportMode
        when {
            state.currentVisit != null || mode == TransportMode.UNKNOWN -> {
                c.drawCircle(0f,0f,10f,brush(light.gold,.25f))
                c.drawCircle(0f,0f,6f,brush(ivory))
                c.drawCircle(0f,0f,4.4f,brush(light.gold))
            }
            mode == TransportMode.AIRPLANE || mode == TransportMode.FERRY -> {
                path.rewind()
                path.moveTo(0f,-15f)
                if (mode == TransportMode.AIRPLANE) {
                    for (side in listOf(1f,-1f)) {
                        path.lineTo(2f*side,-5f); path.lineTo(13f*side,3f)
                        path.lineTo(13f*side,5f); path.lineTo(2f*side,2f)
                        path.lineTo(1.5f*side,9f); path.lineTo(5f*side,12f)
                        path.lineTo(0f,11f); path.lineTo(0f,-15f)
                    }
                } else {
                    path.lineTo(6f,-4f); path.lineTo(5f,11f)
                    path.lineTo(-5f,11f); path.lineTo(-6f,-4f)
                }
                path.close()
                c.drawPath(path,brush(dark,1f,2f/unit))
                c.drawPath(path,brush(ivory))
                box(-1.3f,-4f,1.3f,7f,1f,gold)
            }
            mode == TransportMode.WALK || mode == TransportMode.RUN || mode == TransportMode.BICYCLE -> {
                val stride = sin((state.animationTimeSeconds ?: time.toDouble()) * 10).toFloat()*3f
                if (mode == TransportMode.BICYCLE) box(-1f,-11f,1f,11f,1f,dark)
                for (i in listOf(-1f,1f)) {
                    box(i*3f-1.5f,stride*i-2,i*3f+1.5f,stride*i+4,1.5f,dark)
                }
                box(-6f,-3f,6f,4f,3f,gold)
                c.drawCircle(0f,-2f,3.8f,brush(dark))
                c.drawCircle(0f,-3f,3.1f,brush(ivory))
            }
            else -> {
                val long = mode != TransportMode.CAR
                val l = if (long) 14f else 10f
                for (i in listOf(-1f,1f)) for (j in listOf(-1f,1f)) {
                    val k = j*(l-4f)
                    box(i*5.6f-1.2f,k-2.4f,i*5.6f+1.2f,k+2.4f,1f,dark)
                }
                box(-6f,-l,6f,l,3.6f,dark)
                box(-5.2f,-l+1,5.2f,l-1,3f,if (long) ivory else gold)
                box(-4.7f,-l+3,4.7f,l-2.6f,2.4f,0xff294157.toInt())
                box(-3.9f,-l+6.8f,3.9f,l-5f,1.6f,if (long) gold else ivory)
                box(-3.3f,-l+4,2f,-l+5,1f,0xff84a2ac.toInt())
                for (i in listOf(-1f,1f)) {
                    c.drawCircle(i*3.3f,-l+1.9f,1f,brush(ivory))
                    c.drawCircle(i*3.3f,l-1.8f,.95f,brush(0xffbd472d.toInt()))
                }
            }
        }
        c.restoreToCount(save)
    }
}
