package nz.motonz

import java.io.*
import java.util.zip.ZipFile
import kotlin.math.*
import org.json.*

fun InputStream.boundedText(max:Int):String {
    val out=ByteArrayOutputStream()
    val buf=ByteArray(16384)
    while(true) {
        val n=read(buf)
        if(n<0) break
        require(out.size()+n<=max)
        out.write(buf,0,n)
    }
    return out.toString("UTF-8")
}
fun Geo.tile() = "${floor(lat*40+1e-8).toInt()}_${floor(lon*40+1e-8).toInt()}"
fun Geo.tiles(radius:Double):List<String> {
    val dy=radius/111195
    val dx=dy/cos(Math.toRadians(lat))
    return (floor((lat-dy)*40).toInt()..floor((lat+dy)*40).toInt()).flatMap { y ->
        (floor((lon-dx)*40).toInt()..floor((lon+dx)*40).toInt()).map { x -> "${y}_$x" }
    }
}
data class Road(val kind:Int,val flags:Int,val limit:Int,val name:String,val id:Long,
                val a:Long,val b:Long,val points:List<Geo>) {
    val length=(1..points.lastIndex).sumOf { points[it-1].distance(points[it]) }
    fun reverse()=Road(kind,flags,limit,name,id,b,a,points.asReversed())
    fun cost(o:Options):Double {
        val fast = kind==0 || kind==1 || kind==5 || kind==6
        val major=kind<=3
        val k=when {
            fast -> if(o.avoidHighways) 7.0 else listOf(1.0,2.6,2.4,3.8)[o.style.ordinal]
            major -> listOf(1.25,1.4,1.55,1.8)[o.style.ordinal]
            kind==13 -> 5.0
            kind==11 || kind==12 -> 2.5
            else -> 1.5
        }
        val ratio=length/max(1.0,points.first().distance(points.last()))
        val bend=if (o.bends) min(if(o.style==Style.TECHNICAL) 0.5 else 0.32,(ratio-1).coerceAtLeast(0.0)*2) else 0.0
        return max(1.0,length*k*(1-bend)) + if(kind==13) 12 else 0
    }
}
data class Roof(val corners:List<Geo>,val height:Int)
class Cell(val roads:List<Road>,val buildings:List<Roof>) {
    val edges by lazy {
        val groups=HashMap<Long,MutableList<Road>>()
        for(r in roads) {
            if(r.flags and 1 != 0) groups.getOrPut(r.a){arrayListOf()}.add(r)
            if(r.flags and 2 != 0) groups.getOrPut(r.b){arrayListOf()}.add(r.reverse())
        }
        groups
    }
}
data class Restriction(val via:Long,val from:Long,val to:Long,val only:Boolean)
data class Station(val geo:Geo,val title:String,val grades:Set<Int>,val hours:String)
private fun JSONArray.geo()=Geo(getInt(0)/1e6,getInt(1)/1e6)
private fun <T> JSONArray.items(f:(JSONArray)->T)=List(length()) { f(getJSONArray(it)) }
class Atlas(file:File):Closeable {
    private val zip=ZipFile(file)
    fun data(name:String):InputStream? = zip.getEntry(name)?.let { zip.getInputStream(it) }
    val signIndex by lazy {
        data("advisories.tsv")?.let{SignIndex.read(it)} ?: SignIndex(cameras.map{Sign(it,"speed")})
    }
    val stations:List<Station>
    val towns:List<Stop>
    val cameras:List<Geo>
    val rules:Map<Long,List<Restriction>>
    val date:String
    init {
        val index=JSONObject(zip.getInputStream(requireNotNull(zip.getEntry("index.json"))).use { it.boundedText(5000000) })
        require(index.getInt("version")==1)
        date=index.getString("date")
        towns=index.getJSONArray("places").items { Stop(it.geo(),it.getString(2)) }
        cameras=index.getJSONArray("cameras").items { it.geo() }
        stations=index.getJSONArray("fuel").items {
            val g=it.getJSONArray(3)
            Station(it.geo(),it.getString(2),List(g.length()){i->g.getInt(i)}.toSet(),it.getString(4))
        }
        rules=index.getJSONArray("rules").items {
            Restriction(it.getLong(0),it.getLong(1),it.getLong(2),it.getBoolean(3))
        }.groupBy { it.from }
    }
    private val scenes=LinkedHashMap<String,Cell>(8,0.75f,true)
    private val cache=LinkedHashMap<String,Cell>(16,0.75f,true)
    private val dem=LinkedHashMap<String,ByteArray>()
    private var roadCount=0
    @Synchronized fun cell(key:String,detail:Boolean=false):Cell = (if(detail)scenes else cache).getOrPut(key) {
        if(detail && scenes.size>=6)scenes.remove(scenes.keys.first())
        while(!detail && (roadCount>21000 || cache.size>=220))roadCount-=cache.remove(cache.keys.first())!!.roads.size
        val roads=ArrayList<Road>()
        val roofs=ArrayList<Roof>()
        val entry=zip.getEntry(key) ?: return@getOrPut Cell(roads,roofs)
        require(entry.size in 1..8000000)
        DataInputStream(zip.getInputStream(entry).buffered()).use { stream ->
            while(true) {
                val kind=stream.read()
                if(kind<0)break
                if(kind==255) {
                    val height=stream.readUnsignedByte()
                    val n=stream.readUnsignedByte()
                    val y=stream.readInt()
                    val x=stream.readInt()
                    if(!detail){ require(stream.skipBytes((n-1)*4)==(n-1)*4);continue }
                    roofs.add(Roof(List(n){i -> if(i==0) Geo(y/1e6,x/1e6)
                        else Geo((y+stream.readShort())/1e6,(x+stream.readShort())/1e6) },height))
                } else {
                    val flags=stream.readUnsignedByte()
                    val speed=stream.readUnsignedByte()
                    val name=ByteArray(stream.readUnsignedByte())
                    val id=stream.readLong()
                    val a=stream.readLong()
                    val b=stream.readLong()
                    val n=stream.readUnsignedByte()
                    stream.readFully(name)
                    val points=List(n){Geo(stream.readInt()/1e6,stream.readInt()/1e6)}
                    roads.add(Road(kind,flags,speed,String(name,Charsets.UTF_8),id,a,b,points))
                }
            }
        }
        if(!detail)roadCount+=roads.size
        Cell(roads,roofs)
    }
    @Synchronized fun elevation(g:Geo):Double? {
        val x=(g.lon+180)/360*512
        val y=(1-asinh(tan(Math.toRadians(g.lat)))/PI)*256
        val key="dem_${x.toInt()}_${y.toInt()}"
        val bytes=dem.getOrPut(key) {
            if(dem.size>=6)dem.remove(dem.keys.first())
            val entry=zip.getEntry(key) ?: return null
            require(entry.size==131072L)
            zip.getInputStream(entry).use { it.readBytes() }
        }
        val index=2*(((y%1)*256).toInt()*256+((x%1)*256).toInt())
        return ((bytes[index].toInt() and 255)*256+(bytes[index+1].toInt() and 255)-32768).toDouble()
    }
    override fun close()=zip.close()
    fun allowed(incoming:Road, next:Road):Boolean {
        if(incoming.a==next.b && incoming.id==next.id) return false
        return rules[incoming.id].orEmpty().none {
            (it.via==0L || it.via==next.a) && ((it.to==next.id) != it.only)
        }
    }
    fun route(start:Geo,end:Geo,options:Options,via:List<Stop>):Route =
        routeWithin(start,end,options,via,System.nanoTime()+30_000_000_000L)
    fun routeWithin(start:Geo,end:Geo,options:Options,via:List<Stop>,deadline:Long,used:UsedRoads?=null):Route {
        val legs=JSONArray()
        var from=start
        for(stop in via+Stop(end,"Finish")) {
            val path=path(from,stop.geo,options,deadline,used)
            legs.put(leg(path))
            from=path.last().points.last()
        }
        return taggedTrip(JSONObject().put("status",0).put("legs",legs),via)
    }
}
