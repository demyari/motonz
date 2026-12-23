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
    private val lime = Color.rgb(184,252,85)
    private val dark = Color.rgb(10,18,24)
    private val muted = Color.rgb(175,197,202)
    private val io = Executors.newSingleThreadExecutor()
    private val store by lazy { RideStore(File(filesDir,"rides")) }
    private var currentRide: Ride? = null
    private var export: Ride? = null
    private val gps by lazy { getSystemService(LocationManager::class.java) }
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var input: EditText
    private var loadingPack=false
    private var packFailed=false
    private val modes=arrayOf("2D · Low power","3D · Roadster","3D · Cruiser","3D · Adventure","3D · Touring","3D · Sport")
    private lateinit var highways: CheckBox
    private lateinit var sealed: CheckBox
    private lateinit var action: Button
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
    private val garage by lazy { Garage(this) }
    private var destination = ""
    private var options = Options(false,false,true)
    private var generation = 0
    private var active = false
    private val expire = Runnable { loseFix("Waiting for a fresh GPS fix") }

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
        root = column()
        root.setOnApplyWindowInsetsListener { v, i ->
            @Suppress("DEPRECATION")
            v.setPadding(i.systemWindowInsetLeft+dp(16), i.systemWindowInsetTop+dp(6),
                i.systemWindowInsetRight+dp(16), i.systemWindowInsetBottom+dp(10))
            i
        }
        setContentView(root)
        garage.selected()?.let { options = it.roads }
        plan()

    }

    private fun plan() {
        generation++
        currentRide = null
        root.keepScreenOn = false
        window.attributes=window.attributes.apply { screenBrightness=-1f }
        root.removeAllViews()
        root.setBackgroundColor(dark)
        val box = column()
        root.add(ScrollView(this).apply { addView(box) }, -1)
        box.add(label("MOTO   /   NZ",15,lime))
        box.add(label("Where to?",36))
        status = label(if (fix == null) "Use GPS to set your starting point" else "GPS ready",16,muted)
        box.add(status)
        input = EditText(this).apply {
            hint = "NZ address, town or lat, lon"
            setText(destination)
            setSingleLine()
            textSize = 19f
            setTextColor(Color.WHITE)
            setHintTextColor(muted)
        }
        box.add(input)
        fun check(title: String, value: Boolean) = CheckBox(this).apply {
            text = title
            textSize = 17f
            minHeight = dp(48)
            isChecked = value
        }
        style=Spinner(this).apply {
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,Style.values().map { it.title+" roads" })
            setSelection(options.style.ordinal)
            minimumHeight=dp(52)
        }
        local=check(if(Maps.atlas!=null)"Route offline · NZ map" else "Offline routing · preparing map",prefs.getBoolean("offline",true))
        local.isEnabled=Maps.atlas!=null
        local.setOnCheckedChangeListener { _,enabled -> if(Maps.atlas!=null)prefs.edit().putBoolean("offline",enabled).apply() }
        highways = check("Avoid highways where possible",options.avoidHighways)
        sealed = check("Prefer sealed roads",options.sealed)
        val bikes = button(garage.selected()?.name ?: "Choose motorcycle") {}
        bikes.setOnClickListener {
            garage.choose(selected()) { selected ->
                generation++
                action.isEnabled = true
                action.text = if (tracking) "Find route" else "Use GPS"
                bikes.text = selected?.name ?: "Choose motorcycle"
                options = selected?.roads ?: Options(false,false,true)
                style.setSelection(options.style.ordinal)
                highways.isChecked = options.avoidHighways
                sealed.isChecked = options.sealed
            }
        }
        box.add(bikes)
        box.add(style)
        box.add(local)
        box.add(highways)
        box.add(sealed)
        action = button(if (tracking) "Find route" else "Use GPS",true) {
            if (loadingPack) message("Preparing offline roads…") else if (!tracking) enableGps() else search()
        }
        box.add(action)
        toolsPanel(box)
        box.add(button("Saved routes & recovery") { savedRoutes() })
        box.add(label("Rides you start are saved privately on this phone. Delete them in Saved routes.",14,muted))
        box.add(label("Online search uses Android’s geocoder. Online routing sends start, stops and destination to Valhalla. Local routing uses the installed map only.",14,muted))
        box.add(label("Early build  •  GPS continues during active rides until you end the ride. Use for stationary testing.\n© OpenStreetMap contributors",14,muted))
    }

    private fun enableGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION),1)
            return
        }
        try {
            if (!gps.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                status.text = "Turn on device location and try again."
                return
            }
            gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
            tracking = true
            status.text = "Waiting for GPS…"
            action.text = "Find route"
        } catch (_: RuntimeException) { status.text = "GPS unavailable. Check location settings." }
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code,names,results)
        if (code == 2) {
            if (results.firstOrNull() != PackageManager.PERMISSION_GRANTED) message("Notifications off. End the ride inside MotoNZ.")
            return
        }
        if (code == 1 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) enableGps()
        else status.text = "Precise location is needed to start."
    }

    private fun Location.geo() = Geo(latitude,longitude)
    private fun Location.fresh() = hasAccuracy() && reliable(SystemClock.elapsedRealtime()-elapsedRealtimeNanos/1000000,accuracy)
    private fun loseFix(message: String) {
        fix = null
        status.text = message
    }
    override fun onProviderDisabled(provider: String) = loseFix("GPS disabled")
    override fun onProviderEnabled(provider: String) {}
    @Deprecated("Legacy GPS provider")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onLocationChanged(location: Location) {
        if (!active || !tracking || currentRide != null) return
        if (!location.fresh()) return loseFix("Waiting for accurate GPS")
        if (location.elapsedRealtimeNanos <= (fix?.elapsedRealtimeNanos ?: 0)) return
        fix = location
        handler.removeCallbacks(expire)
        handler.postDelayed(expire,6001-(SystemClock.elapsedRealtime()-location.elapsedRealtimeNanos/1000000).coerceIn(0L,6000L))
        status.text = "GPS ready   ·   ±${location.accuracy.roundToInt()} m"
    }

    private fun <T> runRequest(task: () -> T,
        failure: String = "Couldn’t find a usable route. Check the destination, GPS and connection.",
        done: (T) -> Unit) {
        val request = ++generation
        action.isEnabled = false
        action.text = "Working…"
        io.execute {
            val result = runCatching(task)
            runOnUiThread {
                if (request == generation && active && !isFinishing) {
                    action.isEnabled = true
                    action.text = if (tracking) "Find route" else "Use GPS"
                    result.onSuccess(done).onFailure {
                        message(failure)
                    }
                }
            }
        }
    }
    private fun message(value: String) = Toast.makeText(this,value,Toast.LENGTH_LONG).show()
    private val prefs by lazy { getSharedPreferences("rideDisplay",MODE_PRIVATE) }
    private val via=mutableListOf<Stop>()
    private var home:Geo?
        get()=prefs.getString("home",null)?.let { coordinates(it) }
        set(g){ prefs.edit().putString("home",g?.let{"${it.lat},${it.lon}"}).apply() }
    private fun coordinates(raw:String):Geo? {
        val pair=raw.split(',').map{ it.trim().toDoubleOrNull() }
        if(pair.size!=2)return null
        val g=Geo(pair[0] ?: return null,pair[1] ?: return null)
        return g.takeIf { it.lat in -48.0..-33.0 && it.lon in 165.0..180.0 }
    }
    private lateinit var style:Spinner
    private lateinit var local:CheckBox
    private fun selected()=Options(style.selectedItemPosition>=2,highways.isChecked,sealed.isChecked,
        Style.values()[style.selectedItemPosition],local.isChecked)
    private fun openPack() {
        if(loadingPack || Maps.atlas!=null)return
        loadingPack=true
        packFailed=false
        status.text="Preparing offline NZ roads…"
        action.isEnabled=false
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
                    local.text="Route offline · NZ map"
                    local.isEnabled=true
                    local.isChecked=prefs.getBoolean("offline",true)
                    status.text=if(fix==null)"NZ map ready · Use GPS or preview a ride" else "GPS ready"
                }.onFailure {
                    packFailed=true
                    local.text="NZ map unavailable · uncheck to use online routing"
                    local.isChecked=true
                    local.isEnabled=true
                    status.text="NZ map unavailable. Free storage and retry in NZ map pack."
                }
                action.isEnabled=true
            }
        }
    }

    private fun inputText()=input.text.toString().trim()
    private fun chooseDocument(code:Int) {
        val i=Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        runCatching {startActivityForResult(i,code)}.onFailure {message("File picker unavailable")}
    }
    private fun resolve(query:String,o:Options,done:(Geo,String)->Unit) {
        coordinates(query)?.let { done(it,query);return }
        if(o.offline) {
            val list=Maps.atlas?.towns.orEmpty().filter { it.title.contains(query,true) }
                .sortedBy { if(it.title.equals(query,true))0 else it.title.length }.take(20)
            if(list.isEmpty())return message("No local town match. Try NZ coordinates.")
            AlertDialog.Builder(this).setTitle("Choose town").setItems(list.map {
                String.format(Locale.US,"%s   %.3f, %.3f",it.title,it.geo.lat,it.geo.lon)
            }.toTypedArray()){_,i->
                runRequest({ Maps.atlas!!.roadPoint(list[i].geo,o) },"No nearby road found."){done(it,list[i].title)}
            }.show()
            return
        }
        runRequest({
            @Suppress("DEPRECATION")
            Geocoder(this,Locale.forLanguageTag("en-NZ")).getFromLocationName(query,6,-48.0,165.0,-33.0,180.0)
                .orEmpty().filter { it.hasLatitude() && it.hasLongitude() && it.countryCode == "NZ" }
        }) { choices ->
            if (choices.isEmpty()) message("No NZ match. Try a town or coordinates.")
            else {
                val names = choices.map { it.getAddressLine(0) ?: "${it.latitude}, ${it.longitude}" }
                AlertDialog.Builder(this).setTitle("Choose destination").setItems(names.toTypedArray()) { _,i ->
                    done(Geo(choices[i].latitude,choices[i].longitude),names[i])
                }.show()
            }
        }
    }
    private fun search() {
        if (fix?.fresh() != true) return message("Waiting for precise GPS.")
        destination=inputText()
        if (destination.isBlank()) return message("Enter a destination.")
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken,0)
        if(loadingPack)return message("Preparing offline roads…")
        val o=selected()
        resolve(destination,o){g,name->calculate(g,name,o)}
    }
    private fun calculate(target: Geo, name: String, prefs: Options) {
        val from = fix?.takeIf { it.fresh() }?.geo() ?: return message("GPS lost. Try again.")
        options = prefs
        val stops=via.toList()
        runRequest({ Maps.calculate(from,target,prefs,stops) },
            if(prefs.offline)"No offline route found. Try a closer road or shorter legs." else "Check GPS, stops and network.") { route ->
            overview(Ride(name,route,options=prefs),false,null)
        }
    }
    private fun loop() {
        if(Maps.atlas==null)return message("Wait for the NZ map to load.")
        val o=selected().copy(offline=true)
        val lengths=listOf(40,80,120,200)
        AlertDialog.Builder(this).setTitle("Offline loop · approximate length").setItems(lengths.map{"$it km"}.toTypedArray()){_,i->
            AlertDialog.Builder(this).setTitle("Head towards").setItems(arrayOf("North","East","South","West")){_,j->
                val start=fix?.takeIf{it.fresh()}?.geo()
                if(start==null)message("Use GPS first.")
                else runRequest({ Maps.loop(start,lengths[i],j*90,o) },"No suitable loop there. Try another direction or length.") {
                    overview(Ride("Round trip",it,options=o),false,null)
                }
            }.show()
        }.show()
    }
    private fun toolsPanel(box:LinearLayout) {
        val list=column()
        fun update(){
            list.removeAllViews()
            via.forEachIndexed { i,v ->list.add(button("Remove · ${v.title}") {via.removeAt(i);update()}) }
        }
        update()
        box.add(list)
        box.add(pair(button("Add stop") {
            val name=inputText()
            if(name.isBlank())message("Type the stop above, then tap Add stop.")
            else if(via.size>=15)message("Up to 15 stops.")
            else if(loadingPack)message("Preparing offline roads…")
            else resolve(name,selected()){g,n->via.add(Stop(g,n));input.setText("");update()}
        },button("Plan loop"){loop()}))
        box.add(pair(button("Ride home"){
            val h=home
            if(h==null)message("Set home first.") else if(loadingPack)message("Preparing offline roads…") else calculate(h,"Home",selected())
        },button("Set home"){
            val g=fix?.takeIf{it.fresh()}?.geo()
            AlertDialog.Builder(this).setTitle("Home on this phone").setMessage("Save the current GPS position as home?")
                .setPositiveButton("Save"){_,_->if(g==null)message("Use GPS first.") else {home=g;message("Home saved")}}
                .setNeutralButton("Forget"){_,_->home=null}.setNegativeButton("Cancel",null).show()
        }))
        box.add(pair(button("Import GPX"){chooseDocument(3)},button("NZ map pack"){
            val map=Maps.atlas
            val details=map?.let { "Offline roads ready · ${it.date}\n${it.towns.size} places · ${it.stations.size} fuel stations · ${it.cameras.size} mapped cameras.\n\nOffline search accepts towns and coordinates. For voice guidance, install an English voice on your phone." }
                ?: "Map unavailable. Allow 150 MB of free storage for the bundled map."
            val prompt=AlertDialog.Builder(this).setTitle("New Zealand map")
                .setMessage(details+"\n\nCoverage varies. © OpenStreetMap contributors, ODbL · Geofabrik · Mapzen Terrain Tiles, NASA JPL and NOAA.")
                .setNegativeButton("Close",null)
            if(map==null)prompt.setPositiveButton("Retry"){_,_->openPack()}
            prompt.show()
        }))
        box.add(button("Try a sample ride · no GPS"){demo()})
        box.add(button("Ride display"){
            AlertDialog.Builder(this).setTitle("Ride display").setSingleChoiceItems(modes,prefs.getInt("mode",1)){_,i->
                prefs.edit().putInt("mode",i).apply()
            }.displayOptions().show()
        })
    }
    private fun AlertDialog.Builder.displayOptions():AlertDialog.Builder =
        setPositiveButton("Done",null).setNeutralButton("Auto glance"){
            _,_->val enabled=!prefs.getBoolean("auto",true)
            prefs.edit().putBoolean("auto",enabled).apply()
            message(if(enabled)"Glance between turns" else "Map always visible")
        }
    private fun savedRoutes() {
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

    private fun demo() {
        val map=Maps.atlas ?: return message("Wait for the NZ map to load.")
        val o=selected().copy(offline=true)
        runRequest({
            val from=map.roadPoint(map.towns.first { it.title=="Pukekohe" }.geo,o)
            val to=map.roadPoint(map.towns.first { it.title=="Hamilton" }.geo,o)
            map.route(from,to,o,emptyList())
        },"Couldn’t load the sample route.") { overview(Ride("Pukekohe to Hamilton · sample",it,options=o),false,null,sample=true) }
    }

    // A preview never starts RideService, writes a recovery point or consumes a simulated GPS fix.
    private fun preview(route:Route,at:Double) {
        val panel=column().apply {setPadding(dp(12),0,dp(12),0)}
        val view=RideView(this,route).apply { overview=false; mode=prefs.getInt("mode",1) }
        val caption=label("",16)
        val slider=SeekBar(this).apply { max=10000 }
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
        panel.add(view,dp(280))
        panel.add(caption)
        panel.add(slider,dp(42))
        panel.add(pair(play,button("Next turn"){show(route.cues.firstOrNull { it.at>d+25 }?.let{it.at-20} ?: route.length)}))
        panel.add(button("Change view"){view.mode=(view.mode+1)%modes.size;message(modes[view.mode])})
        show(d)
        AlertDialog.Builder(this).setTitle("Simulation · no live guidance")
            .setView(ScrollView(this).apply {addView(panel)}).setNegativeButton("Close",null).show()
            .setOnDismissListener { playing=false;handler.removeCallbacks(tick) }
    }

    private fun overview(ride: Ride, saved: Boolean, resume: Double?, initialKm:Int?=null, sample:Boolean=false) {
        val route = ride.route
        val track=route.track
        val offset=resume ?: 0.0
        val dialog = AlertDialog.Builder(this).setTitle(if(track)"GPX track" else "Route overview")
            .setNegativeButton("Close",null).create()
        val panel = column().apply { setPadding(dp(16),0,dp(16),dp(12)) }
        panel.add(label(ride.title,18))
        panel.add(label(format(route.length),26,lime))
        panel.add(RideView(this,route).apply { position = resume },dp(200))
        panel.add(button("Preview ride · simulation",sample){ preview(route,offset) })
        if(sample) {
            panel.add(label("Preview only · GPS and voice guidance stay off in the simulation.",15,muted))
            dialog.setView(ScrollView(this).apply { addView(panel) })
            dialog.show()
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
        val details = if (saved) "Offline trace and ${route.cues.size} directions verified."
            else "Save to keep the route trace and directions offline."
        panel.add(label(details,15,muted))
        val brief=label("",15)
        if(!track)panel.add(button("Weather along route"){
            brief.text="Checking forecast…"
            runRequest({runCatching {route.forecast(offset,System.currentTimeMillis()/1000)}.getOrNull()}) {
                brief.text=it?.let { "Departing now · stops excluded\n$it\nOpen-Meteo · CC BY 4.0" } ?: "Forecast unavailable"
            }
        })
        panel.add(button("Check NZTA events"){
            brief.text="Checking road events…"
            runRequest({runCatching {Traffic.refresh(route,offset)}.getOrNull()}) { events->
                brief.text=when {
                    events==null -> "NZTA feed unavailable."
                    events.isEmpty() -> "No nearby events returned. Coverage is incomplete."
                    else -> "Near route · NZTA · check signs\n"+events.take(12).joinToString("\n") { "${format(it.at-offset)} · ${it.text}" }
                }
            }
        })
        panel.add(brief)
        panel.add(label("Weather shares sampled coordinates with Open-Meteo. NZTA checks use a national feed. Reports and camera locations can be incomplete.",14,muted))
        val reroute = CheckBox(this).apply {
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
        dialog.setView(ScrollView(this).apply { addView(panel) })
        fun begin(offset: Double?) {
            dialog.dismiss()
            if (!tracking) {
                enableGps()
                return message("Wait for GPS, then reopen the saved route.")
            }
            fun position(): Double? {
                val here = fix?.takeIf { it.fresh() } ?: return null
                return route.match(here.geo().relativeTo(route.origin),offset ?: 0.0,
                    if (offset == null) 100.0 else 1200.0)
            }
            val first = position() ?: return message("Get a fresh GPS fix near the start or saved position.")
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
        if (resume != null) panel.add(button("Resume from " + format(resume),true) { begin(resume) })
        panel.add(button("Start from beginning",resume == null) { begin(null) })
        if (!saved) panel.add(button("Save offline") {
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

        dialog.show()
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
        if (tracking) gps.removeUpdates(this)
        tracking = false
        fix = null
        handler.removeCallbacks(expire)
        val route = ride.route
        currentRide = ride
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
            if (currentRide != null) plan()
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
        if (tracking && currentRide == null) enableGps()
    }
    override fun onStop() {
        active = false
        if (RideSession.observer == ::display) RideSession.observer = null
        generation++
        action.isEnabled = true
        action.text = if (tracking) "Find route" else "Use GPS"
        handler.removeCallbacks(expire)
        if (tracking) gps.removeUpdates(this)
        loseFix("GPS paused")
        super.onStop()
    }
    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }
}
