package com.traveler.feature.video

import android.content.Context
import android.graphics.*
import com.traveler.core.model.MediaItem
import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.map.renderer.RegionalBasemapCache
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.renderer.TravelMapRenderer
import com.traveler.feature.map.story.TravelStoryTimeline
import java.io.InputStream

/**
 * Shared flat Canvas map with photo/title overlays.
 *
 * Renders portrait and landscape frames directly to a native [Canvas]
 * driven by the deterministic [TravelStoryTimeline].
 *
 * Invariants:
 * 1. Clean Video: Zero Android UI chrome (no status bar, nav bar, buttons, or dialogs).
 * 2. Privacy Protection: Generalizes private home/street addresses when requested.
 * 3. Deterministic Frame Evaluation: Rendering at timestamp T is pure and reproducible.
 */
class TravelVideoRenderer(
    private val context: Context,
    basemapStream: InputStream,
    private val renderModel: TravelMapRenderModel,
    private val timeline: TravelStoryTimeline,
    private val generalizeHomeAddress: Boolean = true,
    private val streetCacheDirectory: java.io.File? = null,
    private val tripStartDateIso: String? = null,
    private val mapTheme: com.traveler.feature.map.JourneyTheme = com.traveler.feature.map.JourneyTheme.ORIGINAL
) {
    internal var verification: FilmVerification? = null
    internal var environment: com.traveler.feature.map.environment.TripEnvironment? = null
    private val mapRenderer = TravelMapRenderer(basemapStream).apply {
        if (!mapTheme.styled) {
            publicNames = com.traveler.feature.map.MapLettering(context,mapTheme)
            surface = com.traveler.feature.map.renderer.EarthSurface(context,mapTheme)
            networks = com.traveler.feature.map.renderer.MapNetworks(
                com.traveler.feature.map.renderer.BundledBasemapCache.load(context).second)
        }
        if (mapTheme.styled) art = com.traveler.feature.map.MapArt(context,mapTheme)
        localLines = com.traveler.feature.map.renderer.LocalLines(
            com.traveler.feature.map.renderer.BundledBasemapCache.load(context).second)
        chart = com.traveler.feature.map.environment.ChartLayer(
            com.traveler.feature.map.environment.ChartStore.snapshot(context))
        RegionalBasemapCache.preparedRegionalBasemap?.let { setPreparedRegionalBasemap(it) }
    }
    private val clips = ClipFrameReader(context)
    private var frameStorySeconds = 0f
    private val photoBitmapCache = object : android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            if (oldValue !== newValue) oldValue.recycle()
        }
    }
    private val streetMaps = com.traveler.feature.map.flat.StreetMapSession(context,
        cacheDirectory=streetCacheDirectory ?: java.io.File(context.cacheDir,"street_maps_v1"), theme=mapTheme,vectorOnly=true)
    private val flatTiles = com.traveler.feature.map.flat.FlatMapTiles(streetMaps)
    init { (mapRenderer.art?.lettering ?: mapRenderer.publicNames)?.detail=streetMaps.geo }
    private val atlas = FilmAtlas(mapRenderer, flatTiles, renderModel, timeline,
        streetCacheDirectory?.listFiles()?.any { it.extension == "png" } ?: true)

    private val warming = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private var nextWarm = -1f
    internal var cinematic = false
    private var shutter = 0f
    internal fun prepareFrames(w: Int, h: Int, fps: Int, count: Int, check: (Int) -> Unit) {
        clips.outputRate = fps
        shutter = if (cinematic) .5f/fps else 0f
        val samples = if (cinematic) 2 else 1
        atlas.prepare(w,h,fps*samples,count*samples,::mapState,{ state,time -> direction.shot(state,time).media },check)
    }

    fun renderGlFrame(surface: CodecInputSurface, bitmap: Bitmap, canvas: Canvas, width: Int, height: Int,
                      storySeconds: Float, ptsNs: Long) {
        renderFrame(canvas, width, height, storySeconds)
        surface.drawFrame(bitmap, ptsNs)
    }

    fun loadRegionalBasemap(stream: InputStream) {
        mapRenderer.loadRegionalBasemap(stream)
    }

    private var exposure: Bitmap? = null
    private val shutterPaint = Paint().apply { alpha = 93 }
    private val filmTitles = FilmTitles()
    private val direction = FilmDirection(timeline, tripStartDateIso)
    private val regions = com.traveler.feature.map.JourneyPlaces.load(context)
    private val resolver = com.traveler.feature.map.PlaceResolver.load(context,timeline)
    init {
        if(renderModel.regionalNames==null)
            renderModel.regionalNames=com.traveler.feature.map.RegionalNames.prepare(context,renderModel)
    }
    private val overlay = FilmOverlay()

    fun renderFrame(canvas: Canvas, width: Int, height: Int, storyTimeSeconds: Float, renderMap: Boolean = true) {
        val state = mapState(storyTimeSeconds)
        composite(canvas,width,height,storyTimeSeconds,renderMap,state,direction.shot(state,storyTimeSeconds))
    }

    private fun mapState(seconds: Float): TravelPlaybackState {
        val start = timeline.titleCard?.durationSeconds ?: 0f
        val end = timeline.totalStoryDurationSeconds - (timeline.endCard?.durationSeconds ?: 0f)
        // Hold the adjacent map frame through the dissolve. The overview camera must
        // not replace the outgoing city during the final 15 frames of the map.
        return timeline.evaluateAtStoryTime(seconds.coerceIn(start,maxOf(start,end-.001f)))
    }

    private fun composite(canvas: Canvas, width: Int, height: Int, storyTimeSeconds: Float,
                          renderMap: Boolean, state: TravelPlaybackState, shot: FilmShot) {
        frameStorySeconds = storyTimeSeconds
        val totalSec = timeline.totalStoryDurationSeconds
        val fullyCovered = (timeline.titleCard?.let { storyTimeSeconds <= it.durationSeconds - .25f } == true) ||
            (timeline.endCard?.let { storyTimeSeconds >= totalSec - it.durationSeconds + .5f } == true)
        if (!fullyCovered) {
            if (renderMap) {
                mapRenderer.art?.ecology=environment?.frame(state)
                if (mapRenderer.art != null && (storyTimeSeconds >= nextWarm || storyTimeSeconds < nextWarm-.25f)) {
                    nextWarm = storyTimeSeconds + .12f
                    atlas.anticipate(warming,width,height,storyTimeSeconds+.55f)
                }
                val exposed = if (shutter > 0 && state.currentSegment != null && !state.isRecordingGap &&
                    storyTimeSeconds > (timeline.titleCard?.durationSeconds ?: 0f) + shutter) {
                    val time = storyTimeSeconds-shutter
                    val prior = mapState(time)
                    if (prior.episodeIndex == state.episodeIndex) {
                        val image = exposure ?: Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888).also { exposure=it }
                        atlas.draw(Canvas(image),width,height,prior,time,direction.shot(prior,time))
                        image
                    } else null
                } else null
                atlas.draw(canvas,width,height,state,storyTimeSeconds,shot)
                if (exposed!=null) canvas.drawBitmap(exposed,0f,0f,shutterPaint)
            }
            if (storyTimeSeconds >= (timeline.titleCard?.durationSeconds ?: 0f) &&
                storyTimeSeconds < totalSec - (timeline.endCard?.durationSeconds ?: 0f)) {
                fun decode(photo: MediaItem): Bitmap? {
                    val w = (width * .94f).toInt()
                    val h = (height * .89f).toInt()
                    return getOrDecodePhotoBitmap(photo,w,h)
                }
                val media = shot.photo?.let(::decode)
                val prior = if (shot.crossfade < 1f) shot.previousPhoto?.let(::decode) else null
                val cue=resolver.cue(state)
                val frame=if(cue!=null) shot.copy(title=cue.line) else shot
                val country=when(cue?.evidence) {
                    com.traveler.feature.map.PlaceEvidence.PRIVATE,
                    com.traveler.feature.map.PlaceEvidence.GAP,
                    com.traveler.feature.map.PlaceEvidence.ESTIMATE -> null
                    else -> regions.country(state)
                }
                if(state.isRecordingGap && renderModel.omittedPlaces)
                    canvas.drawColor(0xff123d36.toInt())
                overlay.draw(canvas,width,height,frame,media,prior,true,cue?.headline,country)
                shot.photo?.let { photo ->
                    val opacity = if (prior != null) shot.crossfade else shot.media
                    verification?.presented(photo.id, minOf(shot.media, opacity), media != null, storyTimeSeconds)
                }
            }
        }
        // Keep the attribution on every map frame, including the dissolves.
        val opening = timeline.titleCard
        val closing = timeline.endCard
        if (opening != null && storyTimeSeconds < opening.durationSeconds) {
            val opacity = dissolve(opening.durationSeconds - storyTimeSeconds, .25f)
            filmTitles.draw(canvas, width, height, opening.title, opening.dateRangeStr,
                emptyList(), false, storyTimeSeconds, opacity, opening.subtitle)
            if (opacity == 1f) return
        } else if (closing != null && storyTimeSeconds >= totalSec - closing.durationSeconds) {
            val elapsed = storyTimeSeconds - (totalSec - closing.durationSeconds)
            val opacity = dissolve(elapsed, .5f)
            filmTitles.draw(canvas, width, height, closing.title, "",
                listOf(closing.totalDaysStr, closing.totalDistanceStr, closing.memoriesCountStr),
                true, elapsed, opacity, opening?.subtitle.orEmpty())
            if (opacity == 1f) return
        }
        overlay.credit(canvas,width,height,mapTheme.styled)
    }

    private fun dissolve(seconds: Float, duration: Float): Float = easeFilm(seconds / duration)

    private fun getOrDecodePhotoBitmap(photo: MediaItem, reqWidth: Int, reqHeight: Int): Bitmap? {
        if (photo.isVideo && photo.videoClip?.enabled == true) {
            val moment = timeline.photoMoments.firstOrNull { it.mediaId == photo.id && frameStorySeconds >= it.displayStartStorySeconds && frameStorySeconds < it.displayEndStorySeconds }
            if (moment != null) return clips.frame(photo, frameStorySeconds - moment.displayStartStorySeconds, reqWidth, reqHeight)
        }

        photoBitmapCache.get(photo.id)?.let { return it }
        return com.traveler.core.media.MediaBitmapDecoder.decode(context, photo, reqWidth, reqHeight)?.also {
            photoBitmapCache.put(photo.id, it)
        }
    }

    fun release() {
        mapRenderer.art?.stop()
        warming.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        clips.close()
        photoBitmapCache.evictAll()
        exposure?.recycle(); exposure=null
        streetMaps.close()

    }
}
