package com.ghostaku.pocketgolf

import android.app.ActivityManager
import android.graphics.SurfaceTexture
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import golf.Hole
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

// The TextureView lives below the Canvas overlays. No frame is copied to the
// CPU. Surface destruction transfers the texture to the owning GL thread.
@Composable
internal fun courseSurface(hole:Hole,playfield:Boolean=false):CourseLink? {
    val view=LocalView.current
    val supported=remember(view) {
        view.context.getSystemService(ActivityManager::class.java).deviceConfigurationInfo.reqGlEsVersion>=0x30000
    }
    if(view.isAttachedToWindow && !view.isHardwareAccelerated) return null
    return key(hole.site) {
        val link=remember { CourseLink(hole,playfield,supported) }
        AndroidView(modifier=Modifier.fillMaxSize(),factory={ context ->
            TextureView(context).apply { surfaceTextureListener=link }
        })
        link
    }
}

internal class CourseLink(private val hole:Hole,private val playfield:Boolean,private val supported:Boolean):TextureView.SurfaceTextureListener {
    private var worker:RenderWorker?=null
    private var ready by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var latest:ViewFrame?=null

    fun display(cam:MapCamera,w:Float,h:Float):Boolean {
        if(failed) return false
        val frame=ViewFrame(cam,w,h)
        if(latest!=frame) {
            latest=frame
            worker?.request(frame)
        }
        return ready
    }
    val loading get()=!ready && !failed

    // Cap only the GL buffer. Compose still draws type, flags and ball at native resolution.
    private fun bufferSize(texture:SurfaceTexture,width:Int,height:Int):Pair<Int,Int> {
        val w=width.coerceIn(1,900)
        val h=(height.toLong()*w/width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
        texture.setDefaultBufferSize(w,h)
        return w to h
    }

    override fun onSurfaceTextureAvailable(texture:SurfaceTexture,width:Int,height:Int) {
        ready=false
        failed=false
        val (w,h)=bufferSize(texture,width,height)
        val renderer=RenderWorker(texture,hole,playfield,w,h)
        worker=renderer
        renderer.start(supported) {
            if(renderer===worker) failed=true
        }
        latest?.let(renderer::request)
    }
    override fun onSurfaceTextureUpdated(texture:SurfaceTexture) {
        if(texture===worker?.texture) ready=true
    }
    override fun onSurfaceTextureSizeChanged(texture:SurfaceTexture,width:Int,height:Int) {
        val (w,h)=bufferSize(texture,width,height)
        worker?.resize(w,h,latest)
    }
    override fun onSurfaceTextureDestroyed(texture:SurfaceTexture):Boolean {
        worker?.stop()
        worker=null
        ready=false
        return false
    }
}

private class RenderWorker(val texture:SurfaceTexture,private val hole:Hole,
                           private val playfield:Boolean,private var width:Int,private var height:Int) {
    private val thread=HandlerThread("Bay-GL").apply { start() }
    private val handler=Handler(thread.looper)
    private val main=Handler(android.os.Looper.getMainLooper())
    private val pending=AtomicReference<ViewFrame?>()
    private val scheduled=AtomicBoolean()
    @Volatile private var closed=false
    private var display=EGL_NO_DISPLAY
    private var context=EGL_NO_CONTEXT
    private var surface=EGL_NO_SURFACE
    private var gl:GolfGL?=null
    private lateinit var fallback:()->Unit

    private var software:Surface?=null
    private var terrain:Terrain?=null
    fun start(supported:Boolean,onFailure:()->Unit) {
        fallback=onFailure
        handler.post {
            if(closed) return@post
            if(!supported) { useCanvas(); return@post }
            try {
                display=eglGetDisplay(EGL_DEFAULT_DISPLAY)
                check(eglInitialize(display,null,0,null,0))
                val config=arrayOfNulls<EGLConfig>(1)
                val count=IntArray(1)
                val attrs=intArrayOf(EGL_SURFACE_TYPE,EGL_WINDOW_BIT,EGL_RENDERABLE_TYPE,0x40,
                    EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_DEPTH_SIZE,24,EGL_NONE)
                check(eglChooseConfig(display,attrs,0,config,0,1,count,0) && count[0]>0)
                context=eglCreateContext(display,config[0],EGL_NO_CONTEXT,
                    intArrayOf(EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE),0)
                check(context!=EGL_NO_CONTEXT)
                surface=eglCreateWindowSurface(display,config[0],texture,intArrayOf(EGL_NONE),0)
                check(surface!=EGL_NO_SURFACE && eglMakeCurrent(display,surface,surface,context))
                // The mutable Canvas objects in this copy never cross threads.
                val data=Terrain.render(hole).uploadData()
                try { if(!closed) gl=GolfGL(data) } finally { data.atlas.recycle() }
            } catch(e:RuntimeException) { useCanvas(e) }
        }
    }
    private fun releaseGL() {
        gl=null
        if(display==EGL_NO_DISPLAY) return
        eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT)
        if(surface!=EGL_NO_SURFACE) eglDestroySurface(display,surface)
        if(context!=EGL_NO_CONTEXT) eglDestroyContext(display,context)
        eglTerminate(display)
        eglReleaseThread()
        display=EGL_NO_DISPLAY
    }

    // Devices without ES 3 can use the existing depth rasterizer. Keep both
    // the triangle loop and the buffer upload off the input thread.
    private fun useCanvas(cause:RuntimeException?=null) {
        if(cause!=null) Log.w("Bay-GL","Switching to worker Canvas",cause)
        releaseGL()
        if(closed) return
        try {
            terrain=Terrain.render(hole)
            software=Surface(texture)
        } catch(e:RuntimeException) { fail(e) }
    }
    private fun drawCanvas(frame:ViewFrame) {
        val target=software ?: return
        try {
            val c=target.lockCanvas(null)
            try {
                val (camera,w,h)=frame
                c.scale(c.width/w,c.height/h)
                terrain?.draw(c,camera,w,h)
            } finally { target.unlockCanvasAndPost(c) }
        } catch(e:RuntimeException) { fail(e) }
    }
    private fun fail(e:RuntimeException) {
        Log.w("Bay-GL","Texture unavailable",e)
        software?.release()
        software=null
        main.post { fallback() }
    }
    fun resize(w:Int,h:Int,last:ViewFrame?) {
        handler.post { width=w; height=h }
        last?.let(::request)
    }
    fun request(frame:ViewFrame) {
        pending.set(frame)
        schedule()
    }
    // A late frame replaces an older one. Never queue an entire replay.
    private fun schedule() {
        if(closed || !scheduled.compareAndSet(false,true)) return
        handler.post {
            val frame=pending.getAndSet(null)
            val renderer=gl
            if(!closed && renderer!=null && frame!=null) {
                try {
                    renderer.render(frame,width,height,playfield)
                    check(eglSwapBuffers(display,surface))
                } catch(e:RuntimeException) {
                    useCanvas(e)
                    if(!closed) drawCanvas(frame)
                }
            } else if(!closed && frame!=null) drawCanvas(frame)
            scheduled.set(false)
            if(pending.get()!=null) schedule()
        }
    }
    fun stop() {
        closed=true
        handler.post {
            releaseGL()
            software?.release()
            terrain=null
            texture.release()
            thread.quitSafely()
        }
    }
}
