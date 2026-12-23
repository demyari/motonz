package nz.motonz

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.view.*
import android.widget.*
import android.text.TextUtils
import kotlin.math.*

val ink=0xff17212b.toInt()
val steel=0xff596979.toInt()
val fire=0xffef461c.toInt()
val fog=0xfff1f4f5.toInt()
val paper=0xfffefefe.toInt()
val lineColor=0xffe5e9eb.toInt()
fun Context.u(i:Int)=(i*resources.displayMetrics.density).roundToInt()
fun Context.surface(color:Int,r:Int=16,border:Int=0)=GradientDrawable().apply {
    setColor(color);cornerRadius=u(r).toFloat()
    if(border!=0)setStroke(u(1),border)
}
fun View.tap(fn:()->Unit){
    if(background==null)background=context.surface(Color.TRANSPARENT)
    background=RippleDrawable(ColorStateList.valueOf(0x28242f39),background,context.surface(Color.WHITE,14))
    setOnClickListener{fn()}
}
fun Context.type(value:String,sp:Int=15,tone:Int=ink,bold:Boolean=false)=TextView(this).apply {
    text=value;textSize=sp.toFloat();setTextColor(tone);includeFontPadding=false
    typeface=Typeface.create(if(bold)"sans-serif-medium" else "sans-serif",if(bold && sp>=21)Typeface.BOLD else Typeface.NORMAL)
    if(sp>=20)letterSpacing=-.035f
}
fun TextView.clipText()=apply {setSingleLine();ellipsize=TextUtils.TruncateAt.END}
fun Context.stack(horizontal:Boolean=false)=LinearLayout(this).apply{
    orientation=if(horizontal)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
    if(horizontal)gravity=Gravity.CENTER_VERTICAL
}
fun View.pad(x:Int,y:Int=x){setPadding(context.u(x),context.u(y),context.u(x),context.u(y))}
fun LinearLayout.put(v:View,w:Int=-1,h:Int=-2,weight:Float=0f,top:Int=0,left:Int=0){
    addView(v,LinearLayout.LayoutParams(if(w>0)context.u(w)else w,if(h>0)context.u(h)else h,weight).apply {
        topMargin=context.u(top);leftMargin=context.u(left)
    })
}
fun FrameLayout.layer(v:View,gravity:Int,w:Int=-1,h:Int=-2,x:Int=0,y:Int=0){
    addView(v,FrameLayout.LayoutParams(if(w>0)context.u(w)else w,if(h>0)context.u(h)else h,gravity).apply{
        if(gravity and Gravity.HORIZONTAL_GRAVITY_MASK==Gravity.RIGHT)rightMargin=context.u(x) else leftMargin=context.u(x)
        if(gravity and Gravity.VERTICAL_GRAVITY_MASK==Gravity.BOTTOM)bottomMargin=context.u(y)else topMargin=context.u(y)
    })
}
fun LinearLayout.space(n:Int)=put(Space(context),n,n)
fun Context.symbol(key:String,tint:Int=ink,sz:Int=21)=Symbol(this,key,tint,sz)
class Symbol(ctx:Context,val key:String,val tint:Int,val sz:Int):View(ctx){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=tint;strokeWidth=1.85f;style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private val path=Path()
    override fun onDraw(c:Canvas){
        val size=min(context.u(sz),min(width,height)).toFloat()
        c.save();c.translate((width-size)/2,(height-size)/2);c.scale(size/24,size/24)
        fun lines(vararg coords:Int){path.rewind();path.moveTo(coords[0].toFloat(),coords[1].toFloat());for(i in 2 until coords.size step 2)path.lineTo(coords[i].toFloat(),coords[i+1].toFloat());c.drawPath(path,p)}
        fun circle(x:Int,y:Int,r:Int){c.drawCircle(x.toFloat(),y.toFloat(),r.toFloat(),p)}
        fun box(l:Int,t:Int,r:Int,b:Int){c.drawRoundRect(l.toFloat(),t.toFloat(),r.toFloat(),b.toFloat(),2f,2f,p)}
        fun bend(){path.rewind();path.moveTo(5f,20f);path.cubicTo(2f,9f,23f,18f,18f,4f);c.drawPath(path,p)}
        when(key){
            "search"->{circle(10,10,7);lines(15,15,21,21)}
            "pin"->{path.rewind();path.moveTo(12f,22f);path.cubicTo(-13f,-4f,37f,-4f,12f,22f);c.drawPath(path,p);circle(12,10,3)}
            "saved"->lines(5,21,5,3,19,3,19,21,12,16,5,21)
            "map"->lines(2,6,9,3,15,6,22,3,22,18,15,21,9,18,2,21,2,6).also{lines(9,3,9,18);lines(15,6,15,21)}
            "plan"->{circle(5,18,3);circle(19,6,3);path.rewind();path.moveTo(8f,18f);path.lineTo(17f,18f);path.cubicTo(23f,18f,23f,12f,17f,12f);path.lineTo(7f,12f);path.cubicTo(1f,12f,1f,6f,7f,6f);path.lineTo(16f,6f);c.drawPath(path,p)}
            "bike"->{circle(5,16,4);circle(19,16,4);lines(5,16,10,9,15,9,19,16);lines(3,9,7,10,11,16,13,16,15,9,14,5,18,5)}
            "loop"->{lines(13,2,17,6,13,10);lines(11,14,7,18,11,22);path.rewind();path.moveTo(17f,6f);path.lineTo(8f,6f);path.quadTo(2f,6f,3f,14f);path.moveTo(7f,18f);path.lineTo(16f,18f);path.quadTo(22f,18f,21f,10f);c.drawPath(path,p)}
            "filters"->{lines(3,7,12,7);lines(18,7,21,7);circle(15,7,3);lines(3,17,6,17);circle(9,17,3);lines(12,17,21,17)}
            "fuel"->{box(4,3,15,21);lines(4,10,15,10);lines(2,21,17,21);lines(15,13,17,13,17,18,21,18,21,8,18,5)}
            "cafe"->{box(3,8,17,18);lines(17,9,21,9,21,13,17,14);lines(2,21,19,21);lines(7,3,7,5);lines(12,3,12,5)}
            "viewpoint"->{lines(1,20,9,6,17,20,1,20);lines(13,13,16,9,23,20,17,20);circle(18,4,2)}
            "gps"->{circle(12,12,8);circle(12,12,3);lines(12,1,12,4);lines(12,20,12,23);lines(1,12,4,12);lines(20,12,23,12)}
            "home"->lines(2,11,12,3,22,11,20,11,20,21,15,21,15,14,9,14,9,21,4,21,4,11,2,11)
            "clock"->{circle(12,12,9);lines(12,7,12,12,16,14)}
            "back"->{lines(20,12,4,12);lines(11,5,4,12,11,19)}
            "arrow"->{lines(4,12,20,12);lines(13,5,20,12,13,19)}
            "forward"->lines(9,5,16,12,9,19)
            "prev"->lines(15,5,8,12,15,19)
            "plus"->{lines(4,12,20,12);lines(12,4,12,20)}
            "minus"->lines(4,12,20,12)
            "close"->{lines(6,6,18,18);lines(18,6,6,18)}
            "check"->lines(4,12,10,18,20,6)
            "direct"->lines(4,18,20,6)
            "scenic"->bend()
            "twisty"->{path.rewind();path.moveTo(4f,20f);path.cubicTo(33f,17f,-9f,8f,20f,4f);c.drawPath(path,p)}
            "technical"->lines(3,19,12,19,7,13,17,12,11,6,21,5)
            "play"->{p.style=Paint.Style.FILL;lines(6,3,21,12,6,21,6,3);p.style=Paint.Style.STROKE}
            else->circle(12,12,7)
        }
        c.restore()
    }
}
fun Context.dot(icon:String,desc:String,fill:Int=paper,tint:Int=ink,size:Int=21,fn:()->Unit)=symbol(icon,tint,size).apply{
    contentDescription=desc;background=surface(fill,40);tap(fn)
}
fun Context.pill(text:String,icon:String,fill:Int=paper,color:Int=ink,fn:()->Unit)=stack(true).apply{
    gravity=Gravity.CENTER;pad(12,0);background=surface(fill,28)
    put(symbol(icon,color,18),19,20);put(type(text,14,color,true).clipText(),-2,-2,left=6)
    contentDescription=text;tap(fn)
}
fun Context.cta(text:String,icon:String="arrow",shade:Int=ink,fn:()->Unit)=stack(true).apply {
    background=surface(shade,17);gravity=Gravity.CENTER;minimumHeight=u(52);pad(13,8)
    put(type(text,16,Color.WHITE,true).clipText(),-2,-2)
    put(symbol(icon,Color.WHITE,20),21,22,left=10);contentDescription=text;tap(fn)
}
