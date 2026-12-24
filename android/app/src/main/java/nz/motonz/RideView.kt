package nz.motonz

import android.content.Context
import android.graphics.*
import android.opengl.EGL14.*
import android.opengl.GLES20
import android.os.*
import android.util.Log
import android.view.*
import android.widget.FrameLayout
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*

private class GraphicsSession(val surface:SurfaceTexture) {
    private val display=eglGetDisplay(EGL_DEFAULT_DISPLAY)
    private var started=false
    private var context=EGL_NO_CONTEXT
    private var window=EGL_NO_SURFACE
    fun start() {
        check(display!=EGL_NO_DISPLAY && eglInitialize(display,null,0,null,0))
        started=true
        val configs=arrayOfNulls<android.opengl.EGLConfig>(1)
        val found=IntArray(1)
        fun choose(depth:Int)=eglChooseConfig(display,intArrayOf(EGL_SURFACE_TYPE,EGL_WINDOW_BIT,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,
            EGL_DEPTH_SIZE,depth,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_NONE),
            0,configs,0,1,found,0) && found[0]>0
        check(choose(24) || choose(16))
        context=eglCreateContext(display,configs[0],EGL_NO_CONTEXT,intArrayOf(EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE),0)
        check(context!=EGL_NO_CONTEXT)
        window=eglCreateWindowSurface(display,configs[0],surface,intArrayOf(EGL_NONE),0)
        check(window!=EGL_NO_SURFACE && eglMakeCurrent(display,window,window,context))
        eglSwapInterval(display,1)
    }
    fun show()=check(eglSwapBuffers(display,window))
    fun release() {
        if(!started)return
        eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT)
        if(window!=EGL_NO_SURFACE)eglDestroySurface(display,window)
        if(context!=EGL_NO_CONTEXT)eglDestroyContext(display,context)
        eglReleaseThread();eglTerminate(display)
    }
}

private class FrameStats(val adapt:(Double)->Unit) {
    private var previous=0L
    private var first=0L
    private val intervals=LongArray(480)
    private var count=0
    private var changes=0
    private var last=0.0
    private var bank=0.0
    private var steering=0.0
    fun present(m:FollowMotion,sim:Boolean) {
        val now=System.nanoTime()
        if(previous==0L || now-previous>1000000000L) {
            first=now;count=0;changes=0;bank=.0;steering=.0
        } else {
            intervals[count++]=(now-previous)/1000
            if(abs(m.distance-last)>.0001)changes++
            bank=max(bank,abs(m.lean))
            steering=max(steering,abs(m.steering))
        }
        last=m.distance;previous=now
        if(count==intervals.size || now-first>=3000000000L) {
            val times=intervals.copyOf(count).sortedArray()
            val fps=count*1e9/(now-first)
            if(changes>5)adapt(fps)
            Log.i("MotoFrame","sim=$sim fps10=${(fps*10).roundToInt()} frames=$count moved=$changes medianUs=${times[count/2]} p95Us=${times[(count-1)*95/100]} bankDeg=${Math.toDegrees(bank).roundToInt()} steerDeg=${Math.toDegrees(steering).roundToInt()}")
            first=now;count=0;changes=0;bank=.0;steering=.0
        }
    }
}

// Owns all GPU resources on one thread. At most one outstanding frame.
private class RenderLoop(val route:Route,surface:SurfaceTexture,val report:(Layer)->Unit,val adjust:(Double)->Unit,val fail:()->Unit) {
    private val thread=HandlerThread("MotoNZ GL").apply{start()}
    private val queue=Handler(thread.looper)
    private val session=GraphicsSession(surface)
    private val pending=AtomicBoolean(false)
    @Volatile private var stopped=false
    private var gl:RoadGL?=null
    private val stats=FrameStats(adjust)
    private var checked=false
    fun frame(s:Shot,w:Int,h:Int) {
        if(stopped || !pending.compareAndSet(false,true))return
        queue.post{
            try {
                if(stopped)return@post
                val r=gl ?: run {
                    session.start()
                    Log.i("MotoFrame","Renderer "+GLES20.glGetString(GLES20.GL_RENDERER))
                    RoadGL(route,report).also{gl=it}
                }
                if(r.draw(s,w,h,System.nanoTime()/1e9)) {
                    if(!checked){
                        check(GLES20.glGetError()==GLES20.GL_NO_ERROR)
                        checked=true
                    }
                    session.show()
                    stats.present(r.motion,s.simulation)
                }
            } catch(e:Exception){
                if(!stopped) {
                    stopped=true
                    Log.e("MotoFrame","Switching to the 2D map",e)
                    fail()
                }
            } finally { pending.set(false) }
        }
    }
    fun stop() {
        stopped=true
        queue.post {
            try {gl?.close()}finally{
                session.release()
                session.surface.release()
                thread.quitSafely()
            }
        }
    }
}

