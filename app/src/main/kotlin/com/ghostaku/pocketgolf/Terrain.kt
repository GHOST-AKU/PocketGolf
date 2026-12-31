package com.ghostaku.pocketgolf

import android.graphics.*
import android.os.Build
import androidx.annotation.RequiresApi
import golf.*
import androidx.core.graphics.PathParser
import androidx.core.graphics.withSave
import kotlin.math.*

internal fun path(d: String): Path = PathParser.createPathFromPathData(d)
internal fun paint(c: Long, stroke: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = c.toInt()
    if (stroke > 0) { style = Paint.Style.STROKE; strokeWidth = stroke }
}

internal const val INK = 0xff101410
internal const val PAPER = 0xfff7f8f2
internal const val WHITE = 0xffffffff
internal const val BLUE = 0xff154dff
internal const val RED = 0xffff3c14
internal const val LOCK = 0xff3af67a
internal const val LIME = 0xffd6ff49
/** Crisp paths in all camera positions. Cache geometry in metres, never magnified pixels. */
private class Draped(points:List<V>,val fill:Long,val border:Long=0L,val metres:Float=0f) {
    val shape=Path().apply { contour(points) }
    private val box=RectF().also {
        shape.computeBounds(it,true)
        it.inset(-metres,-metres)
    }
    fun visible(clip:Rect)=box.left<=clip.right && box.top<=clip.bottom &&
        box.right>=clip.left && box.bottom>=clip.top
}

internal fun Path.project(points:List<V>,camera:MapCamera,close:Boolean=true) {
    rewind()
    appendProjected(points,camera,close)
}

internal fun Path.appendProjected(points:List<V>,camera:MapCamera,close:Boolean=true) {
    val p=points.first()
    moveTo(camera.x(p),camera.y(p))
    for(i in 1 until points.size) {
        val v=points[i]
        lineTo(camera.x(v),camera.y(v))
    }
    if(close) close()
}

private data class LandColor(val rough:Long,val fringe:Long,val light:Long,val dark:Long,val sea:Long)
private fun palette(site:Site)=when(site) {
    Site.TIDE,Site.CRESCENT,Site.REEFS -> LandColor(0xff0ac778,0xff53e939,0xffb1fa46,0xff94f143,0xff009c6a)
    Site.PINES,Site.MILL -> LandColor(0xff00ad65,0xff49db55,0xff9ef548,0xff81ee45,0xff007950)
    Site.GROVE -> LandColor(0xff20c96a,0xff92e534,0xffc6fa49,0xffacf33c,0xff009554)
    Site.ISLE,Site.MIRROR -> LandColor(0xff11ca83,0xff5ee949,0xffacfa46,0xff8af139,0xff00996a)
    Site.SHELL,Site.SPIT,Site.SALT -> LandColor(0xff68d582,0xff7dec38,0xffc2f547,0xffabf338,0xff05a9ed)
    Site.CLIFF,Site.BEACON -> LandColor(0xff00b790,0xff39df6d,0xff9af349,0xff78eb49,0xff086cdd)
    else -> LandColor(0xff10cb81,0xff64ee58,0xffb5fa54,0xff96f246,0xff079eef)
}

class Terrain private constructor(private val hole:Hole) {
    companion object {
        fun render(h:Hole)=Terrain(h)
        // Called by a worker. Publish only once the vector plan is ready.
        internal fun plan(h:Hole)=Terrain(h).apply { coast; mesh }
    }

    private val mesh by lazy(LazyThreadSafetyMode.NONE) { ReliefMesh(hole) }
    private val color=palette(hole.site)
    private val block=CourseBlock(hole)
    private val ink=HazardInk(hole,sea=color.sea)
    private val worldToCanvas=Matrix()
    private val values=FloatArray(9)
    private val bounds=RectF((-block.half).toFloat(),(-block.back).toFloat(),
        block.half.toFloat(),block.top.toFloat())
    internal val putting=GreenOverlay(hole)
    private val turf=ArrayList<Draped>()
    private val onTop=ArrayList<Draped>()
    private val props=Props(hole)
    private val fill=paint(WHITE)
    private val stroke=paint(INK,1f).apply { strokeJoin=Paint.Join.ROUND }
    private val flags=mutableListOf<V>()
    private val u=(hole.length/235).coerceIn(.13,1.0)
    private fun ground(x:Double,y:Double)=V(x,y)

