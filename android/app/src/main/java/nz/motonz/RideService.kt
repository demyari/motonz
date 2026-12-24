package nz.motonz

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.*
import android.media.AudioAttributes
import android.os.*
import android.speech.tts.TextToSpeech
import android.widget.Toast
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

// Only accessed on the main thread. The activity detaches its observer in onStop.
// A killed process must recover explicitly from disk with a fresh location.
object RideSession {
    var report:RideReport?=null
    var navigator: Navigator? = null
        private set
    var observer: ((Guidance?) -> Unit)? = null
    var seed:Location?=null
    var connect:(()->Unit)?=null
    fun begin(activity: Activity, ride: Ride, at: Double, automatic: Boolean, location:Location?=null): Boolean {
        if (navigator != null) return false
        seed=location?.takeIf { it.usable() }
        navigator = Navigator(ride,at,automatic && !ride.route.track)
        return try {
            checkNotNull(activity.startForegroundService(Intent(activity,RideService::class.java)))
            publish()
            true
        } catch (_: RuntimeException) {
            clear()
            false
        }
    }
    fun publish() { observer?.invoke(navigator?.state) }
    fun clear() {
        navigator = null
        report=null
        seed=null
        connect=null
        RoadBrief.clear()
        publish()
    }
}

class RideService : Service(), LocationListener {
    private val main = Handler(Looper.getMainLooper())
    private val gps by lazy { getSystemService(LocationManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val store by lazy { RideStore(File(filesDir,"rides")) }
    private val network = Executors.newSingleThreadExecutor()
    private var navigator: Navigator? = null
    private var speaker: TextToSpeech? = null
    private val announcer = Announcer()
    private val display by lazy { getSharedPreferences("rideDisplay",MODE_PRIVATE) }
    private val alerts=Alerts{display.getBoolean("say_"+it,true)}
    private var previous:Location?=null
    private var sources=emptyList<String>()
    private val connected by lazy { getSharedPreferences("rideDisplay",MODE_PRIVATE).getBoolean("conditions",false) }
    private val refresh=object:Runnable {
        override fun run(){
            val state=navigator?.state ?: return
            RoadBrief.check(state.ride.route,state.distance,connected)
            main.postDelayed(this,60000)
        }
    }
    private var ready = false
    private var lastSaved = 0L
    private var lastMessage = ""
    private var lastFix = -1L
    private var warned = false
    private val expiry = Runnable { pause("Waiting for a fresh GPS fix") }
    private fun now() = SystemClock.elapsedRealtime()

    companion object {
        private const val CHANNEL = "ride"
        private const val ID = 40
        const val END = "nz.motonz.END_RIDE"
        private val disk = Executors.newSingleThreadExecutor()
    }
    override fun onBind(intent: Intent?) = null

    private fun notice(text: String): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this,0,
            Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),flags)
        val end = PendingIntent.getService(this,1,Intent(this,RideService::class.java).setAction(END),flags)
        val icon = R.drawable.nav
        return Notification.Builder(this,CHANNEL).setSmallIcon(icon)
            .setContentTitle("MotoNZ · Ride active").setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setCategory(Notification.CATEGORY_NAVIGATION)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true)
            .setOngoing(true).setShowWhen(false)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,icon),
                "End ride",end).build()).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == END) {
            if (navigator != null || RideSession.navigator!=null) {
                RideSession.report?.let{display.edit().putString("report",it.describe(now(),charge())).apply()}
                disk.execute { runCatching { store.finish() }.onFailure { warn("Couldn’t clear recovery point") } }
                release()
            }
            stopSelf()
            return START_NOT_STICKY
        }
        if (navigator != null) return START_NOT_STICKY
        try {
            notifications.createNotificationChannel(NotificationChannel(CHANNEL,"Active rides",NotificationManager.IMPORTANCE_LOW))
            val notification = notice("Waiting for GPS")
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else startForeground(ID,notification)
            navigator = checkNotNull(RideSession.navigator)
            val nav=checkNotNull(navigator)
            RideSession.report=RideReport(now(),charge())
            sources=gps.listen(this)
            check(sources.isNotEmpty())
            persist(nav.state,true)
            RideSession.connect=::connectToStart
            RoadBrief.observer={navigator?.let { render(it.state) }}
            refresh.run()
            val initial=listOfNotNull(RideSession.seed,gps.recent(sources)).filter { it.usable() }.maxByOrNull { it.elapsedRealtimeNanos }
            RideSession.seed=null
            initial?.let(::onLocationChanged)
            if(initial==null)main.postDelayed(expiry,6001)
            runCatching { speaker = TextToSpeech(this) { result ->
                main.post {
                    val tts = speaker ?: return@post
                    ready = result == TextToSpeech.SUCCESS && tts.setLanguage(Locale.forLanguageTag("en-NZ")) >= 0
                    if (ready) {
                        tts.setAudioAttributes(AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        navigator?.state?.let { speak(it) }
                    } else warn("English voice unavailable. Visual guidance only.")
                }
            } }.onFailure { warn("Speech unavailable. Visual guidance only.") }
        } catch (_: RuntimeException) {
            warn("Ride could not start. Check precise location and device location settings.")
            release()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun connectToStart() {
        val nav=navigator ?: return
        val atlas=Maps.atlas ?: return warn("Wait for the offline roads to load.")
        val here=nav.approachFrom(now()) ?: return warn("Waiting for a current position.")
        val state=nav.state
        val route=state.ride.route
        val options=state.ride.options.copy(offline=true)
        render(state)
        network.execute {
            val result=runCatching {
                if(state.distance==0.0)route.withApproach(atlas.route(here,route.origin,options,emptyList()))
                else atlas.route(here,route.end,options,route.remaining(state.distance))
            }.getOrNull()
            main.post {
                if(navigator!==nav)return@post
                if(nav.approached(result,now()))changed(nav.state)
                else if(!nav.acquired)warn("No connection yet. Check GPS and move closer to a mapped road.")
                render(nav.state)
            }
        }
    }
    private fun changed(state:Guidance) {
        RideSession.report?.let{it.changes++}
        speaker?.stop()
        announcer.reset()
        persist(state,true)
        RoadBrief.check(state.ride.route,state.distance,connected)
    }
    private fun warn(text: String) {
        main.post { Toast.makeText(applicationContext,text,Toast.LENGTH_LONG).show() }
    }

    override fun onLocationChanged(location: Location) {
        val nav = navigator ?: return
        if (location.provider !in sources || !location.improves(previous)) {
            if(previous?.usable()!=true && location.hasAccuracy() && location.accuracy.isFinite() && location.accuracy>25f)
                pause("Weak GPS · ±${location.accuracy.roundToInt()} m")
            return
        }
        previous=location
        val time = location.elapsedRealtimeNanos / 1000000
        if (time <= lastFix) return
        lastFix = time
        val fix = NavFix(Geo(location.latitude,location.longitude),time,
            if (location.hasAccuracy()) location.accuracy else Float.NaN,
            if (location.hasSpeed() && location.speed.isFinite()) (location.speed * 3.6).roundToInt() else null)
        if(now()-time in 0..6000)RideSession.report?.accept(fix)
        val token = nav.update(fix,now())
        main.removeCallbacks(expiry)
        main.postDelayed(expiry,(6001 - (now()-time)).coerceIn(1L,6001L))
        render(nav.state)
        if (nav.state.cue != null && now()-lastSaved >= 20000) persist(nav.state,false)
        if (token == null) return
        val old = nav.state.ride
        val via=old.route.remaining(nav.state.distance)
        val keepStart=!nav.acquired && nav.state.distance==0.0
        network.execute {
            val replacement = runCatching {
                if(keepStart)old.route.withApproach(Maps.calculate(fix.here,old.route.origin,old.options))
                else Maps.calculate(fix.here,old.route.end,old.options,via)
            }.getOrNull()
            main.post {
                if (navigator !== nav) return@post
                if (nav.replace(token,replacement,now())) {
                    changed(nav.state)
                }
                render(nav.state)
            }
        }
    }

    private fun persist(state: Guidance, save: Boolean) {
        lastSaved = now()
        disk.execute {
            runCatching {
                if (save) store.save(state.ride)
                store.checkpoint(state.ride,state.distance)
            }.onFailure {
                if (!warned) {
                    warned = true
                    warn("Recovery point unavailable.")
                }
            }
        }
    }

    private fun speak(state: Guidance) {
        if (!ready || now()-lastFix !in 0..6000) return
        val turn=if(display.getBoolean("say_turns",true))announcer.prompt(state) else null
        val text = turn ?: alerts.next(state,RoadBrief.current,System.currentTimeMillis(),now()) ?: return
        val queue=if(turn!=null)TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        if (speaker?.speak(text,queue,null,if(turn!=null)"turn" else "road") == TextToSpeech.ERROR) {
            ready = false
            warn("Speech failed. Visual guidance only.")
        }
    }
    private fun render(state: Guidance) {
        if (state.cue == null) {
            speaker?.stop()
            announcer.reset()
        } else speak(state)
        val cue=state.cue
        val text = if(cue==null) state.status else {
            val d=if(state.ahead>=1000)"${(state.ahead/100).roundToInt()/10.0} km" else "${state.ahead.roundToInt()} m"
            val zone=state.zone?.takeIf{it.phase==Phase.INSIDE}?.label()?.substringBefore('\n')
            "$d · ${cue.text}"+(zone?.let{" · $it"} ?: "")
        }
        if (text != lastMessage) {
            lastMessage = text
            runCatching { notifications.notify(ID,notice(text)) }
        }
        RideSession.publish()
    }
    private fun pause(reason: String) {
        val nav = navigator ?: return
        RideSession.report?.gap()
        nav.pause(reason)
        render(nav.state)
    }
    override fun onProviderDisabled(provider: String) {
        if(gps.sources().isEmpty()) {
            previous=null
            main.removeCallbacks(expiry)
            pause("Location off · Enable in settings")
        }
    }
    override fun onProviderEnabled(provider: String) {}
    @Deprecated("Legacy GPS provider")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    private fun release() {
        main.removeCallbacks(refresh)
        main.removeCallbacks(expiry)
        runCatching { gps.removeUpdates(this) }
        speaker?.stop()
        speaker?.shutdown()
        speaker = null
        ready = false
        navigator = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        RideSession.clear()
    }
    override fun onDestroy() {
        navigator?.let {
            persist(it.state,false)
            release()
        }
        network.shutdownNow()
        super.onDestroy()
    }
}
