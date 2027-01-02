package com.traveler.feature.map.renderer

import android.graphics.*
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.common.geo.OfflineCityResolver
import com.traveler.core.common.geo.WebMercator
import com.traveler.core.model.GeometryProvenance
import com.traveler.core.model.MovementSegment
import com.traveler.core.model.TransportMode
import com.traveler.core.model.Visit
import com.traveler.core.timeline.CanonicalTimelineValidator
import com.traveler.core.timeline.MovementTimelineCanonicalizer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream

data class BasemapPolygon(
    val name: String,
    val isLake: Boolean,
    val rings: List<List<Pair<Double, Double>>> // [lng, lat]
)

data class BasemapBoundary(
    val name: String,
    val boundaryType: String = "ADMIN_0",
    val points: List<Pair<Double, Double>> // [lng, lat]
)

data class BasemapPlace(
    val name: String,
    val lat: Double,
    val lng: Double,
    val scalerank: Int
)

data class PreparedSegment(
    val segment: MovementSegment,
    val pathPoints: List<GeoPoint>,
    val midLocation: GeoPoint,
    val midHeadingDegrees: Float,
    val isFlight: Boolean,
    val isEstimated: Boolean,
    val isContinuityConnector: Boolean = false
)

data class PreparedVisit(
    val visit: Visit,
    val labelText: String,
    val pinColor: Int,
    val priorityScore: Int
)

data class PreparedTravelMap(
    val allPoints: List<GeoPoint>,
    val viewportRef: ViewportReference,
    val preparedVisits: List<PreparedVisit>,
    val preparedSegments: List<PreparedSegment>,
    val focusedLocation: GeoPoint?
)

