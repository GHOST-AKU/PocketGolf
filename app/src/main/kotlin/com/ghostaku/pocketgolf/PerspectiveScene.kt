package com.ghostaku.pocketgolf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import golf.*
import kotlin.math.*

/**
 * Depth-tested triangle scene. The diffuse atlas contains surface colour,
 * painted details and ground shadows only. Heights, face lighting, trees,
 * buildings and visibility come from the world model at render time.
 */
internal class PerspectiveScene(private val hole:Hole, private val gpu:Boolean=false, surface:(Canvas,MapCamera,Float,Float)->Unit) {
    private val block=CourseBlock(hole)
    private val half=block.half
    private val back=block.back
    private val extent=block.extent
    // Smaller bounds concentrate texels on the playing surface. The plan
    // remains vector at every scale, independent of this one-hole texture.
    private val pixelsPerM=min(1280/(2*half),2048/extent)
    private val tw=ceil(half*2*pixelsPerM).toInt()
    private val th=ceil(extent*pixelsPerM).toInt()
    private val atlas:Bitmap?
    private val origin=V(-half,hole.length+back)
    private val verts=ArrayList<Vertex>()
    private val faces=ArrayList<Tri>()
    private class Vertex(val p:V, val u:Float,val v:Float) {
        var normal=V()
        var x=0f
        var y=0f
        var depth=0f
        var w=0f
        var uw=0f
        var vw=0f
    }
    private class Tri(val a:Vertex,val b:Vertex,val c:Vertex,val color:Int,val light:Float)
    private val raster:DepthRaster
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private val background=Path()
    private val blit=Paint(Paint.FILTER_BITMAP_FLAG)
    private var last:MapCamera?=null
    private var image:Bitmap?=null
    private var bounds=RectF()

    private val batches=mutableListOf<GolfBatch>()

    init {
        val diffuse=Bitmap.createBitmap(tw,th,Bitmap.Config.ARGB_8888)
        surface(Canvas(diffuse),MapCamera(origin,0f,0f,pixelsPerM.toFloat(),0.0,0.0),tw.toFloat(),th.toFloat())
        // GLUtils uploads the original Bitmap directly. Only the CPU rasterizer
        // needs a second, addressable array of pixels.
        atlas=if(gpu) diffuse else null
        val pixels=if(gpu) IntArray(0) else IntArray(tw*th).also {
            diffuse.getPixels(it,0,tw,0,0,tw,th)
            diffuse.recycle()
        }
        raster=DepthRaster(pixels,tw,th)
        ground()
        hole.scenery.objects.filterIsInstance<Building>().forEach(::building)
        val trees=hole.scenery.objects.filterIsInstance<Tree>()
        if(!gpu) trees.forEach(::tree) else {
            packSolids()
            for((kind,group) in trees.groupBy { it.species }) {
                tree(Tree(V(),kind,1.0,1.0))
                val instances=FloatArray(group.size*5)
                group.forEachIndexed { i,t ->
                    instances[5*i]=t.origin.x.toFloat()
                    instances[5*i+1]=t.origin.y.toFloat()
                    instances[5*i+2]=t.origin.z.toFloat()
                    instances[5*i+3]=t.radius.toFloat()
                    instances[5*i+4]=t.height.toFloat()
                }
                packSolids(instances)
            }
        }
    }

    fun uploadData()=GolfData(checkNotNull(atlas),batches)

    // Position, normal, material tint and atlas UV.
    private fun write(out:FloatArray,i:Int,v:Vertex,color:Int=0,light:Float=0f) {
        val k=i*11
        out[k]=v.p.x.toFloat()
        out[k+1]=v.p.y.toFloat()
        out[k+2]=v.p.z.toFloat()
        out[k+3]=v.normal.x.toFloat()
        out[k+4]=v.normal.y.toFloat()
        out[k+5]=v.normal.z.toFloat()
        for(j in 0..2) out[k+6+j]=((color ushr (16-8*j)) and 255)*(1+light)/255f
        out[k+9]=v.u/tw
        out[k+10]=v.v/th
    }

