package com.ghostaku.pocketgolf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.withSave
import androidx.compose.runtime.*
import golf.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*
import kotlin.random.Random

internal const val OCEAN=0xff049eed
private const val LAGOON=0xff047ee2
private const val PINE=0xff00684e
private const val BEACH=0xffffe796

// Immutable artwork in atlas units. The shared illustration is created once,
// outside the UI thread. Zoom only changes the matrix and badge positions.
private val artwork by lazy { BayArtwork() }
@Composable
internal fun rememberBayArt():BayArtwork? {
    val art by produceState<BayArtwork?>(null) {
        value=withContext(Dispatchers.Default) { artwork }
    }
    return art
}

private class Strip(val hole:Hole,val s:Stretch) {
    private val pad=(hole.width*ATLAS_SCALE).toFloat()+15f
    fun visible(r:android.graphics.Rect):Boolean =
        max(s.x,s.endX)+pad>=r.left && min(s.x,s.endX)-pad<=r.right &&
        max(s.y,s.endY)+pad>=r.top && min(s.y,s.endY)-pad<=r.bottom
    val heading=Math.toDegrees(atan2(s.dy,s.dx).toDouble()).toFloat()+90f
    private fun local(p:V)=PlanPoint(p.x.toFloat()*ATLAS_SCALE,-p.y.toFloat()*ATLAS_SCALE)
    private fun shape(o:Oval)=Path().apply {
        for((i,p) in o.outline.withIndex()) {
            val v=local(p)
            if(i==0) moveTo(v.x,v.y) else lineTo(v.x,v.y)
        }
        close()
    }
    private fun edge(i:Int,sign:Int):PlanPoint {
        val y=hole.length*i/96
        val cut=hole.fairway(y)
        return local(V(cut.center+sign*cut.half,y))
    }
    private fun Path.band(a:Int,b:Int) {
        for(i in a..b) {
            val p=edge(i,-1)
            if(i==a) moveTo(p.x,p.y) else lineTo(p.x,p.y)
        }
        for(i in b downTo a) {
            val p=edge(i,1)
            lineTo(p.x,p.y)
        }
        close()
    }
    val grass=Path().apply { band(0,96) }
    val bands=Path().apply {
        val step=(1450/hole.length).roundToInt().coerceIn(3,32)
        for(i in 0 until 96 step step*2) band(i,min(96,i+step))
    }
    val lakes=hole.lakes.map(::shape)
    val green=shape(hole.green)
    val sand=hole.traps.map(::shape)
    val island=hole.island?.let { shape(it.bank) }
    val landmarks=hole.scenery.buildings.map { b ->
        val p=local(b.origin)
        val x=s.x-(p.x*s.dy+p.y*s.dx)/s.length
        val y=s.y+(p.x*s.dx-p.y*s.dy)/s.length
        Triple(x,y,b.type)
    }
}

// Round-capped point batches keep the canopy cheap to redraw while pinching.
private class Grove {
    private val groups=Array(6) { FloatArray(128) }
    private val counts=IntArray(groups.size)
    fun add(x:Float,y:Float,r:Float) {
        val i=(r-1).roundToInt().coerceIn(groups.indices)
        val n=counts[i]
        if(n==groups[i].size) groups[i]=groups[i].copyOf(n*2)
        groups[i][n]=x
        groups[i][n+1]=y
        counts[i]=n+2
    }
    fun draw(c:Canvas,p:Paint) {
        for(i in groups.indices) if(counts[i]>0) {
            p.strokeWidth=2f*(i+1)
            c.drawPoints(groups[i],0,counts[i],p)
        }
    }
}