    // The decorative coastline belongs to the overhead plan only. Keep
    // the vertical cut, atlas bounds and playable white stakes independent.
    private val coast by lazy(LazyThreadSafetyMode.NONE) {
        val edge=hole.width
        val beach=when(hole.site) {
            Site.CLIFF,Site.BEACON -> 0xff304c52
            Site.SHELL,Site.SPIT,Site.SALT,Site.LOCK,Site.CLUB,Site.RETURN,Site.SAIL,Site.CURRENT -> 0xffffe197
            else -> color.sea
        }
        val bottom=-hole.margin
        val top=hole.length+hole.margin
        // The white stakes still mark the rules boundary. Extend the earth
        // past it into an irregular headland, with an open sea on the lee side.
        val startY=bottom+edge*.12
        val endY=top-edge*.12
        val phase=hole.site.ordinal*2.37
        fun shoreline(side:Int,y:Double):Double {
            val wave=sin(.042*y+phase)+.56*sin(.119*y-phase)+.26*cos(.207*y)
            val reach=when(hole.site) {
                Site.CLIFF,Site.BEACON,Site.SAIL -> if(side<0) 1.6 else .04
                Site.RETURN,Site.CLUB -> if(side<0) .04 else 1.52
                Site.SPIT -> .02+.085*sin(phase+y*.021)*side
                Site.CURRENT -> .46+.42*cos(y*.026)*side
                Site.SALT,Site.LOCK -> if(side<0) .34 else .08
                Site.SHELL -> .07
                else -> .48
            }
            return side*edge*(1.0+max(.015,.13+reach+wave*.092))
        }
        fun coast(sign:Int)=List(97) {
            val y=startY+it*(endY-startY)/96
            ground(shoreline(sign,y),y)
        }
        fun cape(sign:Int):List<V> {
            val y=if(sign==1) endY else startY
            val x0=shoreline(-sign,y)
            val x1=shoreline(sign,y)
            return List(47) {
                val a=(it+1)*PI/48
                val x=(x0+x1)*.5+(x0-x1)*.5*cos(a)
                val tip=(.86+.12*sin(a*4+phase)+.09*cos(a*7))*edge
                ground(x,y+sign*tip*sin(a))
            }
        }
        // Exposed hazards cut into the coast. The spit has water on both
        // flanks, the cliff has a single deep bay on the eastern side.
        val inlets=if(hole.site==Site.CLIFF || hole.site==Site.SPIT) hole.lakes else emptyList()
        fun headland(sign:Int):List<V> {
            val shore=coast(sign)
            val inlet=inlets.firstOrNull { sign*it.x>0 } ?: return shore
            val rim=List(97) { i ->
                val angle=if(sign>0) (96-i)*PI/48 else (i-48)*PI/48
                inlet.point(angle)
            }.filter { sign*it.x<sign*shoreline(sign,it.y) }
            if(rim.isEmpty()) return shore
            return shore.takeWhile { it.y<rim.first().y }+rim+shore.dropWhile { it.y<=rim.last().y }
        }
        val perimeter=headland(-1)+cape(1)+headland(1).asReversed()+cape(-1)
        buildList {
            if(beach!=color.sea) {
                add(Draped(perimeter,beach,0xff12bafa,(31*u).toFloat()))
                add(Draped(perimeter,beach,0xff7defff,(17*u).toFloat()))
            }
            add(Draped(perimeter,color.rough,beach,if(beach==color.sea) 0f else (8*u).toFloat()))
        }
    }

