package nz.motonz

import android.graphics.*
import kotlin.math.*

// Model coordinates in metres: X across the bike, Y forward, Z up.
data class Vec(val x:Double,val y:Double,val z:Double) {
    operator fun plus(b:Vec)=Vec(x+b.x,y+b.y,z+b.z)
    operator fun minus(b:Vec)=Vec(x-b.x,y-b.y,z-b.z)
    operator fun times(k:Double)=Vec(x*k,y*k,z*k)
    fun dot(b:Vec)=x*b.x+y*b.y+z*b.z
    fun cross(b:Vec)=Vec(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x)
    fun unit()=this*(1/max(1e-9,sqrt(dot(this))))
}
data class Face(val a:Vec,val b:Vec,val c:Vec,val paint:Int)
class Motorcycle(val mode:Int) {
    private val cruiser=mode==2
    val mesh=ArrayList<Face>()
    private val alloy=0xc0cfd2
    private val tyre=0x242933
    private val paint=when(mode){2->0xff8535;3->0xf7c54a;4->0x61b7fc;5->0xff5656;else->0xb8fc55}
    private fun join(a:List<Vec>,b:List<Vec>,color:Int) {
        for(i in a.indices){
            val j=(i+1)%a.size
            mesh.add(Face(a[i],b[i],a[j],color))
            mesh.add(Face(a[j],b[i],b[j],color))
        }
    }
    private fun pipe(a:Vec,b:Vec,r:Double,color:Int) {
        val axis=(b-a).unit()
        val u=axis.cross(if(abs(axis.z)<0.9) Vec(0.0,0.0,1.0) else Vec(0.0,1.0,0.0)).unit()*r
        val v=axis.cross(u)
        val ring=List(7){u*cos(it*2*PI/7)+v*sin(it*2*PI/7)}
        join(ring.map{a+it},ring.map{b+it},color)
        join(ring.map{b+it},ring.map{b},color)
    }
    private fun body(y:Double,z:Double,w:Double,l:Double,h:Double,color:Int) {
        fun ring(t:Double)=List(10){ i ->
            val a=i*PI/5
            Vec(w*cos(a)*cos(t),y+l*sin(t),z+h*sin(a)*cos(t))
        }
        for(i in -3..2)join(ring(i*PI/6),ring((i+1)*PI/6),color)
    }
    init {
        val front=if(cruiser)0.87 else 0.71
        for(y in listOf(-0.72,front)){
            val width=if(y<0)0.112 else 0.074
            fun ring(t:Double)=List(18){i->
                val radius=0.256+0.073*cos(t)
                Vec(width*sin(t),y+radius*cos(i*PI/9),0.33+radius*sin(i*PI/9))
            }
            for(i in 0..7)join(ring(i*PI/4),ring((i+1)*PI/4),tyre)
            for(i in 0..5)pipe(Vec(0.0,y,0.33),Vec(0.0,y+0.21*cos(i*PI/3),0.33+0.21*sin(i*PI/3)),0.018,alloy)
        }
        for(s in listOf(-1.0,1.0)){
            pipe(Vec(s*0.12,front,0.33),Vec(s*0.12,0.41,1.03),0.03,alloy)
            pipe(Vec(s*0.13,-0.72,0.33),Vec(s*0.13,0.0,0.43),0.039,alloy)
            pipe(Vec(s*0.1,-0.5,0.69),Vec(s*0.1,0.41,0.92),0.046,paint)
            pipe(Vec(s*0.1,0.4,1.01),Vec(s*0.41,0.22,1.11),0.025,alloy)
            pipe(Vec(s*0.41,0.22,1.11),Vec(s*0.45,0.25,1.26),0.011,alloy)
            pipe(Vec(s*0.45,0.26,1.26),Vec(s*0.45,0.22,1.26),0.062,tyre)
            pipe(Vec(s*0.18,0.02,0.31),Vec(s*0.216,-0.92,if(cruiser)0.35 else 0.58),0.059,alloy)
        }
        body(0.02,0.5,0.20,0.3,0.22,0x525967)
        body(0.14,0.88,0.23,0.32,0.16,paint)
        body(-0.46,if(cruiser)0.72 else 0.80,0.19,0.39,0.085,0x3d4144)
        body(-0.75,if(cruiser)0.69 else 0.77,0.18,0.24,0.085,paint)
        body(-0.96,if(cruiser)0.69 else 0.77,0.12,0.04,0.04,0xff3037)
        // Panniers, screen, fairings and top box distinguish the silhouettes from above.
        when(mode){
            3,4 -> {
                for(s in listOf(-1.0,1.0)){
                    val x=s*.33
                    pipe(Vec(x,-.9,.57),Vec(x,-.42,.57),.15,if(mode==3)alloy else paint)
                    pipe(Vec(x,-.9,.58),Vec(x,-.92,.58),.069,0xea3927)
                }
                body(.52,1.16,.32,.105,if(mode==3).26 else .21,0x7593a5)
                if(mode==4)body(-.90,1.01,.36,.28,.21,paint)
                else pipe(Vec(0.0,.58,.81),Vec(0.0,1.08,.78),.082,paint)
            }
            5 -> {
                body(.42,.73,.33,.38,.32,paint)
                body(.53,1.08,.24,.20,.15,0x647f96)
                body(-.72,.88,.16,.27,.09,paint)
            }
        }
        body(0.54,0.96,0.154,0.14,0.13,0xe0f8ff)
    }
    fun draw(c:Canvas,x:Float,y:Float,scale:Float,yaw:Double) {
        val sun=Vec(-0.45,-0.5,0.74)
        val pen=Paint(Paint.ANTI_ALIAS_FLAG)
        val path=Path()
        fun rotate(v:Vec)=Vec(v.x*cos(yaw)+v.y*sin(yaw),v.y*cos(yaw)-v.x*sin(yaw),v.z)
        fun depth(v:Vec)=v.z*0.69-v.y*0.72
        for(f in mesh.sortedBy { depth(rotate(it.a+it.b+it.c)) }) {
            val a=rotate(f.a)
            val b=rotate(f.b)
            val d=rotate(f.c)
            val light=0.53+0.47*abs((b-a).cross(d-a).unit().dot(sun))
            fun shade(shift:Int)=(((f.paint shr shift) and 255)*light).toInt()
            pen.color=Color.rgb(shade(16),shade(8),shade(0))
            fun px(p:Vec)=x+scale*p.x.toFloat()
            fun py(p:Vec)=y-scale*(0.69*p.y+0.72*p.z).toFloat()
            path.rewind();path.moveTo(px(a),py(a));path.lineTo(px(b),py(b));path.lineTo(px(d),py(d));path.close()
            c.drawPath(path,pen)
        }
    }
}