internal class BayArtwork {
    private val visible=android.graphics.Rect()
    private val coast=path("""
        M 114 27 C 150 2 166 28 194 15 Q 219 3 240 14
        C 266 24 284 12 304 32 Q 313 43 329 44
        C 354 50 345 71 359 95 Q 370 115 347 132
        C 336 142 359 159 343 174 Q 331 182 322 202
        C 309 225 272 199 256 211 C 230 229 284 237 306 240
        Q 339 246 341 265 C 344 286 366 296 350 324
        C 335 349 366 365 341 390 Q 320 404 320 427
        C 314 453 277 449 257 463 C 232 481 203 459 174 470
        Q 151 480 117 465 C 95 457 74 463 59 440
        C 46 421 28 429 30 400 Q 32 377 19 360
        C 2 340 36 317 31 301 Q 26 275 54 263
        C 75 253 111 262 121 242 C 130 223 85 224 69 208
        Q 58 194 37 189 C 10 180 37 150 26 129
        Q 18 103 47 88 C 60 76 48 58 72 53 Q 89 51 114 27 Z
    """.trimIndent().replace('\n',' '))
    private val shoals=path("M29 216 Q42 207 51 218 Q57 229 38 230 Q24 228 29 216Z M338 210 Q344 196 357 205 Q363 213 342 222Z M18 265 Q9 259 24 251 Q34 252 29 260Z M355 422 Q339 431 339 414 Q350 405 355 422Z")
    private val shelves=listOf(32f to 0xff05b6ef,20f to 0xff25d4ef,11f to 0xff74f1ee,6f to BEACH)
    private val strips=bayLayout.mapIndexed { i,s -> Strip(Bay.holes[i],s) }
    private val grassland=path("M0 123 Q61 173 132 111 T245 89 Q221 134 241 176 T385 139 L380 292 Q314 261 255 301 Q202 341 148 297 T0 315Z")
    private val ridge=path("M137 0 L333 0 Q287 49 248 52 T183 88 Q164 114 105 121 Q164 75 130 64Z M220 485 Q304 405 263 355 Q235 313 306 297 L385 345 L389 480Z")
    private val contour=Path().apply {
        for((x,y) in listOf(206f to 47f,116f to 146f,113f to 363f,288f to 383f,214f to 281f)) {
            for(k in 0..5) {
                for(i in 0..64) {
                    val a=i*PI/32
                    val r=(14+5*k)*(1+.125*cos(3*a+y)+.09*sin(5*a+x))
                    val px=x+(r*1.32*cos(a)).toFloat()
                    val py=y+(r*.71*sin(a)+r*.18*cos(a)).toFloat()
                    if(i==0) moveTo(px,py) else lineTo(px,py)
                }
                close()
            }
        }
    }
    private val waves=Path()
    private val woods=Grove()
    private val shade=Grove()
    private val crowns=Grove()
    private val citrus=Path()
    private val links=Path().apply {
        for(route in teeWalks) for((i,p) in route.points.withIndex()) {
            if(i==0) moveTo(p.x,p.y) else lineTo(p.x,p.y)
        }
        moveTo(194f,233f)
        lineTo(bayLayout.first().x,bayLayout.first().y)
        moveTo(bayLayout.last().endX,bayLayout.last().endY)
        lineTo(194f,233f)
    }
    init {
        val rng=Random(515)
        repeat(430) {
            val x=rng.nextFloat()*600-110
            val y=rng.nextFloat()*680-100
            waves.moveTo(x,y)
            waves.rLineTo(2+rng.nextFloat()*9,-.8f)
        }
        // Woods follow the ridges. Leave the playing corridors and walking
        // links clear, and use an ordered grove for the southern orchard.
        repeat(2400) {
            val x=rng.nextFloat()*380
            val y=rng.nextFloat()*480
            val field=sin(x*.046+y*.026)+cos(y*.087-x*.016)+.56*sin(x*.11-y*.064)
            if(field<.44 || bayLayout.any { it.distance(x,y)<13f }) return@repeat
            val r=1.8f+rng.nextFloat()*3.7f
            shade.add(x+1.2f,y+2,r)
            woods.add(x,y,r)
            crowns.add(x-.6f,y-r*.32f,r*.68f)
        }
        for(i in 0..6) for(j in 0..4) {
            val x=277f+i*5-j*1.2f
            val y=368f+j*6+i*1.5f
            if(bayLayout[13].distance(x,y)>9f) {
                woods.add(x,y,2.25f)
                citrus.addCircle(x-.6f,y-.55f,1.15f,Path.Direction.CW)
            }
        }
    }
    private val fill=paint(WHITE)
    private val line=paint(INK,1f).apply { strokeJoin=Paint.Join.ROUND; strokeCap=Paint.Cap.ROUND }
    private fun ink(color:Long,width:Float=0f):Paint {
        val p=if(width>0) line else fill
        p.color=color.toInt()
        if(width>0) p.strokeWidth=width
        return p
    }

    fun draw(c:Canvas,selected:Int,r:Round) = with(c) {
        drawColor(OCEAN.toInt())
        drawPath(waves,ink(0x70baf8ff,.72f))
        for((size,color) in shelves) {
            drawPath(coast,ink(color,size))
            drawPath(shoals,ink(color,size*.49f))
        }
        drawPath(shoals,ink(0xff33d783))
        drawPath(coast,ink(0xff11c574))
        withSave {
            clipPath(coast)
            drawPath(grassland,ink(0xff41d675))
            drawPath(ridge,ink(0xff00b77a))
            drawPath(contour,ink(0x453d7944,.57f))
            shade.draw(this,ink(0xff099264,1f))
            woods.draw(this,ink(0xff007b58,1f))
            crowns.draw(this,ink(0xff00a461,1f))
            drawPath(citrus,ink(0xffffb238))
            drawPath(links,ink(0x90097260,3.6f))
            drawPath(links,ink(0xfffff5be,1.75f))
            getClipBounds(visible)
            for(i in strips.indices) if(strips[i].visible(visible)) strip(strips[i],selected==i)
            for(strip in strips) if(strip.visible(visible))
                for((x,y,kind) in strip.landmarks) landmark(x,y,kind)
            landmark(194f,233f,Landmark.CLUBHOUSE)
            if(r.stage!=Stage.WON) {
                val s=strips[r.holeIndex]
                translate(s.s.x,s.s.y)
                rotate(s.heading)
                val x=r.x.toFloat()*ATLAS_SCALE
                val y=-r.y.toFloat()*ATLAS_SCALE
                drawCircle(x,y,4.6f,ink(WHITE))
                drawCircle(x,y,2.9f,ink(BLUE))
            }
        }
    }

