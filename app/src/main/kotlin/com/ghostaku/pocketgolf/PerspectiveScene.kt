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
    private val half=hole.width*1.52
    private val back=hole.margin*1.55
    private val extent=hole.length+2*back
    private val pixelsPerM=min(1536/(2*half),2176/extent)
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

    private var columns=0
    private var rows=0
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
        if(gpu) packGround()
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

    // Position, averaged normal, colour (black selects turf), atlas UV.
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

    private fun packGround() {
        val points=FloatArray(verts.size*11)
        verts.forEachIndexed { i,v -> write(points,i,v) }
        fun indices(step:Int):IntArray {
            val list=IntArray(columns*rows*6/(step*step))
            var pos=0
            for(y in 0 until rows step step) for(x in 0 until columns step step) {
                val a=y*(columns+1)+x
                val b=a+step
                val c=a+step*(columns+1)
                list[pos++]=a; list[pos++]=c; list[pos++]=b
                list[pos++]=b; list[pos++]=c; list[pos++]=c+step
            }
            return list
        }
        batches+=GolfBatch(points,indices(1),indices(2))
        verts.clear()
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
        // Extra sampling near the playable corridor, water edges and green.
        val nx=if(gpu) 176 else 116
        val ny=2*ceil(nx*extent/(4*half)).toInt()
        columns=nx
        rows=ny
        fun axis(lo:Double,span:Double,count:Int,centres:List<Pair<Double,Double>>):DoubleArray {
            val length=DoubleArray(count*4+1)
            for(i in 1..length.lastIndex) {
                val at=lo+span*(i-.5)/length.lastIndex
                length[i]=length[i-1]+1+centres.maxOf { (p,r) -> max(0.0,1.0-abs(at-p)/r)*1.25 }
            }
            var k=1
            return DoubleArray(count+1) { i ->
                val t=length.last()*i/count
                while(k<length.lastIndex && length[k]<t) k++
                lo+span*(k-1+(t-length[k-1])/(length[k]-length[k-1]))/length.lastIndex
            }
        }
        val xs=axis(origin.x,2*half,nx,listOf(0.0 to hole.width))
        val ys=axis(origin.y,-extent,ny,listOf(hole.length to hole.green.ry*2)+
            hole.lakes.flatMap { listOf(it.y-it.ry to it.ry,it.y+it.ry to it.ry) })
        for(y in ys) for(x in xs) {
            val rim=max((abs(x)-hole.width)/hole.width,
                (max(-y,y-hole.length)-hole.margin)/hole.margin)
            val fall=ease(((rim-.02)*2).toFloat())
            vertex(V(x,y,hole.height(x,y)-fall*min(23.0,hole.width*.15)))
        }
        fun at(i:Int,j:Int)=verts[j*(nx+1)+i]
        for(j in 0..ny) for(i in 0..nx) {
            val east=at(min(nx,i+1),j).p-at(max(0,i-1),j).p
            val north=at(i,max(0,j-1)).p-at(i,min(ny,j+1)).p
            at(i,j).normal=(east cross north).unit()
        }
        if(gpu) return
        for(j in 0 until ny) for(i in 0 until nx) {
            val a=at(i,j)
            val b=at(i+1,j)
            val c=at(i,j+1)
            val d=at(i+1,j+1)
            faces+=Tri(a,c,b,0,0f)
            faces+=Tri(b,c,d,0,0f)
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
        ink.color=0xff129fe3.toInt()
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
