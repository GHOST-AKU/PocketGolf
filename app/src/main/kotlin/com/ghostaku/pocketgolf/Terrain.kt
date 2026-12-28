package com.ghostaku.pocketgolf

import android.graphics.*
import android.os.Build
import androidx.annotation.RequiresApi
import golf.*
import androidx.core.graphics.PathParser
import androidx.core.graphics.withClip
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
private class Draped(val points:List<V>,val fill:Long,val border:Long=0L,val metres:Float=0f)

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
    companion object { fun render(h:Hole)=Terrain(h) }

    private val mesh by lazy(LazyThreadSafetyMode.NONE) { ReliefMesh(hole) }
    private val color=palette(hole.site)
    private val land=ArrayList<Draped>()
    private val turf=ArrayList<Draped>()
    private val onTop=ArrayList<Draped>()
    private val props=Props(hole)
    private val path=Path()
    private val fill=paint(WHITE)
    private val stroke=paint(INK,1f).apply { strokeJoin=Paint.Join.ROUND }
    private val flags=mutableListOf<V>()
    private val u=(hole.length/235).coerceIn(.13,1.0)
    private val rng=kotlin.random.Random(663+hole.site.ordinal)
    private val ripples=mutableListOf<Pair<V,V>>()
    private val grit=mutableListOf<V>()

    private fun ring(o:Oval,scale:Double=1.0,z:Double?=null)=List(96) {
        val p=o.point(it*PI/48,scale)
        p.copy(z=z ?: hole.height(p))
    }
    private fun ground(x:Double,y:Double)=V(x,y,hole.height(x,y))

    init {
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
                inlet.point(angle).copy(z=requireNotNull(inlet.level))
            }.filter { sign*it.x<sign*shoreline(sign,it.y) }
            return shore.takeWhile { it.y<rim.first().y }+rim+shore.dropWhile { it.y<=rim.last().y }
        }
        val perimeter=headland(-1)+cape(1)+headland(1).asReversed()+cape(-1)
        if(beach!=color.sea) {
            val depth=5.0
            val cliff=beach==0xff304c52L
            val ocean=if(cliff) inlets.firstOrNull()?.level else null
            val shelf=perimeter.map { it.copy(z=ocean ?: (it.z-depth)) }
            land+=Draped(shelf,beach,0xff12bafa,(31*u).toFloat())
            land+=Draped(shelf,beach,0xff7defff,(17*u).toFloat())
            for(i in perimeter.indices) {
                val j=(i+1)%perimeter.size
                val wall=if(cliff && i%5<2) 0xff253946 else beach
                land+=Draped(listOf(perimeter[i],perimeter[j],shelf[j],shelf[i]),wall)
            }
        }
        land+=Draped(perimeter,color.rough,beach,if(beach==color.sea) 0f else (8*u).toFloat())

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
        // The island is cut back out of the water using the exact dry footprint.
        if(hole.island==null) turf+=Draped(ring(hole.green),LIME,0xff76eb36,(7*u).toFloat())
        for(o in hole.traps) {
            if(hole.island==null) {
                turf+=Draped(ring(o),0xffffaa39,0xff099756,(2.8*u).toFloat())
                turf+=Draped(ring(o,.87),0xffffedaa)
            }
            repeat(21) {
                val p=o.point(rng.nextDouble()*PI*2,sqrt(rng.nextDouble())*.93)
                if(hole.lie(p)==Lie.SAND) grit.add(hole.world(p))
            }
        }
        for(lake in hole.lakes) {
            val z=lake.level ?: hole.height(lake.point(0.0,.85))
            if(lake !in inlets) {
                onTop+=Draped(ring(lake,1.0,z),0xff2eddf8,0xff038555,(2.8*u).toFloat())
                onTop+=Draped(ring(lake,.943,z),0xff00abff)
                onTop+=Draped(ring(lake,.835,z),0xff1c79ff)
            }
            if(lake.style==Bank.PAN) {
                onTop+=Draped(ring(lake,.67,z),0xff3fbcf9)
                for(i in -1..1) {
                    val x=lake.x+i*lake.rx*.47
                    val low=lake.y-lake.ry*.91
                    val high=lake.y+lake.ry*.91
                    onTop+=Draped(listOf(V(x-.47,low,z),V(x+.47,low,z),
                        V(x+.47,high,z),V(x-.47,high,z)),0xb5edffff)
                }
            }
            repeat(74) {
                val p=lake.point(rng.nextDouble()*PI*2,sqrt(rng.nextDouble())*.94)
                val q=p+V(x=lake.rx*rng.nextDouble(.04,.20))
                if(p in lake && q in lake) ripples+=p.copy(z=z) to q.copy(z=z)
            }
            lake.islet?.let { island ->
                onTop+=Draped(ring(island.bank,1.04,z),0xff51edff)
                onTop+=Draped(ring(island.bank),0xff34d265)
                onTop+=Draped(ring(island.bank,.9),color.light)
                onTop+=Draped(ring(hole.green),LIME,0xff6fe83a,2.8f)
                // Bunkers on dry land inside the lake remain playable.
                for(o in hole.traps) {
                    onTop+=Draped(ring(o),0xffffaa39,0xff079555,1.6f)
                    onTop+=Draped(ring(o,.83),0xffffedaa)
                }
                bridge(island,z)
            }
        }
        val tx=min(6.0,hole.width*.17)
        val ty=min(4.0,hole.length*.06)
        onTop+=Draped(listOf(ground(-tx,-ty),ground(tx,-ty),ground(tx,ty),ground(-tx,ty)),
            0xff6be945,0xff42d365,u.toFloat())
        for(sign in listOf(-1,1)) {
            flags.add(ground(sign*tx*.82,0.0))
            val n=ceil((top-bottom)/(14*u)).toInt()
            for(i in 0..n) {
                val p=ground(sign*edge,bottom+i*(top-bottom)/n)
                if(inlets.none { p in it }) flags.add(p)
            }
        }
    }

    private fun bridge(island:Islet,z:Double) {
        val y=island.approach.y
        val w=island.halfWidth
        val a=island.approach.x
        val b=island.landing.x
        fun point(x:Double,side:Int)=V(x,y+side*w,max(z,hole.height(x,y))+.04)
        fun strip(x1:Double,x2:Double)=listOf(point(x1,-1),point(x2,-1),point(x2,1),point(x1,1))
        onTop+=Draped(strip(a,b),0xff75482a,0xff213f38,.7f)
        for(i in 0..19) {
            val x=a+i*(b-a)/20
            onTop+=Draped(strip(x+.05,x+(b-a)/20-.05),if(i%2==0) 0xffffde90 else 0xffffc268)
        }
    }

    // Retain drawing commands while only the aiming dashes or halo animate.
    // A changing camera always reprojects the original metre geometry.
    @RequiresApi(29)
    private class Still {
        val node=RenderNode("Pocket Golf terrain")
        var camera:MapCamera?=null
        var width=0f
        var height=0f
    }
    internal fun uploadData()=PerspectiveScene(hole,gpu=true) { c,cam,w,h ->
        render(c,cam,w,h,diffuse=true)
    }.uploadData()

    private var still:Still?=null
    private val scene by lazy(LazyThreadSafetyMode.NONE) {
        PerspectiveScene(hole) { canvas,cam,width,height ->
            render(canvas,cam,width,height,diffuse=true)
        }
    }

    internal fun draw(c:Canvas,camera:MapCamera,w:Float,h:Float,stationary:Boolean=false) {
        if(camera.pitch>0) {
            scene.draw(c,camera,w,h,h<1.6f*w)
            return
        }
        if(stationary && c.isHardwareAccelerated && Build.VERSION.SDK_INT>=29) {
            val layer=still ?: Still().also { still=it }
            val node=layer.node
            if(camera!=layer.camera || w!=layer.width || h!=layer.height || !node.hasDisplayList()) {
                node.setPosition(0,0,ceil(w).toInt(),ceil(h).toInt())
                val recording=node.beginRecording()
                try { render(recording,camera,w,h) } finally { node.endRecording() }
                layer.camera=camera
                layer.width=w
                layer.height=h
            }
            c.drawRenderNode(node)
        } else render(c,camera,w,h)
    }

    private fun render(c:Canvas,camera:MapCamera,w:Float,h:Float,diffuse:Boolean=false) {
        fill.color=color.sea.toInt()
        c.drawRect(0f,0f,w,h,fill)
        fun layers(items:List<Draped>) {
            for(i in items.indices) {
                val v=items[i]
                path.project(v.points,camera)
                if(v.metres>0f) {
                    stroke.color=v.border.toInt()
                    stroke.strokeWidth=v.metres*camera.scale
                    c.drawPath(path,stroke)
                }
                fill.color=v.fill.toInt()
                c.drawPath(path,fill)
            }
        }
        layers(land)
        // path holds the last closed earth polygon. Clip meadow and contour
        // samples at the coast so neither can paint over open water.
        c.withClip(path) {
            layers(turf)
            if(!diffuse) mesh.draw(this,camera)
        }
        layers(onTop)
        fill.color=0x88da8422.toInt()
        for(p in grit) c.drawCircle(camera.x(p),camera.y(p),max(.4f,(camera.scale*u*.29).toFloat()),fill)
        stroke.color=0x85d6fffe.toInt()
        stroke.strokeWidth=max(.64f,(camera.scale*u*.49).toFloat())
        for((a,b) in ripples) c.drawLine(camera.x(a),camera.y(a),camera.x(b),camera.y(b),stroke)
        fill.color=WHITE.toInt()
        for(p in flags) c.drawCircle(camera.x(p),camera.y(p),max(.77f,(camera.scale*u).toFloat()),fill)
        props.draw(c,camera,w,h,diffuse)
    }
}
