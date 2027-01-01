package com.traveler.feature.video

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.geo.GeodesicUtils
import com.traveler.core.media.StoryDurationProfile
import com.traveler.core.model.*
import com.traveler.feature.map.PlaceResolver
import com.traveler.feature.map.environment.ChartStore
import com.traveler.feature.map.renderer.TravelMapRenderModel
import com.traveler.feature.map.story.TravelStoryTimeline
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

import android.graphics.*
import com.traveler.feature.map.renderer.*
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.environment.RoutePack
import com.traveler.feature.map.story.StoryEpisode
import com.traveler.feature.map.flat.*

@RunWith(AndroidJUnit4::class)
class HarborPlaybackAndroidTest {
    @Test fun scene() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val a = GeoPoint(40.68925,-74.0445)
        val b = GeoPoint(40.6996,-74.04185)
        val water = ChartStore.coastLookup(app)
        check(water(a) == false && water(b) == false)
        check(water(GeoPoint(40.695,-74.032)) == true)
        check(ChartStore.layer(app).covers(.293,.376,.001,.001))
        val start = java.time.Instant.parse("2026-05-02T16:00:00Z").toEpochMilli()
        val stops = listOf(
            Visit("south", location=a, startTimestampEpochMs=start, endTimestampEpochMs=start+360000),
            Visit("north", location=b, startTimestampEpochMs=start+1080000, endTimestampEpochMs=start+1440000))
        val path = listOf(a, GeoPoint(40.689,-74.042), GeoPoint(40.695,-74.037), GeoPoint(40.698,-74.038), b)
        val length = GeodesicUtils.pathDistanceMeters(path)
        val ferry = MovementSegment("sailing",start+360000,start+1080000,a,b,
            simplifiedPoints=path,distanceMeters=length,durationMillis=720000,
            transport=TransportPrediction(TransportMode.FERRY,.99f,"synthetic"),
            geometryProvenance=GeometryProvenance.SIMPLIFIED_OBSERVED)
        val trip = Trip("demo","뉴욕항의 두 섬","2026-05-02","2026-05-02",length)
        val model = TravelMapRenderModel(stops,listOf(ferry))
        val live = TravelStoryTimeline.build(model)
        val ep=live.episodes.indexOfFirst { it is StoryEpisode.MovementEpisode }
        val startLeg=(live.titleCard?.durationSeconds?:0f)+live.episodes.take(ep).sumOf { it.durationStorySeconds.toDouble() }.toFloat()
        val lengthLeg=live.episodes[ep].durationStorySeconds
        val samples=mutableListOf<Long>()
        val context=app
        fun state(i:Int)=live.evaluateAtStoryTime(startLeg+lengthLeg*((i.coerceAtLeast(0)+.5f)/180))
        check(state(0).episodeIndex==ep && state(179).episodeIndex==ep)

        val w=720;val h=480
        val bm=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val on=Canvas(bm)
        val renderer=TravelMapRenderer()
        val maps=BundledBasemapCache.load(app)
        renderer.setPreparedRegionalBasemap(maps.first)
        renderer.localLines=LocalLines(maps.second)
        renderer.networks=MapNetworks(maps.second)
        renderer.surface=EarthSurface(app,JourneyTheme.ORIGINAL)
        renderer.chart=ChartStore.layer(app)
        val session=StreetMapSession(app,network=true,vectorOnly=true)
        session.setActive(false)
        renderer.publicNames=com.traveler.feature.map.MapLettering(app,JourneyTheme.ORIGINAL).apply { detail=session.geo }
        val atlas=FilmAtlas(renderer,FlatMapTiles(session) {},model,live,true)
        val light=LightTrack(live)
        try{
        val started=System.nanoTime()
        if (RoutePack.folder(app).list().orEmpty().any { it.startsWith("13-") && it.endsWith(".mvt") }) {
            while (session.geo?.atlas?.ready!=true && System.nanoTime()-started<12_000_000_000L) Thread.sleep(12)
            check(session.geo?.atlas?.ready==true)
        }
        val prep=System.nanoTime()-started
        for(i in -24 until 180){
            val st=state(i)
            val clock=System.nanoTime()
            val s=st.progress*live.totalStoryDurationSeconds
            atlas.draw(on,w,h,st,s,FilmShot(light.at(s),"","","",s,0f,st.progress,0f,0f),live=true)
            val dt=System.nanoTime()-clock
            if(i>=0)samples+=dt
            if(i==90){ File(app.getExternalFilesDir(null),"live.png").outputStream().use{bm.compress(Bitmap.CompressFormat.PNG,100,it)} }
            Thread.sleep((16L-dt/1_000_000L).coerceAtLeast(1L))
        }
        File(app.getExternalFilesDir(null),"live.txt").writeText("prepare="+prep+" "+"ready="+(session.geo?.atlas?.ready==true)+"\n"+samples.joinToString(","))

        }finally{session.close();bm.recycle()}
    }
}