private class Legend(ctx:Context):View(ctx) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val sc=resources.displayMetrics.density
    var layer:Layer?=null
    var readout=""
    private val path=Path()
    override fun onDraw(c:Canvas) {
        val frame=layer ?: return
        p.typeface=Typeface.DEFAULT_BOLD
        p.textAlign=Paint.Align.CENTER
        p.textSize=11f*sc
        if(readout.isNotEmpty()){
            val right=22*sc+p.measureText(readout)
            p.color=0xdf10232f.toInt()
            c.drawRoundRect(9*sc,11*sc,right,34*sc,8*sc,8*sc,p)
            p.color=0xffd1f7f1.toInt()
            c.drawText(readout,(9*sc+right)/2,26*sc,p)
        }
        for(tag in frame.names) {
            val x=tag.x*width;val y=tag.y*height
            val half=p.measureText(tag.text)/2+6*sc
            if(x<half || x+half>width || (y<58*sc && x+half>width-55*sc))continue
            p.color=if(tag.camera)0xffffcf73.toInt() else 0xb8172936.toInt()
            c.drawRoundRect(x-half,y-13*sc,x+half,y+5*sc,5*sc,5*sc,p)
            p.color=if(tag.camera)0xff131b21.toInt() else 0xfff2f7ff.toInt()
            c.drawText(tag.text,x,y,p)
        }
        c.save()
        c.translate(width-27*sc,27*sc)
        c.scale(sc,sc)
        p.color=0xde162531.toInt()
        c.drawCircle(0f,0f,18f,p)
        c.rotate(-frame.degrees)
        path.rewind();path.moveTo(0f,-13f);path.lineTo(-5f,1.5f);path.lineTo(5f,1.5f);path.close()
        p.color=0xffff7542.toInt();c.drawPath(path,p)
        c.rotate(180f);p.color=Color.WHITE;c.drawPath(path,p)
        c.restore()
        p.typeface=Typeface.DEFAULT;p.textAlign=Paint.Align.LEFT;p.textSize=10*sc
        p.color=0xbf0e1a23.toInt();c.drawRect(0f,height-18*sc,width.toFloat(),height.toFloat(),p)
        p.color=Color.WHITE
        c.drawText("© OpenStreetMap contributors  ·  Mapzen",8*sc,height-5*sc,p)
    }
}

