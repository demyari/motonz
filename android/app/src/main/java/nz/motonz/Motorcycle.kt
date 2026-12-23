package nz.motonz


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
data class Face(val a:Vec,val b:Vec,val c:Vec,val paint:Int,val joint:Int=0)
class Motorcycle(val mode:Int) {
    private val cruiser=mode==2
    private var joint=0
    val axle=if(cruiser)0.87 else 0.71
    val head=Vec(0.0,if(mode==5).11 else -.08,if(mode==5)1.40 else if(cruiser)1.43 else 1.52)
    val mesh=ArrayList<Face>()
    private val alloy=0xc0cfd2
    private val tyre=0x242933
    private val paint=when(mode){2->0xff8535;3->0xf7c54a;4->0x61b7fc;5->0xff5656;else->0xb8fc55}
    private fun join(a:List<Vec>,b:List<Vec>,color:Int) {
        for(i in a.indices){
            val j=(i+1)%a.size
            mesh.add(Face(a[i],b[i],a[j],color,joint))
            mesh.add(Face(a[j],b[i],b[j],color,joint))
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
        val front=axle
        for(y in listOf(-0.72,front)){
            joint=if(y<0)1 else 2
            val width=if(y<0)0.112 else 0.074
            fun ring(t:Double)=List(18){i->
                val radius=0.256+0.073*cos(t)
                Vec(width*sin(t),y+radius*cos(i*PI/9),0.33+radius*sin(i*PI/9))
            }
            for(i in 0..7)join(ring(i*PI/4),ring((i+1)*PI/4),tyre)
            pipe(Vec(-.09,y,.33),Vec(.09,y,.33),.055,0x89979d)
            for(sign in listOf(-1.0,1.0)){
                val x=sign*width*.73
                for(i in 0..17) {
                    val a=i*PI/9
                    fun rim(t:Double)=Vec(x,y+.212*cos(t),.33+.212*sin(t))
                    pipe(rim(a),rim(a+PI/9),.011,paint)
                    if(y<0)pipe(Vec(0.0,y+.330*cos(a),.33+.330*sin(a)),
                        Vec(x,y+.305*cos(a+.13),.33+.305*sin(a+.13)),.006,0x444f56)
                }
            }
            for(i in 0..5)pipe(Vec(0.0,y,0.33),Vec(0.0,y+0.21*cos(i*PI/3),0.33+0.21*sin(i*PI/3)),0.018,alloy)
        }
        for(s in listOf(-1.0,1.0)){
            joint=3
            pipe(Vec(s*0.12,front,0.33),Vec(s*0.12,0.41,1.03),0.03,alloy)
            joint=0
            pipe(Vec(s*0.13,-0.72,0.33),Vec(s*0.13,0.0,0.43),0.039,alloy)
            pipe(Vec(s*0.1,-0.5,0.69),Vec(s*0.1,0.41,0.92),0.046,paint)
            pipe(Vec(s*0.1,0.4,1.01),Vec(s*0.41,0.22,1.11),0.025,alloy)
            pipe(Vec(s*0.41,0.22,1.11),Vec(s*0.45,0.25,1.26),0.011,alloy)
            pipe(Vec(s*0.45,0.26,1.26),Vec(s*0.45,0.22,1.26),0.062,tyre)
            val exhaust=if(cruiser)0.35 else 0.58
            pipe(Vec(.216*s,-.91,exhaust),Vec(.216*s,-.962,exhaust),.061,0x586572)
            pipe(Vec(.216*s,-.96,exhaust),Vec(.216*s,-.968,exhaust),.044,0x0c1017)
            pipe(Vec(.10*s,-.79,.70),Vec(.265*s,-.87,.70),.016,tyre)
            pipe(Vec(.265*s,-.87,.70),Vec(.265*s,-.914,.70),.031,0xffac32)
            pipe(Vec(s*0.18,0.02,0.31),Vec(s*0.216,-0.92,if(cruiser)0.35 else 0.58),0.059,alloy)
        }
        body(0.02,0.5,0.20,0.3,0.22,0x525967)
        body(0.14,0.88,0.23,0.32,0.16,paint)
        body(-0.46,if(cruiser)0.72 else 0.80,0.19,0.39,0.085,0x3d4144)
        body(-0.75,if(cruiser)0.69 else 0.77,0.18,0.24,0.085,paint)
        joint=5
        body(-0.96,if(cruiser)0.69 else 0.77,0.12,0.04,0.04,0xff3037)
        for(s in listOf(-1.0,1.0))pipe(Vec(.04*s,-1.00,.76),Vec(.161*s,-.955,.797),.022,0xff2435)
        joint=0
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
    
        // Rider. Hip, shoulders, elbows and knees use the same body frame as the saddle.
        val suit=0x202938
        val trim=0xd4e1ea
        val hip=if(cruiser).80 else .9
        val shoulderY=head.y-.035
        val shoulderZ=head.z-.24
        body(-.33,hip,.18,.19,.135,suit)
        pipe(Vec(0.0,-.31,hip),Vec(0.0,shoulderY,shoulderZ),.181,suit)
        body(shoulderY,shoulderZ,.232,.15,.114,suit)
        pipe(Vec(0.0,-.46,hip+.04),Vec(0.0,shoulderY-.16,shoulderZ+.05),.066,0x3d5060)
        for(s in listOf(-1.0,1.0)){
            val thigh=Vec(.144*s,-.32,hip)
            val knee=Vec(.233*s,if(cruiser).06 else .015,hip-.255)
            val ankle=Vec(.218*s,if(cruiser).13 else -.285,.344)
            pipe(thigh,knee,.101,0x273444)
            pipe(knee,ankle,.077,suit)
            pipe(ankle,ankle+Vec(0.0,.16,-.024),.066,0x121920)
            val shoulder=Vec(.202*s,shoulderY,shoulderZ)
            val elbow=Vec(.337*s,shoulderY-.035,shoulderZ-.218)
            val fist=Vec(.401*s,.217,1.11)
            pipe(shoulder,elbow,.083,suit)
            pipe(elbow,fist,.066,0x354555)
            pipe(fist,fist+Vec(0.0,.06,0.0),.06,0x151c27)
            pipe(shoulder+Vec(.01*s,0.0,.034),shoulder+(elbow-shoulder)*.37,.089,paint)
            pipe(Vec(.159*s,shoulderY-.13,shoulderZ+.01),Vec(.051*s,-.461,hip+.064),.025,paint)
            pipe(Vec(.219*s,shoulderY-.086,shoulderZ+.01),Vec(.064*s,shoulderY-.18,shoulderZ-.024),.019,trim)
            pipe(Vec(.116*s,-.96,.627),Vec(.116*s,-.94,.526),.014,0x151c27)
        }
        joint=4
        body(head.y,head.z,.157,.182,.169,0xe7eef4)
        body(head.y+.064,head.z+.004,.162,.148,.089,0x1c3b50)
        body(head.y+.124,head.z-.076,.134,.097,.061,suit)
        body(head.y-.006,head.z+.011,.051,.188,.167,paint)
        body(head.y-.157,head.z-.04,.104,.035,.04,suit)
    }
}