    private fun packSolids(instances:FloatArray?=null) {
        if(faces.isEmpty()) return
        val points=FloatArray(faces.size*33)
        for((i,f) in faces.withIndex()) {
            write(points,i*3,f.a,f.color,f.light)
            write(points,i*3+1,f.b,f.color,f.light)
            write(points,i*3+2,f.c,f.color,f.light)
        }
        batches+=GolfBatch(points,instances=instances)
        faces.clear()
        verts.clear()
    }

    private fun vertex(p:V):Vertex {
        val v=Vertex(p,((p.x-origin.x)*pixelsPerM).toFloat(),((origin.y-p.y)*pixelsPerM).toFloat())
        verts.add(v)
        return v
    }

    private fun ground() {
        val mesh=SurfaceMesh(hole,block,gpu)
        val batch=mesh.batch
        val points=batch.points
        if(gpu) batches+=batch else {
            // Use the same cut triangles when no GLES 3 driver is available.
            for(i in points.indices step 11) {
                val point=V(points[i].toDouble(),points[i+1].toDouble(),points[i+2].toDouble())
                vertex(point).normal=V(points[i+3].toDouble(),points[i+4].toDouble(),points[i+5].toDouble())
            }
            val indices=checkNotNull(batch.indices)
            for(i in indices.indices step 3)
                faces+=Tri(verts[indices[i]],verts[indices[i+1]],verts[indices[i+2]],0,0f)
        }
        val rim=mesh.boundary
        fun at(i:Int):V {
            val k=i*11
            return V(points[k].toDouble(),points[k+1].toDouble(),points[k+2].toDouble())
        }
        val floor=mesh.base
        val unit=block.half
        // Each stratum has a continuous contact surface across adjacent
        // faces. The bottom is level regardless of the grade of the turf.
        fun layers(p:V):Array<Vertex> {
            val depth=p.z-floor
            val sediment=.052*sin(p.x*.053+p.y*.027)+.018*sin(p.y*.149-p.x*.101)
            val cap=min(depth*.30,unit*.035)
            val clay=floor+(depth-cap)*(.68+sediment)
            val shale=floor+(depth-cap)*(.36+.8*sediment)
            return arrayOf(vertex(p),vertex(p.copy(z=p.z-cap*.19)),vertex(p.copy(z=p.z-cap)),
                vertex(p.copy(z=clay)),vertex(p.copy(z=clay-depth*.044)),
                vertex(p.copy(z=shale)),vertex(p.copy(z=floor+unit*.006)),vertex(p.copy(z=floor)))
        }
        val tones=longArrayOf(0xff135e42,0xff744532,0xffcb7850,0xffffcd84,0xffa6593e,0xff5e4644,0xff353741)
        val water=longArrayOf(0xff42e6ed,0xff087faf,0xffe7b26b,0xffffdb9b,0xffae6245,0xff5e4644,0xff353741)
        var a=layers(at(rim[0]))
        for(k in rim.indices) {
            val i=rim[k]
            val j=rim[(k+1)%rim.size]
            val b=layers(at(j))
            val wet=points[i*11+6]>.5f || points[j*11+6]>.5f
            val strata=if(wet) water else tones
            val direction=when {
                abs(a[0].p.x-b[0].p.x)<.0001 -> if(a[0].p.x>0) -.20f else .06f
                a[0].p.y>hole.length -> .01f
                else -> -.085f
            }
            for(t in strata.indices) {
                val color=strata[t].toInt()
                faces+=Tri(a[t],b[t],a[t+1],color,direction)
                faces+=Tri(b[t],b[t+1],a[t+1],color,direction)
            }
            a=b
        }
        val l=vertex(V(-half,-back,floor))
        val r=vertex(V(half,-back,floor))
        val u=vertex(V(-half,block.top,floor))
        val v=vertex(V(half,block.top,floor))
        faces+=Tri(l,r,u,0xff353741.toInt(),0f)
        faces+=Tri(r,v,u,0xff353741.toInt(),0f)
        hole.island?.let(::deck)
    }

