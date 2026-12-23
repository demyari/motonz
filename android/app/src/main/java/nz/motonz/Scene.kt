package nz.motonz

import android.graphics.*
import kotlin.math.*

class Scene(private val route:Route,private val density:Float) {
    private val path=Path()
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeJoin=Paint.Join.ROUND;strokeCap=Paint.Cap.ROUND}
    private var marker:Pair<Int,Bitmap>?=null
    fun render(width:Int,height:Int,d:Double,mode:Int):Bitmap {
        val map=Maps.atlas
        val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.RGB_565)
        val c=Canvas(bitmap)
        c.drawColor(0xff121f28.toInt())
        val origin=route.geo(d)
        val tilt=mode!=0
        val a=route.point(d-8)
        val b=route.point(d+22)
        val angle=atan2(b.x-a.x,a.y-b.y)
        val sin=sin(angle)
        val cos=cos(angle)
        val scale=min(width,height)/450.0
        val cx=width*0.5
        val cy=height*0.71
        fun project(p:Point,z:Double=0.0):Point {
            val f=p.x*sin-p.y*cos
            val zoom=scale/(if(tilt)max(0.55,1+f/900) else 1.0)
            return Point(cx+(p.x*cos+p.y*sin)*zoom,cy-(f*(if(tilt)0.78 else 1.0)+z*0.7)*zoom)
        }
        fun poly(ps:List<Point>,color:Int,stroke:Float=0f) {
            path.rewind()
            for((i,p) in ps.withIndex())if(i==0)path.moveTo(p.x.toFloat(),p.y.toFloat())else path.lineTo(p.x.toFloat(),p.y.toFloat())
            pen.color=color
            pen.strokeWidth=stroke
            pen.style=if(stroke==0f)Paint.Style.FILL else Paint.Style.STROKE
            if(stroke==0f)path.close()
            c.drawPath(path,pen)
        }
        val first=route.metres.binarySearch(d-1100).let { if(it<0)max(0,-it-2) else it }
        val line=mutableListOf<Point>()
        for(i in first..route.points.lastIndex){
            val p=route.points[i].geo(route.origin).relativeTo(origin)
            line.add(project(p))
            if(route.metres[i]>d+2000)break
        }
        // Leave room for the complete label, including its halo and the route casing.
        pen.textSize=12*density
        fun readable(name:String,p:Point):Boolean {
            val half=pen.measureText(name)/2+9*density
            if(p.x<half || p.x>width-half)return false
            for(i in 1..line.lastIndex) {
                val a=line[i-1]
                val b=line[i]
                if(max(a.x,b.x)>=p.x-half && min(a.x,b.x)<=p.x+half &&
                    max(a.y,b.y)>=p.y-19*density && min(a.y,b.y)<=p.y+9*density)return false
            }
            return true
        }
        if(map!=null){
            if(tilt) {
                // Coarse elevation mesh for relief only. Keep the guidance overlay legible.
                val h=Array(17){i->DoubleArray(17){j->map.elevation(Point((i-8)*110.0,(j-8)*110.0).geo(origin)) ?: 0.0}}
                fun corner(i:Int,j:Int)=project(Point((i-8)*110.0,(j-8)*110.0),(h[i][j]-h[8][8]).coerceIn(-120.0,120.0)*0.35)
                for(i in 0..15)for(j in 0..15){
                    val shade=((h[i][j]-h[i+1][j+1])*0.24).toInt().coerceIn(-11,23)
                    poly(listOf(corner(i,j),corner(i+1,j),corner(i+1,j+1),corner(i,j+1)),Color.rgb(19+shade,39+shade,44+shade))
                }
            }
            val cells=origin.tiles(770.0).map {map.cell(it,true)}
            if(tilt)for(cell in cells)for(roof in cell.buildings) {
                val p=roof.corners.first().relativeTo(origin)
                if(abs(p.x)>450 || abs(p.y)>450)continue
                val base=roof.corners.map {it.relativeTo(origin)}
                val level=if(roof.height==0)5 else roof.height
                val top=base.map {project(it,level.toDouble())}
                val bottom=base.map {project(it)}
                for(i in 1..top.lastIndex)poly(listOf(bottom[i-1],bottom[i],top[i],top[i-1]),0xff2d424b.toInt())
                poly(top,0xff40565e.toInt())
            }
            val names=mutableSetOf<String>()
            val labels=ArrayList<Pair<String,Point>>()
            for(cell in cells)for(r in cell.roads) {
                val ps=r.points.map { project(it.relativeTo(origin)) }
                poly(ps,if(r.kind<=4)0xff71858c.toInt() else 0xff51616d.toInt(),density*(if(r.kind<=4)4f else 2f))
                val mid=ps[ps.size/2]
                if(labels.size<4 && r.name.length in 3..26 && mid.x in width*.19..width*.81 && mid.y in height*.14..height*.85 &&
                    abs(mid.y-cy)>40*density && labels.all { abs(it.second.y-mid.y)>24*density } && r.name !in names && readable(r.name,mid) && names.add(r.name))labels.add(r.name to mid)
            }
            pen.textAlign=Paint.Align.CENTER;pen.textSize=12*density
            for((name,p) in labels){
                pen.color=Color.BLACK;pen.style=Paint.Style.STROKE;pen.strokeWidth=3*density
                c.drawText(name,p.x.toFloat(),p.y.toFloat(),pen)
                pen.color=Color.WHITE;pen.style=Paint.Style.FILL
                c.drawText(name,p.x.toFloat(),p.y.toFloat(),pen)
            }
        }
        poly(line,0xff102223.toInt(),density*10)
        poly(line,0xffb8fc55.toInt(),density*5)
        pen.style=Paint.Style.FILL
        pen.color=0xff061015.toInt()
        val x=cx.toFloat();val y=cy.toFloat()
        c.drawCircle(x,y,density*23,pen)
        if(tilt) {
            val icon=marker?.takeIf { it.first==mode }?.second ?: run {
                val side=ceil(68*density).toInt()
                val image=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888)
                Motorcycle(mode).draw(Canvas(image),side/2f,side/2f+10*density,29*density,0.20)
                marker=mode to image
                image
            }
            c.drawBitmap(icon,x-icon.width/2f,y-icon.height/2f,null)
        } else poly(listOf(Point(cx,cy-15*density),Point(cx-11*density,cy+12*density),Point(cx,cy+7*density),Point(cx+11*density,cy+12*density)),Color.WHITE)
        pen.textAlign=Paint.Align.LEFT;pen.textSize=density*10;pen.color=Color.WHITE
        pen.color=0xd0101f26.toInt()
        c.drawRect(0f,height-20*density,width.toFloat(),height.toFloat(),pen)
        pen.color=Color.WHITE
        c.drawText("© OpenStreetMap contributors  ·  Mapzen",8*density,height-6*density,pen)
        return bitmap
    }
}
