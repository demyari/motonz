package nz.motonz

import android.opengl.GLES20.*
import android.opengl.Matrix
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import kotlin.math.*

private const val VERT="""
uniform mat4 vp;
uniform mat4 model;
uniform vec3 eye;
uniform highp float pass;
uniform float brake;
attribute vec3 pos;
attribute vec3 norm;
attribute vec4 tint;
varying mediump vec3 colour;
varying mediump float mist;
varying mediump float height;
void main(){
    if(pass<0.5) {
        gl_Position=vec4(pos.xy,0.99,1.0);
        colour=vec3(0.);
        height=pos.y;
        mist=0.;
        return;
    }
    vec4 world=model*vec4(pos,1.);
    vec3 n=mat3(model)*norm;
    if(pass>1.5)n=n/max(length(n),.00001);
    vec3 sun=normalize(vec3(-0.58,-0.46,0.8));
    float diffuse=abs(dot(n,sun));
    float light=.64+.46*diffuse;
    vec3 c=tint.rgb;
    float d=distance(eye,world.xyz);
    if(pass>1.5) {
        vec3 v=normalize(eye-world.xyz);
        float rim=pow(1.0-clamp(abs(dot(n,v)),0.,1.),3.);
        float spec=pow(clamp(abs(dot(n,normalize(v+sun))),0.,1.),18.);
        colour=c*(.57+.60*diffuse)+vec3(.10,.17,.21)*rim+.25*spec;
        if(pass>2.5)colour=vec3(1.,.035,.018)+brake*vec3(.0,.41,.18);
        mist=0.;
    }else{
        colour=mix(c*light,c,step(.5,tint.a)*(1.-step(1.5,tint.a)));
        if(tint.a>1.5)colour*=mix(.73,1.,smoothstep(0.,8.,pos.z));
        mist=smoothstep(48.,490.,d)*.84+smoothstep(490.,1350.,d)*.16;
    }
    height=0.;
    gl_Position=vp*world;
}
"""
private const val FRAG="""
precision mediump float;
varying mediump vec3 colour;
varying mediump float mist;
varying mediump float height;
uniform highp float pass;
uniform mediump float horizon;
void main(){
    vec3 haze=vec3(.67,.79,.83);
    if(pass<.5){
        float h=max(0.,height-horizon);
        vec3 sky=mix(haze,vec3(.095,.285,.45),smoothstep(0.,.53,h));
        sky+=vec3(.28,.084,.005)*(1.-smoothstep(.0,.14,abs(h-.05)));
        gl_FragColor=vec4(sky,1.);
    }else{
        gl_FragColor=vec4(mix(colour,haze,mist),1.);
    }
}
"""

private class Batch(data:FloatBuffer) {
    private val id=IntArray(1)
    private val count=data.remaining()/10
    init {
        glGenBuffers(1,id,0)
        glBindBuffer(GL_ARRAY_BUFFER,id[0])
        glBufferData(GL_ARRAY_BUFFER,data.remaining()*4,data,GL_STATIC_DRAW)
    }
    fun draw(sectors:List<Sector>?=null,eye:Vec?=null,bearing:Double=0.0,halfWidth:Double=1.0){
        if(count==0)return
        glBindBuffer(GL_ARRAY_BUFFER,id[0])
        glVertexAttribPointer(0,3,GL_FLOAT,false,40,0)
        glVertexAttribPointer(1,3,GL_FLOAT,false,40,12)
        glVertexAttribPointer(2,4,GL_FLOAT,false,40,24)
        if(sectors.isNullOrEmpty() || eye==null) {
            glDrawArrays(GL_TRIANGLES,0,count)
            return
        }
        val sn=sin(bearing);val cs=cos(bearing)
        val slope=hypot(1.0,halfWidth)
        for(sector in sectors){
            val x=sector.x-eye.x;val y=sector.y-eye.y
            val forward=x*sn+y*cs
            if(forward < -sector.radius-24 || forward>520+sector.radius)continue
            val limit=(forward+42)*halfWidth+sector.radius*slope+12
            if(abs(x*cs-y*sn)>limit)continue
            glDrawArrays(GL_TRIANGLES,sector.first,sector.n)
        }
    }
    fun close()=glDeleteBuffers(1,id,0)
}

