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
import android.speech.tts.TextToSpeech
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
    private var savedAt = 0L
    private var recoveryWarning = false
    private val gps by lazy { getSystemService(LocationManager::class.java) }
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var input: EditText
    private lateinit var bends: CheckBox
    private lateinit var highways: CheckBox
    private lateinit var sealed: CheckBox
    private lateinit var action: Button
    private lateinit var trace: RideView
    private lateinit var distance: TextView
    private lateinit var instruction: TextView
    private lateinit var info: TextView
    private var fix: Location? = null
    private var tracking = false
    private var riding: Progress? = null
    private var speech: TextToSpeech? = null
    private var ready = false
    private var spoken = ""
    private var voice = true
    private var darkMode = false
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
        plan()
    }

    private fun plan() {
        generation++
        riding = null
        currentRide = null
        spoken = ""
        speech?.stop()
        root.keepScreenOn = false
        root.removeAllViews()
        root.setBackgroundColor(dark)
        val box = column()
        root.add(ScrollView(this).apply { addView(box) }, -1)
        box.add(label("MOTO   /   NZ       •       BETA",15,lime))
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
        bends = check("Prefer winding roads",options.bends)
        highways = check("Avoid highways where possible",options.avoidHighways)
        sealed = check("Prefer sealed roads",options.sealed)
        box.add(bends)
        box.add(highways)
        box.add(sealed)
        action = button(if (tracking) "Find route" else "Use GPS",true) {
            if (!tracking) enableGps() else search()
        }
        box.add(action)
        box.add(button("Saved routes & recovery") { savedRoutes() })
        box.add(label("Rides you start are saved privately on this phone. Delete them in Saved routes.",14,muted))
        box.add(label("Search uses Android’s geocoder. Routing sends your start and destination to the public Valhalla server. Road preferences depend on map coverage.",14,muted))
        box.add(label("Early build  •  Foreground only. Use for stationary testing.\n© OpenStreetMap contributors",14,muted))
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
        if (code == 1 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) enableGps()
        else status.text = "Precise location is needed to start."
    }

    private fun Location.geo() = Geo(latitude,longitude)
    private fun Location.fresh() = hasAccuracy() && reliable(SystemClock.elapsedRealtime()-elapsedRealtimeNanos/1000000,accuracy)
    private fun loseFix(message: String) {
        fix = null
        status.text = message
        if (riding != null) pauseGuidance(message)
    }
    private fun pauseGuidance(message: String) {
        trace.position = null
        distance.text = "—"
        instruction.text = message
        info.text = "Guidance paused"
        speech?.stop()
        spoken = ""
    }
    override fun onProviderDisabled(provider: String) = loseFix("GPS disabled")
    override fun onProviderEnabled(provider: String) {}
    @Deprecated("Legacy GPS provider")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onLocationChanged(location: Location) {
        if (!active) return
        if (!location.fresh()) return loseFix("Waiting for accurate GPS")
        if (location.elapsedRealtimeNanos <= (fix?.elapsedRealtimeNanos ?: 0)) return
        fix = location
        handler.removeCallbacks(expire)
        handler.postDelayed(expire,6001-(SystemClock.elapsedRealtime()-location.elapsedRealtimeNanos/1000000).coerceIn(0L,6000L))
        status.text = "GPS ready   ·   ±${location.accuracy.roundToInt()} m"
        if (riding != null) guide(location)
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
    private fun search() {
        if (fix?.fresh() != true) return message("Waiting for precise GPS.")
        destination = input.text.toString().trim()
        if (destination.isBlank()) return message("Enter a destination.")
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken,0)
        val query = destination
        val prefs = Options(bends.isChecked,highways.isChecked,sealed.isChecked)
        val pieces = query.split(',').map { it.trim().toDoubleOrNull() }
        if (pieces.size == 2 && pieces.all { it != null }) {
            val target = Geo(pieces[0]!!,pieces[1]!!)
            if (target.lat !in -48.0..-33.0 || target.lon !in 165.0..180.0) return message("Enter mainland NZ coordinates.")
            calculate(target, query, prefs)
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
                    calculate(Geo(choices[i].latitude,choices[i].longitude), names[i], prefs)
                }.show()
            }
        }
    }
    private fun calculate(target: Geo, name: String, prefs: Options) {
        val from = fix?.takeIf { it.fresh() }?.geo() ?: return message("GPS lost. Try again.")
        options = prefs
        runRequest({ Routing.fetch(from,target,prefs) }) { route ->
            overview(Ride(name,route),false,null)
        }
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

    private fun overview(ride: Ride, saved: Boolean, resume: Double?) {
        val route = ride.route
        val panel = column().apply { setPadding(dp(16),0,dp(16),dp(12)) }
        panel.add(label(ride.title,18))
        panel.add(label(format(route.length),26,lime))
        panel.add(RideView(this,route).apply { position = resume },dp(200))
        val details = if (saved) "Offline trace and ${route.cues.size} directions verified."
            else "Save to keep the route trace and directions offline."
        panel.add(label("$details No offline basemap or rerouting.",15,muted))
        val dialog = AlertDialog.Builder(this).setTitle("Route overview")
            .setView(ScrollView(this).apply { addView(panel) }).setNegativeButton("Close",null).create()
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
                else startRide(ride,here,at)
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

    private fun startRide(ride: Ride, location: Location, at: Double) {
        val route = ride.route
        currentRide = ride
        savedAt = SystemClock.elapsedRealtime()
        recoveryWarning = false
        riding = Progress(route,at)
        root.removeAllViews()
        root.keepScreenOn = true
        trace = RideView(this,route).apply { overview = false }
        distance = label("",42,lime)
        instruction = label("",24)
        info = label("",17,muted)
        val guidance = column().apply { addView(distance); addView(instruction); addView(info) }
        root.add(ScrollView(this).apply { addView(guidance) },0,1f)
        root.add(trace,0,1f)
        val glance = button("Glance") {}
        fun mode() {
            trace.visibility = if (darkMode) View.GONE else View.VISIBLE
            root.setBackgroundColor(if (darkMode) Color.BLACK else dark)
            glance.text = if (darkMode) "Route" else "Glance"
        }
        glance.setOnClickListener { darkMode = !darkMode; mode() }
        mode()
        root.add(pair(glance,button("End ride") {
            AlertDialog.Builder(this).setMessage("End this ride?").setNegativeButton("Keep riding",null)
                .setPositiveButton("End") { _,_ ->
                    io.execute { runCatching { store.finish() }.onFailure {
                        runOnUiThread { message("Couldn’t clear the recovery point.") }
                    } }
                    plan()
                }.show()
        }))
        if (speech == null) speech = TextToSpeech(this) { result ->
            ready = result == TextToSpeech.SUCCESS && (speech?.setLanguage(Locale.forLanguageTag("en-NZ")) ?: -2) >= 0
            if (!ready) message("Voice unavailable. Guidance is visual only.")
        }
        guide(location)
    }
    private fun guide(location: Location) {
        val progress = riding ?: return
        val route = progress.route
        val cue = progress.update(location.geo().relativeTo(route.origin),location.elapsedRealtimeNanos/1000000)
            ?: return pauseGuidance("Off route · Stop to replan")
        if (SystemClock.elapsedRealtime() - savedAt >= 20000) checkpoint()
        val left = route.length-progress.distance
        val ahead = (cue.at-progress.distance).coerceAtLeast(0.0)
        trace.position = progress.distance
        distance.text = if (left <= 8) "Near destination" else if (ahead <= 5) "Now" else format(ahead)
        instruction.text = cue.text
        val speed = if (location.hasSpeed()) "${(location.speed*3.6).roundToInt()} km/h" else "— km/h"
        info.text = "$speed   ·   ${format(left)} left"
        val stage = when {
            ahead <= 50 -> "now"
            ahead <= 300 -> "soon"
            else -> return
        }
        val key = "${cue.at}:$stage"
        if (voice && ready && spoken != key) {
            val prefix = if (stage == "soon") "In ${ahead.roundToInt()} metres. " else ""
            speech?.speak(prefix+cue.text,TextToSpeech.QUEUE_FLUSH,null,key)
            spoken = key
        }
    }
    private fun checkpoint() {
        val ride = currentRide ?: return
        val at = riding?.distance ?: return
        savedAt = SystemClock.elapsedRealtime()
        io.execute {
            runCatching { store.checkpoint(ride,at) }.onFailure {
                runOnUiThread {
                    if (currentRide == ride && !recoveryWarning) {
                        recoveryWarning = true
                        message("Recovery point unavailable.")
                    }
                }
            }
        }
    }
    override fun onStart() {
        super.onStart()
        active = true
        if (tracking) enableGps()
    }
    override fun onStop() {
        active = false
        checkpoint()
        generation++
        action.isEnabled = true
        action.text = if (tracking) "Find route" else "Use GPS"
        handler.removeCallbacks(expire)
        if (tracking) gps.removeUpdates(this)
        loseFix("GPS paused")
        super.onStop()
    }
    override fun onDestroy() {
        speech?.shutdown()
        io.shutdown()
        super.onDestroy()
    }
}
