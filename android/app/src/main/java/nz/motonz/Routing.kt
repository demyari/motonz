package nz.motonz

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.hypot

data class Options(val bends: Boolean, val avoidHighways: Boolean, val sealed: Boolean)

object Routing {
    fun request(start: Geo, end: Geo, options: Options): JSONObject {
        fun Geo.json() = JSONObject().put("lat", lat).put("lon", lon)
        val preferences = JSONObject()
            .put("use_curvature", if (options.bends) 0.95 else 0.5)
            .put("use_highways", if (options.avoidHighways) 0.0 else 0.5)
            .put("exclude_unpaved", options.sealed)
            .put("use_trails", 0.0)
        return JSONObject()
            .put("locations", JSONArray().put(start.json()).put(end.json()))
            .put("costing", "motorcycle")
            .put("costing_options", JSONObject().put("motorcycle", preferences))
            .put("units", "kilometers").put("shape_format", "polyline6")
    }

    fun fetch(start: Geo, end: Geo, options: Options): Route {
        val http = URL("https://valhalla1.openstreetmap.de/route").openConnection() as HttpURLConnection
        try {
            http.connectTimeout = 8500
            http.readTimeout = 16000
            http.instanceFollowRedirects = false
            http.requestMethod = "POST"
            http.doOutput = true
            http.setRequestProperty("Content-Type", "application/json")
            http.setRequestProperty("X-Client-Id", "github.com/demyari/motonz")
            http.setRequestProperty("User-Agent", "MotoNZ/0.1 (https://github.com/demyari/motonz)")
            http.outputStream.use { it.write(request(start,end,options).toString().toByteArray()) }
            check(http.responseCode == 200)
            val route = Route.parse(http.inputStream.bufferedReader().use { it.readText() })
            check(start.relativeTo(route.origin).let { hypot(it.x,it.y) } < 35)
            check(end.relativeTo(route.end).let { hypot(it.x,it.y) } < 250)
            return route
        } finally {
            http.disconnect()
        }
    }
}

fun reliable(ageMs: Long, accuracy: Float) = ageMs in 0..6000 && accuracy in 0f..25f

class Progress(val route: Route, initial: Double = 0.0) {
    var distance = initial.coerceIn(0.0, route.length)
        private set
    private var lastFix = 0L
    private var pending: Double? = null
    private var active = route.next(distance)
    fun interrupt() { pending = null }

    // Keep a cue through the junction until two successive fixes confirm passage.
    fun update(point: Point, time: Long): Cue? {
        val window = if (lastFix == 0L) 120.0 else ((time-lastFix)*0.055 + 50).coerceIn(60.0, 650.0)
        val matched = route.match(point, distance, window)
        if (matched == null) {
            pending = null
            return null
        }
        lastFix = time
        distance = matched
        pending?.let { previous ->
            active = route.next((minOf(previous, distance) - 4).coerceAtLeast(0.0))
        }
        pending = distance
        return active
    }
}
