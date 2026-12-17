package com.traveler.feature.video

import android.graphics.Bitmap
import android.graphics.Canvas
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** One producer owns the renderer. Only the encoding thread touches EGL. While it
 * uploads frame N and drains audio/video, the producer paints N+1 in the other slot. */
internal class CanvasPipeline(
    private val renderer:TravelVideoRenderer, first:Bitmap, private val w:Int,private val h:Int,
    private val fps:Int,private val total:Int
):AutoCloseable {
    private val worker=Executors.newSingleThreadExecutor { r -> Thread(r,"film-canvas").apply { isDaemon=true } }
    private val buffers=arrayOf(first,Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888))
    private val targets=Array(2) { Canvas(buffers[it]) }
    private fun submit(i:Int)=worker.submit {
        renderer.renderFrame(targets[i%2],w,h,i.toFloat()/fps)
    }
    private var next=submit(0)
    fun consume(i:Int):Bitmap {
        next.get()
        if (i+1<total) next=submit(i+1)
        return buffers[i%2]
    }
    override fun close() {
        worker.shutdown()
        var interrupted=false
        while(!worker.isTerminated) {
            try { worker.awaitTermination(1,TimeUnit.SECONDS) }
            catch (_:InterruptedException) { interrupted=true }
        }
        buffers[1].recycle()
        if(interrupted) Thread.currentThread().interrupt()
    }
}
