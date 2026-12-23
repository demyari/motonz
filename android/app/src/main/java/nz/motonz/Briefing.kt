package nz.motonz

import java.net.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*
import org.json.*

private fun download(url:String):String {
    val c=URL(url).openConnection() as HttpURLConnection
    try {
        c.connectTimeout=7000
        c.readTimeout=13000
        c.instanceFollowRedirects=false
        c.setRequestProperty("User-Agent","MotoNZ/0.4 (github.com/demyari/motonz)")
        require(c.responseCode==200)
        return c.inputStream.use { it.boundedText(4_000_000) }
    } finally { c.disconnect() }
}
fun forecastTime(seconds:Long)=Instant.ofEpochSecond(seconds).atZone(ZoneId.of("Pacific/Auckland"))
    .format(DateTimeFormatter.ofPattern("EEE HH:mm"))

fun forecastRow(hourly:JSONObject,target:Long):String =
    readOutlook(hourly,target,0.0)?.line() ?: "Outside forecast"

fun Route.outlook(at:Double,now:Long):List<Outlook> {
    // GPX has no travel times. Show the forecast for the current point only.
    val timed=eta(length)>0 && !track
    if(!timed) {
        val p=geo(at)
        val lat=(p.lat*100).roundToInt()/100.0
        val lon=(p.lon*100).roundToInt()/100.0
        val single=JSONObject(download("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&hourly=temperature_2m,precipitation_probability,wind_gusts_10m&timeformat=unixtime&forecast_days=3"))
        return listOfNotNull(readOutlook(single.getJSONObject("hourly"),now,at))
    }
    val count=ceil((length-at)/50000).toInt().coerceIn(2,6)
    val distances=(0..count).map { at+(length-at)*it/count }
    val samples=distances.map { geo(it) }
    val lat=samples.joinToString(","){ (it.lat*100).roundToInt().div(100.0).toString() }
    val lon=samples.joinToString(","){ (it.lon*100).roundToInt().div(100.0).toString() }
    val data=JSONArray(download("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&hourly=temperature_2m,precipitation_probability,wind_gusts_10m&timeformat=unixtime&forecast_days=3"))
    require(data.length()==samples.size)
    return distances.mapIndexedNotNull { i,d ->
        val target=now+(eta(d)-eta(at)).toLong()
        readOutlook(data.getJSONObject(i).getJSONObject("hourly"),target,d)
    }
}

data class Event(val at:Double,val text:String,val expires:Long)
fun Route.roadEvents(json:String,at:Double,now:Long):List<Event> {
    val data=JSONObject(json)
    check(!data.has("error") && data.optJSONObject("properties")?.optBoolean("exceededTransferLimit")!=true)
    val features=data.getJSONArray("features")
    return (0 until features.length()).mapNotNull { i ->
        val feature=features.getJSONObject(i)
        val p=feature.getJSONObject("properties")
        val geom=feature.optJSONObject("geometry") ?: return@mapNotNull null
        if(p.optString("status")!="Active" || geom.getString("type")!="Point")return@mapNotNull null
        val end=p.optLong("endDate",Long.MAX_VALUE)
        if(end<=now || p.optLong("startDate",0)>now)return@mapNotNull null
        val xy=geom.getJSONArray("coordinates")
        val location=Geo(xy.getDouble(1),xy.getDouble(0))
        if(location.distance(origin)>length+1500)return@mapNotNull null
        val (d,error)=nearest(location,at)
        if(error>700)return@mapNotNull null
        Event(d,listOf("locationArea","eventDescription","impact").map { p.optString(it) }
            .filter { it.isNotBlank() && it!="null" }.joinToString(" · ").take(160),end)
    }.sortedBy { it.at }
}

object Traffic {

    fun refresh(route:Route,at:Double):List<Event> {
        val json=download("https://services.arcgis.com/CXBb7LAjgIIdcsPt/arcgis/rest/services/NZTA_Highway_Information/FeatureServer/0/query?where=status%3D%27Active%27&outFields=status,locationArea,eventDescription,impact,startDate,endDate&outSR=4326&f=geojson")
        val now=System.currentTimeMillis()
        return route.roadEvents(json,at,now)
    }
}
