package nz.motonz

import java.text.Normalizer
import java.util.Locale
import kotlin.math.*
import org.json.JSONObject

data class Place(val title:String,val kind:String,val area:String,val geo:Geo) {
    val description get()=listOf(kind.replace('_',' ').replaceFirstChar { it.uppercase() },if(kind in setOf("city","town","village","hamlet","locality")) "" else area)
        .filter{it.isNotBlank()}.joinToString("  ·  ")
    fun json()=JSONObject().put("name",title).put("kind",kind).put("area",area).put("lat",geo.lat).put("lon",geo.lon)
    companion object {
        fun from(j:JSONObject)=Place(j.getString("name"),j.getString("kind"),j.getString("area"),
            Geo(j.getDouble("lat"),j.getDouble("lon")))
    }
}

private val accents=Regex("\\p{M}+")
private val separators=Regex("[^a-z0-9]+")
fun folded(s:String)=Normalizer.normalize(s.lowercase(Locale.ROOT),Normalizer.Form.NFD)
    .replace(accents,"").replace(separators," ").trim()
private val equivalents=mapOf("rd" to "road","st" to "street","ave" to "avenue","hwy" to "highway",
    "dr" to "drive","ln" to "lane","blvd" to "boulevard","tce" to "terrace","cres" to "crescent",
    "pl" to "place","mt" to "mount")
private val categories=mapOf("fuel" to "fuel","petrol" to "fuel","gas" to "fuel","gas station" to "fuel",
    "coffee" to "cafe","cafe" to "cafe","cafes" to "cafe","lookout" to "viewpoint","lookouts" to "viewpoint",
    "viewpoint" to "viewpoint","food" to "restaurant","toilets" to "toilets","pub" to "pub","camping" to "camp_site")
private val settlements=setOf("city","town","village","suburb","hamlet","locality")
private data class Hit(val p:Place,val rank:Double)
private fun match(words:List<String>,s:String):Boolean {
    val all=s.split(' ')
    return words.all { token -> all.any { it.startsWith(token) || it==equivalents[token] || equivalents[it]==token } }
}
private fun point(y:String,x:String)=Geo(y.toDouble()/1e6,x.toDouble()/1e6)
fun Atlas.lookup(raw:String,near:Geo,category:String?=null):List<Place> {
    val q=folded(raw)
    val type=category ?: categories[q]
    if(type==null && q.length<2)return emptyList()
    val filter=if(type!=null && categories[q]==type)"" else q
    val words=filter.split(' ').filter { it.isNotEmpty() }
    val answers=ArrayList<Hit>()
    fun rows(path:String,fn:(List<String>)->Unit){
        data(path)?.bufferedReader()?.useLines { lines ->
            for(line in lines){
                if(Thread.currentThread().isInterrupted)throw InterruptedException()
                fn(line.split('\t'))
            }
        }
    }
    if(type==null && words.size>=2 && words.first()[0].isDigit() && words[1].length>=2){
        val num=words[0]
        val addrWords=words.drop(1)
        rows("addr/"+words[1].take(2)+num.first()){ r->
            if(!r[0].equals(num,true))return@rows
            val full=folded(r[1]+" "+r[2])
            if(!match(addrWords,full))return@rows
            val g=point(r[3],r[4])
            answers.add(Hit(Place(r[0]+" "+r[1],"address",r[2],g),-100+min(40.0,g.distance(near)/15000)))
        }
    }
    val path=if(type!=null)"type/$type" else "poi/"+q.replace(" ","").take(2)
    rows(path){r->
        if(r[1] in listOf("stop","stop_position","crossing","signal"))return@rows
        val n=if(filter.isEmpty())"" else folded(r[0])
        val compact=n.replace(" ","")
        val term=filter.replace(" ","")
        val direct=compact.startsWith(term)
        if(!direct && !match(words,n+" "+folded(r[2]+" "+r.getOrElse(5){""}+" "+r[1])))return@rows
        val g=point(r[3],r[4])
        val distance=g.distance(near)
        val order=when {
            type!=null -> distance/1000
            compact==term -> if(r[1] in settlements || r[1]=="street")-40.0 else -12.0
            direct -> 0.0
            else -> 15.0
        }
        val weight=if(type!=null)0.0 else min(28.0,ln(1+distance/2500)*5)+
            (if(r[1] in settlements)-11.0 else 0.0)+min(6.0,n.length*.15)
        answers.add(Hit(Place(r[0],r[1],r[2],g),order+weight))
    }
    val unique=mutableListOf<Place>()
    for(hit in answers.sortedBy { it.rank }){
        val p=hit.p
        if(unique.none { it.title.equals(p.title,true) && it.geo.distance(p.geo)<200 })unique.add(p)
        if(unique.size==25)break
    }
    return unique
}

fun Atlas.routePlace(p:Place,o:Options):Geo {
    if(!o.offline || p.kind in listOf("gps","pin","coordinates","home"))return p.geo
    if(p.kind in settlements)return roadPoint(p.geo,o)
    // Match a point of interest to the nearest mapped segment. Do not silently move it to another town.
    return nearestRoad(p.geo,o,if(p.kind=="street")70.0 else 220.0)
}
