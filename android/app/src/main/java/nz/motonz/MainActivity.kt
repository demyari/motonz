package nz.motonz

import android.Manifest
import android.app.*
import android.content.Intent
import java.io.File
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.*
import android.os.*
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.*

class MainActivity : Activity(), LocationListener {
    private val lime = Color.rgb(255,119,77)
    private val dark = Color.rgb(10,18,24)
    private val muted = Color.rgb(175,197,202)
    private val io = Executors.newSingleThreadExecutor()
    val store by lazy { RideStore(File(filesDir,"rides")) }
    private var currentRide: Ride? = null
    private var export: Ride? = null
    private val gps by lazy { getSystemService(LocationManager::class.java) }
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private lateinit var explore:Explore
    private var loadingPack=false
    private var packFailed=false
    val modes=arrayOf("2D · Low power","3D · Roadster","3D · Cruiser","3D · Adventure","3D · Touring","3D · Sport")
    private lateinit var dash:RidePanel
    private var fix:Location?=null
    private var tracking=false
    private var providers=emptyList<String>()
    private var pendingStart:(()->Unit)?=null
    private var gpsStatus:TextView?=null
    val garage by lazy { Garage(this) }
    var options = Options(false,false,true)
    private var generation = 0
    private var active = false
    private val expire = Runnable { loseFix("Finding GPS…") }

