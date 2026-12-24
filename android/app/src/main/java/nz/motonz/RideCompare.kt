package nz.motonz

import android.app.*
import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.*
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.*

private fun km(m:Double)=String.format(Locale.US,"%.1f km",m/1000)
private class TerrainStrip(ctx:Context,val select:(Double)->Unit):View(ctx){
    var data:RideProfile?=null
    var fraction=.0
        set(v){field=v;invalidate()}
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape=Path()
    private val u=resources.displayMetrics.density
    override fun onDraw(c:Canvas){
        val d=data ?: return
        val w=width.toFloat()
        val h=height.toFloat()
        val top=14*u
        val floor=h-16*u
        val values=d.heights.filterNotNull()
        val lo=values.minOrNull() ?: 0
        val span=max(25,(values.maxOrNull() ?: 0)-lo)
        val end=d.heights.lastIndex
        shape.rewind();shape.moveTo(0f,floor)
        for((i,v) in d.heights.withIndex()){
            val x=w*i/end
            val y=floor-((v ?: lo)-lo).toFloat()/span*(floor-top)
            shape.lineTo(x,y)
        }
        shape.lineTo(w,floor);shape.close()
        p.style=Paint.Style.FILL;p.color=0xff2d776f.toInt()
        c.drawPath(shape,p)
        p.color=0xff416467.toInt()
        for(i in 1..3)c.drawRect(w*i/4,5*u,w*i/4+1,floor,p)
        val pixels=(w/u/3).toInt().coerceAtLeast(1)
        for(i in 0 until pixels){
            var t=.0
            for(j in i*end/pixels..(i+1)*end/pixels)t=max(t,d.turns[j])
            p.color=when {t>.6->0xffff7148.toInt();t>.12->0xffffc269.toInt();else->0xff345059.toInt()}
            c.drawRect(w*i/pixels,h-12*u,w*(i+1)/pixels,h-4*u,p)
        }
        p.color=0xffffd896.toInt()
        for((at,_)in d.notes?.markers.orEmpty())c.drawCircle((w*at/d.route.length).toFloat(),7*u,3*u,p)
        val x=(w*fraction).toFloat().coerceIn(1f,w)
        p.color=Color.WHITE;p.strokeWidth=2*u
        c.drawLine(x,0f,x,h,p)
    }
    init {contentDescription="Distance along route. Drag to explore terrain and bends."}
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN)parent.requestDisallowInterceptTouchEvent(true)
        if(e.actionMasked!=MotionEvent.ACTION_CANCEL)select((e.x/max(1,width)).coerceIn(0f,1f).toDouble())
        if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL)parent.requestDisallowInterceptTouchEvent(false)
        return true
    }
}
fun MainActivity.compareRides(ride:Ride,choose:(Ride)->Unit,preview:(Route,Double)->Unit){
    val atlas=Maps.atlas ?: return Toast.makeText(this,"Wait for offline roads to load",Toast.LENGTH_SHORT).show()
    val dlg=Dialog(this,android.R.style.Theme_Material_Light_NoActionBar)
    val body=stack().apply{
        setBackgroundColor(paper)
        setOnApplyWindowInsetsListener{v,i->
            v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom);i
        }
    }
    val top=stack(true).apply{pad(12,5)}
    top.put(dot("back","Close comparison",fog){dlg.dismiss()},42,42)
    top.put(type("Compare rides",22,ink,true),0,-2,1f,left=12)
    val count=type("OFFLINE",11,steel,true)
    top.put(count,-2,-2)
    body.put(top)
    val content=stack()
    val scroll=ScrollView(this).apply{addView(content);isVerticalScrollBarEnabled=false}
    body.put(scroll,-1,0,1f)
    val map=PaperMap(this)
    map.show(ride.route)
    val mapFrame=FrameLayout(this)
    mapFrame.layer(map,Gravity.CENTER,-1,-1)
    mapFrame.layer(type("© OpenStreetMap contributors",10,ink).apply{pad(5,3);background=surface(paper,6)},Gravity.BOTTOM or Gravity.LEFT,-2,-2,8,6)
    content.put(mapFrame,h=196)
    val inner=stack().apply{pad(14,10)}
    content.put(inner)
    val row=stack(true)
    inner.put(row)
    val status=type("Checking different roads and terrain…",13,steel)
    inner.put(status,top=6)
    val info=stack().apply{background=surface(ink,18);pad(14,11)}
    val reading=type("",16,paper,true).clipText()
    val road=type("",14,0xffb4ded9.toInt(),true).apply{maxLines=2}
    val options=ArrayList<RideProfile>()
    var selected=0
    var at=0.0
    lateinit var strip:TerrainStrip
    fun inspect(f:Double){
        val a=options.getOrNull(selected) ?: return
        val r=a.route
        at=f*r.length;strip.fraction=f;map.cursor=r.geo(at)
        val height=a.height(at)?.let{"~$it m"} ?: "No elevation"
        val speed=r.limit(at)?.let{"$it km/h"} ?: "Check signs"
        reading.text="${km(at)}   ·   $height   ·   $speed"
        val z=a.notes?.sections?.firstOrNull{at in it.start..it.end}
        val n=a.notes?.signs?.firstOrNull{it.at>=at}
        val cue=r.next(at)
        road.text=when{
            z!=null->"Average speed section · ${km(z.end-at)} left"
            n!=null && n.at<cue.at && n.at-at<=1500->"${n.title} in ${(n.at-at).roundToInt()} m"
            else->"${km(cue.at-at)} · ${cue.text}"
        }
    }
    strip=TerrainStrip(this){inspect(it)}
    info.put(reading)
    info.put(strip,h=76,top=6)
    info.put(road,top=7)
    info.put(type("Drag to explore   ·   Orange bends   ·   Gold camera points",11,0xffbed0d1.toInt()),top=8)
    inner.put(info,top=8)
    val stats=type("",14,ink,true)
    inner.put(stats,top=10)
    val diff=type("",14,steel)
    inner.put(diff,top=5)
    val actions=stack(true)
    val bends=pill("Most bends","twisty",fog){
        val a=options.getOrNull(selected) ?: return@pill
        val d=a.twistStart ?: return@pill
        inspect(d/a.route.length);preview(a.route,d)
    }
    actions.put(bends,0,48,1f)
    actions.put(pill("Preview here","play",fog){options.getOrNull(selected)?.let{preview(it.route,at)}},0,48,1f,left=7)
    inner.put(actions,top=10)
    val bike=garage.selected()
    val use=cta("Use this ride","arrow",fire){
        options.getOrNull(selected)?.let {
            dlg.dismiss()
            if(it.ride!==ride)choose(it.ride)
        }
    }
    body.put(stack().apply{pad(14,8);put(use,h=50)})
    use.isEnabled=false
    fun show(i:Int) {
        selected=i
        val a=options[i];val r=a.route
        use.isEnabled=true;strip.data=a
        map.show(r)
        bends.visibility=if(a.twistStart==null)View.GONE else View.VISIBLE
        inspect(0.0)
        val climb=a.climb?.let{"~$it m climb"} ?: "No elevation"
        val peak=a.high?.let{"  ·  ~$it m peak"}.orEmpty()
        stats.text="${a.bends} bends  ·  $climb$peak"
        val first=options.first()
        val change=a.minutes-first.minutes
        val time=if(a.minutes==0 || first.minutes==0)"" else if(change>0)"+$change min" else "$change min"
        val text=if(i==0)"${a.notes?.sections?.size ?: 0} average speed sections  ·  ${a.notes?.signs?.count{it.camera} ?: 0} cameras" else
            "${a.spread}% different roads  ·  $time  ·  %+.1f km".format(Locale.US,(r.length-first.route.length)/1000)
        val fuel=bike?.let{val plan=it.plan(r.length,it.rangeKm)
            "\n${it.name} from full · ${plan.minimumStops} minimum refills · ${it.grade} RON"
        }.orEmpty()
        diff.text=text+fuel
        for(j in 0 until row.childCount){
            val card=row.getChildAt(j) as LinearLayout
            card.background=surface(if(i==j)0xffffeee7.toInt() else fog,14,if(i==j)fire else 0)
            card.isSelected=i==j
        }
    }
    fun add(a:RideProfile){
        val i=options.size;options.add(a)
        val name=if(i==0)"Original" else a.ride.options.style.title
        val card=stack().apply{
            pad(9,9)
            contentDescription="Select $name"
            put(type(name,14,ink,true).clipText())
            put(type(if(a.minutes>0)"${a.minutes} min" else "Track",18,ink,true).clipText(),top=4)
            put(type(km(a.route.length),13,steel).clipText(),top=2)
            background=surface(fog,14)
            setOnClickListener{show(i)}
        }
        row.put(card,0,-2,1f,left=if(i>0)5 else 0)
        if(i==0)show(0)
        count.text=if(i==0)"1 ROUTE" else "${i+1} ROUTES"
    }
    val worker=Executors.newSingleThreadExecutor()
    dlg.setContentView(body)
    dlg.setOnDismissListener{worker.shutdownNow()}
    dlg.show()
    dlg.window?.apply{
        statusBarColor=paper;navigationBarColor=paper
        decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setLayout(-1,-1)
    }
    worker.execute{
        val ok=runCatching{atlas.compare(ride){a->runOnUiThread{if(dlg.isShowing)add(a)}}}.isSuccess
        runOnUiThread{
            if(dlg.isShowing)status.text=when{
                !ok->"Couldn’t finish comparing. Check the available profile."
                ride.route.track || !ride.options.offline->"Profile only · Compare alternatives on offline road routes."
                options.size<2->"No distinct alternative found with these stops and preferences."
                else->"Tap a route to compare · Same stops · Estimated times"
            }
        }
        worker.shutdown()
    }
}
