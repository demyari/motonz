package nz.motonz

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

class FlatMap(context: Context, private val route: Route) : View(context) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val density = resources.displayMetrics.density
    private val lime = Color.rgb(184,252,85)
    var position: Double? = null
        set(value) { if(field!=value){field = value; redraw()} }
    var overview = true
        set(value) { if(field!=value){field = value; redraw()} }
    private val scene=Scene(route,density)
    private var frame:Bitmap?=null
    private var serial=0
    private var busy=false
    private var drawnAt=-100.0
    companion object { private val thread=java.util.concurrent.Executors.newSingleThreadExecutor() }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){ frame=null;redraw() }
    override fun onVisibilityChanged(changedView:View,visibility:Int) {
        super.onVisibilityChanged(changedView,visibility)
        if(isAttachedToWindow)redraw()
    }
    override fun onAttachedToWindow(){ super.onAttachedToWindow();redraw() }
    override fun onDetachedFromWindow(){serial++;frame=null;super.onDetachedFromWindow()}
    private fun redraw(){
        invalidate()
        val d=position
        if(d==null || overview || !isShown || width==0 || height==0){serial++;frame=null;return}
        if(frame!=null && abs(d-drawnAt)<3)return
        serial++
        if(busy)return
        val ticket=serial
        busy=true
        val w=width;val h=height
        thread.execute {
            val result=runCatching { scene.render(w,h,d) }.getOrNull()
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                busy=false
                if(isAttachedToWindow && width==w && height==h && position!=null && abs((position ?: d)-d)<80) {
                    frame=result;drawnAt=d;invalidate()
                }
                if(ticket!=serial && isAttachedToWindow)redraw()
            }
        }
    }
    private val west = route.points.minOf { it.x }
    private val east = route.points.maxOf { it.x }
    private val north = route.points.minOf { it.y }
    private val south = route.points.maxOf { it.y }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.rgb(16,31,38))
        if(!overview)frame?.let {canvas.drawBitmap(it,0f,0f,pen);return}
        val d = position ?: 0.0
        val rider = route.point(d)
        val centre = if (overview) Point((west+east)/2, (north+south)/2) else rider
        val scale = if (overview) min(width/(east-west+1),height/(south-north+1))*0.82
            else min(width,height)/650.0
        fun x(p: Point) = (width/2 + (p.x-centre.x)*scale).toFloat()
        fun y(p: Point) = (height/2 + (p.y-centre.y)*scale).toFloat()
        pen.style = Paint.Style.STROKE
        pen.color = Color.rgb(29,48,56)
        pen.strokeWidth = density
        val cell = 42*density
        for (i in 1..(width/cell).toInt()) canvas.drawLine(cell*i,0f,cell*i,height.toFloat(),pen)
        for (i in 1..(height/cell).toInt()) canvas.drawLine(0f,cell*i,width.toFloat(),cell*i,pen)
        path.rewind()
        val from = if (overview) 0 else max(0,route.metres.binarySearch(d-2000).let { if(it<0) -it-2 else it })
        for (i in from..route.points.lastIndex) {
            val p = route.points[i]
            if (i == from) path.moveTo(x(p),y(p)) else path.lineTo(x(p),y(p))
            if (!overview && route.metres[i] > d+3000) break
        }
        pen.color = Color.rgb(52,87,88)
        pen.strokeWidth = density*11
        canvas.drawPath(path,pen)
        pen.color = lime
        pen.strokeWidth = density*5
        canvas.drawPath(path,pen)
        pen.style = Paint.Style.FILL
        pen.color = Color.WHITE
        val end = route.points.last()
        canvas.drawCircle(x(end),y(end),7*density,pen)
        if (position != null || overview) {
            canvas.drawCircle(x(rider),y(rider),10*density,pen)
            pen.color = Color.rgb(10,18,24)
            canvas.drawCircle(x(rider),y(rider),6*density,pen)
        }
        if(overview)for(s in route.stages.dropLast(1)){
            val p=route.point(s.end)
            pen.color=if(s.stop.grade==0)Color.WHITE else Color.rgb(254,180,67)
            canvas.drawCircle(x(p),y(p),5*density,pen)
        }
        pen.color = Color.LTGRAY
        pen.textSize = density*12
        canvas.drawText("N ↑",14*density,24*density,pen)
        canvas.drawText("© OpenStreetMap contributors  ·  Valhalla",12*density,height-10*density,pen)
    }
}
