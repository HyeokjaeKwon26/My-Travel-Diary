package com.traveler.feature.map.flat

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import kotlin.math.floor
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.traveler.feature.map.renderer.*
import kotlinx.coroutines.launch
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner

/** The same projected footprint is used for streets, routes and video frames. */
class FlatMapTiles(private val session: StreetMapSession, private val invalidate: (() -> Unit)? = null) {
    /** Blend premultiplied map pixels only, before labels, route, vehicle and media. */
    internal fun drawFilm(canvas: Canvas, viewport: TravelViewportCalculator, zoom: Double) {
        val area = footprint(viewport)
        val w = viewport.width
        val h = viewport.height
        val low = floor(zoom).toInt()
        val alpha = StreetTilePlan.filmMix(zoom)
        val a = session.cached(StreetTilePlan.film(area,low))
        val b = if (alpha==0) a else session.cached(StreetTilePlan.film(area,low+1))
        fun layer(plan: StreetTilePlan) {
            if (plan.tiles.isEmpty()) return
            session.request(plan)
            session.paint(canvas,area,w,h,plan)
        }
        // One level may be completely missing from an offline snapshot.
        if (a.tiles.isEmpty()) return layer(b)
        if (b.tiles.isEmpty() || alpha==0 || a == b) return layer(a)
        if (alpha==255) return layer(b)
        val group = canvas.saveLayer(0f,0f,w.toFloat(),h.toFloat(),null)
        val first = canvas.saveLayerAlpha(0f,0f,w.toFloat(),h.toFloat(),255-alpha)
        layer(a)
        canvas.restoreToCount(first)
        val sum = Paint().apply {
            this.alpha = alpha
            xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        }
        val second = canvas.saveLayer(0f,0f,w.toFloat(),h.toFloat(),sum)
        layer(b)
        canvas.restoreToCount(second)
        canvas.restoreToCount(group)
    }

    private val zoom = StableZoom()
    var mode = MapMotion.BALANCED
    var speed = 1f
    private var currentLevel = -1
    private var previousLevel = -1
    private var changeTime = 0L
    private var waitingLevel = -1
    private var waitStarted = 0L
    private var nextWarm = 0L

    private fun footprint(viewport: TravelViewportCalculator): MapFootprint {
        val sx = viewport.spanX / viewport.contentW
        val sy = viewport.spanY / viewport.contentH
        val left = viewport.viewportMinX - viewport.insets.left * sx
        val top = viewport.viewportMinY - viewport.insets.top * sy
        return MapFootprint(left, top, left + viewport.width * sx, top + viewport.height * sy)
    }