    init {
        val edge=hole.width
        val bottom=-hole.margin
        val top=hole.length+hole.margin
        val phase=hole.site.ordinal*2.37
        // A second cut of long grass follows each dogleg, within the playable
        // field. Unlike the turf it has no implication for lie or collisions.
        val shoulders=ArrayList<V>()
        for(side in listOf(-1,1)) {
            for(i in 0..108) {
                val t=(if(side<0) i else 108-i)/108.0
                val y=-hole.margin*.6+t*(hole.length+hole.margin*1.2)
                val cut=hole.fairway(y)
                val delta=u*(24+8*cos(y*.093+phase)+5*sin(y*.157))
                val x=cut.center+side*(cut.half+delta)
                shoulders.add(ground(x,y))
            }
        }
        turf+=Draped(shoulders,0x2989ff76)
        // Mowing bands follow the actual centre line. Both long edges are
        // sampled on the height field, so the stripes turn with doglegs.
        val start=hole.cuts.first().y
        val end=hole.cuts.last().y
        val count=ceil((end-start)/(if(hole.length<50) 2.7 else 11.0)).toInt()
        val delta=(end-start)/count
        fun side(s:Int,y:Double):V {
            val line=hole.fairway(y)
            return ground(line.center+line.half*s,y)
        }
        fun seam(i:Int):List<V> = List(17) {
            val f=it/16.0
            val y=start+delta*i
            val shift=if(hole.site.ordinal%2==0) .64 else -.64
            val yp=y+if(i==0 || i==count) 0.0 else shift*delta*(f-.5)
            val cut=hole.fairway(yp)
            ground(cut.center+cut.half*(2*f-1),yp)
        }
        val edgeA=List(count*6+1) { side(-1,start+it*delta/6) }
        val edgeB=List(count*6+1) { side(1,start+it*delta/6) }
        turf+=Draped(edgeA+edgeB.asReversed(),color.light,color.fringe,(7*u).toFloat())
        for(i in 0 until count step 2) {
            val a=seam(i)
            val b=seam(i+1)
            fun join(s:Int,p:V,q:V)=List(5) { side(s,p.y+(q.y-p.y)*(it+1)/6) }
            turf+=Draped(a+join(1,a.last(),b.last())+b.asReversed()+join(-1,b.first(),a.first()),color.dark)
        }
        hole.island?.let {
            turf+=Draped(it.bank.outline,color.light)
        }
        turf+=Draped(hole.green.outline,LIME,0xff76eb36,(6*u).toFloat())
        val tx=min(6.0,hole.width*.17)
        val ty=min(4.0,hole.length*.06)
        onTop+=Draped(listOf(ground(-tx,-ty),ground(tx,-ty),ground(tx,ty),ground(-tx,ty)),
            0xff6be945,0xff42d365,u.toFloat())
        for(sign in listOf(-1,1)) {
            flags.add(ground(sign*tx*.82,0.0))
            val n=ceil((top-bottom)/(14*u)).toInt()
            for(i in 0..n) {
                val p=ground(sign*edge,bottom+i*(top-bottom)/n)
                if(hole.lakes.none { p in it }) flags.add(p)
            }
        }
    }

    // Retain drawing commands while only the aiming dashes or halo animate.
    // A changing camera always reprojects the original metre geometry.
    @RequiresApi(29)
    private class Still {
        val node=RenderNode("Pocket Golf terrain").apply {
            // Retain rasterized pixels, not just commands for hundreds of paths.
            setUseCompositingLayer(true,null)
        }
        var density=0f
        var camera:MapCamera?=null
        var width=0f
        var height=0f
    }
    internal fun uploadData()=PerspectiveScene(hole,gpu=true) { c,cam,w,h ->
        render(c,cam,w,h,diffuse=true)
    }.uploadData()

    // Dash phase changes every frame but the topographic line usually does not.
    private var walk:List<V>?=null
    private var lengths=DoubleArray(0)
    internal fun segments(route:List<V>):DoubleArray {
        if(walk!==route) {
            walk=route
            lengths=DoubleArray(max(0,route.size-1)) { (route[it+1]-route[it]).length() }
        }
        return lengths
    }

    private val dashed=Path()
    private var pathShot:Shot?=null
    private var pathCamera:MapCamera?=null
    internal fun previewLine(shot:Shot,cam:MapCamera):Path {
        if(pathShot===shot && pathCamera==cam) return dashed
        pathShot=shot
        pathCamera=cam
        dashed.rewind()
        val last=shot.path.lastIndex
        var i=0
        while(true) {
            val p=shot.path[i]
            val z=if(cam.pitch==0.0) 0.0 else hole.height(p)
            val x=cam.x(p.x,p.y,z)
            val y=cam.y(p.x,p.y,z)
            if(i==0) dashed.moveTo(x,y) else dashed.lineTo(x,y)
            if(i==last) break
            i=min(i+3,last)
        }
        return dashed
    }

