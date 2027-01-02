package com.traveler.feature.map.renderer

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class BasemapWindowTest {
    @Test fun matchesFullScanAcrossPansSeeksWrapsZoomAndMapChanges() {
        val rand = Random(2100)
        val maps = List(2) {
            val shapes = List(600) { i ->
                val x = rand.nextFloat()
                val y = rand.nextFloat()
                PreparedBasemapPolygon("p$i", i%2==0, x, x+.02f, y, y+.02f, emptyList())
            }
            val edges = shapes.map {
                PreparedBasemapBoundary(it.name,"ADMIN_0",it.minWx,it.maxWx,it.minWy,it.maxWy,floatArrayOf())
            }
            PreparedBasemap(shapes,edges,emptyList(),0)
        }
        val window = BasemapWindow()
        for (i in 0..400) {
            val map = maps[i/17%2]
            val width = listOf(.003,.08,.42,1.1)[i/49%4]
            val x = (i%101)*.012-.1
            val y = .3+Math.sin(i*.03)*.3
            window.select(map,x,x+width,y,y+width)
            fun visible(p: PreparedBasemapPolygon) = p.intersectsViewport(x,x+width,y,y+width)
            fun crosses(b: PreparedBasemapBoundary) = b.intersectsViewport(x,x+width,y,y+width)
            assertEquals(map.polygons.filter(::visible),window.polygons.filter(::visible))
            assertEquals(map.boundaries.filter(::crosses),window.boundaries.filter(::crosses))
        }
    }
}
