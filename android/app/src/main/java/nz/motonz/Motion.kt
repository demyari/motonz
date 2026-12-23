package nz.motonz

import kotlin.math.*

fun angleDiff(target:Double,source:Double)=atan2(sin(target-source),cos(target-source))
fun Route.heading(d:Double,span:Double):Double {
    val a=point(d-span)
    val b=point(d+span)
    return atan2(b.x-a.x,a.y-b.y)
}
fun Route.curvature(d:Double,r:Double)=angleDiff(heading(d+r*.5,r*.5),heading(d-r*.5,r*.5))/r

// The display interpolates confirmed route progress only. No graphics state
// is sent back to the navigator, checkpoint, alert or speech systems.
class FollowMotion(val route:Route) {
    var distance=0.0; private set
    var yaw=0.0; private set
    var camera=0.0; private set
    var lean=0.0; private set
    var steering=0.0; private set
    var speed=0.0; private set
    var acceleration=0.0; private set
    private var start=0.0
    private var goal=0.0
    private var duration=0.0
    private var since=0.0
    private var lastFix=Double.NaN
    private var lastFrame=Double.NaN
    private var initial=true
    private var targetSpeed=0.0
    private var tangent=0.0
    private var velocity=0.0
    private var lastReport=0.0
    private fun place(d:Double,v:Double) {
        distance=d;start=d;goal=d;duration=0.0;velocity=0.0
        speed=v;targetSpeed=v;acceleration=0.0
        yaw=route.heading(d,3.0)
        camera=route.heading(d+4,12.0)
        lean=0.0;steering=0.0;initial=false
    }
    fun report(d:Double,kph:Int?,t:Double) {
        val dt=t-lastFix
        val delta=d-lastReport
        val v=(kph?.div(3.6) ?: if(dt in 0.1..3.0) max(0.0,delta/dt) else 0.0).coerceIn(0.0,85.0)
        if(initial || !dt.isFinite() || dt>2.8 || abs(d-distance)>110 || delta < -10) {
            place(d,v)
        } else {
            sample(t)
            start=distance
            goal=if(d<distance && distance-d<5)distance else d
            if(v<0.8 && abs(goal-start)<3)goal=start
            duration=if(v<0.8) .22 else dt.coerceIn(.35,1.1)
            since=t;targetSpeed=v
            tangent=if(goal>start) min(velocity.coerceAtLeast(0.0)*duration/(goal-start),1.7) else 0.0
        }
        lastReport=d;lastFix=t
    }
    private fun sample(t:Double) {
        if(duration<=0.0)return
        val f=((t-since)/duration).coerceIn(0.0,1.0)
        val a=tangent
        val b=if(targetSpeed<.8)0.0 else 1.0
        val s=f*(a+f*((3-2*a-b)+f*(a+b-2)))
        distance=start+(goal-start)*s.coerceIn(0.0,1.0)
        velocity=(goal-start)/duration*(a+2*f*(3-2*a-b)+3*f*f*(a+b-2))
        if(f==1.0 && t-since>duration+.15)targetSpeed=0.0
    }
    fun frame(t:Double,preview:Double?=null,previewSpeed:Double=0.0,seek:Boolean=false) {
        val dt=if(lastFrame.isNaN())0.016 else (t-lastFrame).coerceIn(0.0,.12)
        lastFrame=t
        if(preview!=null) {
            if(initial || seek || abs(distance-preview)>25)place(preview,previewSpeed)
            distance=preview;targetSpeed=previewSpeed
        } else sample(t)
        val prev=speed
        fun smooth(k:Double)=1-exp(-dt*k)
        speed+=(targetSpeed-speed)*smooth(8.0)
        val a=(speed-prev)/max(.005,dt)
        acceleration+=(a.coerceIn(-8.0,6.0)-acceleration)*smooth(9.0)
        val span=(2.0+speed*.12).coerceAtMost(6.0)
        val angle=route.heading(distance+speed*.048,span)
        val curv=route.curvature(distance+speed*.16,4.0+speed*.24)
        val bank=atan(speed*speed*curv/9.81).coerceIn(-.69,.69)
        lean+=(bank-lean)*smooth(7.0)
        steering+=(atan(curv*1.5).coerceIn(-.36,.36)-steering)*smooth(12.0)
        yaw+=angleDiff(angle,yaw)*smooth(19.0)
        val ahead=route.heading(distance+3.0+speed*.25,10.0+speed*.4)
        val aim=yaw+angleDiff(ahead,yaw).coerceIn(-.43,.43)
        camera+=angleDiff(aim,camera)*smooth(4.8)
    }
}

// Curvature-limited speed profile for simulation. Look ahead for braking.
class Playback(val route:Route,at:Double) {
    var distance=at
    var speed=0.0
    var rate=1.0
    fun advance(elapsed:Double) {
        var left=elapsed.coerceIn(0.0,.25)*rate
        while(left>0) {
            val dt=min(left,.033)
            var desired=min((route.limit(distance) ?: 78)/3.6,30.0)
            for(i in 0..10) {
                val offset=i*7.0
                val curve=abs(route.curvature(distance+offset,8.0))
                desired=min(desired,sqrt(4.4/max(.001,curve)+7*offset))
            }
            desired=min(desired,sqrt(max(0.0,6*(route.length-distance))))
            speed+=(desired-speed).coerceIn(-4.8*dt,3.6*dt)
            distance=min(route.length,distance+speed*dt)
            if(route.length-distance<.05){distance=route.length;speed=0.0}
            left-=dt
        }
    }
}