    private fun Canvas.strip(art:Strip,active:Boolean) = withSave {
        val h=art.hole
        val s=art.s
        translate(s.x,s.y)
        rotate(art.heading)
        if(active) drawPath(art.grass,ink(WHITE,7f))
        drawPath(art.grass,ink(if(active) BLUE else 0xff7bee49,if(active) 3.3f else 4.2f))
        drawPath(art.grass,ink(if(active) 0xffeeff56 else 0xffb5f953))
        drawPath(art.bands,ink(if(active) 0xffcefb36 else 0xff99ef4b))
        for(lake in art.lakes) withSave {
            if(h.site==Site.SPIT || h.site==Site.CLIFF) {
                val edge=(h.width*ATLAS_SCALE).toFloat()
                clipRect(-edge,-s.length-edge,edge,edge)
            }
            drawPath(lake,ink(0xff7cf2e5,2.4f))
            drawPath(lake,ink(0xff0ccae6))
            withSave {
                clipPath(lake)
                drawPath(lake,ink(LAGOON))
                drawPath(lake,ink(0xff02b5ec,3f))
                if(h.site==Site.SALT) for(i in -5..5) drawLine(-30f,-s.length*.5f+9*i,30f,-s.length*.5f+9*i,ink(0xafffffff,.65f))
            }
        }
        h.island?.let { island ->
            drawPath(requireNotNull(art.island),ink(0xff63e552))
            drawLine(island.approach.x.toFloat()*ATLAS_SCALE,-s.length,
                island.landing.x.toFloat()*ATLAS_SCALE,-s.length,ink(BEACH,1.45f))
        }
        drawPath(art.green,ink(LIME))
        for(trap in art.sand) {
            drawPath(trap,ink(0xfff9bf55,.65f))
            drawPath(trap,ink(0xffffedaa))
        }
        drawCircle(0f,-s.length,2.3f,ink(WHITE))
        drawCircle(0f,-s.length,1.4f,ink(INK))
    }

    private val sail=path("M0 -9 L0 2 L-5 2 Z M1 -6 L5 2 L1 2 Z")
    private val roof=path("M-8 -1 L-5 -4 H5 L8 -1 Z")
    private val rock=path("M-3 0 L-1 -3 L2 -2 L3 2 L-2 2 Z")
    private fun Canvas.landmark(x:Float,y:Float,kind:Landmark)=withSave {
        translate(x,y)
        drawOval(-3f,0f,6f,3f,ink(0x55004244))
        when(kind) {
            Landmark.MILL -> {
                drawRect(-2f,-7f,2f,1f,ink(WHITE))
                translate(0f,-6f)
                rotate(26f)
                repeat(4) {
                    drawLine(0f,0f,0f,-7f,ink(PINE,1.9f))
                    drawLine(0f,-1f,0f,-7f,ink(WHITE,1.25f))
                    rotate(90f)
                }
                drawCircle(0f,0f,1.6f,ink(RED))
            }
            Landmark.YACHT -> {
                drawPath(sail,ink(WHITE))
                drawLine(-4f,3f,4f,3f,ink(INK,1.5f))
            }
            Landmark.TOWER -> {
                drawRect(-2.5f,-10f,2.5f,1f,ink(WHITE))
                drawRect(-2.5f,-6f,2.5f,-3f,ink(RED))
                drawRect(-3.4f,-11f,3.4f,-9f,ink(INK))
                drawCircle(0f,-12f,2.3f,ink(RED))
            }
            Landmark.REEF -> drawPath(rock,ink(0xff374e60))
            else -> {
                if(kind!=Landmark.CLUBHOUSE) scale(.61f,.61f)
                drawRect(-7f,-1f,7f,2.5f,ink(WHITE))
                drawPath(roof,ink(RED))
                drawRect(-1.5f,.2f,1.5f,2.5f,ink(INK))
            }
        }
    }
}
