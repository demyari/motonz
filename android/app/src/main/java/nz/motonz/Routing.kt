package nz.motonz

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.hypot

data class Options(val bends: Boolean, val avoidHighways: Boolean, val sealed: Boolean, val style: Style = if (bends) Style.TWISTY else Style.DIRECT, val offline: Boolean=false)

object Routing {
    fun request(start: Geo, end: Geo, options: Options, via:List<Stop> = emptyList()): JSONObject {
        fun Geo.json() = JSONObject().put("lat", lat).put("lon", lon)
        val preferences = JSONObject()
            .put("use_curvature", listOf(0.0,0.55,0.95,1.0)[options.style.ordinal])
            .put("use_highways", if (options.avoidHighways || options.style in listOf(Style.SCENIC,Style.TECHNICAL)) 0.0 else 0.5)
            .put("exclude_unpaved", options.sealed)
            .put("use_trails", 0.0)
        return JSONObject()
            .put("locations", JSONArray().put(start.json()).apply { via.forEach { put(it.geo.json()) } }.put(end.json()))
            .put("costing", "motorcycle")
            .put("costing_options", JSONObject().put("motorcycle", preferences))
            .put("units", "kilometers").put("shape_format", "polyline6")
    }

    fun fetch(start: Geo, end: Geo, options: Options, via:List<Stop> = emptyList()): Route {
        require(!options.offline && via.size<=30)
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
            http.outputStream.use { it.write(request(start,end,options,via).toString().toByteArray()) }
            check(http.responseCode == 200)
            val route = taggedTrip(JSONObject(http.inputStream.use { it.boundedText(8_000_000) }).getJSONObject("trip"),via)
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