class TravelMapRenderer(
    basemapInputStream: InputStream? = null
) {
    // Reusable graphics objects for bounded low-allocation rendering
    // P1-13: Geographic Layer Hierarchy (Land warm light neutral, Water cool light blue-gray, Coastline medium-gray)
    private val bgPaint = Paint().apply { color = Color.parseColor("#AFC9D2"); style = Paint.Style.FILL }
    private val basemapPaint = Paint().apply { color = Color.parseColor("#F0E9DA"); style = Paint.Style.FILL; isAntiAlias = true }
    private val coastlinePaint = Paint().apply {
        color = Color.parseColor("#59736F")
        strokeWidth = 1.6f
        style = Paint.Style.STROKE
        isAntiAlias = true
    }
    private val lakePaint = Paint().apply { color = Color.parseColor("#AFC9D2"); style = Paint.Style.FILL; isAntiAlias = true }
    private val countryBoundaryPaint = Paint().apply {
        color = Color.parseColor("#81978C")
        strokeWidth = 1.2f
        style = Paint.Style.STROKE
        isAntiAlias = true
    }
    private val stateBoundaryPaint = Paint().apply {
        color = Color.parseColor("#C3BFAF")
        strokeWidth = 0.8f
        style = Paint.Style.STROKE
        isAntiAlias = true
    }

    private val cityDotPaint = Paint().apply { color = Color.parseColor("#435D52"); style = Paint.Style.FILL; isAntiAlias = true }
    private val cityTextStrokePaint = Paint().apply {
        color = Color.parseColor("#FFF9ED")
        strokeWidth = 3.5f
        style = Paint.Style.STROKE
        textSize = 15f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        isAntiAlias = true
    }
    private val cityTextFillPaint = Paint().apply {
        color = Color.parseColor("#173B32")
        textSize = 15f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        isAntiAlias = true
    }
    private val cityTextPaint get() = cityTextFillPaint

    private val landmarkBadgeBgPaint = Paint().apply {
        color = Color.parseColor("#173B32")
        alpha = 220
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    private val landmarkBadgeBorderPaint = Paint().apply {
        color = Color.parseColor("#F4B860")
        strokeWidth = 1.5f
        style = Paint.Style.STROKE
        isAntiAlias = true
    }
    private val landmarkTextPaint = Paint().apply {
        color = Color.WHITE
        textSize = 16f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        isAntiAlias = true
    }
    private val vehiclePulsePaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        isAntiAlias = true
    }

    // P1-05: Crisp, followable short dash pattern for estimated routes and continuity connectors
    private val estimatedDashEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f)
    private val flightDashEffect = DashPathEffect(floatArrayOf(14f, 8f), 0f)

    private val routePaint = Paint().apply {
        strokeWidth = 7f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        isAntiAlias = true
    }

    private val estimatedRoutePaint = Paint().apply {
        strokeWidth = 5f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        pathEffect = estimatedDashEffect
        isAntiAlias = true
    }

    private val routeBorderPaint = Paint().apply {
        strokeWidth = 11f
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        isAntiAlias = true
    }

    private val activeRouteGlowPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        isAntiAlias = true
    }

    private val flightPaint = Paint().apply {
        strokeWidth = 5f
        color = Color.parseColor("#995018")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        pathEffect = flightDashEffect
        isAntiAlias = true
    }

    private val pinFillPaint = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    private val pinBorderPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.WHITE
        isAntiAlias = true
    }

    private val focusRingPaint = Paint().apply { color = Color.parseColor("#D9822B"); style = Paint.Style.STROKE; strokeWidth = 5f; isAntiAlias = true }
    private val focusGlowPaint = Paint().apply { color = Color.parseColor("#D9822B"); alpha = 45; style = Paint.Style.FILL; isAntiAlias = true }

    private val labelBgPaint = Paint().apply {
        color = Color.argb(220, 255, 255, 255)
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val labelTextPaint = Paint().apply {
        color = Color.parseColor("#203D33")
        textSize = 22f
        typeface = Typeface.DEFAULT_BOLD
        isAntiAlias = true
    }

    private val contextBannerBgPaint = Paint().apply {
        color = Color.argb(220, 15, 23, 42)
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val contextBannerTextPaint = Paint().apply {
        color = Color.WHITE
        textSize = 20f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
    }

    private val vehicleBgPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        setShadowLayer(4f, 0f, 2f, Color.argb(60, 0, 0, 0))
        isAntiAlias = true
    }

    private val vehicleTextPaint = Paint().apply {
        textSize = 24f
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
    }

    private val vehiclePointerPaint = Paint().apply {
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    private val vehiclePointerPath = Path()
    private val vehicleShadowPaint = Paint().apply {
        style = Paint.Style.FILL
        color = Color.BLACK
        alpha = 45
        isAntiAlias = true
    }

    // Reusable allocation-free scratch objects for drawing
    private val reusablePath = Path()
    private val reusableCoords = FloatArray(2)
    private val reusableRect = RectF()
    private val placedLabelBounds = ArrayList<RectF>()
    private val placedCityLabels = HashSet<String>()

    private var preparedWorldBasemap: PreparedBasemap? = null
    private val geoPaths=WorldPathIndex()
    private val nearby = BasemapWindow()
    internal var chart: com.traveler.feature.map.environment.ChartLayer? = null
    internal var publicNames: com.traveler.feature.map.MapLettering? = null
    internal var art: com.traveler.feature.map.MapArt? = null
    internal var surface: EarthSurface? = null
    internal var networks: MapNetworks? = null
    internal var localLines: LocalLines? = null
    private var preparedRegionalBasemap: PreparedBasemap? = null

    internal val groundMap get() = preparedRegionalBasemap ?: preparedWorldBasemap

    val hasRegionalBasemap: Boolean
        get() = preparedRegionalBasemap != null

    internal var geometryLayer: ((Canvas, TravelViewportCalculator) -> Unit)? = null
    var streetLayer: ((Canvas, TravelViewportCalculator) -> Unit)? = null
    private val flatVehicle = com.traveler.feature.map.flat.FlatVehicle()

    private var cachedRenderModel: TravelMapRenderModel? = null
    private var cachedPreparedMap: PreparedTravelMap? = null

    init {
        if (basemapInputStream != null) {
            loadBasemap(basemapInputStream)
        }
    }

    internal var diary: com.traveler.feature.map.DiaryJourney? = null

    fun setPreparedRegionalBasemap(prepared: PreparedBasemap) {
        preparedRegionalBasemap = prepared
    }

    fun loadRegionalBasemap(stream: InputStream) {
        preparedRegionalBasemap = RegionalBasemapCache.loadSynchronously(stream)
    }

    fun loadBasemap(stream: InputStream) {
        preparedWorldBasemap = BasemapParser.parse(stream)
    }

    /**
     * Prepares immutable projected geometry for instant low-latency map drawing.
     */
    fun prepareMap(renderModel: TravelMapRenderModel): PreparedTravelMap {
        if (renderModel === cachedRenderModel && cachedPreparedMap != null) {
            return cachedPreparedMap!!
        }

        val allPoints = ArrayList<GeoPoint>()
        renderModel.visits.forEach { allPoints.add(it.location) }

        // P1-11: Consume canonical segments directly from renderModel without recanonicalizing
        val canonicalSegments = CanonicalTimelineValidator.requireNonOverlapping(
            if (CanonicalTimelineValidator.countOverlapViolations(renderModel.playbackSegments) == 0) {
                renderModel.playbackSegments
            } else {
                MovementTimelineCanonicalizer.canonicalize(renderModel.playbackSegments).canonicalSegments
            }
        )
        val sortedSegments = canonicalSegments.sortedBy { it.startTimestampEpochMs }

        val preparedSegments = ArrayList<PreparedSegment>()
        for (i in sortedSegments.indices) {
            val seg = sortedSegments[i]
            val isFlight = seg.effectiveMode == TransportMode.AIRPLANE
            val prov = seg.geometryProvenance
            val hasDetailedGeometry = seg.simplifiedPoints.size > 2 || seg.rawPoints.isNotEmpty()

            val snappedPath = com.traveler.core.journey.SharedRouteGeometry.sampledPath(seg)
            allPoints.addAll(snappedPath)

            var totalDist = 0.0
            val cumDists = ArrayList<Double>(snappedPath.size)
            cumDists.add(0.0)
            for (k in 1 until snappedPath.size) {
                totalDist += GeodesicUtils.distanceMeters(snappedPath[k - 1], snappedPath[k])
                cumDists.add(totalDist)
            }

            val targetDist = totalDist * 0.5
            var midIdx = 0
            while (midIdx < cumDists.size - 1 && cumDists[midIdx + 1] < targetDist) {
                midIdx++
            }

            val p1 = snappedPath[midIdx]
            val p2 = snappedPath[minOf(midIdx + 1, snappedPath.size - 1)]
            val segDist = cumDists[minOf(midIdx + 1, cumDists.size - 1)] - cumDists[midIdx]
            val frac = if (segDist > 0) ((targetDist - cumDists[midIdx]) / segDist).coerceIn(0.0, 1.0) else 0.0

            val midPoint = GeodesicUtils.interpolate(p1, p2, frac)
            val midHeading = GeodesicUtils.initialBearing(p1, p2).toFloat()
            val isEstimated = prov == GeometryProvenance.ESTIMATED_GEODESIC || prov == GeometryProvenance.ENDPOINT_INTERPOLATED || (isFlight && !hasDetailedGeometry)

            preparedSegments.add(
                PreparedSegment(
                    segment = seg,
                    pathPoints = snappedPath,
                    midLocation = midPoint,
                    midHeadingDegrees = midHeading,
                    isFlight = isFlight,
                    isEstimated = isEstimated
                )
            )

        }

        // P1-04A: Deduplicate fallback city labels across nearby visits
        val preparedVisits = renderModel.visits.mapIndexed { idx, v ->
            val isStart = idx == 0
            val isEnd = idx == renderModel.visits.size - 1
            val isFocused = renderModel.focusedLocation != null &&
                    kotlin.math.abs(v.location.latitude - renderModel.focusedLocation.latitude) < 0.0001 &&
                    kotlin.math.abs(v.location.longitude - renderModel.focusedLocation.longitude) < 0.0001
            val isUserRenamed = v.isUserOverride
            val hasPhotos = renderModel.photos.any { it.matchedVisitId == v.id }
            val durationHours = (v.endTimestampEpochMs - v.startTimestampEpochMs).toDouble() / (1000.0 * 3600.0)

            val priorityScore = when {
                isFocused -> 1000
                isStart -> 900
                isEnd -> 800
                isUserRenamed -> 700
                hasPhotos -> 500 + minOf((durationHours * 10).toInt(), 100)
                else -> minOf((durationHours * 10).toInt(), 200)
            }

            val color = when {
                isStart -> Color.parseColor("#205443")
                isEnd -> Color.parseColor("#AD4729")
                else -> Color.parseColor("#CF7827") // Amber Intermediate
            }

            val effectiveLabel = OfflineCityResolver.getEffectivePlaceName(v.placeName, v.isUserOverride, v.location, v.placeAddress)
            val label = if (effectiveLabel.shouldShowOnMap) effectiveLabel.displayName.let { if (it.length > 21) it.take(19).trimEnd() + "…" else it } else ""

            PreparedVisit(v, label, color, priorityScore)
        }

        val viewportRef = TravelViewportCalculator.computeReference(allPoints)

        val prep = PreparedTravelMap(
            allPoints = allPoints,
            viewportRef = viewportRef,
            preparedVisits = preparedVisits,
            preparedSegments = preparedSegments,
            focusedLocation = renderModel.focusedLocation
        )

        cachedRenderModel = renderModel
        cachedPreparedMap = prep
        return prep
    }

    fun render(
        canvas: Canvas,
        width: Int,
        height: Int,
        renderModel: TravelMapRenderModel,
        playbackState: TravelPlaybackState? = null,
        insets: SafeContentInsets = SafeContentInsets()
    ) {
        if (width <= 0 || height <= 0) return

        val saved = canvas.save()
        try {
            canvas.clipRect(0, 0, width, height)
            val theme = art?.theme ?: surface?.style
            if (theme == null) renderClipped(canvas,width,height,renderModel,playbackState,insets)
            else {
                val paints = listOf(bgPaint,lakePaint,basemapPaint,coastlinePaint,routePaint,routeBorderPaint,estimatedRoutePaint)
                val colors = paints.map { it.color }
                try {
                    bgPaint.color = theme.water
                    lakePaint.color = theme.water
                    basemapPaint.color = theme.land
                    coastlinePaint.color = if (theme.styled) theme.ink else 0x75618383
                    routePaint.color = theme.route
                    routeBorderPaint.color = theme.casing
                    estimatedRoutePaint.color = theme.ink
                    renderClipped(canvas,width,height,renderModel,playbackState,insets)
                } finally { paints.forEachIndexed { i, paint -> paint.color = colors[i] } }
            }
        } finally {
            canvas.restoreToCount(saved)
        }
    }

    /** Fit the actual route for a postcard, without the live map's regional minimum zoom. */
    fun renderOverview(canvas: Canvas, width: Int, height: Int, model: TravelMapRenderModel, insets: SafeContentInsets) {
        val ref = prepareMap(model).viewportRef
        val aspect = maxOf(1f, width-insets.left-insets.right) / maxOf(1f, height-insets.top-insets.bottom)
        var sx = maxOf(.00001, ref.maxX-ref.minX) * 1.35
        var sy = maxOf(.00001, ref.maxY-ref.minY) * 1.35
        if (sx/sy < aspect) sx=sy*aspect else sy=sx/aspect
        val viewport = TravelViewportCalculator(width,height,insets,ref.referenceLng,
            (ref.minX+ref.maxX-sx)/2,(ref.minY+ref.maxY-sy)/2,sx,sy)
        val saved=canvas.save()
        try {
            canvas.clipRect(0,0,width,height)
            renderClipped(canvas,width,height,model,null,insets,viewport)
        } finally { canvas.restoreToCount(saved) }
    }

    /** The movie has its own camera, route reveal and label collision pass. */
    internal fun filmBase(canvas: Canvas, viewport: TravelViewportCalculator, model: TravelMapRenderModel,
                          land: Int, water: Int, coast: Int, cachedGround: Boolean = false): List<PreparedBasemapPlace> {
        val fills = arrayOf(bgPaint, lakePaint, basemapPaint, coastlinePaint, countryBoundaryPaint, stateBoundaryPaint)
        val previous = fills.map { it.color }
        try {
            bgPaint.color = water
            lakePaint.color = water
            basemapPaint.color = land
            coastlinePaint.color = coast
            countryBoundaryPaint.color = coast
            stateBoundaryPaint.color = (coast and 0xffffff) or 0x62000000
            renderClipped(canvas, viewport.width, viewport.height, model, null, viewport.insets, viewport, true, cachedGround)
            return (preparedRegionalBasemap ?: preparedWorldBasemap)?.places.orEmpty()
        } finally {
            fills.forEachIndexed { i, paint -> paint.color = previous[i] }
        }
    }

    private fun renderClipped(canvas: Canvas, width: Int, height: Int,
                              renderModel: TravelMapRenderModel, playbackState: TravelPlaybackState?,
                              insets: SafeContentInsets, overviewViewport: TravelViewportCalculator? = null, baseOnly: Boolean = false, cachedGround: Boolean = false) {
        // FilmAtlas supplies its own projection and renders its own path. Do not build
        // a second copy of the entire route just to paint a ground bitmap.
        val prepared = if (baseOnly && overviewViewport != null) null else prepareMap(renderModel)

        // 1. Draw Canvas background (Water / Ocean)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // 2. Initialize Web Mercator Viewport with precomputed reference in O(1) time
        val viewport = overviewViewport ?: if (playbackState != null && !playbackState.isTitleCardActive && !playbackState.isEndCardActive) {
            TravelViewportCalculator(
                width = width,
                height = height,
                insets = insets,
                ref = checkNotNull(prepared).viewportRef,
                playbackCameraCenter = if (playbackState.isRecordingGap) playbackState.cameraCenter else playbackState.currentPosition,
                playbackCameraSpanDegrees = com.traveler.feature.map.flat.FlatCamera.span(playbackState, width, height)
            )
        } else {
            TravelViewportCalculator(
                width = width,
                height = height,
                insets = insets,
                ref = checkNotNull(prepared).viewportRef
            )
        }

        if (!baseOnly && playbackState == null && width > 0 && height > 0) diary?.project { point ->
            viewport.toScreen(point.latitude, point.longitude, reusableCoords)
            androidx.compose.ui.geometry.Offset(reusableCoords[0] / width, reusableCoords[1] / height)
        }

        // P1-14: Artificial grid removed for clean geographic map

        // Multi-resolution: select detail level based on camera span (P4-03: Viewport-based LOD, not playback flag)
        val currentSpanDegrees = if (playbackState != null && !playbackState.isRecordingGap) {
            playbackState.cameraSpanLat
        } else {
            viewport.spanY * 180.0
        }
        val useRegional = (preparedRegionalBasemap != null) && (currentSpanDegrees < 15.0)
        val activeBasemap = if (useRegional) preparedRegionalBasemap else (preparedRegionalBasemap ?: preparedWorldBasemap)

        // 3. Draw Basemap Land, Lakes, Boundaries, and Places with O(1) Bounding-Box Culling (P0-02..P0-05)
        if (activeBasemap != null) {
            val vpMinX = viewport.viewportMinX
            val vpMaxX = viewport.viewportMinX + viewport.spanX
            val vpMinY = viewport.viewportMinY
            val vpMaxY = viewport.viewportMinY + viewport.spanY

            val scaleX = (viewport.contentW / viewport.spanX).toFloat()
            val scaleY = (viewport.contentH / viewport.spanY).toFloat()
            val insetsLeft = viewport.insets.left
            val insetsTop = viewport.insets.top

            art?.prepare(vpMinX-insetsLeft/scaleX, vpMinY-insetsTop/scaleY,
                viewport.contentW/viewport.spanX, minOf(width,height).toFloat())
            val ground = surface.takeIf { art == null }
            val x0 = vpMinX-insetsLeft/scaleX
            val y0 = vpMinY-insetsTop/scaleY
            val texture = ground?.shader(width,height,x0,y0,scaleX.toDouble(),scaleY.toDouble())
            val cityFill = ground?.let {
                networks?.cities(canvas,x0,y0,scaleX.toDouble(),scaleY.toDouble(),it.style)
            }
            basemapPaint.shader=texture
            basemapPaint.isFilterBitmap=texture!=null
            // 3A. Land & Lakes Polygons
            val covered=chart?.covers(vpMinX-insetsLeft/scaleX,vpMinY-insetsTop/scaleY,
                width/scaleX.toDouble(),height/scaleY.toDouble()) == true
            nearby.select(activeBasemap, vpMinX, vpMaxX, vpMinY, vpMaxY)
            if (!covered) for (poly in nearby.polygons) {
                if (!poly.intersectsViewport(vpMinX, vpMaxX, vpMinY, vpMaxY)) continue
                val fillPaint = if (poly.isLake) lakePaint else basemapPaint

                for (ring in poly.rings) {
                    if (!ring.intersectsViewport(vpMinX, vpMaxX, vpMinY, vpMaxY)) continue
                    val coords = ring.worldCoords
                    val len = coords.size
                    if (len < 6) continue

                    val shiftX = when {
                        ring.minWx > vpMaxX && ring.minWx - 1.0f <= vpMaxX -> -1.0f
                        ring.maxWx < vpMinX && ring.maxWx + 1.0f >= vpMinX -> 1.0f
                        else -> 0.0f
                    }

                    reusablePath.reset()
                    geoPaths.append(reusablePath,coords, vpMinX-shiftX-insetsLeft/scaleX,
                        vpMinY-insetsTop/scaleY,scaleX.toDouble(),scaleY.toDouble(),width,height,true)
                    canvas.drawPath(reusablePath, fillPaint)
                    if (!poly.isLake) {
                        cityFill?.onLand(canvas,reusablePath,cachedGround)
                        art?.paintLand(canvas,reusablePath)
                    }
                    canvas.drawPath(reusablePath, coastlinePaint)
                }
            }

            basemapPaint.shader=null
            val coastMix = chart?.draw(canvas, vpMinX-insetsLeft/scaleX, vpMinY-insetsTop/scaleY,
                viewport.contentW/viewport.spanX,viewport.contentH/viewport.spanY,
                basemapPaint.color,lakePaint.color,art,texture,cityFill) ?: 0f

            // 3B. Regional Boundaries (Country Borders & US State Lines)
            if (ground?.style?.imagery!=true) for (boundary in nearby.boundaries) {
                if (!boundary.intersectsViewport(vpMinX, vpMaxX, vpMinY, vpMaxY)) continue
                val coords = boundary.worldCoords
                val len = coords.size
                if (len < 4) continue

                val shiftX = when {
                    boundary.minWx > vpMaxX && boundary.minWx - 1.0f <= vpMaxX -> -1.0f
                    boundary.maxWx < vpMinX && boundary.maxWx + 1.0f >= vpMinX -> 1.0f
                    else -> 0.0f
                }

                reusablePath.reset()
                geoPaths.append(reusablePath,coords, vpMinX-shiftX-insetsLeft/scaleX,
                    vpMinY-insetsTop/scaleY,scaleX.toDouble(),scaleY.toDouble(),width,height,false)
                val isCountry = boundary.boundaryType == "ADMIN_0"
                canvas.drawPath(reusablePath, if (isCountry) countryBoundaryPaint else stateBoundaryPaint)
            }

            art?.relief(canvas)
            if (ground!=null && networks!=null) {
                ground.survey.draw(canvas,x0,y0,scaleX.toDouble(),scaleY.toDouble(),ground.style.imagery)
                if (ground.style != com.traveler.feature.map.JourneyTheme.SATELLITE)
                    networks?.draw(canvas,x0,y0,scaleX.toDouble(),scaleY.toDouble(),1f-coastMix,ground.style)
            } else localLines?.draw(canvas, viewport, basemapPaint.color, art,1f-coastMix)
        }

        if (baseOnly) return
        checkNotNull(prepared)
        if (art == null) streetLayer?.invoke(canvas,viewport)
        else streetLayer?.let {
            val layer = canvas.saveLayerAlpha(0f,0f,width.toFloat(),height.toFloat(),99)
            it(canvas,viewport)
            canvas.restoreToCount(layer)
        }

        geometryLayer?.invoke(canvas,viewport)

        // 5. Draw Movement Routes with P1-06 Visual Hierarchy (Anti-Spaghetti)
        val currentPlayTs = playbackState?.storyTimeMs ?: Long.MAX_VALUE

        for (prepSeg in prepared.preparedSegments) {
            val path = prepSeg.pathPoints
            if (path.size >= 2) {
                reusablePath.reset()
                viewport.toScreen(path[0].latitude, path[0].longitude, reusableCoords)
                reusablePath.moveTo(reusableCoords[0], reusableCoords[1])
                for (i in 1 until path.size) {
                    viewport.toScreen(path[i].latitude, path[i].longitude, reusableCoords)
                    reusablePath.lineTo(reusableCoords[0], reusableCoords[1])
                }

                val modeColor = getTransportColor(prepSeg.segment.effectiveMode)
                val prov = prepSeg.segment.geometryProvenance
                val hasDetailedGeometry = prepSeg.segment.simplifiedPoints.size > 2 || prepSeg.segment.rawPoints.isNotEmpty()

                val effectiveProv = when {
                    prov == GeometryProvenance.OBSERVED || prov == GeometryProvenance.SIMPLIFIED_OBSERVED -> prov
                    prepSeg.isFlight && !hasDetailedGeometry -> GeometryProvenance.ESTIMATED_GEODESIC
                    prov == GeometryProvenance.ESTIMATED_GEODESIC -> GeometryProvenance.ESTIMATED_GEODESIC
                    prov == GeometryProvenance.ENDPOINT_INTERPOLATED || prov == GeometryProvenance.CONTINUITY_ESTIMATE -> GeometryProvenance.ENDPOINT_INTERPOLATED
                    else -> GeometryProvenance.UNKNOWN
                }

                // P1-06 & P0-04: Playback Route Opacity & Thickness Hierarchy (Using CanonicalTimelineValidator half-open interval)
                val isActiveSeg = playbackState != null && CanonicalTimelineValidator.isSegmentActiveAt(prepSeg.segment, currentPlayTs)
                val (strokeAlpha, strokeWidthMultiplier) = if (playbackState != null) {
                    val sStart = prepSeg.segment.startTimestampEpochMs
                    val sEnd = prepSeg.segment.endTimestampEpochMs
                    when {
                        isActiveSeg -> 255 to 1.15f // Active Movement: 100% solid, prominent
                        currentPlayTs >= sEnd && (currentPlayTs - sEnd < 86_400_000L) -> 160 to 0.90f // Recent completed: 60% alpha
                        currentPlayTs >= sEnd -> 70 to 0.65f // Older past days: 25% faint
                        sStart - currentPlayTs < 43_200_000L -> 45 to 0.60f // Near future: 15% very faint
                        else -> 15 to 0.50f // Far future: 5% hidden
                    }
                } else {
                    255 to 1.0f
                }

                when (effectiveProv) {
                    GeometryProvenance.ESTIMATED_GEODESIC -> {
                        flightPaint.alpha = strokeAlpha
                        flightPaint.strokeWidth = 5f * strokeWidthMultiplier
                        canvas.drawPath(reusablePath, flightPaint)
                    }
                    GeometryProvenance.ENDPOINT_INTERPOLATED, GeometryProvenance.UNKNOWN, GeometryProvenance.CONTINUITY_ESTIMATE -> {
                        estimatedRoutePaint.color = modeColor
                        estimatedRoutePaint.alpha = strokeAlpha
                        estimatedRoutePaint.strokeWidth = 5f * strokeWidthMultiplier
                        canvas.drawPath(reusablePath, estimatedRoutePaint)
                    }
                    GeometryProvenance.OBSERVED, GeometryProvenance.SIMPLIFIED_OBSERVED -> {
                        routePaint.color = modeColor
                        routePaint.alpha = strokeAlpha
                        routePaint.strokeWidth = 7f * strokeWidthMultiplier
                        routeBorderPaint.alpha = minOf(255, strokeAlpha + 30)
                        routeBorderPaint.strokeWidth = 11f * strokeWidthMultiplier
                        if (isActiveSeg) {
                            activeRouteGlowPaint.color = modeColor
                            activeRouteGlowPaint.alpha = 55
                            activeRouteGlowPaint.strokeWidth = 16f * strokeWidthMultiplier
                            canvas.drawPath(reusablePath, activeRouteGlowPaint)
                        }
                        if (strokeAlpha > 60) {
                            canvas.drawPath(reusablePath, routeBorderPaint)
                        }
                        canvas.drawPath(reusablePath, routePaint)
                    }
                }
            }
        }

        // 5B. Draw Active Bridge Segment Route across timeline gaps (Only for Flights, never for ground)
        val activeBridge = playbackState?.currentSegment
        if (activeBridge != null && activeBridge.id.startsWith("bridge_") && activeBridge.effectiveMode == TransportMode.AIRPLANE) {
            val bPath = activeBridge.simplifiedPoints
            if (bPath.size >= 2) {
                reusablePath.reset()
                viewport.toScreen(bPath[0].latitude, bPath[0].longitude, reusableCoords)
                reusablePath.moveTo(reusableCoords[0], reusableCoords[1])
                for (i in 1 until bPath.size) {
                    viewport.toScreen(bPath[i].latitude, bPath[i].longitude, reusableCoords)
                    reusablePath.lineTo(reusableCoords[0], reusableCoords[1])
                }
                flightPaint.alpha = 220
                flightPaint.strokeWidth = 6f
                canvas.drawPath(reusablePath, flightPaint)
            }
        }

        // 6. Draw Visit Markers & Deduplicated Labels (P1-04A, P1-18)
        for (pv in prepared.preparedVisits) {
            viewport.toScreen(pv.visit.location.latitude, pv.visit.location.longitude, reusableCoords)
            val vx = reusableCoords[0]
            val vy = reusableCoords[1]

            pinFillPaint.color = pv.pinColor
            canvas.drawCircle(vx, vy, 11f, pinBorderPaint)
            canvas.drawCircle(vx, vy, 9f, pinFillPaint)
        }

        val type = art?.lettering ?: publicNames
        if (type != null) {
            type.flat(canvas,viewport,renderModel,playbackState,film = false,symbols = false,diary = diary)
        } else {
            placedLabelBounds.clear()
            placedCityLabels.clear()
            val prioritizedVisits = prepared.preparedVisits.sortedByDescending { it.priorityScore }

            for (pv in prioritizedVisits) {
                if (pv.labelText.isBlank()) continue

                // Deduplicate fallback city labels (e.g. avoid repeating "Near New York" multiple times)
                if ((pv.labelText.startsWith("Near") || pv.labelText.startsWith("Stop near")) && placedCityLabels.contains(pv.labelText)) {
                    continue
                }

                viewport.toScreen(pv.visit.location.latitude, pv.visit.location.longitude, reusableCoords)
                val vx = reusableCoords[0]
                val vy = reusableCoords[1]

                val textW = labelTextPaint.measureText(pv.labelText)
                val textH = 26f
                val padding = 8f

                val isNearRight = vx + textW + padding * 2 > width - 16
                val lx = if (isNearRight) vx - textW - padding * 2 - 12 else vx + 14
                val ly = vy - textH / 2

                reusableRect.set(lx, ly, lx + textW + padding * 2, ly + textH + padding)

                val hasOverlap = placedLabelBounds.any { RectF.intersects(it, reusableRect) }
                if (!hasOverlap && reusableRect.left >= 0 && reusableRect.right <= width && reusableRect.top >= 0 && reusableRect.bottom <= height) {
                    placedLabelBounds.add(RectF(reusableRect))
                    if (pv.labelText.startsWith("Near") || pv.labelText.startsWith("Stop near")) {
                        placedCityLabels.add(pv.labelText)
                    }
                    canvas.drawRoundRect(reusableRect, 8f, 8f, labelBgPaint)
                    canvas.drawText(pv.labelText, lx + padding, ly + textH - 2f, labelTextPaint)
                }
            }

            // 9. Static Mode Transport Badges on significant segments (P1-09)
            if (playbackState == null) {
                var lastShownLocation: GeoPoint? = null
                var lastShownMode: TransportMode? = null
                for (prepSeg in prepared.preparedSegments) {
                    val seg = prepSeg.segment
                    val isFlightOrTrain = seg.effectiveMode == TransportMode.AIRPLANE || seg.effectiveMode == TransportMode.TRAIN
                    val isSignificantDist = seg.distanceMeters >= 5000.0
                    val isModeChange = seg.effectiveMode != lastShownMode
                    val isFarFromLastBadge = lastShownLocation == null || GeodesicUtils.distanceMeters(lastShownLocation, prepSeg.midLocation) > 25000.0

                    if (isFlightOrTrain || (isSignificantDist && (isModeChange || isFarFromLastBadge))) {
                        viewport.toScreen(prepSeg.midLocation.latitude, prepSeg.midLocation.longitude, reusableCoords)
                        val mx = reusableCoords[0]
                        val my = reusableCoords[1]

                        if (mx in 28f..(width - 28f) && my in 28f..(height - 28f)) {
                            val caption = when (seg.effectiveMode) {
                                TransportMode.AIRPLANE -> "항공"
                                TransportMode.TRAIN -> "기차"
                                TransportMode.SUBWAY -> "지하철"
                                TransportMode.BUS -> "버스"
                                TransportMode.CAR -> "자동차"
                                TransportMode.FERRY -> "배"
                                TransportMode.BICYCLE -> "자전거"
                                TransportMode.WALK -> "도보"
                                TransportMode.RUN -> "달리기"
                                else -> continue
                            }
                            vehicleTextPaint.textSize = 19f
                            vehicleTextPaint.color = Color.rgb(255, 249, 234)
                            vehicleTextPaint.textAlign = Paint.Align.CENTER
                            val half = vehicleTextPaint.measureText(caption) * .5f + 13f
                            val badge = RectF(mx-half, my-18f, mx+half, my+18f)
                            if (badge.left < 4f || badge.right > width-4f ||
                                placedLabelBounds.any { RectF.intersects(it, badge) }) continue
                            placedLabelBounds.add(badge)
                            vehicleBgPaint.color = Color.rgb(30, 70, 56)
                            canvas.drawRoundRect(badge, 16f, 16f, vehicleBgPaint)
                            canvas.drawText(caption, mx, my + 6f, vehicleTextPaint)
                            lastShownMode = seg.effectiveMode
                            lastShownLocation = prepSeg.midLocation
                        }
                    }
                }
            }

            // Reserve space for stops before adding lower-priority regional names.
            val places = activeBasemap?.places.orEmpty()
            val spacing = minOf(width, height) * .068f
            for (place in places) {
                if (place.rank > 3 || place.name in placedCityLabels) continue
                val x = insets.left + ((place.wx - viewport.viewportMinX) * viewport.contentW / viewport.spanX).toFloat()
                val y = insets.top + ((place.wy - viewport.viewportMinY) * viewport.contentH / viewport.spanY).toFloat()
                if (x < 12 || x > width - 12 || y < 64 || y > height - 96) continue
                val end = x + 6f + cityTextFillPaint.measureText(place.name)
                if (end > width - 8) continue
                reusableRect.set(x-8f, y-spacing*.48f, end+8f, y+spacing*.48f)
                if (placedLabelBounds.any { RectF.intersects(it, reusableRect) }) continue
                placedLabelBounds.add(RectF(reusableRect))
                placedCityLabels.add(place.name)
                canvas.drawCircle(x,y,2.5f,cityDotPaint)
                canvas.drawText(place.name, x+6f, y+4f, cityTextStrokePaint)
                canvas.drawText(place.name, x+6f, y+4f, cityTextFillPaint)
            }

            // 7A. Draw Iconic Geographic Landmarks & National Parks (Pass 21.8)
            for (landmark in OfflineCityResolver.MAJOR_LANDMARKS) {
                viewport.toScreen(landmark.latitude, landmark.longitude, reusableCoords)
                val lx = reusableCoords[0]
                val ly = reusableCoords[1]

                if (lx in 35f..(width - 35f) && ly in 35f..(height - 35f)) {
                    val labelText = landmark.name
                    val textW = landmarkTextPaint.measureText(labelText)
                    val padH = 8f
                    val padV = 5f
                    val badgeRect = RectF(lx - textW / 2f - padH, ly - 12f - padV, lx + textW / 2f + padH, ly + 6f + padV)

                    val collides = placedLabelBounds.any { RectF.intersects(it, badgeRect) }
                    if (!collides) {
                        placedLabelBounds.add(badgeRect)
                        canvas.drawRoundRect(badgeRect, 10f, 10f, landmarkBadgeBgPaint)
                        canvas.drawRoundRect(badgeRect, 10f, 10f, landmarkBadgeBorderPaint)
                        canvas.drawText(labelText, lx - textW / 2f, ly + 2f, landmarkTextPaint)
                    }
                }
            }

            // 7B. Draw Contextual Major Cities with high contrast outline when visible (P1-03, P1-18, Pass 21.8)
            for (city in OfflineCityResolver.MAJOR_CITIES) {
                if (city.name in placedCityLabels) continue
                viewport.toScreen(city.latitude, city.longitude, reusableCoords)
                val cx = reusableCoords[0]
                val cy = reusableCoords[1]

                if (cx in 20f..(width - 20f) && cy in 20f..(height - 20f)) {


                    val cTextW = cityTextFillPaint.measureText(city.name)
                    val cRect = RectF(cx + 6f, cy - 10f, cx + 6f + cTextW, cy + 4f)
                    val collides = placedLabelBounds.any { RectF.intersects(it, cRect) }
                    if (!collides && cRect.right < width - 8) {
                        canvas.drawCircle(cx, cy, 3.5f, cityDotPaint)
                        placedLabelBounds.add(cRect)
                        // Halo outline + crisp fill for high contrast on desert & mountain terrain
                        canvas.drawText(city.name, cx + 6f, cy + 2f, cityTextStrokePaint)
                        canvas.drawText(city.name, cx + 6f, cy + 2f, cityTextFillPaint)
                    }
                }
            }

        }

        // 8. Visual highlight for focusedLocation
        if (prepared.focusedLocation != null) {
            viewport.toScreen(prepared.focusedLocation.latitude, prepared.focusedLocation.longitude, reusableCoords)
            val fx = reusableCoords[0]
            val fy = reusableCoords[1]

            canvas.drawCircle(fx, fy, 28f, focusGlowPaint)
            canvas.drawCircle(fx, fy, 22f, focusRingPaint)
            canvas.drawCircle(fx, fy, 13f, pinBorderPaint)
            pinFillPaint.color = Color.parseColor("#226375")
            canvas.drawCircle(fx, fy, 11f, pinFillPaint)
        }

        if (playbackState != null && !playbackState.isTitleCardActive && !playbackState.isEndCardActive && !playbackState.isRecordingGap) {
            viewport.toScreen(playbackState.currentPosition.latitude, playbackState.currentPosition.longitude, reusableCoords)
            flatVehicle.draw(canvas, reusableCoords[0], reusableCoords[1],
                minOf(width, height).toFloat(), playbackState)
        }
    }

    private fun renderPlaybackContextBanner(canvas: Canvas, width: Int, playbackState: TravelPlaybackState) {
        val bannerText = if (playbackState.isRecordingGap) PlaybackOverlayContent.mode(playbackState) else if (playbackState.currentVisit != null) {
            if (playbackState.currentVisit.hasAutomaticPlaceLabel) return
            val vName = playbackState.currentVisit.displayPlaceName ?: "Stop"
            val nearest = OfflineCityResolver.resolveNearestCity(playbackState.currentVisit.location, 50.0)
            if (nearest != null && !vName.contains(nearest.name)) "$vName · ${nearest.name}" else vName
        } else {
            val nearest = OfflineCityResolver.resolveNearestCity(playbackState.currentPosition, 60.0)
            val locStr = nearest?.name ?: "In transit"
            "$locStr · ${playbackState.currentTransportMode.name.lowercase().replaceFirstChar { it.uppercase() }}"
        }

        val textW = contextBannerTextPaint.measureText(bannerText)
        val pillW = textW + 36f
        val pillH = 34f
        val pillX = (width - pillW) / 2f
        val pillY = 12f

        reusableRect.set(pillX, pillY, pillX + pillW, pillY + pillH)
        canvas.drawRoundRect(reusableRect, 17f, 17f, contextBannerBgPaint)
        canvas.drawText(bannerText, width / 2f, pillY + 24f, contextBannerTextPaint)
    }

    private fun getTransportColor(mode: TransportMode): Int {
        return when (mode) {
            TransportMode.WALK, TransportMode.RUN -> Color.parseColor("#27716A")
            TransportMode.BICYCLE -> Color.parseColor("#45672C")
            TransportMode.CAR -> Color.parseColor("#1E4638")
            TransportMode.BUS -> Color.parseColor("#26555E")
            TransportMode.TRAIN, TransportMode.SUBWAY -> Color.parseColor("#B26117")
            TransportMode.AIRPLANE -> Color.parseColor("#995018")
            TransportMode.FERRY -> Color.parseColor("#226375")
            else -> Color.parseColor("#59736F")
        }
    }
}
