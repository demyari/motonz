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

// Keep the exact imported line. Never infer turning instructions or bridge track gaps.
fun importGpx(input: java.io.InputStream): Ride {
    val xml=input.boundedText(5_000_000)
    require(!xml.contains("<!DOCTYPE",true) && !xml.contains("<!ENTITY",true))
    val points=ArrayList<Geo>()
    var segments=0
    var track=false
    var root=false
    val parser=javax.xml.parsers.SAXParserFactory.newInstance().apply { isNamespaceAware=true }.newSAXParser()
    parser.parse(org.xml.sax.InputSource(xml.reader()),object:org.xml.sax.helpers.DefaultHandler(){
        override fun resolveEntity(publicId:String?,systemId:String?):org.xml.sax.InputSource = error("External input")
        override fun startElement(uri:String?,local:String,q:String?,attrs:org.xml.sax.Attributes) {
            if(!root) { require(local=="gpx"); root=true }
            if(local=="trkseg" || local=="rte") { require(++segments==1);track=true }
            if(local=="trkpt" || local=="rtept") {
                require(track && points.size<60000)
                val g=Geo(attrs.getValue("lat").toDouble(),attrs.getValue("lon").toDouble())
                require(g.lat in -48.0..-33.0 && g.lon in 165.0..180.0)
                if(points.lastOrNull()!=g)points.add(g)
            }
        }
        override fun endElement(uri:String?,local:String,q:String?) {
            if(local=="trkseg" || local=="rte")track=false
        }
    })
    require(points.size>=2)
    val line=leg(listOf(Road(0,0,0,"",0,0,0,points))).removeEstimate()
    val trip=org.json.JSONObject().put("status",0).put("legs",org.json.JSONArray().put(line)).put("track",true)
    return Ride("GPX track",taggedTrip(trip,emptyList()),options=Options(false,false,true,offline=true))
}
private fun org.json.JSONObject.removeEstimate()=apply { remove("summary") }
