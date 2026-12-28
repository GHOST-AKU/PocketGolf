package com.ghostaku.pocketgolf

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.FrameLayout
import androidx.compose.runtime.*
import org.godotengine.godot.Godot
import org.godotengine.godot.GodotHost
import org.godotengine.godot.plugin.GodotPlugin
import org.godotengine.godot.plugin.UsedByGodot

internal interface CourseDisplay {
    val loading:Boolean
    fun display(cam:MapCamera,w:Float,h:Float):Boolean
}

internal fun ViewFrame.uniforms(index:Int)=with(cam) {
    floatArrayOf(index.toFloat(),ca.toFloat(),sa.toFloat(),cosPitch.toFloat(),sinPitch.toFloat(),
        eye.x.toFloat(),eye.y.toFloat(),eye.z.toFloat(),relief.toFloat(),
        2*anchorX/width-1,1-2*anchorY/height,2*scale/width,2*scale/height,
        convergence.toFloat(),1/1800f,1-horizon/height,heading.toFloat(),sinPitch.toFloat(),0f,scale)
}

// The engine owns one surface for the lifetime of the Activity. Changing a
// hole never restarts Godot. Native sensors, score and wallet remain in Kotlin.
internal class GodotBay(private val owner:Activity):GodotHost {
    private val engine=Godot.getInstance(owner)
    val bridge=GolfHost(engine)
    override fun getActivity()=owner
    override fun getGodot()=engine
    fun mount():FrameLayout {
        val flags=listOf("--rendering-method","gl_compatibility","--rendering-driver","opengl3",
            "--audio-driver","Dummy","--edge_to_edge","--disable_godot_splash")
        check(engine.initEngine(this,flags,setOf(bridge)))
        return checkNotNull(engine.onInitRenderView(this))
    }
    override fun onGodotForceQuit(instance:Godot) { bridge.present(-1) }
    fun configuration(config:android.content.res.Configuration)=engine.onConfigurationChanged(config)
    fun start()=engine.onStart(this)
    fun resume()=engine.onResume(this)
    fun pause()=engine.onPause(this)
    fun stop()=engine.onStop(this)
    fun destroy() {
        bridge.dispose()
        engine.onDestroy(this)
    }
}

internal class GolfHost(godot:Godot):GodotPlugin(godot) {
    private val ui=Handler(Looper.getMainLooper())
    @Volatile private var serial=0
    @Volatile private var packet=FloatArray(0)
    private var last:ViewFrame?=null
    private var requested=-1
    private var shown by mutableIntStateOf(-2)
    val failed get()=shown == -1
    override fun getPluginName()="GolfHost"

    @UsedByGodot fun sequence():Int=serial
    @UsedByGodot fun pose():FloatArray=packet
    @UsedByGodot fun present(index:Int) {
        ui.post {
            if(index<0 || (!failed && requested==index)) shown=index
        }
    }

    private var times by mutableStateOf("")
    val status get()=when {
        failed -> "Godot 超时或异常 · 原生回退"
        shown<0 -> "Godot · 加载中"
        else -> "Godot 3D · "+times.ifEmpty { "等待连续运镜" }
    }
    @UsedByGodot fun timing(median:Int,p95:Int,width:Int) {
        ui.post { times="${width}px · 中位 ${median}ms · P95 ${p95}ms" }
    }

    fun dispose()=ui.removeCallbacksAndMessages(null)

    fun channel(index:Int)=object:CourseDisplay {
        override val loading get()=shown!=index || requested!=index
        override fun display(cam:MapCamera,w:Float,h:Float):Boolean {
            val next=ViewFrame(cam,w,h)
            if(requested!=index || next!=last) {
                if(requested!=index) {
                    requested=index
                    ui.postDelayed({
                        if(requested==index && shown!=index && !failed) {
                            Log.w("GolfHost","Godot frame timeout, using native renderer")
                            shown=-1
                        }
                    },8000)
                }
                last=next
                packet=next.uniforms(index)
                serial++
            }
            return shown==index
        }
    }
}