    fun warm(next: () -> TravelViewportCalculator) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now < nextWarm) return
        nextWarm = now + if (speed>=4f) 90 else 160
        val view = next()
        session.prepareCached(StreetTilePlan.visible(footprint(view),view.width,view.height,mode.scale(speed)))
    }

    internal fun prime(model: TravelMapRenderModel) = session.geo?.prime(model)
    internal fun fullMap(c:Canvas,v:TravelViewportCalculator,live:Boolean):Boolean {
        val geo=session.geo ?: return false
        val a=footprint(v)
        if (!geo.sheet(c,a.left,a.top,a.right-a.left,a.bottom-a.top,true,invalidate))return false
        if(live && invalidate!=null) session.request(zoom.plan(a,v.width,v.height,mode,speed,android.os.SystemClock.uptimeMillis()))
        session.paintedStreet=true
        return true
    }

    internal fun geometry(canvas: Canvas, viewport: TravelViewportCalculator) {
        val geo = session.geo ?: return
        val area = footprint(viewport)
        if (geo.draw(canvas, area.left, area.top, area.right-area.left, area.bottom-area.top, invalidate))
            session.paintedStreet = true
    }

    fun draw(canvas: Canvas, viewport: TravelViewportCalculator) {
        val area=footprint(viewport)
        val w=viewport.width
        val h=viewport.height
        if(session.vectorOnly) {
            if(invalidate!=null) session.request(zoom.plan(area,w,h,mode,speed,android.os.SystemClock.uptimeMillis()))
            return
        }
        if (invalidate==null) {
            val plan=StreetTilePlan.visible(area,w,h)
            session.request(plan)
            session.paint(canvas,area,w,h,plan)
            return
        }
        val now=android.os.SystemClock.uptimeMillis()
        val plan=zoom.plan(area,w,h,mode,speed,now)
        session.request(plan)
        // Start the dissolve when data arrives, not when the request is issued.
        if (plan.zoom != currentLevel && currentLevel >= 0) {
            if (waitingLevel != plan.zoom) { waitingLevel=plan.zoom; waitStarted=now }
            val fallback = StreetTilePlan.visible(area,w,h,fixedZoom=currentLevel)
            // A single low-resolution ancestor should not displace the last complete level.
            val ready = session.exactCoverage(plan)
            val held = now - waitStarted
            if (session.visibleContent(plan).isEmpty() ||
                (ready < .65f && held < mode.fadeMs(speed).coerceAtMost(360L) && session.exactCoverage(fallback) > ready)) {
                session.paint(canvas,area,w,h,fallback)
                if (held<360L && ready>0f) invalidate.invoke()
                return
            }
        }
        waitingLevel = -1
        if (plan.zoom != currentLevel) {
            previousLevel=currentLevel
            currentLevel=plan.zoom
            changeTime=now
        }
        val duration=mode.fadeMs(speed)
        val mix=mixProgress(now-changeTime,duration)
        if (previousLevel>=0 && mix<1f) {
            // Reproject both levels into today's camera, never fade a screenshot of the vehicle.
            val previous=StreetTilePlan.visible(area,w,h,fixedZoom=previousLevel)
            session.paint(canvas,area,w,h,previous)
            val save=canvas.saveLayerAlpha(0f,0f,w.toFloat(),h.toFloat(),(255*mix).toInt())
            session.paint(canvas,area,w,h,plan,duration)
            canvas.restoreToCount(save)
            invalidate.invoke()
        } else if (session.paint(canvas,area,w,h,plan,duration)) invalidate.invoke()
    }
}