class RideView(context:Context,private val route:Route):FrameLayout(context),TextureView.SurfaceTextureListener {
    private val flat=FlatMap(context,route)
    private val surface=TextureView(context)
    private val legend=Legend(context)
    private var loop:RenderLoop?=null
    private var failed=false
    private var active=false
    private var until=0L
    private var playing=false
    private var last2d=0L
    private var shot=Shot(.0,null,false,.0,1,false,.0,1.0,0,0)
    private var paused=true
    private var quality=1.0
    private fun adjustQuality(fps:Double){
        val scale=when {
            fps<19->max(.44,quality*.62)
            fps<34->max(.54,quality*.81).coerceAtMost(quality)
            fps>56->min(1.0,quality+.08)
            else->quality
        }
        if(abs(scale-quality)<.025)return
        quality=scale
        requestLayout()
    }
    // Scale only the GL layer. All text and navigation controls remain native resolution.
    override fun onMeasure(w:Int,h:Int) {
        super.onMeasure(w,h)
        val x=(measuredWidth*quality).roundToInt().coerceAtLeast(1)
        val y=(measuredHeight*quality).roundToInt().coerceAtLeast(1)
        surface.measure(MeasureSpec.makeMeasureSpec(x,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(y,MeasureSpec.EXACTLY))
        surface.pivotX=0f;surface.pivotY=0f
        surface.scaleX=measuredWidth.toFloat()/x
        surface.scaleY=measuredHeight.toFloat()/y
    }
    private var ready=false
    private var attached=false
    var mode=1
        set(value) {
            field=value.coerceIn(0,5)
            shot=shot.copy(mode=max(field,1));sync()
        }
    var high=false
        set(value) {field=value;shot=shot.copy(high=value,orbit=.0,zoom=1.0);wake()}
    val orbiting get()=abs(shot.orbit)>.01 || abs(shot.zoom-1)>.01
    fun recenter(){ high=high }
    init {
        setBackgroundColor(0xff182c36.toInt())
        addView(flat,-1,-1)
        addView(surface,-1,-1)
        addView(legend,-1,-1)
        surface.surfaceTextureListener=this
        surface.alpha=.001f
        legend.visibility=GONE
    }
    private var sleeping=false
    fun sleep(value:Boolean) {
        if(value==sleeping)return
        sleeping=value
        if(active)Choreographer.getInstance().removeFrameCallback(vsync)
        active=false
        ready=false
        if(!sleeping){
            shot=shot.copy(seek=shot.seek+1,serial=shot.serial+1)
            sync()
        }
    }
    fun live(d:Double?,kph:Int?) {
        val lost=d==null
        if(!lost && (paused || d!=shot.d || kph!=shot.kph)) {
            shot=shot.copy(d=d!!,kph=kph,serial=shot.serial+1,seek=shot.seek+if(paused)1 else 0)
        }
        paused=lost
        sync()
    }
    fun simulate(d:Double,velocity:Double,run:Boolean,jump:Boolean) {
        playing=run
        paused=false
        shot=shot.copy(d=d,simulation=true,velocity=velocity,seek=shot.seek+if(jump)1 else 0)
        if(jump || !ready || mode==0 || failed || !run)sync() else wake()
    }
    private fun sync() {
        if(sleeping)return
        val useGL=mode>0 && !failed && !paused
        if(paused)ready=false
        flat.visibility=if(useGL && ready)GONE else VISIBLE
        if(flat.visibility==VISIBLE && (!playing || SystemClock.uptimeMillis()-last2d>95)) {
            flat.overview=paused
            flat.position=if(paused)null else shot.d
            last2d=SystemClock.uptimeMillis()
        }
        surface.alpha=if(useGL && ready)1f else .001f
        legend.visibility=if(useGL && ready)VISIBLE else GONE
        if(useGL)wake()
    }
    private val vsync=object:Choreographer.FrameCallback {
        override fun doFrame(nanos:Long) {
            if(sleeping || !attached || !isShown || windowVisibility!=VISIBLE || paused || failed || mode==0 || loop==null){
                active=false;return
            }
            if(surface.width>0 && surface.height>0)loop?.frame(shot,surface.width,surface.height)
            if(playing || SystemClock.uptimeMillis()<until)Choreographer.getInstance().postFrameCallback(this)
            else active=false
        }
    }
    private fun wake(){
        if(sleeping)return
        until=SystemClock.uptimeMillis()+2300
        if(!active && attached && loop!=null && !paused && !failed && mode>0) {
            active=true
            Choreographer.getInstance().postFrameCallback(vsync)
        }
    }
    override fun onAttachedToWindow(){super.onAttachedToWindow();attached=true;wake()}
    override fun onDetachedFromWindow(){
        attached=false
        if(active)Choreographer.getInstance().removeFrameCallback(vsync)
        active=false
        super.onDetachedFromWindow()
    }
    override fun onWindowVisibilityChanged(visibility:Int){
        super.onWindowVisibilityChanged(visibility)
        if(attached && visibility==VISIBLE)wake()
    }
    override fun onSurfaceTextureAvailable(st:SurfaceTexture,w:Int,h:Int) {
        ready=false
        loop=RenderLoop(route,st,{layer->post {
            if(surface.surfaceTexture===st && attached && !paused && mode>0) {
                legend.layer=layer;legend.invalidate()
                if(!ready){ready=true;sync()}
            }
        }},{fps->post {if(surface.surfaceTexture===st && attached)adjustQuality(fps)}},{post {
            if(surface.surfaceTexture===st){failed=true;sync()
                android.widget.Toast.makeText(context,"3D unavailable · Using 2D map",android.widget.Toast.LENGTH_SHORT).show()}
        }})
        sync()
    }
    override fun onSurfaceTextureSizeChanged(st:SurfaceTexture,w:Int,h:Int){wake()}
    // Count buffers actually consumed by the TextureView, not UI callbacks.
    private var epoch=0L
    private var consumed=0
    override fun onSurfaceTextureUpdated(st:SurfaceTexture){
        if(!shot.simulation || mode==0)return
        val t=SystemClock.uptimeMillis()
        if(!playing || epoch==0L || t-epoch>2500) {
            epoch=t;consumed=0
            legend.readout=if(playing)"" else "Drag to orbit   ·   Pinch to zoom"
        } else {
            consumed++
            if(t-epoch>=1000) {
                val fps=(1000.0*consumed/(t-epoch)).roundToInt()
                legend.readout="$fps FPS"
                epoch=t;consumed=0
            }
        }
    }
    override fun onSurfaceTextureDestroyed(st:SurfaceTexture):Boolean{
        val old=loop ?: return true
        loop=null;ready=false;surface.alpha=.001f
        old.stop()
        return false
    }
    private var x0=0f
    private var y0=0f
    private var orbit0=.0
    private val pinch=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(detector:ScaleGestureDetector):Boolean {
            shot=shot.copy(zoom=(shot.zoom/detector.scaleFactor).coerceIn(.56,2.25));wake()
            return true
        }
    })
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!shot.simulation || mode==0)return super.onTouchEvent(e)
        pinch.onTouchEvent(e)
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN->{x0=e.x;y0=e.y;orbit0=shot.orbit}
            MotionEvent.ACTION_MOVE->if(e.pointerCount==1 && !pinch.isInProgress){
                shot=shot.copy(orbit=orbit0+(e.x-x0)*PI*2/width);wake()
            }
            MotionEvent.ACTION_POINTER_UP->{x0=e.getX(if(e.actionIndex==0)1 else 0);orbit0=shot.orbit}
            MotionEvent.ACTION_UP->if(hypot(e.x-x0,e.y-y0)<context.u(5)){performClick()}
        }
        return true
    }
    override fun performClick():Boolean {super.performClick();recenter();return true}
}
