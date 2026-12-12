package com.traveler.feature.video

import android.content.Context
import android.graphics.Bitmap
import com.traveler.feature.map.JourneyTheme
import com.traveler.feature.map.environment.*

/** A seekable preview of the export timeline using locally available maps. */
internal class FilmFrames private constructor(
    private val renderer: TravelVideoRenderer, val width: Int, val height: Int
) : AutoCloseable {

    private var prepared = false
    fun prepare(seconds: Float, check: () -> Unit) {
        if (prepared) return
        // Bound camera planning on long journeys. The continuous camera remains available beyond this window.
        val rate = if (seconds <= 240f) 30 else 12
        if (seconds * rate <= 9000) {
            renderer.prepareFrames(width, height, rate, maxOf(rate, (seconds * rate).toInt())) { check() }
        }
        prepared = true
    }

    fun draw(seconds: Float): Bitmap {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        renderer.renderFrame(android.graphics.Canvas(image), width, height, seconds)
        return image
    }

    override fun close() {
        renderer.release()
    }

    companion object {
        suspend fun open(context: Context, plan: FilmPlan, theme: JourneyTheme, landscape: Boolean): FilmFrames {
            val model = plan.model
            val environment = if (theme.styled) TripEnvironment(EnvironmentStore.load(context, model, false),
                Climate.load(context), model) else null
            com.traveler.feature.map.renderer.RegionalBasemapCache.ensureLoaded(context)
            val renderer = TravelVideoRenderer(context, context.assets.open("basemap_world.json"),
                model, plan.timeline, tripStartDateIso = plan.trip.startDateIso, mapTheme = theme)
            renderer.environment = environment
            return try {
                if (landscape) FilmFrames(renderer, 768, 432) else FilmFrames(renderer, 432, 768)
            } catch (failure: Throwable) { renderer.release(); throw failure }
        }
    }
}
