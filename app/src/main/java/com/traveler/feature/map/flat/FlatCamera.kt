package com.traveler.feature.map.flat

import com.traveler.core.model.TransportMode
import com.traveler.core.common.geo.WebMercator
import com.traveler.feature.map.renderer.TravelPlaybackState
import kotlin.math.abs

/** Stable scale by mode; no orbit, arrival zoom, or per-frame route scan. */
object FlatCamera {
    /** Pull out over an unrecorded interval so the camera keeps both regions in context.
     * The projected span is for framing only and never contributes to recorded distance. */
    fun span(state: TravelPlaybackState, width: Int, height: Int): Double {
        val local = span(state)
        if (!state.isRecordingGap) return local
        val gap = requireNotNull(state.currentSegment)
        val a = gap.startPoint
        val b = gap.endPoint
        val dx = abs(WebMercator.unwrapLongitude(a.longitude, b.longitude) - a.longitude) / 360.0
        val dy = abs(WebMercator.project(a.latitude, 0.0).y - WebMercator.project(b.latitude, 0.0).y)
        val aspect = width.coerceAtLeast(1).toDouble() / height.coerceAtLeast(1)
        val wide = (maxOf(dx / aspect, dy) * 180.0 * 1.55).coerceIn(local, 170.0)
        val t = ((state.storyTimeMs - gap.startTimestampEpochMs).toDouble() /
            gap.durationMillis.coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val edge = (minOf(t, 1 - t) * 4).coerceAtMost(1.0)
        return local + (wide - local) * edge * edge * (3 - 2 * edge)
    }

    fun span(state: TravelPlaybackState): Double = when (state.currentTransportMode) {
        TransportMode.AIRPLANE -> ((state.currentSegment?.distanceMeters ?: 600000.0) / 111000.0 * .5).coerceIn(2.0, 90.0)
        TransportMode.TRAIN, TransportMode.SUBWAY, TransportMode.FERRY -> .14
        TransportMode.WALK, TransportMode.RUN, TransportMode.BICYCLE -> .025
        else -> .06
    }
}
