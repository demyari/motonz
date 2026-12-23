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
    private lateinit var trace: RideView
    private lateinit var distance: TextView
    private lateinit var instruction: TextView
    private lateinit var info: TextView
    private var fix: Location? = null
    private var tracking = false
    private var darkMode = false
    private var automaticGlance=true
    private lateinit var changeDisplay:()->Unit
    private var mappedCameras=emptyList<Double>()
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
    fun here()=fix?.takeIf{it.fresh()}?.geo()

    private val fine = Manifest.permission.ACCESS_FINE_LOCATION
    private val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    private val provider = LocationManager.GPS_PROVIDER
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
            .setNegativeButton("Later",null)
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
            explore.gpsState(if(granted(coarse)) "Precise GPS off" else "Enable GPS")
            if (!prefs.getBoolean("locationAsked",false) && !granted(coarse) && (firstLaunch || interactive)) {
                requestPosition()
            } else if (interactive) permissionsHelp()
            return
        }
        try {
            if (!gps.isProviderEnabled(provider)) {
                stopGps()
                explore.gpsState("Location off")
                if (interactive) openSettings(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                return
            }
            if (!tracking) {
                gps.requestLocationUpdates(provider,1000L,0f,this)
                tracking = true
                gps.getLastKnownLocation(provider)?.takeIf { it.fresh() }?.let(::onLocationChanged)
            }
            if (here()==null) {
                loseFix("Finding GPS…")
                if (interactive) message("Waiting for precise GPS. Try outside with a clear view of the sky.")
            }
        } catch (_: RuntimeException) {
            stopGps()
            explore.gpsState("Retry GPS")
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
                if (!granted(fine)) message("Tap the GPS button to enable precise location.")
            }
            2 -> if (results.firstOrNull() != PackageManager.PERMISSION_GRANTED)
                message("Notifications off. End the ride inside MotoNZ.")
        }
    }

    private fun Location.geo() = Geo(latitude,longitude)
    private fun Location.fresh() = hasAccuracy() && reliable(SystemClock.elapsedRealtime()-elapsedRealtimeNanos/1000000,accuracy)
    private fun loseFix(status: String) {
        handler.removeCallbacks(expire)
        if (fix != null) {
            fix = null
            explore.gps(null)
        }
        explore.gpsState(status)
    }
    private fun stopGps() {
        if (tracking) runCatching { gps.removeUpdates(this) }
        tracking = false
        loseFix("GPS paused")
    }
    override fun onProviderDisabled(provider: String) {
        if (tracking && this.provider==provider) loseFix("Location off")
    }
    override fun onProviderEnabled(provider: String) {
        if (tracking && this.provider==provider) syncGps()
    }
    @Deprecated("Legacy GPS provider")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onLocationChanged(location: Location) {
        if (!active || !tracking || currentRide != null || location.provider!=provider) return
        if (location.elapsedRealtimeNanos <= (fix?.elapsedRealtimeNanos ?: 0)) return
        if (!location.fresh()) return loseFix("Weak GPS")
        fix = location
        handler.removeCallbacks(expire)
        handler.postDelayed(expire,6001-(SystemClock.elapsedRealtime()-location.elapsedRealtimeNanos/1000000).coerceIn(0L,6000L))
        explore.gpsState("GPS ±${ceil(location.accuracy.toDouble()).toInt()} m",true)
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

    fun demo() {
        val map=Maps.atlas ?: return message("Wait for the NZ map to load.")
        val o=options.copy(offline=true)
        runRequest({
            val from=map.roadPoint(map.towns.first { it.title=="Pukekohe" }.geo,o)
            val to=map.roadPoint(map.towns.first { it.title=="Hamilton" }.geo,o)
            map.route(from,to,o,emptyList())
        },"Couldn’t load the sample route.") { overview(Ride("Pukekohe to Hamilton · sample",it,options=o),false,null,sample=true) }
    }

    // A preview never starts RideService, writes a recovery point or consumes a simulated GPS fix.
    private fun preview(route:Route,at:Double) {
        val panel=column().apply {setPadding(dp(14),dp(25),dp(14),dp(24));setBackgroundColor(dark)}
        val dialog=Dialog(this,android.R.style.Theme_Material_NoActionBar)
        val bar=stack(true)
        bar.put(type("SIMULATION",13,lime,true).apply{letterSpacing=.14f},0,-2,1f)
        bar.put(dot("close","Close preview",0xff263744.toInt(),paper){dialog.dismiss()},42,42)
        panel.put(bar)
        val view=RideView(this,route).apply { overview=false; mode=prefs.getInt("mode",1) }
        val caption=label("",16).apply {maxLines=3;ellipsize=android.text.TextUtils.TruncateAt.END}
        val slider=SeekBar(this).apply { max=10000
            thumbTintList=android.content.res.ColorStateList.valueOf(lime)
            progressTintList=android.content.res.ColorStateList.valueOf(lime)
        }
        var playing=false
        var d=at
        fun show(m:Double){
            d=m.coerceIn(0.0,route.length)
            view.position=d
            val cue=route.next(d)
            caption.text="${format(d)}  /  ${format(route.length)}\n"+(if(route.track)"Follow track" else "${format(cue.at-d)} · ${cue.text}")
            slider.progress=(10000*d/route.length).roundToInt()
        }
        val play=button("Play",true){}
        val cycle=button("View") {view.mode=(view.mode+1)%modes.size;message(modes[view.mode])}
        val tick=object:Runnable {
            override fun run(){
                if(!playing || !active){playing=false;play.text="Play";return}
                show(d+12)
                if(d>=route.length){playing=false;play.text="Replay"} else handler.postDelayed(this,450)
            }
        }
        play.setOnClickListener {
            handler.removeCallbacks(tick)
            playing=!playing
            play.text=if(playing)"Pause" else "Play"
            if(playing){if(d>=route.length)show(0.0);handler.post(tick)}
        }
        slider.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(bar:SeekBar,p:Int,user:Boolean){if(user)show(route.length*p/10000)}
            override fun onStartTrackingTouch(bar:SeekBar){}
            override fun onStopTrackingTouch(bar:SeekBar){}
        })
        panel.add(view,0,1f)
        panel.add(caption)
        panel.add(slider,dp(42))
        panel.put(stack(true).apply{
            put(play,0,53,1f)
            put(button("Next turn"){show(route.cues.firstOrNull { it.at>d+25 }?.let{it.at-20} ?: route.length)},0,53,1.4f,left=7)
            put(cycle,0,53,1f,left=7)
        },top=7)
        show(d)
        dialog.setContentView(panel)
        panel.setOnApplyWindowInsetsListener{v,i->
            v.setPadding(dp(14)+i.systemWindowInsetLeft,dp(10)+i.systemWindowInsetTop,dp(14)+i.systemWindowInsetRight,dp(14)+i.systemWindowInsetBottom);i
        }
        dialog.setOnDismissListener{playing=false;handler.removeCallbacks(tick)}
        dialog.show()
        dialog.window?.setLayout(-1,-1)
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
        panel.put(type("BEFORE YOU GO",11,steel,true).apply{letterSpacing=.12f},top=21)
        panel.space(5)
        val brief=label("",15)
        if(!track)panel.add(button("Weather along route"){
            brief.visibility=View.VISIBLE
            brief.text="Checking forecast…"
            runRequest({runCatching {route.forecast(offset,System.currentTimeMillis()/1000)}.getOrNull()}) {
                brief.text=it?.let { "Departing now · stops excluded\n$it\nOpen-Meteo · CC BY 4.0" } ?: "Forecast unavailable"
            }
        })
        panel.add(button("Check NZTA events"){
            brief.visibility=View.VISIBLE
            brief.text="Checking road events…"
            runRequest({runCatching {Traffic.refresh(route,offset)}.getOrNull()}) { events->
                brief.text=when {
                    events==null -> "NZTA feed unavailable."
                    events.isEmpty() -> "No nearby events returned. Coverage is incomplete."
                    else -> "Near route · NZTA · check signs\n"+events.take(12).joinToString("\n") { "${format(it.at-offset)} · ${it.text}" }
                }
            }
        })
        brief.visibility=View.GONE
        panel.add(brief)
        panel.add(label("Weather shares sampled coordinates with Open-Meteo. NZTA checks use a national feed. Reports and camera locations can be incomplete.",14,muted))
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
        fun begin(offset: Double?) {
            if (here()==null || !granted(fine)) {
                enableGps()
                return
            }
            fun position(): Double? {
                val here = fix?.takeIf { it.fresh() } ?: return null
                return route.match(here.geo().relativeTo(route.origin),offset ?: 0.0,
                    if (offset == null) 100.0 else 1200.0)
            }
            val first = position() ?: return message("Get a fresh GPS fix near the start or saved position.")
            dialog.dismiss()
            runRequest({
                if (!saved) store.save(ride)
                store.checkpoint(ride,first)
            },"Unable to save ride. Check storage.") {
                val at = position()
                val here = fix
                if (at == null || here == null) message("GPS changed. Reopen the saved route.")
                else if (!RideSession.begin(this,ride,at,reroute.isChecked))
                    message("Couldn’t start background guidance.")
            }
        }
        if(resume!=null)panel.add(label("Resume from "+format(resume),16,steel))
        layout.put(stack().apply {
            pad(18,10)
            put(cta("Start ride","arrow",fire){begin(resume)})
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

    private fun showRide(ride: Ride) {
        stopGps()
        val route = ride.route
        currentRide = ride
        window.decorView.systemUiVisibility=0
        window.statusBarColor=dark
        window.navigationBarColor=dark
        root.requestApplyInsets()
        root.removeAllViews()
        root.keepScreenOn = true
        automaticGlance=prefs.getBoolean("auto",true)
        darkMode=false
        mappedCameras=emptyList()
        io.execute {
            val positions=Maps.atlas?.cameras.orEmpty().mapNotNull { g ->
                val (d,side)=route.nearest(g)
                d.takeIf{side<40}
            }.sorted()
            runOnUiThread { if(currentRide===ride)mappedCameras=positions }
        }
        trace = RideView(this,route).apply { overview = false;mode=prefs.getInt("mode",1) }
        distance = label("",42,lime)
        instruction = label("",24)
        info = label("",17,muted)
        val guidance = column().apply { addView(distance); addView(instruction); addView(info) }
        root.add(ScrollView(this).apply { addView(guidance) },0,1f)
        root.add(trace,0,1f)
        val glance = button("Glance") {}
        fun mode() {
            window.attributes=window.attributes.apply {screenBrightness=if(darkMode)0.12f else -1f}
            trace.visibility = if (darkMode) View.GONE else View.VISIBLE
            root.setBackgroundColor(if (darkMode) Color.BLACK else dark)
            glance.text = if (darkMode) "Route" else "Glance"
        }
        changeDisplay=::mode
        glance.setOnClickListener { automaticGlance=false;darkMode = !darkMode; mode() }
        mode()
        root.add(pair(glance,button("End ride") {
            AlertDialog.Builder(this).setMessage("End this ride?").setNegativeButton("Keep riding",null)
                .setPositiveButton("End") { _,_ ->
                    if (RideSession.navigator != null)
                        startService(Intent(this,RideService::class.java).setAction(RideService.END))
                }.show()
        }))
    }
    private fun display(state: Guidance?) {
        if (state == null) {
            if (currentRide != null) { plan(); syncGps() }
            return
        }
        if (currentRide?.id != state.ride.id) showRide(state.ride)
        if (state.cue == null) {
            if(automaticGlance && darkMode){darkMode=false;changeDisplay()}
            trace.position = null
            distance.text = "—"
            instruction.text = state.status
            info.text = "Guidance paused"
            return
        }
        val camera=mappedCameras.any {it-state.distance in 0.0..450.0}
        val event=Traffic.nearby(state.ride.route,state.distance,System.currentTimeMillis())
        if(automaticGlance){
            val quiet=state.ahead>600 && !camera && event==null && !state.ride.route.track
            if(quiet!=darkMode){darkMode=quiet;changeDisplay()}
        }
        trace.position = state.distance
        distance.text = when {
            state.left <= 8 -> "Near destination"
            state.ahead <= 5 -> "Now"
            else -> format(state.ahead)
        }
        instruction.text = when {
            state.ride.route.track && state.left>8 -> "Follow GPX track"
            event!=null && state.ahead>350 -> event.text
            else -> state.cue.text
        }
        val limit=state.ride.route.limit(state.distance)
        info.text = "${state.speed ?: "—"} km/h"+(limit?.let{" · Mapped $it"} ?: "")+
            (if(camera)" · Camera nearby" else " · ${format(state.left)} left")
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
        explore.close()
        io.shutdown()
        super.onDestroy()
    }
}
