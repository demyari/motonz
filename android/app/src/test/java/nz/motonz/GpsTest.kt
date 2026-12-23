package nz.motonz
import android.Manifest.permission.*
import android.app.*
import android.location.*
import android.os.*
import android.view.*
import android.widget.*
import java.io.File
import java.time.Duration
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],manifest=Config.NONE,qualifiers="w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GpsTest {
 val both=arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
 val app=RuntimeEnvironment.getApplication()
 val clock=shadowOf(Looper.getMainLooper())
 fun idle(ms:Long=50)=clock.idleFor(Duration.ofMillis(ms))
 val controller=Robolectric.buildActivity(MainActivity::class.java)
 val a=controller.get()
 val gps=shadowOf(a.getSystemService(LocationManager::class.java))
 fun views(root:View):List<View> = listOf(root)+if(root is ViewGroup)(0 until root.childCount).flatMap{ views(root.getChildAt(it)) } else emptyList()
 fun shows(s:String)=views(a.window.decorView).filterIsInstance<TextView>().any{it.text.toString()==s}
 fun click(label:String,window:Window=a.window){
    check(views(window.decorView).first{it.contentDescription==label}.performClick())
    idle()
 }
 fun grant(){
    shadowOf(app).grantPermissions(*both)
    a.onRequestPermissionsResult(1,both,intArrayOf(0,0))
    idle()
 }
 fun fix(accuracyM:Float=6f,age:Long=0)=Location("gps").apply {
    latitude=-37.2;longitude=174.9;accuracy=accuracyM
    time=System.currentTimeMillis()-age
    elapsedRealtimeNanos=SystemClock.elapsedRealtimeNanos()-age*1000000
 }
 @Before fun setup(){
    Maps.atlas=Atlas(File("src/main/assets/nz.zip"))
    shadowOf(app).denyPermissions(*both)
    gps.setLocationEnabled(true);gps.setProviderEnabled("gps",true)
 }
 @After fun stop(){
    controller.pause().stop().destroy()
    Maps.atlas?.close();Maps.atlas=null
 }
 @Test fun firstLaunch(){
    controller.setup();idle()
    val request=checkNotNull(shadowOf(a).lastRequestedPermission)
    check(request.requestedPermissions.toSet()==both.toSet())
    grant()
    check(shows("Finding GPS…"))
    gps.simulateLocation(fix());idle()
    check(a.here()!=null && shows("GPS ±6 m"))
    val map=views(a.window.decorView).filterIsInstance<PaperMap>().first()
    check(map.reference().distance(a.here()!!)<3)
    idle(6100);check(a.here()==null && shows("Finding GPS…"))
    controller.pause().stop();check(a.here()==null)
    controller.restart().start().resume();idle()
    gps.simulateLocation(fix());idle()
    check(a.here()!=null)
 }
 @Test fun priorDenialDoesNotPromptAgain(){
    a.getSharedPreferences("rideDisplay",0).edit().putBoolean("locationAsked",true).apply()
    controller.setup();idle()
    check(shadowOf(a).lastRequestedPermission==null && shows("Enable GPS"))
 }
 @Test fun refusal(){
    controller.setup();idle()
    a.onRequestPermissionsResult(1,both,intArrayOf(-1,-1));idle()
    check(shows("Enable GPS"))
    click("Centre on my GPS position")
    val help=ShadowDialog.getLatestDialog() as AlertDialog
    check(help.isShowing)
    help.getButton(-1).performClick();idle()
    check(shadowOf(a).nextStartedActivity.action==android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    controller.pause().stop()
    shadowOf(app).grantPermissions(*both)
    controller.restart().start().resume();idle()
    gps.simulateLocation(fix());idle()
    check(a.here()!=null)
 }
 @Test fun approximate(){
    controller.setup();idle()
    shadowOf(app).grantPermissions(ACCESS_COARSE_LOCATION)
    a.onRequestPermissionsResult(1,both,intArrayOf(-1,0));idle()
    check(shows("Precise GPS off"))
    gps.simulateLocation(fix());idle();check(a.here()==null)
 }
 @Test fun grantedWithLocationOff(){
    shadowOf(app).grantPermissions(*both)
    gps.setLocationEnabled(false)
    controller.setup();idle()
    check(shadowOf(a).lastRequestedPermission==null)
    check(shows("Location off"))
    click("Centre on my GPS position")
    check(shadowOf(a).nextStartedActivity.action==android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
    controller.pause().stop()
    gps.setLocationEnabled(true);gps.setProviderEnabled("gps",true)
    controller.restart().start().resume();idle()
    gps.simulateLocation(fix());idle();check(a.here()!=null)
 }
 @Test fun cancelPendingSearch(){
    shadowOf(app).grantPermissions(*both)
    controller.setup();idle()
    click("Search places or addresses")
    val d=ShadowDialog.getLatestDialog()
    click("Use my location",d.window!!)
    d.dismiss();idle()
    gps.simulateLocation(fix());idle()
    check(a.here()!=null && !shows("My location"))
 }
 @Test fun searchWaitsForFreshFix(){
    shadowOf(app).grantPermissions(*both)
    controller.setup();idle()
    click("Search places or addresses")
    val d=ShadowDialog.getLatestDialog()
    click("Use my location",d.window!!)
    a.onLocationChanged(fix(80f));idle()
    check(d.isShowing && a.here()==null)
    a.onLocationChanged(fix(age=8000));idle()
    check(d.isShowing && a.here()==null)
    gps.simulateLocation(fix());idle()
    check(!d.isShowing && a.here()!=null && shows("My location"))
 }
}