    private fun deck(island:Islet) {
        val w=island.halfWidth
        val y=island.landing.y
        val x0=island.approach.x
        val dx=(island.landing.x-x0)/26
        val timber=0xff764529.toInt()
        val level=hole.waterLevel(hole.lakes.indexOfFirst { it.islet!=null })
        fun plank(a:Vertex,b:Vertex,c:Vertex,d:Vertex,tone:Int) {
            faces+=Tri(a,b,c,tone,0f)
            faces+=Tri(b,d,c,tone,0f)
        }
        for(i in 0 until 26) {
            val x=x0+dx*i
            val h=hole.deckHeight(x)+.018
            val h2=hole.deckHeight(x+dx)+.018
            val wood=if(i%3==1) 0xffefb769 else 0xffffd58a
            val a=vertex(V(x,y-w,h))
            val b=vertex(V(x,y+w,h))
            val c=vertex(V(x+dx,y-w,h2))
            val d=vertex(V(x+dx,y+w,h2))
            plank(a,b,c,d,wood.toInt())
            for(sign in listOf(-1,1)) {
                val side=y+sign*w
                val low=vertex(V(x,side,h-.26))
                val end=vertex(V(x+dx,side,h2-.26))
                plank(if(sign<0) a else b,if(sign<0) c else d,low,end,timber)
                if(i%4==1 && h>level+.3) {
                    val p=vertex(V(x+.25,side,h-.26))
                    plank(low,p,vertex(V(x,side,level-.1)),vertex(V(x+.25,side,level-.1)),timber)
                }
            }
        }
    }

    private fun building(obj:Building) {
        for(part in obj.solids) for(face in part.faces) {
            val color=when(face.material) {
                Material.PLASTER -> 0xfff8faf1
                Material.TILE -> 0xffff3921
                Material.GLASS -> 0xff2c6f86
                Material.SLATE -> 0xff35516b
                Material.ROCK -> 0xff617077
                Material.BLADE -> 0xfffff4bc
                Material.BRASS -> 0xffffb700
                Material.TIMBER -> 0xff9f502e
                Material.HULL -> 0xffff4316
                Material.CANVAS -> 0xfff4ffff
            }
            val n=face.normal
            val light=(-.15-.28*n.x+.14*n.y+.15*n.z).toFloat()
            val points=face.points.map(::vertex)
            for(i in 2 until points.size)
                faces+=Tri(points[0],points[i-1],points[i],color.toInt(),light)
        }
    }

    private fun tree(t:Tree) {
        val n=7
        val a=t.origin.x*.23+t.origin.y*.57
        val trunk=0xff704029.toInt()
        val pine=t.species==Species.PINE
        val orange=t.species==Species.ORANGE
        val leaf=when(t.species) {
            Species.ORANGE -> 0xff56aa2a
            Species.PINE -> 0xff007660
            Species.CYPRESS -> 0xff008350
            Species.BROADLEAF -> 0xff049b56
        }.toInt()
        fun ring(z:Double,r:Double,num:Int=n)=Array(num) { i ->
            val angle=a+i*2*PI/num
            vertex(t.origin+V(cos(angle)*r,sin(angle)*r,z))
        }
        fun connect(low:Array<Vertex>,high:Array<Vertex>,tone:Int,shade:Float) {
            for(i in low.indices) {
                val j=(i+1)%low.size
                val theta=a+(i+.5)*2*PI/low.size
                val light=shade+(-.27*cos(theta)+.14*sin(theta)).toFloat()
                faces.add(Tri(low[i],low[j],high[i],tone,light))
                faces.add(Tri(high[i],low[j],high[j],tone,light))
            }
        }
        val h=t.height
        val r=t.radius
        connect(ring(if(gpu) -.08 else -.55,t.trunk,4),ring(h*.55,t.trunk*.74,4),trunk,-.1f)
        val foot=h-2*t.crownHeight
        val band=ring(foot+t.crownHeight*.80,r)
        connect(ring(foot,.30*r),band,leaf,-.36f)
        if(pine) {
            connect(band,ring(h,.01),leaf,.015f)
            connect(ring(foot+.27*t.crownHeight,r*.97),ring(foot+1.44*t.crownHeight,.14*r),leaf,-.09f)
        } else {
            val upper=ring(h-.32*t.crownHeight,r*.68)
            connect(band,upper,leaf,-.07f)
            connect(upper,ring(h,.01),leaf,.14f)
        }
        if(orange) for(k in 0 until 4) {
            val theta=a+k*1.57
            val p=t.origin+V(r*cos(theta),r*sin(theta),h*.66)
            val side=V(-sin(theta)*.23*r,cos(theta)*.23*r)
            val top=vertex(p+V(z=.26*r))
            val left=vertex(p-side)
            val right=vertex(p+side)
            faces+=Tri(top,left,right,0xffffb815.toInt(),.12f)
            faces+=Tri(left,right,vertex(p-V(z=.27*r)),0xffff8510.toInt(),0f)
        }
    }

