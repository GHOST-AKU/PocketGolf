package com.ghostaku.pocketgolf

import golf.*
import kotlin.math.*

/** The out-of-bounds line is inset slightly from the vertical section.
 * Both plan and mesh use the same crop, datum and metre coordinates. */
internal class CourseBlock(hole:Hole) {
    private val border=hole.width*.055
    val half=hole.width+border
    val back=hole.margin+border
    val extent=hole.length+2*back
    val top=hole.length+back
}

private class Indices(size:Int) {
    var values=IntArray(size)
    var count=0
    fun face(a:Int,b:Int,c:Int) {
        if(count+3>values.size) values=values.copyOf(values.size*5/4+12)
        values[count++]=a
        values[count++]=b
        values[count++]=c
    }
    fun finish()=if(count==values.size) values else values.copyOf(count)
}

/**
 * Tessellate the actual land / water intersection. No triangle mixes wet
 * and dry material. Twin vertices at the shoreline share a height, but the
 * water twin always has a vertical normal and an independent depth tint.
 */
internal class SurfaceMesh(private val hole:Hole,private val block:CourseBlock,detail:Boolean) {
    private val nx=when {
        !detail -> 88
        hole.length<50 -> 100
        hole.par==3 -> 132
        else -> 144
    }
    private val ny=2*ceil(nx*block.extent/(4*block.half)).toInt()
    private val stride=nx+1
    private val grid=stride*(ny+1)
    private var used=grid
    private var buf=FloatArray((grid+2048)*11)
    private val wet=IntArray(grid) { -1 }
    private val edges=HashMap<Long,Int>()
    private val near=Indices(nx*ny*6+3072)
    private val far=Indices(nx*ny*2)
    private val blocks=nx/2
    private val fine=BooleanArray(blocks*(ny/2))
    private val outline=ArrayList<Int>()
    val boundary:List<Int> get()=outline
    var base=0.0
        private set
    val batch:GolfBatch

    init {
        val xs=axis(-block.half,2*block.half,nx,true)
        val ys=axis(block.top,-block.extent,ny,false)
        for(j in 0..ny) for(i in 0..nx) {
            val k=j*stride+i
            val x=xs[i]
            val y=ys[j]
            var depth=0.0
            var sand=0.0
            for(n in hole.lakes.indices) {
                val o=hole.lakes[n]
                if(!o.near(x,y,1.0)) continue
                val d=o.waterDistance(x,y)
                if(d>=0.0) continue
                wet[k]=n
                depth=(-d/min(10.0,min(o.rx,o.ry)*.44)).coerceAtMost(1.0)
                break
            }
            if(wet[k]<0) for(o in hole.traps) {
                if(!o.near(x,y,1.5)) continue
                val rim=o.bankDistance(x,y)
                sand=max(sand,(.5-rim*.8).coerceIn(0.0,1.0))
            }
            val z=if(wet[k]>=0) hole.waterLevel(wet[k]) else hole.bedHeight(x,y)
            if(k==0 || z<base) base=z
            point(k,x,y,z,wet[k]>=0,depth,sand)
        }
        base-=max(2.2,block.half*.088)
        for(j in 0..ny) for(i in 0..nx) {
            val k=j*stride+i
            if(wet[k]>=0) continue
            val l=if(i>0) k-1 else k
            val r=if(i<nx) k+1 else k
            val u=if(j>0) k-stride else k
            val d=if(j<ny) k+stride else k
            val dx=(z(l)-z(r))/(x(r)-x(l))
            val dy=(z(d)-z(u))/(y(u)-y(d))
            val inv=1.0/sqrt(1+dx*dx+dy*dy)
            buf[k*11+3]=(dx*inv).toFloat()
            buf[k*11+4]=(dy*inv).toFloat()
            buf[k*11+5]=inv.toFloat()
        }
        // Reduce only the interior of a homogeneous patch. Keep bunker lips,
        // island collars and both banks at full detail, even from far away.
        for(j in 0 until ny step 2) for(i in 0 until nx step 2) {
            val k=j*stride+i
            val b=j/2*blocks+i/2
            for(v in 0..2) for(u in 0..2) {
                val p=k+v*stride+u
                if(wet[p]!=wet[k] || buf[p*11+8]>0f) fine[b]=true
            }
        }
        // Keep adjacent tiles contiguous in both index streams. A telephoto
        // camera can submit a few visible runs without rebuilding the mesh.
        val parts=ArrayList<MeshPart>()
        val side=24
        for(j0 in 0 until ny step side) for(i0 in 0 until nx step side) {
            val j1=min(j0+side,ny)
            val i1=min(i0+side,nx)
            val first=near.count
            val coarse=far.count
            var low=Double.POSITIVE_INFINITY
            var high=Double.NEGATIVE_INFINITY
            for(j in j0..j1) for(i in i0..i1) {
                val h=z(j*stride+i)
                low=min(low,h)
                high=max(high,h)
            }
            triangulate(i0,j0,i1,j1)
            parts+=MeshPart((xs[i0]+xs[i1])*.5,(ys[j0]+ys[j1])*.5,(low+high)*.5,
                (xs[i1]-xs[i0])*.5,(ys[j0]-ys[j1])*.5,(high-low)*.5,
                first,near.count,coarse,far.count)
        }
        for(i in 0 until nx) rim(i,i+1)
        for(j in 0 until ny) rim(j*stride+nx,(j+1)*stride+nx)
        for(i in nx downTo 1) rim(ny*stride+i,ny*stride+i-1)
        for(j in ny downTo 1) rim(j*stride,(j-1)*stride)
        batch=GolfBatch(if(used*11==buf.size) buf else buf.copyOf(used*11),near.finish(),far.finish(),
            tiles=parts.toTypedArray(),spacing=2*block.half/nx)
    }

