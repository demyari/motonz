package nz.motonz

import java.io.Writer
import kotlin.math.cos

fun Ride.writeGpx(out: Writer) {
    val name = title.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
    out.write("""<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1" creator="MotoNZ" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>$name</name><desc>© OpenStreetMap contributors · https://www.openstreetmap.org/copyright</desc><trkseg>""")
    val start = route.origin
    for (point in route.points) {
        val lat = start.lat - point.y / 111195
        val lon = start.lon + point.x / (111195 * cos(Math.toRadians((lat+start.lat)/2)))
        out.write("""<trkpt lat="$lat" lon="$lon"/>""")
    }
    out.write("</trkseg></trk></gpx>")
}
