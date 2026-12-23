package nz.motonz

import kotlin.math.*
import java.nio.*

data class Sector(val first:Int,val n:Int,val x:Double,val y:Double,val radius:Double)
class Geometry(size:Int=12288) {
    private var values=FloatArray(size)
    var count=0
        private set
    fun buffer():FloatBuffer=ByteBuffer.allocateDirect(count*4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply{
        put(values,0,count);flip()
    }
    // Group triangles once per landscape. Camera motion only changes which
    // contiguous ranges are submitted, never the actual buffers.
    fun spatial(sectors:MutableList<Sector>):FloatBuffer {
        val chunks=linkedMapOf<Int,MutableList<Int>>()
        for(i in 0 until count step 30){
            val key=floor(values[i]/72.0).toInt()*4096+floor(values[i+1]/72.0).toInt()
            chunks.getOrPut(key){arrayListOf()}.add(i)
        }
        val result=ByteBuffer.allocateDirect(count*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for(indices in chunks.values) {
            val first=result.position()/10
            var x1=Float.MAX_VALUE;var x2=-Float.MAX_VALUE
            var y1=Float.MAX_VALUE;var y2=-Float.MAX_VALUE
            for(i in indices){
                result.put(values,i,30)
                for(j in i..i+20 step 10){
                    x1=min(x1,values[j]);x2=max(x2,values[j])
                    y1=min(y1,values[j+1]);y2=max(y2,values[j+1])
                }
            }
            sectors.add(Sector(first,indices.size*3,(x1+x2)*.5,(y1+y2)*.5,hypot((x2-x1)*.5,(y2-y1)*.5)))
        }
        result.flip()
        return result
    }
    private fun vertex(p:Vec,n:Vec,c:Int,k:Double){
        if(count+10>values.size)values=values.copyOf(values.size*2)
        values[count++]=p.x.toFloat();values[count++]=p.y.toFloat();values[count++]=p.z.toFloat()
        values[count++]=n.x.toFloat();values[count++]=n.y.toFloat();values[count++]=n.z.toFloat()
        values[count++]=(c shr 16 and 255)/255f;values[count++]=(c shr 8 and 255)/255f
        values[count++]=(c and 255)/255f;values[count++]=k.toFloat()
    }
    fun tri(a:Vec,b:Vec,c:Vec,color:Int,k:Double=0.0) {
        val n=(b-a).cross(c-a).unit()
        vertex(a,n,color,k);vertex(b,n,color,k);vertex(c,n,color,k)
    }
    fun quad(a:Vec,b:Vec,c:Vec,d:Vec,color:Int,k:Double=0.0){
        tri(a,b,c,color,k);tri(c,d,a,color,k)
    }
}

class Relief(atlas:Atlas?,val origin:Geo) {
    // The bundled DEM is sampled at z9. Interpolate between sample centres.
    private val tileScale=131072.0
    private val x0=(origin.lon+180)/360*tileScale-.5
    private val y0=(1-asinh(tan(Math.toRadians(origin.lat)))/PI)*tileScale*.5-.5
    private val metres=40030174.0*cos(Math.toRadians(origin.lat))/tileScale
    private val base=floor(x0)-10
    private val top=floor(y0)-10
    private val grid=Array(21){i->DoubleArray(21){j->
        val lon=(base+i+.5)/tileScale*360-180
        val lat=Math.toDegrees(atan(sinh(PI*(1-(top+j+.5)*2/tileScale))))
        atlas?.elevation(Geo(lat,lon)) ?: 0.0
    }}
    fun z(x:Double,y:Double):Double {
        val a=(x0-base+x/metres).coerceIn(0.0,19.99999)
        val b=(y0-top-y/metres).coerceIn(0.0,19.99999)
        val i=a.toInt();val j=b.toInt()
        fun row(k:Int)=grid[k][j]+(b-j)*(grid[k][j+1]-grid[k][j])
        return (row(i)+(a-i)*(row(i+1)-row(i)))*.57
    }
    fun ground(x:Double,y:Double,h:Double=0.0)=Vec(x,y,z(x,y)+h)
    fun at(g:Geo,h:Double=0.0)=g.relativeTo(origin).let { ground(it.x,-it.y,h) }
}

data class Street(val point:Vec,val name:String)
class Landscape(val route:Route,val at:Double,val atlas:Atlas?) {
    val relief=Relief(atlas,route.geo(at))
    val streets=ArrayList<Street>()
    private val land=Geometry(260000)
    private val roads=Geometry(120000)
    private val city=Geometry(190000)
    private val line=Geometry(34000)
    val sectors=List(4){arrayListOf<Sector>()}
    val batches:List<FloatBuffer>
    init {
        val axis=(-23..23).map { i->
            val n=abs(i)
            sign(i.toDouble())*when {
                n<=12->n*16.0
                n<=18->192+(n-12)*55.0
                else->522+(n-18)*244.0
            }
        }
        val grid=axis.map { x -> axis.map { y->relief.ground(x,y,-.22) } }
        for(i in 1..axis.lastIndex)for(j in 1..axis.lastIndex) {
            val a=grid[i-1][j-1];val b=grid[i][j-1];val c=grid[i][j];val d=grid[i-1][j]
            land.quad(a,b,c,d,if((i*31+j*19)%7<3)0x24494a else 0x264c4b)
        }
        val seen=HashSet<Triple<Long,Long,Long>>()
        if(atlas!=null) {
            for(key in relief.origin.tiles(590.0)) {
                if(Thread.interrupted())throw InterruptedException()
                val cell=atlas.cell(key,true)
                for(r in cell.roads) {
                    if(!seen.add(Triple(r.id,r.a,r.b)))continue
                    val points=r.points.map { relief.at(it) }
                    if(points.none{abs(it.x)<560 && abs(it.y)<560} && r.length<90)continue
                    val near=points.minByOrNull { it.dot(it) } ?: continue
                    if(r.name.isNotBlank() && r.kind!=13 && hypot(near.x,near.y)<300)
                        streets.add(Street(points[points.size/2],r.name))
                    val half=when(r.kind){0,1,2->6.0;3,4,5,6->4.7;13->2.05;else->3.45}
                    road(points,half)
                }
                for(b in cell.buildings) {
                    val p=b.corners.firstOrNull()?.relativeTo(relief.origin) ?: continue
                    if(p.x*p.x+p.y*p.y>345.0*345.0)continue
                    block(b,hypot(p.x,p.y)<115)
                    if(city.count>1200000)break
                }
            }
        }
        val start=max(0.0,at-620)
        val end=min(route.length,at+970)
        var d=start
        val path=ArrayList<Vec>()
        while(d<end) {
            path.add(relief.at(route.geo(d)))
            d+=if(abs(at-d)<220)2.0 else 5.0
        }
        path.add(relief.at(route.geo(end)))
        strip(line,path,1.92,.12,0x162732)
        strip(line,path,1.60,.145,0xffac69)
        strip(line,path,1.41,.17,0xef531d)
        d=ceil(start/22)*22
        while(d<end-3) {
            val p=relief.at(route.geo(d),.216)
            val a=route.heading(d,1.8)
            val f=Vec(sin(a),cos(a),0.0)
            val r=Vec(cos(a),-sin(a),0.0)
            for(s in listOf(-1.0,1.0)){
                val w=r*(s*.88)
                line.quad(p+w-f*.62,p+f*.38,p+f*1.17,p+w+f*.17,0xfff4ce,1.0)
            }
            d+=22
        }
        batches=listOf(land,roads,city,line).mapIndexed { i,g->if(i==1 || i==2)g.spatial(sectors[i]) else g.buffer() }
    }
    private fun road(points:List<Vec>,width:Double) {
        val path=ArrayList<Vec>()
        for(p in points){
            val prev=path.lastOrNull()
            if(prev!=null){
                val delta=p-prev
                val length=hypot(delta.x,delta.y)
                if(length<.08)continue
                val n=ceil(length/24).toInt().coerceIn(1,140)
                for(j in 1 until n) {
                    val q=prev+delta*(j.toDouble()/n)
                    path.add(relief.ground(q.x,q.y))
                }
            }
            path.add(p)
        }
        strip(roads,path,width+.62,.0,0x788d91)
        strip(roads,path,width,.055,if(width>4)0x455466 else 0x36495a)
        if(width<3.0)return
        for(i in 1 until path.size) {
            val a=path[i-1];val b=path[i]
            if(abs(a.x)>175 || abs(a.y)>175)continue
            val v=b-a
            val len=hypot(v.x,v.y)
            val f=v*(1/len)
            val side=Vec(f.y,-f.x,0.0)*.10
            var t=1.0
            while(t<len-1) {
                val start=a+f*t+Vec(0.0,0.0,.085)
                val stop=start+f*min(2.6,len-t)
                roads.quad(start-side,start+side,stop+side,stop-side,0xc7cfbd)
                t+=7.5
            }
        }
    }
    private fun strip(out:Geometry,ps:List<Vec>,width:Double,h:Double,c:Int) {
        if(ps.size<2)return
        fun across(i:Int):Vec {
            val side=ps[i+1]-ps[i]
            return Vec(side.y,-side.x,0.0).unit()
        }
        var prev=across(0)
        var left=ps[0]-prev*width+Vec(0.0,0.0,h)
        var right=left+prev*(2*width)
        for(i in 1 until ps.size) {
            val next=if(i==ps.lastIndex)prev else across(i)
            val v=(prev+next).unit()
            val off=v*(width/max(.56,v.dot(next)))
            val p=ps[i]+Vec(0.0,0.0,h)
            out.quad(left,right,p+off,p-off,c,if(out===line)1.0 else 0.0)
            left=p-off;right=p+off;prev=next
        }
    }
    private fun block(b:Roof,close:Boolean) {
        val pts=b.corners.map { relief.at(it) }.let { if(it.first()==it.last())it.dropLast(1) else it }
        if(pts.size<3)return
        val height=if(b.height==0)4.6 else b.height.toDouble().coerceIn(2.5,100.0)
        val z=pts.maxOf{it.z}+height
        val roof=pts.map { it.copy(z=z) }
        val tone=abs((pts.first().x+pts.first().y).toInt())%4
        val wall=when(tone){0->0x466377;1->0x4b626f;2->0x405a6a;else->0x526d7c}
        val center=roof.reduce{a,p->a+p}*(1.0/roof.size)
        for(i in pts.indices) {
            val j=(i+1)%pts.size
            val a=pts[i];val btm=pts[j];val v=btm-a
            val length=hypot(v.x,v.y)
            if(length<.08)continue
            val e=roof[i];val f=roof[j]
            city.quad(a.copy(z=a.z-.7),btm.copy(z=btm.z-.7),f,e,wall,2.0)
            city.tri(center,e,f,if(tone<2)0x8196a3 else 0x72909b,2.0)
            if(!close || length<2.5)continue
            val edge=(f-e)*(1/length)
            val normal=Vec(edge.y,-edge.x,0.0)
            val sign=if(normal.dot(e-center)>0)1.0 else -1.0
            val face=e+normal*(.045*sign)
            val ledge=Vec(0.0,0.0,.21)
            city.quad(face-ledge,face,face+edge*length,face+edge*length-ledge,0xc1d2d7,2.0)
            val n=(length/3.6).toInt().coerceIn(1,12)
            for(row in 0 until (height/3.3).toInt().coerceAtMost(6)) for(k in 0 until n) {
                val l=face+edge*((k+.19)*length/n)-Vec(0.0,0.0,1.15+row*3.3)
                val r=l+edge*(.62*length/n)
                val down=Vec(0.0,0.0,1.36)
                city.quad(l,r,r-down,l-down,if((row+tone*5+k*7)%11==1)0xffcc81 else 0x1c384b,2.0)
            }
        }
    }
}
