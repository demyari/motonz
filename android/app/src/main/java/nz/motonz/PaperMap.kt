package nz.motonz

import android.content.Context
import android.graphics.*
import android.view.*
import java.io.DataInputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.*

private data class MapLabel(val priority:Int,val name:String,val g:Geo)
private data class Camera(val centre:Geo,val scale:Double,val w:Int,val h:Int,val density:Float,val header:Int) {
    fun pos(g:Geo):Point {
        val p=g.relativeTo(centre)
        return Point(w*.5+p.x*scale,h*.5+p.y*scale)
    }
    fun geo(x:Float,y:Float)=Point((x-w*.5)/scale,(y-h*.5)/scale).geo(centre)
}
private class Region(val paths:Array<FloatArray>)
// Keep labels clear of the ride line, even when zooming into a junction.
private class RegionMask(w:Int,h:Int,val d:Float){
    private val region=android.graphics.Region()
    private val clip=android.graphics.Region(0,0,w,h)
    fun add(path:Path){
        val buffer=Path()
        Paint().apply {style=Paint.Style.STROKE;strokeWidth=9*d;strokeJoin=Paint.Join.ROUND}.getFillPath(path,buffer)
        region.setPath(buffer,clip)
    }
    fun crosses(a:RectF):Boolean {
        if(region.isEmpty)return false
        return android.graphics.Region(region).op(a.left.toInt(),a.top.toInt(),a.right.toInt(),a.bottom.toInt(),android.graphics.Region.Op.INTERSECT)
    }
}
private class MapPainter {
    private val cache=object:LinkedHashMap<String,Region>(12,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Region>?)=size>12
    }
    private var labels:List<MapLabel>?=null
    private fun region(map:Atlas,key:String)=cache.getOrPut(key){
        val bytes=map.data(key)?.use{it.readBytes()} ?: return@getOrPut Region(Array(8){FloatArray(0)})
        val counts=IntArray(8)
        fun scan(data:Array<FloatArray>?) {
            val s=DataInputStream(bytes.inputStream())
            while(s.available()>0) {
                val kind=s.readUnsignedByte()
                val n=s.readInt()
                val offset=counts[kind]
                counts[kind]+=1+2*n
                if(data==null){s.skipBytes(n*8);continue}
                val path=data[kind]
                path[offset]=n.toFloat()
                for(i in 1..2*n)path[offset+i]=s.readInt().toFloat()
            }
        }
        scan(null)
        val paths=Array(8){FloatArray(counts[it])}
        counts.fill(0);scan(paths)
        Region(paths)
    }
    fun draw(cam:Camera,route:Route?,focus:Geo?,gps:Geo?,cancel:()->Boolean):Bitmap? {
        val map=Maps.atlas ?: return null
        val (centre,scale,w,h,d)=cam
        val bm=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val c=Canvas(bm)
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
        c.drawColor(0xffa7d9e5.toInt())
        val a=cam.geo(0f,h.toFloat());val b=cam.geo(w.toFloat(),0f)
        val paths=Array(8){Path()}
        val sx=scale*1.11195*cos(Math.toRadians(centre.lat))
        val sy=scale*1.11195
        val west=centre.lon*1e5
        val north=centre.lat*1e5
        val tiles=(floor(a.lon*4).toInt()..floor(b.lon*4).toInt()).flatMap {x->
            (floor(a.lat*4).toInt()..floor(b.lat*4).toInt()).map { y->"view/${x}_$y" }
        }
        for(key in tiles){
            if(cancel())return null
            val data=region(map,key).paths
            for(k in 1..7){
                if(k==7 && scale<.003*d || k==6 && scale<.0009*d)continue
                val buf=data[k];var j=0
                val path=paths[k]
                while(j<buf.size) {
                    val n=buf[j++].toInt()
                    for(i in 0 until n){
                        val x=(w*.5+(buf[j++]-west)*sx).toFloat()
                        val y=(h*.5+(north-buf[j++])*sy).toFloat()
                        if(i==0)path.moveTo(x,y) else path.lineTo(x,y)
                    }
                    if(k<=3)path.close()
                }
            }
        }
        fun drawPath(path:Path,col:Long,stroke:Float=0f){
            p.style=if(stroke==0f)Paint.Style.FILL else Paint.Style.STROKE
            p.color=col.toInt();p.strokeWidth=stroke*d;c.drawPath(path,p)
        }
        drawPath(paths[1],0xffe8eadc)
        drawPath(paths[1],0xffe8eadc,1f)
        drawPath(paths[3],0xffbad9b7)
        drawPath(paths[2],0xffa7d9e5)
        drawPath(paths[4],0xff94cada,1.3f)
        val streetNames=linkedMapOf<String,Point>()
        if(scale>.035*d) {
            for(key in centre.tiles(hypot(w.toDouble(),h.toDouble())/scale*.53)){
                if(cancel())return null
                for(road in map.cell(key).roads){
                    if(road.name.length in 4..26 && road.length>55 && road.name !in streetNames){
                        val pos=cam.pos(road.points[road.points.size/2])
                        if(pos.x in w*.15..w*.85 && pos.y in h*.1..h*.89)streetNames[road.name]=pos
                    }
                    if(road.kind<10)continue
                    val path=paths[7]
                    for((i,g) in road.points.withIndex()){
                        val q=cam.pos(g)
                        if(i==0)path.moveTo(q.x.toFloat(),q.y.toFloat())else path.lineTo(q.x.toFloat(),q.y.toFloat())
                    }
                }
            }
        }
        val z=(scale/d/.012).toFloat().coerceIn(.55f,2.6f)
        for(k in 7 downTo 5){
            val stroke=(if(k==5)2.6f else if(k==6)1.9f else 1.1f)*z
            drawPath(paths[k],if(k==5)0xffdda870 else 0xffcbcbbd,stroke+1.1f)
            drawPath(paths[k],if(k==5)0xffffd593 else 0xfffffef9,stroke)
        }
        val anchors=ArrayList<RectF>()
        val overlay=cam.header
        if(overlay>0) {
            anchors.add(RectF(0f,0f,w.toFloat(),overlay+6*d))
            anchors.add(RectF(w-60*d,h-170*d,w.toFloat(),h.toFloat()))
            anchors.add(RectF(0f,h-27*d,148*d,h.toFloat()))
        }
        fun mark(q:Point,finish:Boolean){
            val x=q.x.toFloat();val y=q.y.toFloat()
            p.style=Paint.Style.FILL
            p.color=0x26172527;c.drawCircle(x,y+d*2,12*d,p)
            p.color=Color.WHITE;c.drawCircle(x,y,11*d,p)
            p.color=0xff192632.toInt();c.drawCircle(x,y,9*d,p)
            p.color=Color.WHITE
            if(!finish)c.drawCircle(x,y,4*d,p)
            else for(i in 0..3)for(j in 0..3)if((i+j)%2==0)c.drawRect(x+(i-2)*2.65f*d,y+(j-2)*2.65f*d,x+(i-1)*2.65f*d,y+(j-1)*2.65f*d,p)
            anchors.add(RectF(x-13*d,y-13*d,x+13*d,y+13*d))
        }
        val path=Path()
        val corridor=RegionMask(w,h,d)
        if(route!=null) {
            for(i in route.points.indices){
                val q=cam.pos(route.points[i].geo(route.origin))
                if(i==0)path.moveTo(q.x.toFloat(),q.y.toFloat())else path.lineTo(q.x.toFloat(),q.y.toFloat())
            }
            drawPath(path,0xbfffffff,8.2f);drawPath(path,0xffbd3a19,5.6f);drawPath(path,0xffff592f,3.9f)
            corridor.add(path)
            for(stage in route.stages.dropLast(1)){
                val q=cam.pos(stage.stop.geo);p.style=Paint.Style.FILL
                p.color=0xffb83b1e.toInt();c.drawCircle(q.x.toFloat(),q.y.toFloat(),5*d,p)
                p.color=Color.WHITE;c.drawCircle(q.x.toFloat(),q.y.toFloat(),3.2f*d,p)
            }
            mark(cam.pos(route.origin),false);mark(cam.pos(route.end),true)
        }
        if(focus!=null){
            val q=cam.pos(focus);val x=q.x.toFloat();val y=q.y.toFloat()-14*d
            p.style=Paint.Style.FILL
            p.color=0xfffa5025.toInt()
            c.drawCircle(x,y,13*d,p)
            val tip=Path().apply{moveTo(x-10*d,y+8*d);lineTo(x,y+22*d);lineTo(x+10*d,y+8*d);close()}
            c.drawPath(tip,p);p.color=Color.WHITE;c.drawCircle(x,y,5*d,p)
            anchors.add(RectF(x-12*d,y-15*d,x+12*d,y+22*d))
        }
        if(gps!=null){
            val t=cam.pos(gps)
            p.style=Paint.Style.FILL
            for((col,r) in listOf(0x303681fb to 19f,Color.WHITE to 9f,0xff2375ee.toInt() to 6f)){
                p.color=col;c.drawCircle(t.x.toFloat(),t.y.toFloat(),d*r,p)
            }
        }
        val names=labels ?: map.data("labels")!!.bufferedReader().useLines { rows ->
            rows.map { val r=it.split('\t'); MapLabel(r[0].toInt(),r[1],Geo(r[2].toDouble()/1e6,r[3].toDouble()/1e6)) }.toList()
        }.also{labels=it}
        p.textAlign=Paint.Align.CENTER
        val subset=names.filter { it.g.lat in a.lat..b.lat && it.g.lon in a.lon..b.lon }.sortedBy {l->
            if(route!=null && min(l.g.distance(route.end),l.g.distance(route.origin))<350) -1 else l.priority }
        val labelsOnScreen=mutableSetOf<String>()
        for(l in subset){
            if(l.name in labelsOnScreen || l.name.length>27)continue
            if(scale<.002*d && l.priority>1)continue
            val t=cam.pos(l.g)
            val x=t.x.toFloat();val y=t.y.toFloat()
            val important=l.priority<=1 || route!=null && min(l.g.distance(route.end),l.g.distance(route.origin))<350
            p.typeface=Typeface.create(if(important)"sans-serif-medium" else "sans-serif",if(important)Typeface.BOLD else Typeface.NORMAL)
            p.textSize=d*(if(important)13.5f else 11.4f)
            val half=p.measureText(l.name)*.5f
            if(x<half && !important || x>w-half && !important)continue
            val positions=if(important)listOf(0f to 4f,0f to 30f,0f to -21f,(-half-17*d) to 4f,(half+17*d) to 4f)
                else listOf(0f to 4f,(-half-9*d) to 4f,(half+9*d) to 4f)
            for((dx,off) in positions){
                val yy=y+d*off
                val xx=(x+dx).coerceIn(min(half+4*d,w*.5f),max(w-half-4*d,w*.5f))
                val area=RectF(xx-half-7*d,yy-14*d,xx+half+7*d,yy+6*d)
                if(area.top<0 || area.bottom>h || corridor.crosses(area) || anchors.any {RectF.intersects(it,area)})continue
                p.style=Paint.Style.STROKE;p.strokeWidth=3*d;p.color=0xeafffff7.toInt()
                c.drawText(l.name,xx,yy,p)
                p.style=Paint.Style.FILL;p.color=if(important)0xff202f31.toInt() else 0xff53615f.toInt()
                c.drawText(l.name,xx,yy,p)
                labelsOnScreen.add(l.name)
                anchors.add(RectF(area.left-14*d,area.top-13*d,area.right+14*d,area.bottom+13*d))
                break
            }
        }
        p.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        p.textSize=10.5f*d
        for((name,pos) in streetNames){
            val x=pos.x.toFloat();val y=pos.y.toFloat()
            val half=p.measureText(name)*.5f
            val area=RectF(x-half-10*d,y-16*d,x+half+10*d,y+12*d)
            if(area.left<0 || area.right>w || corridor.crosses(area) || anchors.any { RectF.intersects(it,area) })continue
            p.style=Paint.Style.STROKE;p.strokeWidth=3*d;p.color=Color.WHITE
            c.drawText(name,x,y,p)
            p.style=Paint.Style.FILL;p.color=0xff666c65.toInt()
            c.drawText(name,x,y,p)
            anchors.add(area)
        }
        return bm
    }
}