    private var lastPlan:MapCamera?=null
    private var still:Still?=null
    private val scene by lazy(LazyThreadSafetyMode.NONE) {
        PerspectiveScene(hole) { canvas,cam,width,height ->
            render(canvas,cam,width,height,diffuse=true)
        }
    }

    internal fun draw(c:Canvas,camera:MapCamera,w:Float,h:Float,stationary:Boolean=false,density:Float=0f) {
        if(camera.pitch>0) {
            scene.draw(c,camera,w,h,h<1.6f*w)
            return
        }
        // Reuse a fixed camera even during ball movement. A pan or zoom
        // renders directly until two successive frames agree again.
        val fixed=density>0f && (stationary || lastPlan==camera)
        lastPlan=camera
        if(fixed && c.isHardwareAccelerated && Build.VERSION.SDK_INT>=29) {
            val layer=still ?: Still().also { still=it }
            val node=layer.node
            if(camera!=layer.camera || w!=layer.width || h!=layer.height || density!=layer.density || !node.hasDisplayList()) {
                // Store only the window exposed by the curved paper mask.
                // Match the physical screen pixel grid even at fractional density.
                val top=floor(h*density*.20f).toInt()
                node.setPosition(0,top,ceil(w*density).toInt(),ceil(h*density*.84f).toInt())
                val recording=node.beginRecording()
                try {
                    recording.translate(0f,-top.toFloat())
                    recording.scale(density,density)
                    render(recording,camera,w,h)
                } finally { node.endRecording() }
                layer.density=density
                layer.camera=camera
                layer.width=w
                layer.height=h
            }
            c.withSave {
                scale(1f/density,1f/density)
                drawRenderNode(node)
            }
        } else render(c,camera,w,h)
    }

    // Every path is in metres. Apply one affine transform per layer instead
    // of projecting and allocating thousands of points while panning.
    private val clip=Rect()
    private fun layers(c:Canvas,items:List<Draped>) {
        for(i in items.indices) {
            val v=items[i]
            if(!v.visible(clip)) continue
            if(v.metres>0f) {
                stroke.color=v.border.toInt()
                stroke.strokeWidth=v.metres
                c.drawPath(v.shape,stroke)
            }
            fill.color=v.fill.toInt()
            c.drawPath(v.shape,fill)
        }
    }

    private fun render(c:Canvas,camera:MapCamera,w:Float,h:Float,diffuse:Boolean=false) {
        val cos=(camera.ca*camera.scale).toFloat()
        val sin=(camera.sa*camera.scale).toFloat()
        values[0]=cos; values[1]=-sin; values[2]=camera.x(0.0,0.0)
        values[3]=-sin; values[4]=-cos; values[5]=camera.y(0.0,0.0,0.0)
        values[8]=1f
        worldToCanvas.setValues(values)
        c.withSave {
            concat(worldToCanvas)
            getClipBounds(clip)
            // The wavy side edges never enter the stakes, except at open
            // bays. Skip the whole coastline when it cannot enter the view.
            val inland=hole.site!=Site.SPIT && hole.site!=Site.CLIFF &&
                clip.left>=-hole.width && clip.right<=hole.width &&
                clip.top>=-hole.margin+.12*hole.width &&
                clip.bottom<=hole.length+hole.margin-.12*hole.width
            if(diffuse || inland) {
                drawColor(color.rough.toInt())
                if(diffuse) clipRect(bounds)
            } else {
                drawColor(color.sea.toInt())
                layers(this,coast)
                // Paint inlet detail above the broad offshore bands, outside
                // the headland only. The beach must not bury the waterline.
                if(hole.site==Site.SPIT || hole.site==Site.CLIFF) withSave {
                    clipOutPath(coast.last().shape)
                    ink.bay(this,camera.scale,clip)
                }
                clipPath(coast.last().shape)
            }
            layers(this,turf)
            if(!diffuse) mesh.draw(this,camera.scale)
            ink.draw(this,camera.scale,diffuse,clip)
            layers(this,onTop)
        }
        fill.color=WHITE.toInt()
        for(p in flags) c.drawCircle(camera.x(p),camera.y(p),max(.77f,(camera.scale*u).toFloat()),fill)
        props.draw(c,camera,w,h,diffuse)
    }
}