    private fun sky(c:Canvas,cam:MapCamera,w:Float,h:Float) {
        val horizon=cam.horizon
        ink.color=if(horizon<0) 0xffd9f2f2.toInt() else 0xff129fe3.toInt()
        c.drawRect(0f,max(0f,horizon),w,h,ink)
        if(horizon<0) return
        ink.color=0xff9de6ff.toInt()
        c.drawRect(0f,0f,w,horizon,ink)
        for(k in 0..2) {
            val phase=hole.site.ordinal*2.84+cam.heading*3.0+k*2
            val base=horizon+k*w*.024f
            background.rewind()
            background.moveTo(0f,base)
            for(i in 0..72) {
                val v=i/72.0
                val ridge=abs(cos(v*4.1+phase))*.62+.23*sin(v*17-phase)+.12*cos(v*31+phase)+.03*cos(v*85)
                background.lineTo(w*i/72,base-(w*(.19-k*.053)*max(0.0,ridge)).toFloat())
            }
            background.lineTo(w,base)
            background.close()
            ink.color=when(k) {0->0xff85d5df;1->0xff56bec1;else->0xff249f9d}.toInt()
            c.drawPath(background,ink)
        }
    }

    fun draw(c:Canvas,cam:MapCamera,w:Float,h:Float,full:Boolean) {
        val top=if(full) 0f else h*.20f
        val bottom=if(full) h else h*.83f
        val bw=if(full) 720 else 648
        val factor=bw/w
        val bh=ceil((bottom-top)*factor).toInt()
        val canvasBounds=RectF(0f,top,w,bottom)
        sky(c,cam,w,h)
        if(last!=cam || bounds!=canvasBounds) {
            val buffer=image?.takeIf { it.height==bh && it.width==bw }
                ?: Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888).also { image=it }
            raster.begin(bw,bh)
            for(i in verts.indices) {
                val v=verts[i]
                val d=cam.depth(v.p)
                v.w=(1/max(.075,1+cam.convergence*d)).toFloat()
                v.depth=(d*v.w).toFloat()
                v.uw=v.u*v.w
                v.vw=v.v*v.w
                v.x=cam.x(v.p)*factor
                v.y=(cam.y(v.p)-top)*factor
            }
            val tilt=(cam.pitch/1.18).toFloat()
            for(i in faces.indices) {
                val f=faces[i]
                val a=f.a
                val b=f.b
                val d=f.c
                if(a.x<0 && b.x<0 && d.x<0 || a.x>bw && b.x>bw && d.x>bw ||
                    a.y<0 && b.y<0 && d.y<0 || a.y>bh && b.y>bh && d.y>bh) continue
                if(a.w>8 || b.w>8 || d.w>8) continue
                val haze=tilt*(1f-(a.w+b.w+d.w)/3).coerceIn(0f,.9f)
                raster.triangle(a,b,d,f.color,if(f.color==0) tilt else f.light,haze)
            }
            buffer.setPixels(raster.color,0,bw,0,0,bw,bh)
            bounds=canvasBounds
            last=cam
        }
        c.drawBitmap(requireNotNull(image),null,canvasBounds,blit)
    }
    /** Depth and texture coordinates are divided by homogeneous w before
     * interpolation. The inner loop is allocation free on all Android APIs. */
    private class DepthRaster(val map:IntArray,val tw:Int,val th:Int) {
        var color=IntArray(0)
        private var depth=FloatArray(0)
        private var w=0
        private var h=0
        fun begin(width:Int,height:Int) {
            w=width
            h=height
            if(color.size!=w*h) {
                color=IntArray(w*h)
                depth=FloatArray(w*h)
            } else color.fill(0)
            depth.fill(Float.POSITIVE_INFINITY)
        }
        fun triangle(a:Vertex,b:Vertex,c:Vertex,base:Int,light:Float,fog:Float) {
            val x1=b.x-a.x
            val x2=c.x-a.x
            val y1=b.y-a.y
            val y2=c.y-a.y
            val det=x1*y2-x2*y1
            if(abs(det)<.001f) return
            val inv=1f/det
            val du=y2*inv
            val dv=-y1*inv
            val dz=du*(b.depth-a.depth)+dv*(c.depth-a.depth)
            val ds=du*(b.uw-a.uw)+dv*(c.uw-a.uw)
            val dt=du*(b.vw-a.vw)+dv*(c.vw-a.vw)
            val dq=du*(b.w-a.w)+dv*(c.w-a.w)
            fun shade(v:Vertex):Float {
                val n=v.normal
                return if(base!=0) light else ((-.84*n.x+.53*n.y)*1.58+(n.z-1)*1.5)
                    .coerceIn(-.52,.24).toFloat()*light
            }
            val la=shade(a)
            val lb=shade(b)-la
            val lc=shade(c)-la
            val dl=lb*du+lc*dv
            val gain=256*(1-.31f*fog)
            val red=(44*fog).toInt()
            val green=(71*fog).toInt()
            val blue=(87*fog).toInt()
            var low=a
            var mid=b
            var high=c
            if(low.y>mid.y) { low=b;mid=a }
            if(mid.y>high.y) { high=mid;mid=c }
            if(low.y>mid.y) { val swap=low;low=mid;mid=swap }
            val y0=max(0,ceil(low.y-.5f).toInt())
            val yEnd=min(h,ceil(high.y-.5f).toInt())
            val outer=(high.x-low.x)/(high.y-low.y)
            for(y in y0 until yEnd) {
                val sy=y+.5f
                val first=sy<mid.y
                val p=if(first) low else mid
                val r=if(first) mid else high
                val edge1=low.x+(sy-low.y)*outer
                val edge2=p.x+(sy-p.y)*(r.x-p.x)/(r.y-p.y)
                val left=max(0,ceil(min(edge1,edge2)-.5f).toInt())
                val end=min(w,ceil(max(edge1,edge2)-.5f).toInt())
                if(left>=end) continue
                val dx=left+.5f-a.x
                val dy=sy-a.y
                val u=(dx*y2-dy*x2)*inv
                val v=(dy*x1-dx*y1)*inv
                var lum=la+u*lb+v*lc
                var z=a.depth+u*(b.depth-a.depth)+v*(c.depth-a.depth)
                var s=a.uw+u*(b.uw-a.uw)+v*(c.uw-a.uw)
                var t=a.vw+u*(b.vw-a.vw)+v*(c.vw-a.vw)
                var q=a.w+u*(b.w-a.w)+v*(c.w-a.w)
                for(i in y*w+left until y*w+end) {
                    if(z<depth[i]) {
                        val source=if(base!=0) base else {
                            val ix=(s/q).toInt().coerceIn(0,tw-1)
                            val iy=(t/q).toInt().coerceIn(0,th-1)
                            map[iy*tw+ix]
                        }
                        val mul=(gain*(1+lum)).toInt()
                        val rr=min(255,red+(((source ushr 16 and 255)*mul) shr 8))
                        val gg=min(255,green+(((source ushr 8 and 255)*mul) shr 8))
                        val bb=min(255,blue+(((source and 255)*mul) shr 8))
                        color[i]=-0x1000000 or (rr shl 16) or (gg shl 8) or bb
                        depth[i]=z
                    }
                    lum+=dl
                    z+=dz
                    s+=ds
                    t+=dt
                    q+=dq
                }
            }
        }
    }
}