@Composable
fun FlatMapLayer(renderer: TravelMapRenderer, model: TravelMapRenderModel,
                 timeline: com.traveler.feature.map.story.TravelStoryTimeline,
                 frames: State<TravelPlaybackState>?, showOptions: Boolean,
                 dismissOptions: () -> Unit, playbackSpeed: Float = 1f, playing: Boolean = false) {
    val context = LocalContext.current
    val sources = com.traveler.feature.map.LocalMapSources.current
    val theme = com.traveler.feature.map.LocalMapTheme.current
    LaunchedEffect(model,theme) { EarthSurface.prime(context,model,theme) }
    val surface = remember(theme) { if (theme.styled) null else EarthSurface(context,theme) }
    val lettering = remember(context,theme) {
        com.traveler.feature.map.MapLettering(context, theme)
    }
    val art = remember(theme) { if (theme.styled) com.traveler.feature.map.MapArt(context,theme) else null }
    val lighting=remember(timeline) { com.traveler.feature.video.LightTrack(timeline) }
    val preferences = remember { context.getSharedPreferences("flat_map_settings", 0) }
    // Existing offline users explicitly opt in to network map requests.
    var mode by remember { mutableStateOf(MapMotion.restore(preferences.getString("motion", null))) }
    val charts = com.traveler.feature.map.environment.rememberCharts(model,playing,mode==MapMotion.OFFLINE)
    val environment = com.traveler.feature.map.environment.rememberEnvironment(model,theme.styled,mode==MapMotion.OFFLINE,playing)
    var online by remember { mutableStateOf(preferences.getBoolean("street_detail", false)) }
    var revision by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    DisposableEffect(art) { onDispose { art?.stop() } }
    val session = remember(theme,charts?.generation) { StreetMapSession(context, network = true, theme = theme, vectorOnly = true, changed = { scope.launch { revision++ } }) }
    val tiles = remember(session) { FlatMapTiles(session) {
        scope.launch { withFrameNanos { revision++ } }
    } }
    // Live and exported paths share the same distance interpolation and car anchor.
    val atlas = remember(renderer, tiles, model, timeline) {
        com.traveler.feature.video.FilmAtlas(renderer, tiles, model, timeline, hasTiles = true)
    }
    DisposableEffect(session) { onDispose { renderer.surface = null; renderer.publicNames = null; renderer.art = null; renderer.streetLayer = null; renderer.geometryLayer = null; session.close() } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Pausing the journey still lets the currently visible map finish loading.
    SideEffect { session.setActive(online && mode != MapMotion.OFFLINE && foreground && !playing) }
    LaunchedEffect(renderer) {
        RegionalBasemapCache.ensureLoaded(context.applicationContext)?.let {
            renderer.setPreparedRegionalBasemap(it)
            val (lines,networks) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val detail = BundledBasemapCache.load(context.applicationContext).second
                LocalLines(detail) to MapNetworks(detail)
            }
            renderer.localLines = lines
            renderer.networks = networks
            revision++
        }
    }
    Box(Modifier.fillMaxSize()) {
        ComposeCanvas(Modifier.fillMaxSize()) {
            val state = frames?.value
            @Suppress("UNUSED_VARIABLE") val observed = revision
            session.paintedStreet = false
            tiles.mode = mode
            tiles.speed = if (playing) playbackSpeed else 1f
            art?.ecology = environment.current?.frame(state)
            renderer.chart = charts
            (art?.lettering ?: lettering).apply {
                detail = session.geo
                sourceFootprint = sources?.footprint
            }
            renderer.publicNames = lettering
            renderer.surface = surface
            renderer.art = art
            renderer.streetLayer = tiles::draw
            val w = size.width.toInt()
            val h = size.height.toInt()
            if (w <= 0 || h <= 0) return@ComposeCanvas
            val canvas = drawContext.canvas.nativeCanvas
            if (foreground && timeline.episodes.isNotEmpty() && (state == null || playing)) {
                tiles.warm {
                    val time = if (state == null || state.isTitleCardActive) (timeline.titleCard?.durationSeconds ?: 0f)+.01f
                        else state.progress * timeline.totalStoryDurationSeconds + mode.leadSeconds(playbackSpeed)
                    atlas.previewCamera(w,h,time.coerceIn(0f,timeline.totalStoryDurationSeconds)).also { art?.anticipate(scope,it) }
                }
            } else session.prepareCached(null)
            if (state == null || state.isTitleCardActive || state.isEndCardActive) {
                renderer.geometryLayer = tiles::geometry
                renderer.render(canvas, w, h, model, null, SafeContentInsets())
            } else {
                val seconds = state.progress * timeline.totalStoryDurationSeconds
                val sun = lighting.at(seconds)
                // Photo placement belongs to the live HUD, not the film's side-by-side composition.
                val shot = com.traveler.feature.video.FilmShot(sun, "", "", "", seconds, 0f, state.progress, 0f, 0f)
                atlas.draw(canvas, w, h, state, seconds, shot, live = true)
            }
            sources?.streets?.value = session.paintedStreet
        }
    }
    if (showOptions) AlertDialog(onDismissRequest = dismissOptions,
        title = { Text("2D 지도 설정") },
        text = { Column(Modifier.heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
            com.traveler.feature.map.ThemePicker()
            com.traveler.feature.map.environment.ChartPanel(model,mode==MapMotion.OFFLINE)
            com.traveler.feature.map.environment.EnvironmentPanel(environment, mode==MapMotion.OFFLINE)
            MapMotionPicker(mode) { mode=it;preferences.edit().putString("motion",it.name).apply() }
            HorizontalDivider()
            Text("지도는 북쪽을 위로 두고 이동 구간에 맞춰 자동으로 확대·축소합니다.")

            com.traveler.feature.map.environment.DetailSwitch(online,mode==MapMotion.OFFLINE) {
                online=true;preferences.edit().putBoolean("street_detail",true).apply()
            }
            Text("상세 지도를 켜면 일시 정지 중에 보이는 지역을 준비합니다. 이동 중에는 저장된 자료만 읽습니다.", fontSize=12.sp)
            Text("다음 구간과 저장 영상은 기기의 지도 자료만 사용합니다.", fontSize=12.sp)
        } }, confirmButton = { TextButton(onClick = dismissOptions) { Text("완료") } })
}
