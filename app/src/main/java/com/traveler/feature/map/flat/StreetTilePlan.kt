package com.traveler.feature.map.flat

import kotlin.math.*

data class StreetTile(val z:Int,val x:Int,val y:Int) {
    val key get()="$z-$x-$y"
}
data class MapFootprint(val left:Double,val top:Double,val right:Double,val bottom:Double)
data class StreetTilePlan(val tiles:List<StreetTile>,val zoom:Int) {
    companion object {
        /** Current visible footprint only; never a journey corridor or zoom stack. */
        fun visible(f:MapFootprint,width:Int,height:Int,scale:Double=1.0,fixedZoom:Int?=null):StreetTilePlan {
            return cover(f,width,height,scale,fixedZoom,24)
        }

        /** Bound by extent, independent of how a tile edge lines up on this frame. */
        internal fun ceiling(f: MapFootprint, limit: Int, desired: Int): Int {
            var z = desired.coerceIn(0,17)
            while (z > 0) {
                val n = (1 shl z).toDouble()
                val cols = ceil(abs(f.right-f.left)*n-1e-8)+1
                val rows = ceil(abs(f.bottom-f.top)*n-1e-8)+1
                if (cols*rows <= limit) break
                z--
            }
            return z
        }

        // Reserve both levels for the complete dissolve. The finer one may be 2^.84
        // times denser at the start. Budgeting only the dominant level causes a hard cut.
        internal fun filmZoom(sx: Double, sy: Double, w: Int, h: Int): Double {
            val span = max(sx,sy)
            val aspect = min(sx,sy)/span
            var capacity = 1.0
            for (cols in 2..32) {
                val rows = 64/cols
                capacity = max(capacity,min(cols-1.0,(rows-1.0)/aspect))
            }
            val density = min(max(w,h)/256.0 * 2.0.pow(.30),capacity / 2.0.pow(.84))
            return log2(density/span).coerceIn(0.0,17.0)
        }

        internal fun filmMix(zoom: Double): Int {
            val t = ((zoom-floor(zoom)-.16)/.68).coerceIn(0.0,1.0)
            return (255*t*t*(3-2*t)).roundToInt()
        }

        /** Disk only. The cap leaves room for fallback ancestors in the 96-bitmap LRU. */
        internal fun film(f: MapFootprint, level: Int) =
            cover(f,1,1,1.0,ceiling(f,64,level),64)

        private fun cover(f:MapFootprint,width:Int,height:Int,scale:Double,fixedZoom:Int?,limit:Int):StreetTilePlan {
            val span=max(f.right-f.left,f.bottom-f.top).coerceAtLeast(1e-8)
            var z=fixedZoom?.coerceIn(0,17) ?: ceil(log2(max(width,height)*scale/(256.0*span))).toInt().coerceIn(2,17)
            fun tiles(zoom:Int):List<StreetTile> {
                val n=1 shl zoom
                val x0=floor(f.left*n).toInt();val x1=floor(f.right*n-1e-9).toInt().coerceAtLeast(x0)
                val y0=floor(f.top*n).toInt().coerceIn(0,n-1)
                val y1=floor(f.bottom*n-1e-9).toInt().coerceIn(y0,n-1)
                if((x1-x0+1).toLong()*(y1-y0+1)>limit) return emptyList()
                return (x0..x1).flatMap { x -> (y0..y1).map { y -> StreetTile(zoom,((x%n)+n)%n,y) } }.distinct()
            }
            var result=tiles(z)
            while(result.isEmpty() && z>0) { z--;result=tiles(z) }
            val n = (1 shl z).toDouble()
            val cx = (f.left+f.right)*.5*n
            val cy = (f.top+f.bottom)*.5*n
            return StreetTilePlan(result.sortedBy { t ->
                val dx = t.x+.5-cx
                val wrapped = dx-round(dx/n)*n
                wrapped*wrapped+(t.y+.5-cy).pow(2)
            },z)
        }
    }
}
