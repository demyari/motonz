package nz.motonz

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.*
import android.location.Geocoder
import android.os.*
import android.view.*
import android.view.inputmethod.*
import android.widget.*
import android.text.*
import org.json.JSONArray
import java.util.Locale
import java.util.concurrent.*
import kotlin.math.*

class Explore(private val host:MainActivity):ContextWrapper(host){
    private val prefs=host.getSharedPreferences("explore",MODE_PRIVATE)
    private val map=PaperMap(host)
    private val body=stack()
    private val header=stack()
    private val panel=stack()
    private val main=Handler(Looper.getMainLooper())
    private val jobs=Executors.newSingleThreadExecutor()
    private val network=Executors.newSingleThreadExecutor()
    private var activeSearch:(()->Unit)?=null
    private val progress=ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal).apply{
        isIndeterminate=true;visibility=View.GONE;indeterminateTintList=android.content.res.ColorStateList.valueOf(fire)
    }
    private val mapState=type("Loading map",12,steel,true)
    private var target:Place?=null
    private var origin:Place?=null
    private val stops=mutableListOf<Place>()
    private var firstFix=false
    private var locate=true
    private var keepCamera=false
    private val gpsLabel=type("Enable GPS",13,ink,true)
    private var planGps:(()->Unit)?=null
    private var pickGps:((Geo)->Unit)?=null
    private var gpsHint:TextView?=null
    private var ride:Ride?=null
    private var current=0
    private var showingPlace:Place?=null
    private val rides=listOf(
        Triple("Hūnua backroads","Pukekohe to Kawakawa Bay",0),
        Triple("Coromandel coast","Thames to Coromandel",1),
        Triple("The Raglan run","Hamilton to Raglan",2),
        Triple("Kaiaua coast","Pukekohe to Kawakawa Bay",3),
        Triple("Across the ranges","Thames to Tairua",4))
    private val categories=listOf("fuel" to "Fuel","cafe" to "Cafés","viewpoint" to "Lookouts")
    private fun row()=stack(true)
    private fun toast(s:String)=Toast.makeText(host,s,Toast.LENGTH_SHORT).show()
    private fun distance(m:Double)=if(m<1000)"${m.roundToInt()} m" else String.format(Locale.US,"%.1f km",m/1000)
    private fun small(text:String,color:Int=steel)=type(text,11,color,true).apply{letterSpacing=.12f}
    private fun LinearLayout.divider()=put(View(host).apply {setBackgroundColor(lineColor)},h=1)
    private fun options()=host.options.copy(offline=prefs.getBoolean("offline",true))
    private fun mark()=type("MOTO",24,ink,true).apply {
        typeface=Typeface.create("sans-serif-black",Typeface.ITALIC);letterSpacing=-.065f
        text=SpannableString("MOTONZ").apply {setSpan(android.text.style.ForegroundColorSpan(fire),4,6,0)}
    }
    private fun nearby():Geo=host.here() ?: map.reference()
    private fun LinearLayout.chips(fn:(String)->Unit){
        val list=row()
        for((icon,name) in categories)list.put(pill(name,icon,paper,ink){fn(icon)}.apply {
            elevation=u(2).toFloat()
        },-2,37,left=if(list.childCount==0)0 else 8)
        put(HorizontalScrollView(host).apply{isHorizontalScrollBarEnabled=false;clipToPadding=false;pad(0,5);addView(list)},h=48)
    }
    fun view():View {
        // The dashboard remains intact while guidance owns the activity content.
        if(body.childCount>0){map.refresh();return body}
        val stage=FrameLayout(host)
        (map.parent as? ViewGroup)?.removeView(map)
        stage.layer(map,Gravity.TOP,-1,-1)
        map.choose={g->spot(Place("Dropped pin","pin",String.format(Locale.US,"%.5f, %.5f",g.lat,g.lon),g))}
        val top=row()
        top.put(mark(),0,-2,1f)
        (mapState.parent as? ViewGroup)?.removeView(mapState)
        top.put(mapState,-2,-2)
        top.put(dot("filters","Map and ride settings",paper,ink,20){settings()},40,40,left=10)
        header.background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0xfff6f7f2.toInt(),0xeaf6f7f2.toInt(),0x00f6f7f2))
        header.pad(16,4);header.put(top,h=46)
        val field=row().apply{
            background=surface(paper,18);elevation=u(4).toFloat();pad(16,0)
            put(symbol("search",ink,22),24,24)
            put(type("Search places or addresses",16,steel).clipText(),0,-2,1f,left=10)
            contentDescription="Search places or addresses";tap{search()}
        }
        header.put(field,h=54,top=5);header.chips{search(it)}
        stage.addOnLayoutChangeListener { _,_,_,_,b,_,_,_,_->
            val short=b<u(320)
            top.visibility=if(short)View.GONE else View.VISIBLE
            header.getChildAt(2).visibility=if(b<u(250))View.GONE else View.VISIBLE
        }
        stage.layer(header,Gravity.TOP)
        val ctrl=stack().apply {
            elevation=u(3).toFloat();background=surface(paper,22)
            put(dot("plus","Zoom in"){map.zoom(1.75)},43,43)
            put(dot("minus","Zoom out"){map.zoom(1/1.75)},43,43)
        }
        stage.layer(ctrl,Gravity.RIGHT or Gravity.BOTTOM,43,-2,12,76)
        map.changed={locate=false;keepCamera=true}
        val position=row().apply {
            elevation=u(4).toFloat();background=surface(paper,24);pad(13,0)
            contentDescription="Centre on my GPS position"
            put(symbol("gps",ink,20),22,22)
            put(gpsLabel,-2,-2,left=7)
            tap {
                locate=true
                val g=host.here()
                if(g==null)host.enableGps() else gps(g)
            }
        }
        stage.layer(position,Gravity.RIGHT or Gravity.BOTTOM,-2,46,12,22)
        stage.layer(type("© OpenStreetMap contributors",10,ink).apply{background=surface(0xcaffffff.toInt(),6);pad(5,3)},Gravity.LEFT or Gravity.BOTTOM,-2,-2,9,8)
        (progress.parent as? ViewGroup)?.removeView(progress)
        stage.layer(progress,Gravity.BOTTOM,-1,4)
        header.addOnLayoutChangeListener { _,_,_,_,b,_,_,_,_->if(map.topSpace!=b-u(14)){map.topSpace=b-u(14);map.reframe()} }
        body.setBackgroundColor(paper)
        body.put(stage,-1,0,1f)
        panel.pad(19,13)
        val scroll=object:ScrollView(host){
            override fun onMeasure(w:Int,h:Int){
                val total=resources.displayMetrics.heightPixels
                val maxHeight=if(total<u(490))u(90) else max(u(120),total*39/100)
                super.onMeasure(w,MeasureSpec.makeMeasureSpec(maxHeight,MeasureSpec.AT_MOST))
            }
        }.apply {addView(panel);isVerticalScrollBarEnabled=false}
        body.put(scroll)
        body.divider()
        val nav=row()
        fun item(title:String,icon:String,on:Boolean=false,block:()->Unit){
            val color=if(on)fire else steel
            nav.put(stack().apply {
                gravity=Gravity.CENTER
                put(symbol(icon,color,23),25,25)
                put(type(title,12,color,true),-2,-2,top=3)
                contentDescription=title;tap(block)
            },0,61,1f)
        }
        item("Explore","map",true){featured(current)}
        item("Plan","plan"){planner()}
        item("Saved","saved"){saved()}
        item("Garage","bike"){garage()}
        body.put(nav)
        if(Maps.atlas!=null)loaded() else {
            panel.put(type("Opening the NZ map…",18,ink,true))
            panel.put(type("Preparing search and offline routes",14,steel),top=6)
        }
        return body
    }
    fun loaded(){
        mapState.text=if(options().offline)"Offline map" else "Online routing"
        mapState.setTextColor(0xff256349.toInt())
        mapState.background=surface(0xffd9efe3.toInt(),16)
        mapState.pad(10,6)
        if(showingPlace!=null)spot(showingPlace!!) else featured(current,true)
        activeSearch?.invoke()
    }
    fun failed(){
        mapState.text="Map unavailable"
        panel.removeAllViews();panel.put(type("Couldn’t open the map",21,ink,true))
        panel.put(type("Free 200 MB of storage, then retry.",14,steel),top=6)
        panel.put(cta("Retry"){host.openPack()},top=12)
    }
    fun busy(value:Boolean){progress.visibility=if(value)View.VISIBLE else View.GONE}
    fun gpsState(status:String,ready:Boolean=false){
        gpsLabel.text=status
        gpsLabel.setTextColor(if(ready)0xff256349.toInt() else ink)
        gpsHint?.text=status
    }
    fun gps(g:Geo?){
        if(locate && g!=null)keepCamera=true
        map.located(g,locate && g!=null)
        if(g==null){firstFix=false;return}
        locate=false
        val waiting=planGps
        planGps=null
        waiting?.invoke()
        val pick=pickGps
        pickGps=null
        if(pick!=null)pick(g) else if(!firstFix)activeSearch?.invoke()
        firstFix=true
    }
    private fun featured(n:Int,initial:Boolean=false){
        if(!initial){locate=false;keepCamera=false}
        val m=Maps.atlas ?: return
        showingPlace=null
        current=(n+rides.size)%rides.size
        val (title,detail,id)=rides[current]
        val index=current
        panel.removeAllViews()
        (panel.parent as? ScrollView)?.scrollTo(0,0)
        val top=row()
        top.put(symbol("twisty",fire,22),24,23)
        top.put(small("FEATURED RIDE   /   0${index+1}",fire),0,-2,1f,left=5)
        top.put(dot("prev","Previous ride",fog,ink,17){featured(index-1)},36,36)
        top.put(dot("forward","Next ride",fog,ink,17){featured(index+1)},36,36,left=8)
        panel.put(top)
        panel.put(type(title,26,ink,true).clipText())
        panel.put(type(detail,15,steel).clipText(),top=4)
        val stats=row();panel.put(stats,h=37,top=2)
        val buttons=row()
        val go=cta("View ride",shade=ink){ride?.let{host.overview(it,false,null)}}
        val save=dot("saved","Save featured ride",fog){ride?.let{r->host.runRequest({host.store.save(r)},"Couldn’t save ride."){toast("Ride saved")}}}
        buttons.put(go,0,51,1f);buttons.put(save,51,51,left=10)
        panel.put(buttons,top=3)
        ride=null
        go.isEnabled=false;save.isEnabled=false
        jobs.execute {
            val result=runCatching{Route.parse(m.data("ride$id")!!.bufferedReader().use{it.readText()})}.getOrNull()
            main.post{
                if(showingPlace!=null || current!=index || host.isDestroyed)return@post
                if(result==null){stats.put(type("Route unavailable",14,steel));return@post}
                val r=Ride(title,result,options=Options(true,true,true,Style.TWISTY,true))
                ride=r;map.show(result,keepCamera=keepCamera)
                fun metric(icon:String,value:String){
                    stats.put(symbol(icon,steel,16),17,18,left=if(stats.childCount==0)0 else 13)
                    stats.put(type(value,13,ink,true),-2,-2,left=4)
                }
                metric("plan",distance(result.length))
                val mins=(result.eta(result.length)/60).roundToInt()
                metric("clock",if(mins<60)"$mins min" else "${mins/60}h ${mins%60}m")
                metric("twisty","${result.bendCount()} bends")
                go.isEnabled=true;save.isEnabled=true
            }
        }
    }
    private fun spot(p:Place){
        locate=false;keepCamera=false;showingPlace=p;map.show(null,p.geo)
        panel.removeAllViews()
        (panel.parent as? ScrollView)?.scrollTo(0,0)
        val top=row();top.put(small("SELECTED PLACE",fire),0,-2,1f)
        top.put(dot("close","Close place",fog){featured(current)},38,38)
        panel.put(top);panel.put(type(p.title,24,ink,true))
        panel.put(type(p.description,15,steel),top=4)
        val buttons=row()
        buttons.put(cta("Directions"){target=p;planner()},0,52,1f)
        buttons.put(dot("plus","Add as stop",fog){if(addStop(p))planner()},50,50,left=9)
        buttons.put(dot("saved","Save place",fog){remember(p,"saved");toast("Place saved")},50,50,left=9)
        panel.put(buttons,top=14)
        panel.put(type("Start a route here",14,fire,true).apply{gravity=Gravity.CENTER;tap{origin=p;planner()}},h=43,top=3)
    }
    private fun list(key:String):List<Place> = runCatching {
        val a=JSONArray(prefs.getString(key,"[]")!!)
        List(a.length()){Place.from(a.getJSONObject(it))}
    }.getOrDefault(emptyList())
    private fun remember(p:Place,key:String="recent",remove:Boolean=false){
        val records=if(remove)emptyList() else listOf(p)
        val arr=JSONArray()
        (records+list(key).filterNot{it.geo==p.geo}).take(if(key=="recent")10 else 200).forEach{arr.put(it.json())}
        prefs.edit().putString(key,arr.toString()).apply()
    }
    private fun page(title:String?,build:(Dialog,LinearLayout)->Unit):Dialog {
        val dialog=Dialog(host,android.R.style.Theme_Material_Light_NoActionBar)
        val box=stack().apply {setBackgroundColor(paper);pad(18,10)}
        box.setOnApplyWindowInsetsListener { v,i->
            @Suppress("DEPRECATION")
            v.setPadding(i.systemWindowInsetLeft+u(18),i.systemWindowInsetTop+u(10),i.systemWindowInsetRight+u(18),i.systemWindowInsetBottom+u(10))
            i
        }
        if(title!=null){
            val bar=row()
            bar.put(type(title,27,ink,true),0,-2,1f)
            bar.put(dot("close","Close",fog){dialog.dismiss()},42,42)
            box.put(bar,h=57)
        }
        build(dialog,box)
        dialog.setContentView(box)
        dialog.window?.apply {
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            statusBarColor=paper;navigationBarColor=paper
            decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        dialog.show()
        dialog.window?.setLayout(-1,-1)
        return dialog
    }
    private fun LinearLayout.scroller():LinearLayout {
        val items=stack()
        put(ScrollView(host).apply {addView(items);isVerticalScrollBarEnabled=false},-1,0,1f)
        return items
    }
    private fun entry(icon:String,title:String,subtitle:String="",end:String="forward",status:TextView?=null,fn:()->Unit)=row().apply{
        minimumHeight=u(68)
        put(symbol(icon,ink,19).apply{background=surface(fog,15)},40,40)
        val copy=stack().apply{
            put(type(title,16,ink,true).apply {maxLines=2;ellipsize=TextUtils.TruncateAt.END})
            if(status!=null)put(status,top=4) else if(subtitle.isNotEmpty())put(type(subtitle,13,steel).clipText(),top=4)
        }
        put(copy,0,-2,1f,left=12)
        put(symbol(end,steel,17),22,22,left=4)
        contentDescription=title;tap(fn)
    }
    private fun placeRow(p:Place,fn:()->Unit):LinearLayout {
        val icon=if(p.kind in listOf("viewpoint","fuel","cafe","home","gps"))p.kind else "pin"
        return entry(icon,p.title,p.description+"  ·  "+distance(p.geo.distance(nearby())),fn=fn)
    }
    fun search(category:String?=null,hint:String="Search places or addresses",done:(Place)->Unit={spot(it)}){
        var selected=category
        var revision=0
        var job:Future<*>?=null
        page(null){dlg,box->
            val bar=row().apply {background=surface(fog,19);pad(5,0)}
            val field=EditText(host).apply {
                this.hint=hint;setSingleLine();textSize=16f;setTextColor(ink);setHintTextColor(steel)
                background=null;pad(3,0);imeOptions=EditorInfo.IME_ACTION_SEARCH
                inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            bar.put(dot("back","Back",fog){dlg.dismiss()},43,46)
            bar.put(field,0,51,1f);bar.put(dot("close","Clear",fog){field.setText("")},39,46)
            box.put(bar,h=56,top=4)
            val filter=row()
            box.put(HorizontalScrollView(host).apply{isHorizontalScrollBarEnabled=false;addView(filter)},h=58)
            val list=box.scroller()
            fun pick(p:Place){remember(p);dlg.dismiss();done(p)}
            fun group(text:String){list.put(small(text),top=13);list.space(5)}
            fun results(data:List<Place>,q:String,online:Boolean){
                list.removeAllViews()
                val near=if(host.here()!=null)"FROM GPS" else "FROM MAP CENTRE"
                group((if(online)"ONLINE" else "NEW ZEALAND")+"   /   "+near)
                if(data.isEmpty())list.put(type(if(Maps.atlas==null && !online)"Opening the offline index…" else "No matches. Try a street, suburb or town.",15,steel),top=13)
                for(p in data)list.put(placeRow(p){pick(p)})
            }
            fun online(q:String){
                val stamp=++revision
                list.removeAllViews();group("SEARCHING ONLINE")
                network.execute {
                    val found=runCatching {
                        @Suppress("DEPRECATION")
                        Geocoder(host,Locale.forLanguageTag("en-NZ")).getFromLocationName(q,12,-48.0,165.0,-33.0,180.0)
                            .orEmpty().filter {it.hasLatitude() && it.hasLongitude() && it.countryCode=="NZ"}.map{
                                Place(it.getAddressLine(0) ?: q,"online",it.locality.orEmpty(),Geo(it.latitude,it.longitude))
                            }
                    }
                    main.post {
                        if(dlg.isShowing && stamp==revision){
                            results(found.getOrDefault(emptyList()),q,true)
                            if(found.isFailure)list.put(type("Android’s search service is unavailable.",14,steel),top=14)
                        }
                    }
                }
            }
            fun run(){
                val q=field.text.toString().trim()
                val cat=selected
                if(q.isNotEmpty() || cat!=null){pickGps=null;gpsHint=null}
                val stamp=++revision
                job?.cancel(true)
                filter.removeAllViews()
                for((key,name) in categories)filter.put(pill(name,key,if(cat==key)ink else fog,if(cat==key)paper else ink){
                    selected=if(selected==key)null else key;run()
                },-2,38,left=if(filter.childCount==0)0 else 7)
                filter.gravity=Gravity.CENTER_VERTICAL
                list.removeAllViews()
                (list.parent as? ScrollView)?.scrollTo(0,0)
                if(cat==null && q.length<2){
                    if(q.isNotEmpty()){list.put(type("Type at least two characters.",15,steel),top=12);return}
                    val hint=type(gpsLabel.text.toString(),13,steel)
                    gpsHint=hint
                    list.put(entry("gps","Use my location",status=hint){
                        fun useFix(g:Geo){if(dlg.isShowing)pick(Place("My location","gps","",g))}
                        val g=host.here()
                        if(g!=null)useFix(g) else {pickGps=::useFix;host.enableGps()}
                    })
                    val saved=list("saved");val last=list("recent")
                    if(saved.isNotEmpty()){group("SAVED PLACES");saved.take(5).forEach{p->list.put(placeRow(p){pick(p)})}}
                    if(last.isNotEmpty()){
                        val r=row();r.put(small("RECENT"),0,-2,1f)
                        r.put(type("Clear",14,fire,true).apply {gravity=Gravity.CENTER;tap{prefs.edit().remove("recent").apply();run()}},65,44)
                        list.put(r);last.forEach{p->list.put(placeRow(p){pick(p)})}
                    } else {
                        group("TRY A SEARCH")
                        for(text in listOf("Hampton Downs","Queen Street, Auckland","Pukekohe Hill","Hūnua Falls")){
                            list.put(entry("search",text){field.setText(text);field.setSelection(text.length)})
                        }
                        list.put(type("Search NZ addresses, roads, towns, businesses or coordinates offline. Distances use your GPS position or the centre of the map.",14,steel),top=18)
                    }
                    return
                }
                val g=host.coordinates(q)
                if(g!=null){results(listOf(Place(q,"coordinates","New Zealand",g)),q,false);return}
                val near=nearby()
                list.put(type("Searching…",14,steel),top=14)
                job=jobs.submit {
                    try{
                        Thread.sleep(95)
                        val data=Maps.atlas?.lookup(q,near,cat).orEmpty()
                        main.post{
                            if(dlg.isShowing && stamp==revision){
                                results(data,q,false)
                                if(q.length>=2){
                                    val opt=entry("search","Search online","Send this query to Android’s geocoder"){online(q)}
                                    list.addView(opt,min(list.childCount,if(data.isEmpty())3 else 6))
                                }
                            }
                        }
                    }catch(_:InterruptedException){}catch(_:Exception){
                        main.post{if(stamp==revision && dlg.isShowing)results(emptyList(),q,false)}
                    }
                }
            }
            activeSearch=::run
            dlg.setOnDismissListener{revision++;job?.cancel(true);activeSearch=null;pickGps=null;gpsHint=null}
            field.addTextChangedListener(object:TextWatcher{
                override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){}
                override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){}
                override fun afterTextChanged(e:Editable?){run()}
            })
            field.setOnEditorActionListener { _,_,_->run();getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken,0);true }
            field.isFocusableInTouchMode=true
            if(category==null)field.post{field.requestFocus();getSystemService(InputMethodManager::class.java).showSoftInput(field,InputMethodManager.SHOW_IMPLICIT)}
            else {box.isFocusableInTouchMode=true;box.requestFocus()}
            run()
        }
    }
    private fun addStop(p:Place):Boolean {
        if(stops.size>=15){toast("Up to 15 stops");return false}
        stops.add(p);return true
    }
    private fun planner(){
        page("Plan a ride"){dlg,box->
            val content=box.scroller()
            val error=type("",14,0xffb63b1b.toInt(),true)
            val go=cta("Find route",shade=fire){}
            box.put(error,top=4);box.put(go,top=7)
            var pending=false
            fun calculate(loop:Int?=null,bearing:Int=0){
                if(pending)return
                val map=Maps.atlas
                val o=options().let{if(loop!=null)it.copy(offline=true)else it}
                val a=origin ?: host.here()?.let{Place("My location","gps","",it)}
                if(a==null){
                    planGps={ if(dlg.isShowing && origin==null)calculate(loop,bearing) }
                    dlg.setOnDismissListener { planGps=null }
                    error.text="Waiting for precise GPS. Routing will start automatically, or choose a start."
                    host.enableGps()
                    return
                }
                planGps=null
                val end=target
                if(loop==null && end==null){error.text="Choose a destination first.";return}
                if(o.offline && map==null){error.text="Offline roads aren’t ready yet.";return}
                val via=stops.toList()
                pending=true;go.alpha=.5f;error.text="Finding a route…"
                val future=jobs.submit {
                    val result=runCatching {
                        fun point(p:Place)=if(o.offline)map!!.routePlace(p,o)else p.geo
                        val start=point(a)
                        if(loop!=null)Ride("Round trip · ${a.title}",Maps.loop(start,loop,bearing,o),options=o)
                        else Ride(end!!.title,Maps.calculate(start,point(end),o,via.map {Stop(point(it),it.title)}),options=o)
                    }
                    main.post {
                        if(!dlg.isShowing)return@post
                        pending=false;go.alpha=1f
                        result.onSuccess {r->dlg.dismiss();host.overview(r,false,null)}.onFailure{
                            error.text=if(loop!=null)"No suitable loop. Try a different length or direction." else
                                "Couldn’t connect these places. Try a nearby road, check your stops or change route settings."
                        }
                    }
                }
                dlg.setOnDismissListener {future.cancel(true)}
            }
            fun redraw(){
                planGps=null
                content.removeAllViews();error.text=""
                val block=stack().apply{background=surface(fog,21);pad(10,5)}
                fun field(icon:String,title:String,detail:String,fn:()->Unit){
                    block.put(entry(icon,title,detail){if(!pending)fn()})
                }
                field("gps",origin?.title ?: "My location",if(origin==null)"Start · tap to choose a place" else "Start"){
                    search(hint="Choose start"){p->origin=p.takeUnless{it.kind=="gps"};redraw()}
                }
                for((i,p) in stops.withIndex()){
                    block.divider()
                    block.put(entry("pin",p.title,"Stop ${i+1} · tap to edit","forward"){
                        if(!pending)AlertDialog.Builder(host).setTitle(p.title).setItems(arrayOf("Change stop","Move up","Remove")){_,which->
                            when(which){
                                0->search(hint="Change stop"){stops[i]=it;redraw()}
                                1->{if(i>0)java.util.Collections.swap(stops,i,i-1);redraw()}
                                2->{stops.removeAt(i);redraw()}
                            }
                        }.show()
                    })
                }
                block.divider()
                field("pin",target?.title ?: "Where to?",target?.description ?: "Search for a destination"){
                    search(hint="Choose destination"){target=it;redraw()}
                }
                content.put(block,top=12)
                val tools=row()
                tools.put(pill("Add stop","plus",fog){if(!pending)search(hint="Choose stop"){addStop(it);redraw()}},-2,42)
                tools.put(pill("Round trip","loop",fog){
                    if(pending)return@pill
                    val lengths=listOf(40,80,120,200)
                    AlertDialog.Builder(host).setTitle("Loop from start · replaces stops").setItems(lengths.map{"About $it km"}.toTypedArray()){_,n->
                        AlertDialog.Builder(host).setTitle("Head towards").setItems(arrayOf("North","East","South","West")){_,k->calculate(lengths[n],90*k)}.show()
                    }.show()
                },-2,42,left=9)
                tools.put(Space(host),0,1,1f)
                tools.put(dot("close","Reset plan",fog){if(!pending){origin=null;target=null;stops.clear();redraw()}},42,42)
                content.put(tools,top=12)
                content.put(small("ROAD STYLE"),top=24)
                val styles=row()
                for(style in Style.values()){
                    val active=options().style==style
                    val color=if(active)paper else ink
                    val chip=stack().apply {
                        gravity=Gravity.CENTER
                        background=surface(if(active)ink else fog,16)
                        put(symbol(style.title.lowercase(),if(active)0xffff815b.toInt() else steel,26),30,30)
                        put(type(style.title,12,color,true).clipText(),-2,-2,top=4)
                        contentDescription=style.title
                        tap{if(!pending){host.options=options().copy(bends=style.ordinal>=2,style=style);redraw()}}
                    }
                    styles.put(chip,0,74,1f,left=if(style.ordinal==0)0 else 5)
                }
                content.put(styles,top=12)
                fun toggle(title:String,value:Boolean,change:(Boolean)->Unit){
                    val switch=Switch(host).apply{
                        text=title;textSize=15f;setTextColor(ink);isChecked=value
                        thumbTintList=android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(fire,steel))
                        trackTintList=android.content.res.ColorStateList.valueOf(0xffd9dfe4.toInt())
                        setOnCheckedChangeListener {_,checked->if(!pending)change(checked)else if(checked!=value)isChecked=value}
                    }
                    content.put(switch,h=52)
                }
                content.space(10)
                toggle("Avoid highways",options().avoidHighways){host.options=options().copy(avoidHighways=it)}
                toggle("Prefer sealed roads",options().sealed){host.options=options().copy(sealed=it)}
                toggle("Use offline roads",options().offline){prefs.edit().putBoolean("offline",it).apply();mapState.text=if(it)"Offline map" else "Online routing";redraw()}
                content.put(type(if(options().offline)"Plan with the NZ map, even without reception. Round trips always use offline roads." else
                    "Online routing shares your start, stops and destination with Valhalla. Round trips stay offline.",14,steel))
                content.put(entry("home","Ride home",if(host.home==null)"Set home in Garage" else "Use saved position"){
                    val h=host.home
                    if(h==null)garage() else {target=Place("Home","home","",h);redraw()}
                })
                content.put(entry("plan","Import GPX","Follow an existing track"){dlg.dismiss();host.chooseDocument(3)})
            }
            go.setOnClickListener{
                if(target==null)search(hint="Choose destination"){target=it;redraw()}else calculate()
            }
            redraw()
        }
    }
    private fun saved(){
        page("Saved"){dlg,box->
            val items=box.scroller()
            fun refresh(){
                items.removeAllViews()
                items.put(entry("plan","Saved rides","Open, resume or delete a route"){dlg.dismiss();host.savedRoutes()})
                items.put(entry("plus","Import GPX","Open a track from this phone"){dlg.dismiss();host.chooseDocument(3)})
                items.divider()
                items.put(small("YOUR PLACES"),top=22)
                val favs=list("saved")
                if(favs.isEmpty())items.put(type("Open a place on the map and tap the bookmark to save it here.",15,steel),top=14)
                for(p in favs){
                    val r=row()
                    r.put(placeRow(p){dlg.dismiss();spot(p)},0,-2,1f)
                    r.put(dot("close","Remove ${p.title}",fog){remember(p,"saved",true);refresh()},40,40,left=6)
                    items.put(r)
                }
            }
            refresh()
        }
    }
    private fun garage(){
        page("Garage"){dlg,box->
            val items=box.scroller()
            fun refresh(){
                items.removeAllViews()
                val bike=host.garage.selected()
                items.put(small("MOTORCYCLE"),top=18)
                items.put(entry("bike",bike?.name ?: "Add a motorcycle",bike?.let{"${it.rangeKm} km range  ·  ${it.grade} RON"} ?: "Range, reserve and fuel grade"){
                    host.garage.choose(options()){host.options=it?.roads ?: options();refresh()}
                })
                items.divider()
                items.put(small("HOME"),top=24)
                items.put(entry("home",if(host.home==null)"Set home" else "Change home","Search a place or use GPS"){
                    search(hint="Choose home"){host.home=it.geo;refresh()}
                })
                if(host.home!=null){
                    items.put(entry("plan","Ride home"){target=Place("Home","home","",host.home!!);dlg.dismiss();planner()})
                    items.put(entry("close","Forget home"){host.home=null;refresh()})
                }
                items.divider()
                items.put(entry("filters","Display and map settings"){settings()})
            }
            refresh()
        }
    }
    private fun settings(){
        page("Ride settings"){dlg,box->
            val items=box.scroller()
            val map=Maps.atlas
            items.put(small("NAVIGATION"),top=18)
            val modes=host.modes
            val mode=type(modes[host.prefs.getInt("mode",1)],15,steel)
            items.put(entry("bike","Ride display","2D map or 3D motorcycle"){
                AlertDialog.Builder(host).setTitle("Ride display").setSingleChoiceItems(modes,host.prefs.getInt("mode",1)){dialog,i->
                    host.prefs.edit().putInt("mode",i).apply();mode.text=modes[i];dialog.dismiss()
                }.show()
            })
            items.put(mode)
            val glance=CheckBox(host).apply {
                text="Black screen between turns";isChecked=host.prefs.getBoolean("auto",true);setTextColor(ink)
                buttonTintList=android.content.res.ColorStateList.valueOf(fire)
                setOnCheckedChangeListener{_,v->host.prefs.edit().putBoolean("auto",v).apply()}
            }
            items.put(glance,h=58)
            items.put(entry("play","Average speed demo","Glenbrook Road · simulation"){dlg.dismiss();host.sectionDemo()})
            items.divider()
            items.put(entry("clock","Last ride","GPS, distance, display and battery"){host.lastReport()})
            items.put(entry("filters","Spoken guidance","Choose which alerts you hear"){host.speechOptions()})
            items.put(small("OFFLINE NEW ZEALAND"),top=22)
            items.put(type(map?.let{"Roads updated ${it.date}"} ?: "NZ map unavailable",18,ink,true),top=10)
            if(map==null)items.put(cta("Retry map"){dlg.dismiss();host.openPack()},top=10)
            items.put(type("Pinch to zoom, drag to explore or hold the map to drop a pin. Searches use the offline NZ index unless you request online results. Distances to places are straight-line estimates.",15,steel),top=12)
            items.put(entry("play","Try a sample ride","Pukekohe to Hamilton · simulation"){dlg.dismiss();host.demo()})
            items.divider()
            items.put(type("MotoNZ Rider 0.7.0  ·  Test build",16,ink,true),top=20)
            items.put(type("For stationary testing. Coverage varies. GPS runs during active rides until you end the ride. Install an English voice for offline instructions. Rides and recent searches stay on this phone.",14,steel),top=10)
            items.put(type("© OpenStreetMap contributors · ODbL 1.0 via Geofabrik. Mapzen Terrain Tiles, NASA JPL and NOAA. Camera locations adapted from NZ Transport Agency Waka Kotahi, December 2026. School variable zones © Auckland Transport (2025). Schools and signs are approximate. Follow posted limits.",13,steel),top=18)
        }
    }
    fun close(){jobs.shutdownNow();network.shutdownNow()}
}