class PaperMap(context:Context):View(context) {
    private val d=resources.displayMetrics.density
    private val painter=MapPainter()
    var centre=Geo(-37.07,175.05)
        private set
    private var scale=.009*d
    private var route:Route?=null
    private var focus:Geo?=null
    var cursor:Geo?=null
        set(g){field=g;invalidate()}
    private val pointer=Paint(Paint.ANTI_ALIAS_FLAG)

    private var gps:Geo?=null
    private var frame:Pair<Camera,Bitmap>?=null
    private val ticket=AtomicInteger()
    private var fit=true
    var topSpace=0
    var choose:((Geo)->Unit)?=null
    var changed:()->Unit={}
    companion object {private val worker=Executors.newSingleThreadExecutor()}
    private fun camera()=Camera(centre,scale,width,height,d,topSpace)
    fun show(r:Route?,g:Geo?=null,keepCamera:Boolean=false){
        route=r;focus=g;fit=!keepCamera
        reframe()
    }
    fun reference():Geo=camera().geo(width/2f,(height+topSpace)/2f)
    fun located(g:Geo?,move:Boolean=false){
        if(!move && gps?.let { old->g?.distance(old)?.let{it<8} }==true)return
        gps=g
        if(move && g!=null){scale=.08*d;centre=Point(0.0,-topSpace/2/scale).geo(g);fit=false}
        refresh()
    }
    fun reframe(){
        if(width==0 || height==0)return
        val r=route
        if(fit && r!=null){
            val l=r.points.minOf{it.x};val t=r.points.minOf{it.y}
            val w=r.points.maxOf{it.x}-l;val h=r.points.maxOf{it.y}-t
            scale=min(width*.74/max(10.0,w),max(50.0,(height-topSpace)*.72)/max(10.0,h)).coerceIn(.0009*d,.8*d)
            centre=Point(l+w/2,t+h/2-topSpace/2/scale).geo(r.origin)
        }else if(fit && focus!=null){
            scale=.060*d;centre=Point(0.0,-topSpace/2/scale).geo(focus!!)
        }
        refresh()
    }
    private val task=Runnable {
        if(width<1 || height<1 || !isAttachedToWindow)return@Runnable
        val serial=ticket.get();val cam=camera();val line=route;val pin=focus;val here=gps
        worker.execute {
            if(ticket.get()!=serial)return@execute
            val bm=runCatching{painter.draw(cam,line,pin,here){serial!=ticket.get()}}.getOrNull() ?: return@execute
            post { if(serial==ticket.get() && isAttachedToWindow){frame=cam to bm;invalidate()} }
        }
    }
    fun refresh(){
        ticket.incrementAndGet();removeCallbacks(task);postDelayed(task,38);invalidate()
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){reframe()}
    override fun onAttachedToWindow(){super.onAttachedToWindow();reframe()}
    override fun onDetachedFromWindow(){ticket.incrementAndGet();removeCallbacks(task);frame=null;super.onDetachedFromWindow()}
    override fun onDraw(c:Canvas){
        c.drawColor(0xffe8eadc.toInt())
        frame?.let { (old,bm)->
            val z=(scale/old.scale).toFloat()
            val pos=camera().pos(old.centre)
            c.save();c.translate(pos.x.toFloat(),pos.y.toFloat());c.scale(z,z)
            c.drawBitmap(bm,-bm.width/2f,-bm.height/2f,null);c.restore()
        }
        cursor?.let {
            val pt=camera().pos(it)
            val x=pt.x.toFloat();val y=pt.y.toFloat()
            pointer.color=ink;c.drawCircle(x,y,10*d,pointer)
            pointer.color=Color.WHITE;c.drawCircle(x,y,7*d,pointer)
            pointer.color=fire;c.drawCircle(x,y,4*d,pointer)
        }
    }
    fun zoom(z:Double,x:Float=width/2f,y:Float=height/2f){
        val at=camera().geo(x,y)
        scale=(scale*z).coerceIn(max(.0008*d,width/230000.0),1.5*d)
        shift(Point((width*.5-x)/scale,(height*.5-y)/scale).geo(at))
    }
    private fun shift(g:Geo){
        centre=Geo(g.lat.coerceIn(-47.6,-34.0),g.lon.coerceIn(166.0,179.0))
        fit=false;changed();refresh()
    }
    private val pinch=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(s:ScaleGestureDetector):Boolean {zoom(s.scaleFactor.toDouble(),s.focusX,s.focusY);return true}
    })
    private val gesture=GestureDetector(context,object:GestureDetector.SimpleOnGestureListener(){
        override fun onDown(e:MotionEvent)=true
        override fun onScroll(a:MotionEvent?,b:MotionEvent,x:Float,y:Float):Boolean {
            if(!pinch.isInProgress)shift(Point(x/scale,y/scale).geo(centre))
            return true
        }
        override fun onLongPress(e:MotionEvent){if(!pinch.isInProgress)choose?.invoke(camera().geo(e.x,e.y))}
        override fun onDoubleTap(e:MotionEvent):Boolean {zoom(2.0,e.x,e.y);return true}
    })
    override fun onTouchEvent(e:MotionEvent):Boolean {
        pinch.onTouchEvent(e);gesture.onTouchEvent(e);return true
    }
}
