package com.traveler.feature.map.flat

import com.traveler.core.model.TransportMode
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sin

class FlatVehicleTest {
    @Test fun roadVehiclesStayOnTheirAnchorAtEveryPhase() {
        for (step in 0..240) {
            val phase = step / 30f
            for (mode in listOf(TransportMode.CAR, TransportMode.BUS)) {
                assertEquals(0f, FlatVehicle.markerOffset(mode, true, phase), 0f)
            }
            assertEquals(0f, FlatVehicle.markerOffset(TransportMode.WALK, false, phase), 0f)
            assertEquals(sin(phase * 2) * 1.6f, FlatVehicle.markerOffset(TransportMode.WALK, true, phase), 0f)
        }
    }
}
