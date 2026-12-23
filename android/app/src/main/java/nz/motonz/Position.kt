package nz.motonz

import android.location.*
import android.os.Build
import android.os.SystemClock

// Register independently. Some phones omit one or more providers.
fun LocationManager.sources():List<String> = buildList {
    add(LocationManager.GPS_PROVIDER)
    if(Build.VERSION.SDK_INT>=31) add(LocationManager.FUSED_PROVIDER)
    add(LocationManager.NETWORK_PROVIDER)
}.filter { runCatching { isProviderEnabled(it) }.getOrDefault(false) }

fun LocationManager.listen(listener:LocationListener):List<String> = sources().filter {
    runCatching { requestLocationUpdates(it,1000L,0f,listener) }.isSuccess
}
fun LocationManager.recent(names:List<String>)=names.mapNotNull {
    runCatching { getLastKnownLocation(it) }.getOrNull()
}.filter { it.usable() }.maxByOrNull { it.elapsedRealtimeNanos }

fun Location.usable() = hasAccuracy() && accuracy>0 && latitude in -90.0..90.0 &&
    longitude in -180.0..180.0 && reliable(SystemClock.elapsedRealtime()-elapsedRealtimeNanos/1000000,accuracy)

fun Location.improves(previous:Location?):Boolean {
    if(!usable())return false
    if(previous==null || !previous.usable())return true
    val age=(elapsedRealtimeNanos-previous.elapsedRealtimeNanos)/1000000
    if(age<=0)return false
    // Do not let a weak network reading displace a recent satellite fix.
    if(provider!=previous.provider && age<2500 && accuracy>previous.accuracy+5)return false
    return age>=450 || accuracy+3<previous.accuracy
}
