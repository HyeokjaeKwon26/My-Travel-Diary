package com.traveler.feature.video

import com.traveler.core.common.geo.*
import com.traveler.feature.map.renderer.*
import org.junit.Test

class ProjectedCourseTest {
    @Test fun exactlyTracksMercatorAcrossDatelineAndAtBothPoles() {
        val rng = kotlin.random.Random(122)
        var rejected=0
        var seen=0
        for (lon in listOf(-179.99, 179.99, 0.0, -90.0)) for(lat in listOf(-85.0,0.0,85.0)) {
            val pts = List(200) { GeoPoint(lat+rng.nextDouble(-2.0,2.0), (lon+540.0+rng.nextDouble(-2.0,2.0))%360-180) }
            val course = ProjectedCourse(pts)
            val ref = TravelViewportCalculator.computeReference(pts)
            val old=FloatArray(2)
            val now=FloatArray(2)
            for (center in pts.take(5)+GeoPoint(25.0,40.0)) {
                val p = WebMercator.project(center)
                val view = TravelViewportCalculator(1080,1920,SafeContentInsets(),center.longitude,p.x-.01,p.y-.02,.02,.04)
                val visible = course.intersects(view,ref,12f)
                if(!visible) rejected++
                pts.forEachIndexed { i,pt ->
                    view.toScreen(pt.latitude,pt.longitude,old)
                    course.project(view,i,now)
                    check(now.contentEquals(old))
                    if (old[0] in -10f..1090f && old[1] in -10f..1930f) { check(visible);seen++ }
                }
            }
        }
        check(rejected>=10 && seen>500)
    }
}
