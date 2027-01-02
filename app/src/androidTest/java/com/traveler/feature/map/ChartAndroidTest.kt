package com.traveler.feature.map

import android.graphics.*
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.feature.map.environment.*
import com.traveler.feature.map.renderer.*
import com.traveler.feature.map.story.TravelStoryTimeline
import com.traveler.core.model.*
import com.traveler.core.common.geo.GeoPoint
import com.traveler.feature.video.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.*
import com.traveler.feature.map.flat.*

class ChartAndroidTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val dest get()=File(context.getExternalFilesDir(null),"chart-results").apply { mkdirs() }

    @Test fun checkCatalog() {
        val catalog=ChartStore.catalog(context)
        check(catalog.size==256 && catalog.keys== (0..255).toSet())
        check(catalog.values.sumOf { it.size }==41727374)
        check(catalog.all { permittedReleaseUri(java.net.URI(it.value.url)) })
    }

    @Test fun shorelineMasks() {
        val cases=listOf("bay" to GeoPoint(37.8,-122.42),"island" to GeoPoint(33.38,126.55),
            "alps" to GeoPoint(46.42,6.42),"canyon" to GeoPoint(36.1,-112.1),
            "amazon" to GeoPoint(-3.14,-60.0),"delta" to GeoPoint(22.4,89.7),
            "dateline" to GeoPoint(-16.67,179.98),"polar" to GeoPoint(69.66,18.95))
        val folder=File(context.getExternalFilesDir(null),"chart-input")
        // The independent regional release is supplied only by the offline QA harness.
        val expected=InstrumentationRegistry.getArguments().getString("chartFixtures")=="yes"
        if (!expected) {
            org.junit.Assume.assumeTrue(folder.isDirectory)
        }
        val regions=folder.listFiles().orEmpty().filter { it.extension=="mtc" }.associate {
            val id=it.nameWithoutExtension.substringAfter('-').toInt()
            val spec=ChartStore.catalog(context).getValue(id)
            val bytes=ChartStore.validate(spec,it.readBytes())
            id to ChartRegion(ByteBuffer.wrap(bytes),id)
        }
        check(regions.isNotEmpty())
        val layer=ChartLayer(regions)
        val w=480
        val h=320
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val c=Canvas(bitmap)
        val pixels=IntArray(w*h)
        val summary=File(dest,"boundaries.csv")
        summary.printWriter().use { out ->
            out.println("fixture,theme,waterPixels,landPixels,interiorDifferences")
            for((name,p) in cases) {
                val (cx,cy)=ChartRoute.xy(p)
                val scale=144000.0
                var reference:IntArray?=null
                for (theme in JourneyTheme.entries) {
                    bitmap.eraseColor(Color.TRANSPARENT)
                    val cover=layer.draw(c,cx/16-w/2/scale,cy/16-h/2/scale,scale,scale,theme.land,theme.water,null)
                    check(cover==1f) { "Missing cell in $name" }
                    bitmap.getPixels(pixels,0,w,0,0,w,h)
                    val mask=IntArray(pixels.size) { j->
                        check(Color.alpha(pixels[j])==255)
                        when(pixels[j]) { theme.land->1;theme.water->2;else->0 }
                    }
                    if (name=="bay") {
                        // Dry land spans two synthetic tile cuts east of the bay.
                        check((365..452).all { x -> (198..205).all { y -> mask[y*w+x]==1 } })
                        check((267..273).all { x -> (66..90).all { y -> mask[y*w+x]==1 } })
                    }
                    val ref=reference ?: mask.also { reference=it }
                    val diff=mask.indices.count { mask[it]*ref[it]==2 }
                    check(diff==0)
                    if(name=="island" || name=="bay") check(1 in mask && 2 in mask)
                    out.println("$name,${theme.id},${mask.count{it==2}},${mask.count{it==1}},$diff")
                    File(dest,"$name-${theme.id}.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                }
            }
        }
        bitmap.recycle()
    }

    // The original 13.0.0 baseline always rendered at 480×320, even when the CSV
    // reported a scale change. Keep that workload comparable and test actual resizing separately.
    @Test fun liveScaleChanges() = sweep(false)
    @Test fun varyRenderResolution() = sweep(true)

    private fun sweep(resize: Boolean) {
        val trip=CanyonDemo.trip()
        val items=trip.days.single().items
        val model=TravelMapRenderModel(items.filterIsInstance<TripDayItem.VisitItem>().map { it.visit },
            items.filterIsInstance<TripDayItem.MovementItem>().map { it.segment })
        val timeline=TravelStoryTimeline.build(model)
        val start=(timeline.titleCard?.durationSeconds ?: 0f)+.1f
        val w=480
        val h=320
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val pixels=IntArray(w*h)
        val suffix=if (resize) "-resolution" else ""
        val summary=File(dest,"motion$suffix.csv")
        val capture=InstrumentationRegistry.getArguments().getString("capture")=="1"
        val scales=if (resize) listOf(1f,.85f,.65f,.5f,.75f,1f) else List(6) { 1f }
        val downsized=scales.distinct().filter { it<1f }.associateWith { scale ->
            val target=Bitmap.createBitmap((w*scale).roundToInt(),(h*scale).roundToInt(),Bitmap.Config.ARGB_8888)
            target to Canvas(target)
        }
        val output=Rect(0,0,w,h)
        val filter=Paint(Paint.FILTER_BITMAP_FLAG)
        val primed=InstrumentationRegistry.getArguments().getString("prime")=="1"
        val begin=System.nanoTime()
        if (primed) kotlinx.coroutines.runBlocking {
            com.traveler.feature.map.renderer.EarthSurface.prime(context,model,com.traveler.feature.map.JourneyTheme.ORIGINAL)
        }
        val prepareMs=(System.nanoTime()-begin)/1e6
        val heapStart=Runtime.getRuntime().let { it.totalMemory()-it.freeMemory() }
        val nativeStart=android.os.Debug.getNativeHeapAllocatedSize()
        val initStart=System.nanoTime()
        val maps=TravelMapRenderer()
        maps.setPreparedRegionalBasemap(BundledBasemapCache.load(context).first)
        maps.localLines=LocalLines(BundledBasemapCache.load(context).second)
        maps.surface=EarthSurface(context,JourneyTheme.ORIGINAL)
        maps.networks=MapNetworks(BundledBasemapCache.load(context).second)
        val basemapReady=System.nanoTime()
        val session=StreetMapSession(context,network=true,vectorOnly=true)
        session.setActive(false)
        val tiles=FlatMapTiles(session) {}
        val atlas=FilmAtlas(maps,tiles,model,timeline,true)
        val c=Canvas(bitmap)
        val initReady=System.nanoTime()
        var startup=""
        try {
            summary.printWriter().use { out ->
                out.println("rate,frame,scale,distinctSamples,ms")
                for(rate in listOf(1,4,8)) for(i in 0 until 36) {
                    val time=(start+i*rate/30f).coerceAtMost(timeline.totalStoryDurationSeconds-.05f)
                    val state=timeline.evaluate(time/timeline.totalStoryDurationSeconds)
                    val scale=scales[i/6]
                    val lower=if (resize) downsized[scale] else null
                    val then=System.nanoTime()
                    tiles.speed=rate.toFloat()
                    val light=FilmLight.at(state.storyTimeMs,state.currentPosition.latitude,state.currentPosition.longitude)
                    val shot=FilmShot(light,"","","",time,0f,state.progress,0f,0f)
                    if (lower==null) atlas.draw(c,w,h,state,time,shot,live=true)
                    else {
                        val (target,canvas)=lower
                        target.eraseColor(Color.TRANSPARENT)
                        atlas.draw(canvas,target.width,target.height,state,time,shot,live=true)
                        bitmap.eraseColor(Color.TRANSPARENT)
                        c.drawBitmap(target,null,output,filter)
                    }
                    val drawn=if (i==0 && rate==1) System.nanoTime() else 0L
                    bitmap.getPixels(pixels,0,w,0,0,w,h)
                    val unique=(pixels.indices step 317).map { pixels[it] }.distinct().size
                    val sampled=System.nanoTime()
                    out.println("$rate,$i,$scale,$unique,${(sampled-then)/1e6}")
                    if (i==0 && rate==1) {
                        startup="primeMs,basemapMs,atlasMs,setupMs,drawMs,sampleMs,firstMs,setupPlusFirstMs\n" +
                            listOf(prepareMs,(basemapReady-initStart)/1e6,(initReady-basemapReady)/1e6,
                                (initReady-initStart)/1e6,(drawn-then)/1e6,(sampled-drawn)/1e6,(sampled-then)/1e6,
                                ((initReady-initStart)+(sampled-then))/1e6).joinToString(",")
                        val delta=Runtime.getRuntime().let { it.totalMemory()-it.freeMemory() }-heapStart
                        val nativeDelta=android.os.Debug.getNativeHeapAllocatedSize()-nativeStart
                        File(dest,"heap$suffix.txt").writeText("primed=$primed prepareMs=$prepareMs heapDelta=$delta nativeDelta=$nativeDelta")
                    }
                    if (capture && i in listOf(0,7,15,21,25,35)) File(dest,"frame$suffix-$rate-$i.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                    check(unique>3) { "Empty frame $i at $rate" }
                }
            }
            File(dest,"startup$suffix.csv").writeText(startup)
        } finally {
            downsized.values.forEach { it.first.recycle() }
            bitmap.recycle()
            session.close()
        }
    }

    /** Dense moving portrait viewport, including the live map and full-size type. */
    @Test fun streetAndTerrain() = renderRoutes(streets=true)
    @Test fun regionalDrive() = renderRoutes(streets=false)

    private fun renderRoutes(streets:Boolean) {
        val w=540
        val h=1158
        val async=streets && InstrumentationRegistry.getArguments().getString("liveStreets")=="true"
        val audit=streets || InstrumentationRegistry.getArguments().getString("auditLabels")=="true"
        val legacy=context.packageManager.getPackageInfo(context.packageName,0).versionName=="20.0.0"
        val out=File(context.getExternalFilesDir(null),if(streets)"street-scale" else "regional").apply { mkdirs() }
        val image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val buffer=if (audit) ByteBuffer.allocate(w*h*4) else null
        val c=Canvas(image)
        val base=BundledBasemapCache.load(context)
        if (audit) File(out,"names.tsv").writeText("")
        File(out,"regional.csv").printWriter().use { log ->
            log.println("extent,frame,count,ms,rgba,labels,rasters")
            val harbor=streets && InstrumentationRegistry.getArguments().getString("harbor")=="true"
            val paths=if(harbor) listOf(.04,.05) else if(streets) listOf(.02,.03,3.0) else listOf(1.5,3.0,4.7)
            for (extent in paths) {
                val points=List(101) {
                    val u=it/100.0-.5
                    when (extent) {
                        .04 -> GeoPoint(40.6892+.018*u,-74.0445+.014*u)
                        .05 -> GeoPoint(40.6892+.07*u,-74.0445+.06*u)
                        .02 -> GeoPoint(40.759+.012*u,-73.984+.0088*u)
                        .03 -> GeoPoint(37.5665+.0007*u,126.978+.013*u)
                        else -> GeoPoint(42.99+.04*cos(it*.09),-76.83+extent*u)
                    }
                }
                // Compare the two street fixtures in local daylight. Keep the
                // regional benchmark at its original timestamp for continuity.
                val startMs=when(extent) { .02,.04,.05 -> 54_000_000L; .03 -> 7_200_000L; else -> 1_000_000L }
                val seg=MovementSegment("regional",startMs,startMs+9_000_000L,points.first(),points.last(),
                    simplifiedPoints=points,distanceMeters=com.traveler.core.common.geo.GeodesicUtils.pathDistanceMeters(points),
                    durationMillis=9000000L,transport=TransportPrediction(if(extent==.05) TransportMode.CAR else if(extent<1)TransportMode.WALK else TransportMode.CAR,1f,"test"),
                    geometryProvenance=GeometryProvenance.OBSERVED)
                val model=TravelMapRenderModel(emptyList(), listOf(seg))
                model.regionalNames=RegionalNames(PlaceAtlas.load(context),emptyList())
                val timeline=TravelStoryTimeline.build(model)
                val labels=MapLettering(context,JourneyTheme.ORIGINAL)
                val maps=TravelMapRenderer().apply {
                    setPreparedRegionalBasemap(base.first)
                    localLines=LocalLines(base.second)
                    surface=EarthSurface(context,JourneyTheme.ORIGINAL)
                    networks=MapNetworks(base.second)
                    publicNames=labels
                }
                val session=StreetMapSession(context,network=async,vectorOnly=true)
                try {
                    session.setActive(false)
                    val atlas=FilmAtlas(maps,FlatMapTiles(session) {},model,timeline,true)
                    val frames=(0..300).map { timeline.evaluate(it/300f) }.filter { it.currentSegment!=null }
                    check(frames.size>30)
                    repeat(36) { i ->
                        if(async) Thread.sleep(75)
                        val state=frames[(frames.size*(.28+i*.012)).toInt()]
                        val time=state.progress*timeline.totalStoryDurationSeconds
                        val light=FilmLight.at(state.storyTimeMs,state.currentPosition.latitude,state.currentPosition.longitude)
                        val shot=FilmShot(light,"","","",time,0f,state.progress,0f,0f)
                        val start=System.nanoTime()
                        atlas.draw(c,w,h,state,time,shot,live=true)
                        val ms=(System.nanoTime()-start)/1e6
                        val n=labels.visibleNames.size
                        if (audit) File(out,"names.tsv").appendText(
                            "$extent\t$i\t" + labels.visibleNames.sorted().joinToString("|") + "\n")
                        check(n>0 || legacy || extent<1.0) { "No place labels on drive $extent at frame $i" }
                        val hash=buffer?.let {
                            it.clear()
                            image.copyPixelsToBuffer(it)
                            java.util.zip.CRC32().apply { update(it.array()) }.value
                        } ?: 0L
                        val signature=if (audit) java.util.zip.CRC32().apply {
                            update(labels.visibleNames.joinToString("|").toByteArray())
                        }.value else 0L
                        log.println("$extent,$i,$n,$ms,$hash,$signature,${labels.rasterizedCount}")
                        if (audit && i in listOf(9,18,27)) File(out,"drive-$extent-$i.png").outputStream().use {
                            check(image.compress(Bitmap.CompressFormat.PNG,100,it))
                        }
                    }
                } finally { session.close() }
            }
        }
        image.recycle()
    }
}
