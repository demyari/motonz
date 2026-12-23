package nz.motonz

import kotlin.math.roundToInt

data class NavFix(val here: Geo, val time: Long, val accuracy: Float, val speed: Int?)
data class Guidance(
    val ride: Ride, val distance: Double, val cue: Cue? = null,
    val speed: Int? = null, val status: String = "Waiting for GPS"
) {
    val ahead get() = ((cue?.at ?: distance) - distance).coerceAtLeast(0.0)
    val left get() = ride.route.length - distance
}

// Repeated fixes, a minimum observation time and a cooldown protect against GPS jumps.
class DetourGate {
    private var began = -1L
    private var misses = 0
    private var next = 0L
    private var serial = 0L
    private var pending: Long? = null
    fun reset() {
        began = -1L
        misses = 0
        pending = null
    }
    fun miss(now: Long): Long? {
        if (began < 0) began = now
        misses++
        if (misses < 3 || now - began < 5000 || pending != null || now < next) return null
        next = now + 45000
        return (++serial).also { pending = it }
    }
    fun accept(token: Long): Boolean {
        if (pending != token) return false
        pending = null
        return true
    }
}

class Announcer {
    private var last = ""
    fun reset() { last = "" }
    fun prompt(state: Guidance): String? {
        val cue = state.cue ?: return null
        if (state.distance > cue.at + 4 || state.ahead > 300) return null
        val near = state.ahead <= 50
        val key = "${state.ride.id}:${cue.at}:$near"
        if (last == key || !near && last == "${state.ride.id}:${cue.at}:true") return null
        last = key
        return if (near) cue.text else "In ${state.ahead.roundToInt()} metres. " + cue.text
    }
}

class Navigator(initial: Ride, at: Double, private val automatic: Boolean) {
    private var progress = Progress(initial.route, at)
    private val gate = DetourGate()
    private var latest: NavFix? = null
    private var lastTime = -1L
    var state = Guidance(initial,at)
        private set

    fun pause(reason: String) {
        latest = null
        gate.reset()
        progress.interrupt()
        state = Guidance(state.ride,progress.distance,status=reason)
    }

    fun update(fix: NavFix, now: Long): Long? {
        if (fix.time <= lastTime) return null
        if (lastTime >= 0 && fix.time - lastTime > 6000) pause("Reacquiring GPS")
        lastTime = fix.time
        if (!reliable(now - fix.time,fix.accuracy)) {
            pause("Waiting for accurate GPS")
            return null
        }
        latest = fix
        val cue = progress.update(fix.here.relativeTo(progress.route.origin),fix.time)
        if (cue == null) {
            val token = if (automatic) gate.miss(fix.time) else null
            state = Guidance(state.ride,progress.distance,status=when {
                token != null -> "Finding another route…"
                automatic -> "Off route · Guidance paused"
                else -> "Off route · Stop to replan"
            })
            return token
        }
        gate.reset()
        state = Guidance(state.ride,progress.distance,cue,fix.speed,"On route")
        return null
    }

    fun replace(token: Long, route: Route?, now: Long): Boolean {
        if (!gate.accept(token)) return false
        val fix = latest ?: return false
        if (!reliable(now - fix.time,fix.accuracy)) {
            pause("Waiting for accurate GPS")
            return false
        }
        val target = state.ride.route.end
        val close = route?.end?.relativeTo(target)?.let { kotlin.math.hypot(it.x,it.y) < 100 } == true
        val matched = if (close)
            route.match(fix.here.relativeTo(route.origin),0.0,1000.0) else null
        if (matched == null || route == null) {
            state = state.copy(status = "Reroute unavailable · Guidance paused")
            return false
        }
        val ride = Ride(state.ride.title,route,options=state.ride.options)
        progress = Progress(route,matched)
        gate.reset()
        state = Guidance(ride,matched,route.next(matched),fix.speed,"Route updated")
        return true
    }
}