    private fun triangulate(i0:Int,j0:Int,i1:Int,j1:Int) {
        for(j in j0 until j1 step 2) for(i in i0 until i1 step 2) {
            val k=j*stride+i
            val b=j/2*blocks+i/2
            val start=near.count
            for(v in 0..1) for(u in 0..1) {
                val p=k+v*stride+u
                cut(p,p+stride,p+1)
                cut(p+1,p+stride,p+stride+1)
            }
            if(fine[b]) {
                for(t in start until near.count step 3)
                    far.face(near.values[t],near.values[t+1],near.values[t+2])
            } else {
                val top=j==0 || fine[b-blocks]
                val bottom=j==ny-2 || fine[b+blocks]
                val left=i==0 || fine[b-1]
                val right=i==nx-2 || fine[b+1]
                val c=k+2*stride
                if(!(top || bottom || left || right)) {
                    far.face(k,c,k+2)
                    far.face(k+2,c,c+2)
                } else {
                    // Stitch T junctions against fine neighbours and the section.
                    val mid=k+stride+1
                    stitch(k,c,mid,left)
                    stitch(c,c+2,mid,bottom)
                    stitch(c+2,k+2,mid,right)
                    stitch(k+2,k,mid,top)
                }
            }
        }
    }

    private fun axis(start:Double,range:Double,count:Int,horizontal:Boolean):DoubleArray {
        val sums=DoubleArray(count*4+1)
        for(i in 1..sums.lastIndex) {
            val a=start+range*(i-.5)/sums.lastIndex
            val focus=if(horizontal) 0.0 else hole.length
            var extra=max(0.0,1-abs(a-focus)/(if(horizontal) hole.width else 3*hole.green.ry))
            for(o in hole.traps) {
                val center=if(horizontal) o.x else o.y
                val width=if(horizontal) o.rx else o.ry
                extra=max(extra,1.65*(1-abs(a-center)/(2.2*width)))
            }
            sums[i]=sums[i-1]+1+extra
        }
        var k=1
        return DoubleArray(count+1) { i ->
            val t=sums.last()*i/count
            while(k<sums.lastIndex && sums[k]<t) k++
            start+range*(k-1+(t-sums[k-1])/(sums[k]-sums[k-1]))/sums.lastIndex
        }
    }

    private fun point(i:Int,x:Double,y:Double,z:Double,water:Boolean,depth:Double,sand:Double) {
        val k=i*11
        buf[k]=x.toFloat()
        buf[k+1]=y.toFloat()
        buf[k+2]=z.toFloat()
        buf[k+5]=1f
        buf[k+6]=if(water) 1f else 0f
        buf[k+7]=depth.toFloat()
        buf[k+8]=sand.toFloat()
        buf[k+9]=(.5+x/(block.half*2)).toFloat()
        buf[k+10]=((block.top-y)/block.extent).toFloat()
    }
    private fun x(i:Int)=buf[i*11].toDouble()
    private fun y(i:Int)=buf[i*11+1].toDouble()
    private fun z(i:Int)=buf[i*11+2].toDouble()

    // Key by grid edge so adjacent triangles cannot round in opposite directions.
    private fun bank(a:Int,b:Int):Int {
        val land=if(wet[a]<0) a else b
        val water=if(wet[a]<0) b else a
        val key=(land.toLong() shl 32) or water.toLong()
        edges[key]?.let { return it }
        val basin=hole.lakes[wet[water]]
        var lo=0.0
        var hi=1.0
        val x=x(land)
        val y=y(land)
        val dx=x(water)-x
        val dy=y(water)-y
        repeat(10) {
            val t=(lo+hi)*.5
            if(basin.waterDistance(x+t*dx,y+t*dy)<0) hi=t else lo=t
        }
        val t=(lo+hi)*.5
        val k=used
        used+=2
        if(used*11>buf.size) buf=buf.copyOf(buf.size+11*1024)
        point(k,x+dx*t,y+dy*t,z(water),false,0.0,0.0)
        point(k+1,x+dx*t,y+dy*t,z(water),true,0.0,0.0)
        edges[key]=k
        return k
    }

    private fun cut(a:Int,b:Int,c:Int) {
        val wa=wet[a]>=0
        val wb=wet[b]>=0
        val wc=wet[c]>=0
        when {
            wa==wb && wa==wc -> near.face(a,b,c)
            wa==wb -> split(c,a,b,wc)
            wb==wc -> split(a,b,c,wa)
            else -> split(b,c,a,wb)
        }
    }
    private fun split(tip:Int,b:Int,c:Int,water:Boolean) {
        val x=bank(tip,b)
        val y=bank(tip,c)
        val t=if(water) 1 else 0
        near.face(tip,x+t,y+t)
        near.face(b,c,y+1-t)
        near.face(b,y+1-t,x+1-t)
    }
    private fun stitch(a:Int,b:Int,center:Int,detail:Boolean) {
        if(detail) {
            far.face(a,(a+b)/2,center)
            far.face((a+b)/2,b,center)
        } else far.face(a,b,center)
    }
    private fun rim(a:Int,b:Int) {
        outline.add(a)
        if((wet[a]>=0)!=(wet[b]>=0)) outline.add(bank(a,b))
    }
}