    private fun dp(size: Int) = (size * resources.displayMetrics.density).roundToInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun label(value: String, size: Int, colour: Int = Color.WHITE) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(colour)
        setPadding(0,dp(5),0,dp(5))
        if (size >= 22) typeface = Typeface.DEFAULT_BOLD
    }
    private fun button(value: String, primary: Boolean = false, click: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setTextColor(if (primary) dark else Color.WHITE)
        textSize = 17f
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(if (primary) lime else Color.rgb(32,54,64))
        }
        setOnClickListener { click() }
        minHeight = dp(56)
    }
    private fun LinearLayout.add(v: View, height: Int = -2, weight: Float = 0f) {
        addView(v, LinearLayout.LayoutParams(-1,height,weight).apply { topMargin = dp(6) })
    }
    private fun pair(left: View, right: View) = LinearLayout(this).apply {
        addView(left,LinearLayout.LayoutParams(0,-2,1f))
        addView(right,LinearLayout.LayoutParams(0,-2,1f).apply { leftMargin = dp(10) })
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        root = column()
        root.setOnApplyWindowInsetsListener { v, i ->
            @Suppress("DEPRECATION")
            val side=if(currentRide==null)0 else dp(16)
            v.setPadding(i.systemWindowInsetLeft+side,i.systemWindowInsetTop,
                i.systemWindowInsetRight+side,i.systemWindowInsetBottom)
            i
        }
        setContentView(root)
        garage.selected()?.let { options = it.roads }
        explore=Explore(this)
        plan()
    }

    private fun plan() {
        generation++
        currentRide = null
        root.keepScreenOn = false
        window.attributes=window.attributes.apply { screenBrightness=-1f }
        root.removeAllViews()
        window.statusBarColor=0xfff6f7f2.toInt()
        window.navigationBarColor=paper
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        root.setBackgroundColor(paper)
        root.addView(explore.view(),LinearLayout.LayoutParams(-1,-1))
        root.requestApplyInsets()
    }
    fun here()=fix?.takeIf{it.usable()}?.geo()

    private val fine = Manifest.permission.ACCESS_FINE_LOCATION
    private val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    private var requesting = false
    private fun granted(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

    private fun requestPosition() {
        if (requesting) return
        requesting = true
        prefs.edit().putBoolean("locationAsked",true).apply()
        requestPermissions(arrayOf(fine,coarse),1)
    }

    private fun permissionsHelp() {
        val retry = shouldShowRequestPermissionRationale(fine)
        AlertDialog.Builder(this)
            .setTitle("Allow precise location")
            .setMessage(if (retry)
                "Choose Precise and While using the app to centre the map and start rides. You can still search and plan without GPS."
                else "Open Permissions → Location, allow access while using the app and turn on precise location. You can still search and plan without GPS.")
            .setNegativeButton("Later"){ _,_->pendingStart=null }
            .setOnCancelListener { pendingStart=null }
            .setPositiveButton(if (retry) "Try again" else "App settings") { _,_ ->
                if (retry) requestPosition() else openSettings(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package",packageName,null)))
            }.show()
    }
    private fun openSettings(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { message("Open Location in your phone settings.") }
    }

    fun enableGps() = syncGps(interactive=true)

    // Ask once on entry. After a refusal, retry only from a user action.
    private fun syncGps(interactive: Boolean = false, firstLaunch: Boolean = false) {
        if (!active || currentRide != null || requesting) return
        if (!granted(fine)) {
            stopGps()
            status(if(granted(coarse)) "Precise GPS off" else "Enable GPS")
            if (!prefs.getBoolean("locationAsked",false) && !granted(coarse) && (firstLaunch || interactive)) {
                requestPosition()
            } else if (interactive) permissionsHelp()
            return
        }
        try {
            val enabled=gps.sources()
            if (enabled.isEmpty()) {
                stopGps()
                status("Location off")
                if (interactive) openSettings(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                return
            }
            if (!tracking || interactive || providers!=enabled) {
                if(tracking) gps.removeUpdates(this)
                providers=gps.listen(this)
                tracking=providers.isNotEmpty()
                check(tracking)
                gps.recent(providers)?.let(::onLocationChanged)
            }
            if (pendingStart!=null) {
                val start=pendingStart
                pendingStart=null
                start?.invoke()
                return
            }
            if (here()==null) {
                loseFix("Finding GPS…")
                if (interactive) message("Waiting for precise GPS. Try outside with a clear view of the sky.")
            }
        } catch (_: RuntimeException) {
            stopGps()
            status("Retry GPS")
            if (interactive) message("GPS unavailable. Check location settings.")
        }
    }

    override fun onResume() {
        super.onResume()
        syncGps(firstLaunch=true)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code,names,results)
        when (code) {
            1 -> {
                requesting=false
                syncGps()
                if (!granted(fine)) { pendingStart=null; message("Choose precise location to start guidance.") }
            }
            2 -> if (results.firstOrNull() != PackageManager.PERMISSION_GRANTED)
                message("Notifications off. End the ride inside MotoNZ.")
        }
    }

    private fun Location.geo() = Geo(latitude,longitude)
    private fun status(text:String,ready:Boolean=false){
        gpsStatus?.text=text
        explore.gpsState(text,ready)
    }
    private fun loseFix(status: String) {
        handler.removeCallbacks(expire)
        if (fix != null) {
            fix = null
            explore.gps(null)
        }
        this.status(status)
    }
    private fun stopGps() {
        if (tracking) runCatching { gps.removeUpdates(this) }
        tracking = false
        loseFix("GPS paused")
    }
    override fun onProviderDisabled(provider: String) {
        if (tracking && gps.sources().isEmpty()) loseFix("Location off")
    }
    override fun onProviderEnabled(provider: String) {
        if (tracking) syncGps()
    }
    @Deprecated("Legacy GPS provider")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onLocationChanged(location: Location) {
        if (!active || !tracking || currentRide != null || location.provider !in providers) return
        if (!location.improves(fix)) {
            if(here()==null && location.hasAccuracy() && location.accuracy.isFinite())
                status("Waiting for GPS · ±${ceil(location.accuracy.toDouble()).toInt()} m")
            return
        }
        fix = location
        handler.removeCallbacks(expire)
        handler.postDelayed(expire,6001-(SystemClock.elapsedRealtime()-location.elapsedRealtimeNanos/1000000).coerceIn(0L,6000L))
        status("GPS ±${ceil(location.accuracy.toDouble()).toInt()} m",true)
        explore.gps(location.geo())
    }

    fun <T> runRequest(task: () -> T,
        failure: String = "Couldn’t find a usable route. Check the destination, GPS and connection.",
        done: (T) -> Unit) {
        val request = ++generation
        explore.busy(true)
        io.execute {
            val result = runCatching(task)
            runOnUiThread {
                if (request == generation && active && !isFinishing) {
                    explore.busy(false)
                    result.onSuccess(done).onFailure {
                        message(failure)
                    }
                }
            }
        }
    }
    private fun message(value: String) = Toast.makeText(this,value,Toast.LENGTH_LONG).show()
    val prefs by lazy { getSharedPreferences("rideDisplay",MODE_PRIVATE) }
    var home:Geo?
        get()=prefs.getString("home",null)?.let { coordinates(it) }
        set(g){ prefs.edit().putString("home",g?.let{"${it.lat},${it.lon}"}).apply() }
    fun coordinates(raw:String):Geo? {
        val pair=raw.split(',').map{ it.trim().toDoubleOrNull() }
        if(pair.size!=2)return null
        val g=Geo(pair[0] ?: return null,pair[1] ?: return null)
        return g.takeIf { it.lat in -48.0..-33.0 && it.lon in 165.0..180.0 }
    }
    fun openPack() {
        if(loadingPack || Maps.atlas!=null)return
        loadingPack=true
        packFailed=false
        explore.busy(true)
        io.execute {
            val result=runCatching {
                val hash=assets.open("nz.sha256").bufferedReader().use { it.readText().trim() }
                Pack.open(filesDir,hash){assets.open("nz.zip")}
            }
            runOnUiThread {
                loadingPack=false
                if(isDestroyed || isFinishing) { result.getOrNull()?.close();return@runOnUiThread }
                result.onSuccess { map ->
                    if(Maps.atlas==null) Maps.atlas=map else map.close()
                    explore.loaded()
                }.onFailure {
                    packFailed=true
                    explore.failed()
                }
                explore.busy(false)
            }
        }
    }

    fun chooseDocument(code:Int) {
        val i=Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        runCatching {startActivityForResult(i,code)}.onFailure {message("File picker unavailable")}
    }
    fun savedRoutes() {
        runRequest({ store.list() to runCatching { store.current() }.getOrNull() },
            "Couldn’t read saved routes.") { (routes,last) ->
            if (routes.isEmpty()) return@runRequest message("No saved routes yet.")
            val names = routes.map { if (it.id == last?.id) "Resume · " + it.title else it.title }
            AlertDialog.Builder(this).setTitle("Saved routes").setItems(names.toTypedArray()) { _, i ->
                val item = routes[i]
                if (!item.valid) confirmDelete(item.id)
                else runRequest({ store.load(item.id) },"Route unavailable. Check saved routes.") { ride ->
                    overview(ride,true,last?.takeIf { it.id == ride.id }?.distance)
                }
            }.show()
        }
    }

    private fun confirmDelete(id: String) {
        AlertDialog.Builder(this).setMessage("Delete this route and its recovery point from this phone?")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete") { _,_ ->
                runRequest({ store.delete(id) },"Couldn’t delete route.") { message("Route deleted") }
            }.show()
    }

    fun sectionDemo() {
        val map=Maps.atlas ?: return message("Wait for the NZ map to load.")
        runRequest({map.glenbrookDemo()},"Couldn’t load the Glenbrook demo.") { r->
            preview(r,(r.roadNotes!!.sections.first().start-85).coerceAtLeast(0.0))
        }
    }
    fun demo() {
        val map=Maps.atlas ?: return message("Wait for the NZ map to load.")
        val o=options.copy(offline=true)
        runRequest({
            val from=map.roadPoint(map.towns.first { it.title=="Pukekohe" }.geo,o)
            val to=map.roadPoint(map.towns.first { it.title=="Hamilton" }.geo,o)
            map.route(from,to,o,emptyList()).apply{roadNotes=notes(map.signIndex)}
        },"Couldn’t load the sample route.") { overview(Ride("Pukekohe to Hamilton · sample",it,options=o),false,null,sample=true) }
    }

    // A preview never starts RideService, writes a recovery point or consumes a simulated GPS fix.
    private fun preview(route:Route,at:Double) {
        val panel=column().apply { setBackgroundColor(dark) }
        val dialog=Dialog(this,android.R.style.Theme_Material_NoActionBar)
        val clock=Playback(route,at)
        val demoClock=ZoneClock()
        var virtualMs=0.0
        val advisory=type("",15,Color.WHITE,true).apply {
            pad(10,6);background=surface(0xff143c40.toInt(),10)
            visibility=View.GONE
        }
        val view=RideView(this,route).apply { mode=prefs.getInt("mode",1) }
        val bar=stack(true)
        val title=type("SIMULATION",13,lime,true).apply{letterSpacing=.12f}
        bar.put(title,0,-2,1f)
        val pace=type("1×",16,paper,true).apply{
            gravity=Gravity.CENTER;background=surface(0xff243947.toInt())
            tap {
                clock.rate=when(clock.rate){1.0->2.0;2.0->.5;else->1.0}
                text=when(clock.rate){1.0->"1×";2.0->"2×";else->"½×"}
            }
        }
        bar.put(pace,47,42)
        val cam=type("Chase",14,paper,true).apply{
            gravity=Gravity.CENTER;background=surface(0xff243947.toInt())
            tap {view.high=!view.high;text=if(view.high)"Aerial" else "Chase"}
        }
        bar.put(cam,77,42,left=8)
        bar.put(dot("close","Close preview",0xff263744.toInt(),paper){dialog.dismiss()},42,42,left=9)
        panel.put(bar)
        val caption=type("",18,paper,true).apply {maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END;gravity=Gravity.CENTER_VERTICAL}
        val stats=type("",14,muted,true).clipText()
        val slider=SeekBar(this).apply { max=100000
            thumbTintList=android.content.res.ColorStateList.valueOf(lime)
            progressTintList=android.content.res.ColorStateList.valueOf(lime)
        }
        var playing=false
        var last=0L
        var changed=0L
        val play=button("Play",true){}
        val cycle=button("Bike"){}
        fun show(jump:Boolean=false,update:Boolean=true) {
            val d=clock.distance
            view.simulate(d,if(playing)clock.speed else 0.0,playing,jump)
            if(!update)return
            val cue=route.next(d)
            if(jump)demoClock.reset()
            val book=route.roadNotes
            val zone=demoClock.fix(route,book?.sections.orEmpty(),d,virtualMs.toLong())
            val notice=book?.upcoming(d)?.firstOrNull()
            val note=zone?.label() ?: notice?.let{"${it.title} · ${format(it.at-d)}"}
            advisory.visibility=if(note==null)View.GONE else View.VISIBLE
            advisory.text=note
            val speed=if(playing)"${(clock.speed*3.6).roundToInt()} km/h" else if(view.mode==0)"2D" else modes[view.mode].substringAfter("· ")
            stats.text="$speed    ·    ${format(d)}  /  ${format(route.length)}"
            caption.text=if(route.track)"Follow track" else "${format(cue.at-d)} · ${cue.text}"
            if(!slider.isPressed)slider.progress=(100000*d/route.length).roundToInt()
            cam.visibility=if(view.mode==0)View.GONE else View.VISIBLE
            cycle.text=if(view.mode==0)"3D bike" else "Bike"
        }
        val ch=Choreographer.getInstance()
        val tick=object:Choreographer.FrameCallback {
            override fun doFrame(nanos:Long) {
                if(!playing || !active || !dialog.isShowing) {
                    playing=false;play.text="Play";show();return
                }
                if(last>0) {
                    val dt=(nanos-last)*1e-9
                    virtualMs+=dt.coerceIn(0.0,.25)*clock.rate*1000
                    clock.advance(dt)
                }
                last=nanos
                if(clock.distance>=route.length){
                    playing=false;play.text="Replay";show();return
                }
                val update=nanos-changed>110000000L
                show(update=update)
                if(update)changed=nanos
                ch.postFrameCallback(this)
            }
        }
        fun seek(m:Double) {
            clock.distance=m.coerceIn(.0,route.length)
            last=0L
            show(jump=true)
        }
        play.setOnClickListener {
            ch.removeFrameCallback(tick)
            playing=!playing
            play.text=if(playing)"Pause" else "Play"
            if(playing) {
                if(clock.distance>=route.length)seek(.0)
                if(clock.speed<=0.0)clock.speed=5.0
                last=0;ch.postFrameCallback(tick)
            } else show()
        }
        cycle.setOnClickListener{
            AlertDialog.Builder(this).setTitle("Preview bike").setSingleChoiceItems(modes,view.mode){d,n->
                view.mode=n;d.dismiss();show()
            }.show()
        }
        var resume=false
        slider.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(bar:SeekBar,p:Int,user:Boolean){if(user)seek(route.length*p/100000)}
            override fun onStartTrackingTouch(bar:SeekBar){resume=playing;playing=false;ch.removeFrameCallback(tick)}
            override fun onStopTrackingTouch(bar:SeekBar){if(resume){playing=true;last=0;ch.postFrameCallback(tick)}}
        })
        panel.put(view,-1,0,1f,top=10)
        panel.put(advisory,top=5)
        panel.put(stats,top=10)
        panel.put(caption,h=54)
        panel.put(slider,h=36)
        panel.put(stack(true).apply{
            put(play,0,53,1f)
            put(button("Next turn"){seek(route.cues.firstOrNull { it.at>clock.distance+26 }?.let{it.at-24} ?: route.length)},0,53,1.4f,left=7)
            put(cycle,0,53,1f,left=7)
        },top=5)
        show(jump=true)
        dialog.setContentView(panel)
        panel.setOnApplyWindowInsetsListener{v,i->
            v.setPadding(dp(10)+i.systemWindowInsetLeft,dp(8)+i.systemWindowInsetTop,dp(10)+i.systemWindowInsetRight,dp(10)+i.systemWindowInsetBottom);i
        }
        dialog.setOnDismissListener{playing=false;ch.removeFrameCallback(tick)}
        dialog.show()
        dialog.window?.setLayout(-1,-1)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun overview(ride: Ride, saved: Boolean, resume: Double?, initialKm:Int?=null, sample:Boolean=false) {
        val route = ride.route
        val track=route.track
        val offset=resume ?: 0.0
        val dialog=Dialog(this,android.R.style.Theme_Material_Light_NoActionBar)
        val layout=stack().apply{
            setBackgroundColor(paper)
            setOnApplyWindowInsetsListener {v,i->
                v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom);i
            }
        }
        val bar=stack(true).apply {pad(15,9)}
        bar.put(dot("back","Back",fog){dialog.dismiss()},42,42)
        bar.put(type(ride.title,21,ink,true).clipText(),0,-2,1f,left=12)
        layout.put(bar)
        val panel=column().apply{pad(18,10)}
        val scroller=ScrollView(this).apply {addView(panel);isVerticalScrollBarEnabled=false}
        layout.put(scroller,-1,0,1f)
        dialog.setContentView(layout)
        fun displaySheet(){
            dialog.window?.apply{statusBarColor=paper;navigationBarColor=paper
                decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR}
            dialog.show()
            dialog.window?.setLayout(-1,-1)
        }
        fun label(value:String,size:Int,colour:Int=ink)=type(value,size,if(colour==muted)steel else if(colour==lime)fire else colour,size>=18).apply{pad(0,5)}
        fun button(value:String,primary:Boolean=false,click:()->Unit)=type(value,16,if(primary)paper else ink,true).apply {
            minHeight=dp(51);gravity=Gravity.CENTER;pad(12,12);background=surface(if(primary)fire else fog,16);tap(click)
        }
        panel.put(PaperMap(this).apply{background=surface(fog,22);clipToOutline=true;show(route)},h=212)
        val summary=stack(true)
        summary.put(type(format(route.length),27,ink,true),0,-2,1f)
        summary.put(pill("Preview","play",ink,paper){ preview(route,offset) },-2,44)
        panel.put(summary,h=60,top=6)
        if(!sample && resume==null)panel.put(pill("Compare rides","twisty",fog){
            compareRides(ride,{chosen->
                dialog.dismiss();overview(chosen,false,null,initialKm)
            },::preview)
        },h=47,top=4)
        if(sample) {
            panel.add(label("Preview only · GPS and voice guidance stay off in the simulation.",15,muted))
            displaySheet()
            return
        }
        if(track)panel.add(label("Follow the imported line. No turns or rerouting.",16,muted))
        else {
            val minutes=(route.eta(route.length)/60).roundToInt()
            panel.add(label("About $minutes min · ${route.bendCount()} bends · ${ride.options.style.title}",16,muted))
            for(s in route.stages.dropLast(1))panel.add(label("${format(s.end)} · ${s.stop.title}" +
                (if(s.stop.grade>0)" · ${s.stop.grade} RON" else ""),16))
        }
        val positionNow=here()
        if(positionNow!=null && positionNow.distance(route.geo(offset))>80) {
            val gap=format(positionNow.distance(route.geo(offset)))
            val note=when {
                track -> "Join the track near its start for live tracking."
                resume!=null -> "Start to connect to the remaining stops."
                else -> "Choose Route to start in guidance to add an offline approach."
            }
            panel.add(label("$gap from the planned start. $note",15,steel))
        }
        garage.selected()?.let { bike ->
            panel.add(label("Fuel check · ${bike.name}",18,lime))
            val remaining = EditText(this).apply {
                setTextColor(ink);setHintTextColor(steel);background=surface(fog);pad(12,14)
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                hint = "Current range in km (up to ${bike.rangeKm})"
                setSingleLine()
            }
            val estimate = label("Enter the range left in your tank.",16)
            fun checkFuel() {
                val km = remaining.text.toString().toIntOrNull()
                if (km == null || km !in 0..bike.rangeKm) {
                    estimate.text = "Enter a range between 0 and ${bike.rangeKm} km."
                    return
                }
                val trip = bike.plan(route.length,km)
                val fills=route.stages.filter{it.stop.grade>0 && it.end>offset}
                estimate.text = if(fills.isNotEmpty()){
                    val gap=route.fuelGap(bike,km,offset)
                    if(gap==null)"Estimated reserve maintained with planned ${bike.grade} RON refills."
                    else "Refuel by ${format(gap-offset)} from here · only ${bike.grade} RON stops count."
                } else if (resume == null) trip.describe() else
                    "Resuming here · " + bike.plan(route.length-resume,km).describe() +
                    "\nFrom the start · " + trip.describe()
            }
            remaining.addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) = checkFuel()
                override fun beforeTextChanged(s: CharSequence?,start:Int,count:Int,after:Int) {}
                override fun onTextChanged(s: CharSequence?,start:Int,before:Int,count:Int) {}
            })
            panel.add(remaining)
            panel.add(estimate)
            if(!track)panel.add(button("Find ${bike.grade} RON stops"){
                val km=remaining.text.toString().toIntOrNull()
                val atlas=Maps.atlas
                if(km==null || km !in 0..bike.rangeKm)message("Enter your current range.")
                else if(km<=bike.reserveKm)message("At reserve. Refuel before riding.")
                else if(atlas==null)message("Wait for the NZ map to load.")
                else if(route.fuelGap(bike,km,offset)==null)message("No extra fuel stop needed by this estimate.")
                else runRequest({route.stationChoices(atlas.stations,bike,km,offset)},"Station search failed."){choices->
                    if(!dialog.isShowing || remaining.text.toString().toIntOrNull()!=km)return@runRequest
                    if(choices.isEmpty())message("No mapped ${bike.grade} RON match before reserve. Verify separately.")
                    else AlertDialog.Builder(this).setTitle("Approximate distance · check opening and stock")
                        .setItems(choices.map{(s,d)->"${format(d-offset)} · ${s.title}\n${s.hours.ifBlank { "Hours unknown" }}"} .toTypedArray()){_,i->
                            runRequest({ride.insertFuel(bike,km,offset,choices[i])},"Couldn’t route to this stop within reserve. Try another."){next->
                                if(dialog.isShowing && remaining.text.toString().toIntOrNull()==km){dialog.dismiss();overview(next,false,null,km)}
                            }
                        }.show()
                }
            })
            if(!track && ride.options.offline)panel.add(button("Plan all fuel stops"){
                val km=remaining.text.toString().toIntOrNull()
                val atlas=Maps.atlas
                when{
                    km==null || km !in 0..bike.rangeKm->message("Enter your current range.")
                    km<=bike.reserveKm->message("At reserve. Refuel before riding.")
                    atlas==null->message("Wait for the NZ map to load.")
                    route.fuelGap(bike,km,offset)==null->message("No extra stop needed by this estimate.")
                    else->{
                        estimate.text="Checking road distance and reserve for each refill…"
                        runRequest({runCatching{atlas.withRefills(ride,bike,km,offset)}.getOrNull()}){next->
                            if(dialog.isShowing && remaining.text.toString().toIntOrNull()==km){
                                if(next==null)estimate.text="Couldn’t verify a complete sequence. Try choosing stops individually."
                                else{
                                    val lines=next.route.stages.filter{it.stop.grade==bike.grade}.map{
                                        "${format(it.end)} · ${it.stop.title}"
                                    }
                                    checkFuel()
                                    AlertDialog.Builder(this).setTitle("Review ${bike.grade} RON stops")
                                        .setMessage(lines.joinToString("\n")+"\n\nAssumes full refills. Confirm hours, fuel grade and access.")
                                        .setPositiveButton("Use route"){_,_->dialog.dismiss();overview(next,false,null,km)}
                                        .setNegativeButton("Cancel",null).show()
                                }
                            }
                        }
                    }
                }
            })
            if(initialKm!=null)remaining.setText(initialKm.toString())
            panel.add(label("Estimate only. Assumes full refills. Station locations and fuel availability are unverified.",14,muted))
        }
        if(!track)panel.put(stack(true).apply {
            put(pill("Directions","plan",fog){
                val cues=route.cues.map{format(it.at)+"   "+it.text}
                AlertDialog.Builder(this@MainActivity).setTitle("Directions").setItems(cues.toTypedArray()){_,i->
                    preview(route,(route.cues[i].at-30).coerceAtLeast(0.0))
                }.setNegativeButton("Close",null).show()
            },0,46,1f)
            if(!saved)put(pill("Save ride","saved",fog){
                dialog.dismiss()
                runRequest({store.save(ride)},"Save failed. Check storage."){overview(ride,true,resume,initialKm)}
            },0,46,1f,left=8)
        },top=10)
        panel.put(type("ON YOUR ROUTE",11,steel,true).apply{letterSpacing=.12f},top=21)
        val brief=label("",15).apply{background=surface(fog,14);pad(13,12)}
        val connected=CheckBox(this).apply {
            text="Include forecast, wind and NZTA reports"
            isChecked=prefs.getBoolean("conditions",false)
            setTextColor(ink);buttonTintList=android.content.res.ColorStateList.valueOf(fire)
            minHeight=dp(48)
        }
        fun refreshBrief(){
            RoadBrief.check(route,offset,connected.isChecked)
            brief.text=RoadBrief.current?.summary(offset,System.currentTimeMillis())
        }
        RoadBrief.observer={ if(dialog.isShowing)refreshBrief() }
        connected.setOnCheckedChangeListener{_,value->
            prefs.edit().putBoolean("conditions",value).apply()
            refreshBrief()
        }
        panel.add(connected)
        panel.add(label("Remember this choice. While enabled, rounded route points go to Open-Meteo (CC BY 4.0), including during active rides. NZTA uses a national feed. Coverage is incomplete.",13,muted))
        panel.add(brief)
        panel.put(pill("View cameras and signs","plan",fog){
            val notes=route.roadNotes
            if(notes==null)message("Still checking offline data")
            else {
                val rows=(notes.signs.map{it.at to it.title}+notes.sections.flatMap{
                    listOf(it.start to "Average starts · ${it.site.name}",it.end to "Average ends · ${it.site.name}")
                }).filter{it.first>=offset}.sortedBy{it.first}
                if(rows.isEmpty())message("No alerts matched. Follow posted signs.")
                else AlertDialog.Builder(this).setTitle("Tap to preview · From ride start")
                    .setItems(rows.map{format(it.first)+"   "+it.second}.toTypedArray()){_,i->
                        preview(route,(rows[i].first-130).coerceAtLeast(0.0))
                    }.setNegativeButton("Close",null).show()
            }
        },top=8)
        refreshBrief()
        val reroute = CheckBox(this).apply {
            setTextColor(ink);buttonTintList=android.content.res.ColorStateList.valueOf(fire)
            text = if(ride.options.offline)"Reroute using NZ pack" else "Automatically reroute online"
            minHeight = dp(48)
        }
        if(!track)panel.add(reroute)
        if(!ride.options.offline)panel.add(label("Online rerouting shares your position and remaining stops with Valhalla even when locked. Recheck fuel after changes.",14,muted))
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            panel.add(button("Allow ride notifications") {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),2)
            })
        }
        val gpsLine=type("",14,steel,true).apply {gravity=Gravity.CENTER}
        gpsStatus=gpsLine
        gpsLine.text=when {
            !granted(fine)->"Precise location required"
            gps.sources().isEmpty()->"Location off · Tap Start to enable"
            here()==null->"GPS acquiring · You can start now"
            else->"GPS ready · ±${ceil(fix!!.accuracy.toDouble()).toInt()} m"
        }
        fun begin(from:Double?) {
            if(!dialog.isShowing || currentRide!=null)return
            fun launch(){
                if(!active || !dialog.isShowing || isFinishing)return
                if(RideSession.begin(this,ride,from ?: 0.0,reroute.isChecked,fix)) {
                    dialog.dismiss()
                } else {
                    gpsLine.text="Unable to start · Check location access"
                    syncGps()
                }
            }
            pendingStart=::launch
            syncGps(interactive=true)
        }
        dialog.setOnDismissListener {
            if(gpsStatus===gpsLine){
                pendingStart=null
                gpsStatus=null
                if(currentRide==null && RoadBrief.current?.route===route)RoadBrief.clear()
            }
        }
        if(resume!=null)panel.add(label("Resume from "+format(resume),16,steel))
        layout.put(stack().apply {
            pad(18,10)
            put(gpsLine,top=2)
            put(cta("Start ride","arrow",fire){begin(resume)},top=6)
        })
        if(resume!=null)panel.add(button("Start from beginning"){begin(null)})
        if (!saved && track) panel.add(button("Save offline") {
            dialog.dismiss()
            runRequest({ store.save(ride) },"Save failed. Check storage.") { overview(ride,true,null) }
        })
        panel.add(button("Export GPX track") {
            export = ride
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/gpx+xml").putExtra(Intent.EXTRA_TITLE,"MotoNZ.gpx")
            runCatching { startActivityForResult(intent,2) }.onFailure { export = null; message("No file picker available.") }
        })
        if (saved) panel.add(button("Delete route") { dialog.dismiss(); confirmDelete(ride.id) })

        displaySheet()
    }

    @Deprecated("Android activity result")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code,result,data)
        if (code==3 && result==RESULT_OK) {
            val picked=data?.data ?: return
            val source=runCatching {contentResolver.openInputStream(picked)}.getOrNull() ?: return message("Cannot read file.")
            runRequest({source.use { importGpx(it) }},"Choose one continuous NZ track or route under 5 MB."){overview(it,false,null)}
            return
        }
        if (code != 2) return
        val ride = export ?: return
        export = null
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        io.execute {
            val ok = runCatching {
                requireNotNull(contentResolver.openOutputStream(uri)).bufferedWriter().use { ride.writeGpx(it) }
            }.isSuccess
            runOnUiThread { if (!isDestroyed) message(if (ok) "GPX exported" else "GPX export failed") }
        }
    }

    private fun format(m: Double) = if (m >= 1000) String.format(Locale.US,"%.1f km",m/1000)
        else "${max(0,m.roundToInt())} m"

    fun rideBackground(black:Boolean){
        RideSession.report?.dim(black,SystemClock.elapsedRealtime())
        val shade=if(black)Color.BLACK else dark
        root.setBackgroundColor(shade)
        window.statusBarColor=shade
        window.navigationBarColor=shade
    }
    private fun showRide(ride:Ride) {
        stopGps()
        currentRide=ride
        window.decorView.systemUiVisibility=0
        window.statusBarColor=dark
        window.navigationBarColor=dark
        window.attributes=window.attributes.apply { screenBrightness=-1f }
        root.setBackgroundColor(dark)
        root.removeAllViews()
        root.requestApplyInsets()
        root.keepScreenOn=true
        dash=RidePanel(this,ride) {
            AlertDialog.Builder(this).setMessage("End this ride?").setNegativeButton("Keep riding",null)
                .setPositiveButton("End") { _,_ ->
                    if (RideSession.navigator != null)
                        startService(Intent(this,RideService::class.java).setAction(RideService.END))
                }.show()
        }
        root.addView(dash,LinearLayout.LayoutParams(-1,-1))
    }
    private fun display(state: Guidance?) {
        if (state==null) {
            if(currentRide!=null){plan();syncGps()}
            return
        }
        if(currentRide?.id!=state.ride.id) {
            RideSession.report?.dim(false,SystemClock.elapsedRealtime())
            showRide(state.ride)
        }
        dash.bind(state)
    }
    override fun onStart() {
        super.onStart()
        active = true
        RideSession.observer = ::display
        RideSession.publish()
        if(currentRide==null && Maps.atlas==null && !packFailed)openPack()
    }
    override fun onStop() {
        active = false
        if (RideSession.observer == ::display) RideSession.observer = null
        generation++
        explore.busy(false)
        stopGps()
        super.onStop()
    }
    override fun onDestroy() {
        pendingStart=null
        if(currentRide==null && gpsStatus!=null && RideSession.navigator==null)RoadBrief.clear()
        explore.close()
        io.shutdown()
        super.onDestroy()
    }
}
