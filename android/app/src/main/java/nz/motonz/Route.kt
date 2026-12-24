package nz.motonz

import org.json.JSONObject
import kotlin.math.*

data class Point(val x: Double, val y: Double)
data class Cue(val at: Double, val text: String, val type: Int)

data class Geo(val lat: Double, val lon: Double) {
    fun relativeTo(origin: Geo): Point {
        val x = (lon-origin.lon)*111195*cos(Math.toRadians((lat+origin.lat)/2))
        return Point(x, (origin.lat-lat)*111195)
    }
}

class Route(val source: String, val origin: Geo, val end: Geo, val points: List<Point>, val metres: DoubleArray, val cues: List<Cue>,
    val stages: List<Stage> = emptyList(), val limits: List<Limit> = emptyList(), val track:Boolean=false) {
    @Volatile var roadNotes:RoadNotes?=null
    val length = metres.last()
    fun next(distance: Double): Cue = cues.firstOrNull { distance <= it.at } ?: cues.last()

    fun point(distance: Double): Point {
        val d = distance.coerceIn(0.0, length)
        val index = metres.binarySearch(d)
        if (index >= 0) return points[index]
        val i = -index - 1
        val f = (d - metres[i-1]) / (metres[i] - metres[i-1])
        val a = points[i-1]
        val b = points[i]
        return Point(a.x + f*(b.x-a.x), a.y + f*(b.y-a.y))
    }

    // Restrict the search to plausible progress so a nearby return leg cannot win.
    fun match(p: Point, last: Double, ahead: Double): Double? {
        val lower = (last - 50).coerceAtLeast(0.0)
        val upper = last + ahead
        val start = metres.binarySearch(lower).let { if (it >= 0) it else -it - 1 }
        var best = 35.0
        var result: Double? = null
        for (i in max(1, start)..metres.lastIndex) {
            if (metres[i-1] > upper) break
            val a = points[i-1]
            val dx = points[i].x - a.x
            val dy = points[i].y - a.y
            val squared = dx*dx + dy*dy
            if (squared == 0.0) continue
            val t = (((p.x-a.x)*dx + (p.y-a.y)*dy)/squared).coerceIn(0.0,1.0)
            val at = metres[i-1] + t * (metres[i] - metres[i-1])
            if (at !in lower..upper) continue
            val error = hypot(a.x + t*dx - p.x, a.y + t*dy - p.y)
            if (error < best) {
                result = at
                best = error
            }
        }
        return result
    }

    companion object {
        fun parse(json: String): Route {
            val root = JSONObject(json)
            val trip = root.getJSONObject("trip")
            require(trip.getInt("status") == 0)
            return joinLegs(json,trip.getJSONArray("legs"),root.optJSONArray("stops"),trip.optBoolean("track"))
        }
        fun parseLeg(json:String,leg:JSONObject): Route {
            val shape = leg.getString("shape")
            var cursor = 0
            fun delta(): Int {
                var value = 0
                var shift = 0
                do {
                    require(cursor < shape.length && shift <= 30)
                    val part = shape[cursor++].code - 63
                    require(part in 0..63)
                    value = value or ((part and 31) shl shift)
                    shift += 5
                } while (part >= 32)
                return (value ushr 1) xor -(value and 1)
            }
            val points = ArrayList<Point>()
            var lat = 0
            var lon = 0
            var origin: Geo? = null
            while (cursor < shape.length) {
                val dy = delta()
                val dx = delta()
                lat += dy
                lon += dx
                require(abs(lat.toLong()) <= 90000000 && abs(lon.toLong()) <= 180000000)
                val here = Geo(lat/1e6, lon/1e6)
                if (origin == null) origin = here
                points.add(here.relativeTo(origin))
            }
            require(points.size >= 2)
            val m = DoubleArray(points.size)
            for (i in 1..points.lastIndex) {
                val a = points[i-1]
                val b = points[i]
                m[i] = m[i-1] + hypot(a.x-b.x, a.y-b.y)
            }
            val steps = leg.getJSONArray("maneuvers")
            val cues = (1 until steps.length()).map {
                val step = steps.getJSONObject(it)
                val index = step.getInt("begin_shape_index")
                require(index in points.indices)
                Cue(m[index], step.getString("instruction"), step.getInt("type"))
            }
            require(m.last() > 0 && cues.lastOrNull()?.at == m.last())
            require(cues.zipWithNext().all { (a,b) -> a.at <= b.at })
            return Route(json, requireNotNull(origin), Geo(lat/1e6, lon/1e6), points, m, cues)
        }
    }
}
