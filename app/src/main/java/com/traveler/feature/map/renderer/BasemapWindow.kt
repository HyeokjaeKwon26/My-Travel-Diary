package com.traveler.feature.map.renderer

/**
 * Broad phase for a moving Canvas viewport. Keep source order and original features.
 * The painter still clips each feature and ring against the exact, unpadded view.
 * Never normalize the window: a wrap changes the shift used by the painter.
 */
internal class BasemapWindow {
    private var source: PreparedBasemap? = null
    private var west = 0.0
    private var east = 0.0
    private var north = 0.0
    private var south = 0.0
    private val land = ArrayList<PreparedBasemapPolygon>()
    private val lines = ArrayList<PreparedBasemapBoundary>()
    val polygons: List<PreparedBasemapPolygon> get() = land
    val boundaries: List<PreparedBasemapBoundary> get() = lines

    fun select(map: PreparedBasemap, l: Double, r: Double, t: Double, b: Double) {
        val dx = r - l
        val dy = b - t
        if (map === source && l >= west && r <= east && t >= north && b <= south &&
            east-west <= dx*6 && south-north <= dy*6) return
        source = map
        west = l-dx
        east = r+dx
        north = t-dy
        south = b+dy
        land.clear()
        lines.clear()
        for (p in map.polygons) if (p.intersectsViewport(west,east,north,south)) land.add(p)
        for (p in map.boundaries) if (p.intersectsViewport(west,east,north,south)) lines.add(p)
    }
}