private class Vehicle(val mode:Int){
    val model=Motorcycle(mode)
    val parts=model.mesh.groupBy { it.joint }.mapValues { (_,faces)->
        val mesh=Geometry(faces.size*30)
        for(f in faces)mesh.tri(f.a,f.b,f.c,f.paint)
        Batch(mesh.buffer())
    }
    fun close()=parts.values.forEach {it.close()}
}

data class NameTag(val text:String,val x:Float,val y:Float,val camera:Boolean=false)
data class Layer(val names:List<NameTag>,val degrees:Float,val loaded:Boolean)
data class Shot(val d:Double,val kph:Int?,val simulation:Boolean,val velocity:Double,
                val mode:Int,val high:Boolean,val orbit:Double,val zoom:Double,val seek:Int,val serial:Long)

class RoadGL(private val route:Route,private val labels:(Layer)->Unit) {
    private val vp=FloatArray(16)
    private val projection=FloatArray(16)
    private val view=FloatArray(16)
    private val model=FloatArray(16)
    private val bike=FloatArray(16)
    private val identity=FloatArray(16).apply{Matrix.setIdentityM(this,0)}
    private val program=glCreateProgram()
    private fun shader(type:Int,source:String){
        val s=glCreateShader(type)
        glShaderSource(s,source);glCompileShader(s)
        val status=IntArray(1)
        glGetShaderiv(s,GL_COMPILE_STATUS,status,0)
        check(status[0]!=0){glGetShaderInfoLog(s)}
        glAttachShader(program,s);glDeleteShader(s)
    }
    init {
        shader(GL_VERTEX_SHADER,VERT);shader(GL_FRAGMENT_SHADER,FRAG)
        for((index,name) in listOf("pos","norm","tint").withIndex())glBindAttribLocation(program,index,name)
        glLinkProgram(program)
        val status=IntArray(1)
        glGetProgramiv(program,GL_LINK_STATUS,status,0)
        check(status[0]!=0){glGetProgramInfoLog(program)}
        glUseProgram(program)
        for(i in 0..2)glEnableVertexAttribArray(i)
        glDepthFunc(GL_LEQUAL)
    }
    private val uVP=glGetUniformLocation(program,"vp")
    private val uModel=glGetUniformLocation(program,"model")
    private val uEye=glGetUniformLocation(program,"eye")
    private val uPass=glGetUniformLocation(program,"pass")
    private val uBrake=glGetUniformLocation(program,"brake")
    private val uHorizon=glGetUniformLocation(program,"horizon")
    private val sky=Batch(Geometry().apply{
        tri(Vec(-1.0,-1.0,0.0),Vec(3.0,-1.0,0.0),Vec(-1.0,3.0,0.0),0)
    }.buffer())
    private val shadow=Batch(Geometry().apply {
        for(i in 0..23){
            fun p(j:Int)=Vec(.39*cos(j*PI/12),1.21*sin(j*PI/12),.0)
            tri(Vec(.0,.0,.0),p(i),p(i+1),0x181c28)
        }
    }.buffer())
    private var vehicle:Vehicle?=null
    private var landscape:Landscape?=null
    private var world=emptyList<Batch>()
    private val loader=Executors.newSingleThreadExecutor()
    @Volatile private var fresh:Landscape?=null
    @Volatile private var busy=false
    private var lastTag=-10.0
    private var serial=-1L
    private var seek=-1
    val motion=FollowMotion(route)
    private var lastTime=0.0
    private var orbit=0.0
    private var zoom=1.0
    private var skyCam=0.0
    private fun stream(d:Double):Landscape? {
        fresh?.let { prepared->
            fresh=null
            if(abs(d-prepared.at)<300) {
                world.forEach { it.close() }
                world=prepared.batches.map { Batch(it) }
                landscape=prepared
                lastTag=-10.0
            }
        }
        val l=landscape
        if(!busy && (l==null || abs(d-l.at)>118 || l.atlas!==Maps.atlas)) {
            busy=true
            loader.execute {
                try { fresh=Landscape(route,d,Maps.atlas) }
                catch(_:InterruptedException) {}
                catch(e:Exception) {android.util.Log.e("MotoFrame","Map preparation failed",e)}
                finally { busy=false }
            }
        }
        return l?.takeIf{ abs(d-it.at)<315 }
    }
    private fun rotate(m:FloatArray,a:Double,x:Float,y:Float,z:Float)=
        Matrix.rotateM(m,0,Math.toDegrees(a).toFloat(),x,y,z)
    private fun pivot(x:Double,y:Double,z:Double,a:Double,wheel:Boolean=false){
        Matrix.translateM(model,0,x.toFloat(),y.toFloat(),z.toFloat())
        if(wheel)rotate(model,a,1f,0f,0f) else rotate(model,a,0f,0f,1f)
        Matrix.translateM(model,0,-x.toFloat(),-y.toFloat(),-z.toFloat())
    }
    fun draw(s:Shot,w:Int,h:Int,t:Double):Boolean {
        val dt=(t-lastTime).coerceIn(.0,.12)
        if(!s.simulation && serial!=s.serial)motion.report(s.d,s.kph,t)
        motion.frame(t,if(s.simulation)s.d else null,s.velocity,s.seek!=seek)
        if(lastTime==0.0){orbit=s.orbit;zoom=s.zoom;skyCam=if(s.high)1.0 else .0}
        lastTime=t;seek=s.seek;serial=s.serial
        val m=motion
        val l=stream(m.distance) ?: return false
        if(vehicle?.mode!=s.mode) {vehicle?.close();vehicle=Vehicle(s.mode)}
        val rig=checkNotNull(vehicle)
        val p=l.relief.at(route.geo(m.distance),.21)
        orbit+=angleDiff(s.orbit,orbit)*(1-exp(-dt*13))
        zoom+=(s.zoom-zoom)*(1-exp(-dt*9))
        skyCam+=((if(s.high)1.0 else 0.0)-skyCam)*(1-exp(-dt*6))
        val bearing=m.camera+orbit
        val aspect=w.toFloat()/h
        val fov=if(aspect<.75f)64.0 else 55.0
        val speed=(m.speed/29).coerceIn(0.0,1.0)
        val back=(11.0+speed*5+skyCam*27)*zoom
        val above=back*(.67+speed*.10+skyCam*.58)
        val eye=p+Vec(-sin(bearing)*back,-cos(bearing)*back,above)
        val pitch=atan2(above,back)-atan(.57*tan(Math.toRadians(fov*.5)))
        val look=eye+Vec(sin(bearing)*cos(pitch),cos(bearing)*cos(pitch),-sin(pitch))*20.0
        Matrix.setLookAtM(view,0,eye.x.toFloat(),eye.y.toFloat(),eye.z.toFloat(),
            look.x.toFloat(),look.y.toFloat(),look.z.toFloat(),0f,0f,1f)
        Matrix.perspectiveM(projection,0,fov.toFloat(),aspect,.65f,2400f)
        Matrix.multiplyMM(vp,0,projection,0,view,0)
        glViewport(0,0,w,h)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        glUniformMatrix4fv(uVP,1,false,vp,0)
        glUniformMatrix4fv(uModel,1,false,identity,0)
        glUniform3f(uEye,eye.x.toFloat(),eye.y.toFloat(),eye.z.toFloat())
        glUniform1f(uHorizon,(tan(pitch)/tan(Math.toRadians(fov*.5))).toFloat())
        glDisable(GL_DEPTH_TEST)
        glEnable(GL_SCISSOR_TEST)
        glScissor(0,h/2,w,h-h/2)
        glUniform1f(uPass,0f);sky.draw()
        glDisable(GL_SCISSOR_TEST)
        glUniform1f(uPass,1f)
        glEnable(GL_DEPTH_TEST)
        world[0].draw()
        val halfWidth=tan(Math.toRadians(fov*.5))*aspect
        world[1].draw(l.sectors[1],eye,bearing,halfWidth)
        world[2].draw(l.sectors[2],eye,bearing,halfWidth)
        // Keep the exact guidance ribbon legible, even behind a tall facade.
        glDisable(GL_DEPTH_TEST)
        world[3].draw()
        Matrix.setIdentityM(bike,0)
        Matrix.translateM(bike,0,p.x.toFloat(),p.y.toFloat(),p.z.toFloat())
        rotate(bike,-m.yaw,0f,0f,1f)
        val scale=((1.80+speed*.51+skyCam*2.10)*min(1.0,aspect*1.74)).toFloat()
        Matrix.scaleM(bike,0,scale,scale,scale)
        glUniformMatrix4fv(uModel,1,false,bike,0)
        shadow.draw()
        glEnable(GL_DEPTH_TEST)
        glClear(GL_DEPTH_BUFFER_BIT)
        rotate(bike,m.lean,0f,1f,0f)
        glUniform1f(uBrake,(-m.acceleration/3.0).coerceIn(0.0,1.0).toFloat())
        for((joint,part) in rig.parts){
            System.arraycopy(bike,0,model,0,16)
            when(joint) {
                1->pivot(.0,-.72,.33,-(m.distance/.33)%(2*PI),true)
                2,3->{
                    pivot(.0,rig.model.axle,.33,-m.steering)
                    if(joint==2)pivot(.0,rig.model.axle,.33,-(m.distance/.33)%(2*PI),true)
                }
                else->{
                    val dive=(m.acceleration*.004).coerceIn(-.033,.02)
                    Matrix.translateM(model,0,0f,0f,(min(0.0,dive)*.62).toFloat())
                    pivot(.0,-.55,.44,dive,true)
                    if(joint==4) {
                        val head=rig.model.head
                        pivot(.0,head.y,head.z,-m.lean*.52)
                    }
                }
            }
            glUniformMatrix4fv(uModel,1,false,model,0)
            glUniform1f(uPass,if(joint==5)3f else 2f)
            part.draw()
        }
        if(t-lastTag>.095) {
            lastTag=t
            val tags=ArrayList<NameTag>()
            val pt=FloatArray(4)
            val out=FloatArray(4)
            route.roadNotes?.marker(m.distance)?.let{ (distance,title)->
                val pole=l.relief.at(route.geo(distance),3.5)
                pt[0]=pole.x.toFloat();pt[1]=pole.y.toFloat();pt[2]=pole.z.toFloat();pt[3]=1f
                Matrix.multiplyMV(out,0,vp,0,pt,0)
                if(out[3] in 9f..420f) {
                    val x=.5f+.5f*out[0]/out[3];val y=.5f-.5f*out[1]/out[3]
                    if(x in .19f.. .81f && y in .13f.. .72f)tags.add(NameTag(title,x,y,true))
                }
            }
            for(st in l.streets) {
                if(tags.size>=3)break
                if(st.name.length !in 3..23 || tags.any{it.text==st.name})continue
                pt[0]=st.point.x.toFloat();pt[1]=st.point.y.toFloat();pt[2]=st.point.z.toFloat()+1;pt[3]=1f
                Matrix.multiplyMV(out,0,vp,0,pt,0)
                if(out[3] !in 15f..190f)continue
                val x=.5f+.5f*out[0]/out[3];val y=.5f-.5f*out[1]/out[3]
                if(x in .14f.. .86f && y in .23f.. .59f && abs(x-.5f)>.13 && tags.none{abs(it.y-y)<.115})
                    tags.add(NameTag(st.name,x,y))
            }
            labels(Layer(tags,Math.toDegrees(bearing).toFloat(),true))
        }
        return true
    }
    fun close(){loader.shutdownNow();vehicle?.close();world.forEach{it.close()};sky.close();shadow.close();glDeleteProgram(program)}
}
